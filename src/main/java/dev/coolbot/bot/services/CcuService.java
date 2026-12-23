package dev.coolbot.bot.services;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.ReplaceOptions;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.CcuListing;
import dev.coolbot.bot.db.objects.CcuPricingPolicy;
import dev.coolbot.bot.db.objects.CcuServerSettings;
import dev.coolbot.bot.db.objects.CcuShipCatalogEntry;
import dev.coolbot.bot.db.objects.CcuUpload;
import dev.coolbot.bot.db.objects.CcuUserProfile;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.utils.MiscUtil;
import org.bson.Document;
import org.bson.types.ObjectId;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.in;
import static com.mongodb.client.model.Filters.or;

/**
 * Business logic for CCU community listings.
 * Owns persistence for ccu_uploads, ccu_listings, ccu_user_profiles, ccu_server_settings.
 */
public class CcuService {

    private static final String UPLOADS_COL = "ccu_uploads";
    private static final String LISTINGS_COL = "ccu_listings";
    private static final String PROFILES_COL = "ccu_user_profiles";
    private static final String SERVER_SETTINGS_COL = "ccu_server_settings";
    private static final String SHIPS_COL = "ccu_ship_catalog";

    private static final Gson GSON = GsonUtils.getGson();

    // -------------------------------------------------------------------------
    // Index bootstrap
    // -------------------------------------------------------------------------

    /** Ensures required indexes exist. Call once at startup. */
    public static void ensureIndexes() {
        try {
            Bot.database.getCollection(UPLOADS_COL)
                    .createIndex(Indexes.ascending("userId"));
            Bot.database.getCollection(LISTINGS_COL)
                    .createIndex(Indexes.ascending("userId"));
            Bot.database.getCollection(LISTINGS_COL)
                    .createIndex(Indexes.ascending("uploadId"));
            Bot.database.getCollection(LISTINGS_COL)
                    .createIndex(Indexes.compoundIndex(Indexes.ascending("userId"), Indexes.ascending("id")));
            Bot.database.getCollection(SHIPS_COL)
                    .createIndex(Indexes.ascending("name"), new IndexOptions().unique(true));
            Bot.database.getCollection(PROFILES_COL)
                    .createIndex(Indexes.ascending("userId"),
                            new IndexOptions().unique(true));
            Bot.database.getCollection(SERVER_SETTINGS_COL)
                    .createIndex(Indexes.ascending("serverId"),
                            new IndexOptions().unique(true));
        } catch (Exception e) {
            Log.error("[CcuService] Failed to create indexes: " + e.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Upload + listing creation
    // -------------------------------------------------------------------------

    /**
     * Processes a CCU upload request.
     *
     * @param dashboardUserId  Dashboard user ID (from JWT).
     * @param discordUserId    Discord user ID (for JDA lookup).
     * @param body             Parsed JSON body containing pricingPolicy, listings, visibility, serverIds, sourceFileName.
     * @return Map with uploadId and listingCount.
     * @throws IllegalArgumentException on invalid input.
     */
    public static Map<String, Object> createUpload(String dashboardUserId,
                                                    String discordUserId,
                                                    JsonObject body) {
        // --- Parse pricing policy ---
        if (!body.has("pricingPolicy") || body.get("pricingPolicy").isJsonNull()) {
            throw new IllegalArgumentException("pricingPolicy is required");
        }
        CcuPricingPolicy policy = GSON.fromJson(body.get("pricingPolicy"), CcuPricingPolicy.class);
        validatePricingPolicy(policy);

        // --- Parse listings array ---
        if (!body.has("listings") || !body.get("listings").isJsonArray()) {
            throw new IllegalArgumentException("listings array is required");
        }
        JsonArray listingsJson = body.getAsJsonArray("listings");
        if (listingsJson.size() == 0) {
            throw new IllegalArgumentException("listings array must not be empty");
        }
        if (listingsJson.size() > 500) {
            throw new IllegalArgumentException("listings array exceeds maximum of 500 rows");
        }

        // --- Parse metadata ---
        String visibility = getStringField(body, "visibility", "public");
        if (!visibility.equals("public") && !visibility.equals("server")) {
            throw new IllegalArgumentException("visibility must be 'public' or 'server'");
        }
        List<String> serverIds = new ArrayList<>();
        if (body.has("serverIds") && body.get("serverIds").isJsonArray()) {
            for (JsonElement e : body.getAsJsonArray("serverIds")) {
                serverIds.add(e.getAsString());
            }
        }
        String sourceFileName = getStringField(body, "sourceFileName", "upload.csv");
        boolean replaceExisting = body.has("replaceExisting") && !body.get("replaceExisting").isJsonNull()
                && body.get("replaceExisting").getAsBoolean();

        // --- Resolve seller display info ---
        String displayName = dashboardUserId;
        String avatarUrl = null;
        if (discordUserId != null) {
            User user = Bot.jda.getUserById(discordUserId);
            if (user != null) {
                displayName = user.getEffectiveName();
                avatarUrl = user.getEffectiveAvatarUrl();
            }
        }

        long now = System.currentTimeMillis();
        MongoCollection<Document> listingsCol = Bot.database.getCollection(LISTINGS_COL);

        if (replaceExisting) {
            listingsCol.deleteMany(eq("userId", dashboardUserId));
        }

        // --- Persist upload document ---
        CcuUpload upload = new CcuUpload();
        upload.userId = dashboardUserId;
        upload.sourceFileName = sourceFileName;
        upload.visibility = visibility;
        upload.serverIds = serverIds;
        upload.pricingPolicy = policy;
        upload.status = "active";
        upload.createdAt = now;
        upload.updatedAt = now;

        Document uploadDoc = Document.parse(GSON.toJson(upload));
        uploadDoc.remove("uploadId"); // stored as _id
        MongoCollection<Document> uploadsCol = Bot.database.getCollection(UPLOADS_COL);
        uploadsCol.insertOne(uploadDoc);
        String uploadId = uploadDoc.getObjectId("_id").toHexString();

        ShipCatalogResolver shipResolver = ShipCatalogResolver.load(Bot.database.getCollection(SHIPS_COL));

        // --- Persist listings ---
        int skipped = 0;
        List<Document> listingDocs = new ArrayList<>();
        for (int rowIndex = 0; rowIndex < listingsJson.size(); rowIndex++) {
            JsonElement le = listingsJson.get(rowIndex);
            JsonObject row = le.getAsJsonObject();
            CcuListing listing = buildListingFromRow(row, uploadId, dashboardUserId, policy, visibility,
                    serverIds, displayName, avatarUrl, now);
            shipResolver.applyToListing(listing, rowIndex);

            String rowId = listing.id;
            if (!replaceExisting && rowId != null && !rowId.isBlank()) {
                if (listingsCol.find(and(eq("userId", dashboardUserId), eq("id", rowId))).first() != null) {
                    skipped++;
                    continue;
                }
            }

            Document doc = Document.parse(GSON.toJson(listing));
            doc.remove("listingId"); // stored as _id
            listingDocs.add(doc);
        }

        if (listingDocs.isEmpty()) {
            uploadsCol.deleteOne(eq("_id", new ObjectId(uploadId)));
            throw new IllegalArgumentException(
                    "No new listings were inserted (all rows skipped as duplicates, or empty after validation).");
        }

        listingsCol.insertMany(listingDocs);

        // --- Persist / update user profile pricing policy ---
        saveUserPricingPolicy(dashboardUserId, policy, now);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("uploadId", uploadId);
        result.put("listingCount", listingDocs.size());
        result.put("skippedCount", skipped);
        return result;
    }

    // -------------------------------------------------------------------------
    // Ship catalog (runtime)
    // -------------------------------------------------------------------------

    /** GET payload: ships + enforced flag. */
    public static Map<String, Object> getShipCatalogPayload() {
        MongoCollection<Document> ships = Bot.database.getCollection(SHIPS_COL);
        long count = ships.estimatedDocumentCount();
        List<Map<String, Object>> list = new ArrayList<>();
        for (Document doc : ships.find().sort(new Document("name", 1))) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", doc.getString("name"));
            m.put("imageUrl", doc.getString("imageUrl"));
            m.put("allowedAsSource", !Boolean.FALSE.equals(doc.getBoolean("allowedAsSource")));
            m.put("allowedAsTarget", !Boolean.FALSE.equals(doc.getBoolean("allowedAsTarget")));
            m.put("updatedAt", toIso(doc.getLong("updatedAt")));
            list.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ships", list);
        out.put("enforced", count > 0);
        return out;
    }

    public static int upsertShipCatalogEntries(JsonArray entries) {
        if (entries == null || entries.size() == 0) {
            throw new IllegalArgumentException("entries array is required");
        }
        MongoCollection<Document> col = Bot.database.getCollection(SHIPS_COL);
        long now = System.currentTimeMillis();
        int n = 0;
        for (JsonElement el : entries) {
            JsonObject o = el.getAsJsonObject();
            String name = getStringField(o, "name", "");
            if (name.isBlank()) {
                throw new IllegalArgumentException("Each entry needs a non-empty name");
            }
            CcuShipCatalogEntry e = new CcuShipCatalogEntry();
            e.name = name;
            e.imageUrl = getStringField(o, "imageUrl", "");
            e.allowedAsSource = !o.has("allowedAsSource") || o.get("allowedAsSource").getAsBoolean();
            e.allowedAsTarget = !o.has("allowedAsTarget") || o.get("allowedAsTarget").getAsBoolean();
            e.updatedAt = now;
            Document doc = Document.parse(GSON.toJson(e));
            col.replaceOne(eq("name", name), doc, new ReplaceOptions().upsert(true));
            n++;
        }
        return n;
    }

    public static boolean deleteShipCatalogEntry(String name) {
        if (name == null || name.isBlank()) return false;
        return Bot.database.getCollection(SHIPS_COL).deleteOne(eq("name", name)).getDeletedCount() > 0;
    }

    // -------------------------------------------------------------------------
    // Single listing CRUD
    // -------------------------------------------------------------------------

    /**
     * Creates one listing for the user (dashboard). Body mirrors a CSV row plus visibility, serverIds,
     * pricingPolicy, optional purchaseUsdOverride, optional id (auto-generated if blank).
     */
    public static Map<String, Object> createSingleListing(String dashboardUserId,
                                                         String discordUserId,
                                                         JsonObject body) {
        if (!body.has("pricingPolicy") || body.get("pricingPolicy").isJsonNull()) {
            throw new IllegalArgumentException("pricingPolicy is required");
        }
        CcuPricingPolicy policy = GSON.fromJson(body.get("pricingPolicy"), CcuPricingPolicy.class);
        validatePricingPolicy(policy);

        String visibility = getStringField(body, "visibility", "public");
        if (!visibility.equals("public") && !visibility.equals("server")) {
            throw new IllegalArgumentException("visibility must be 'public' or 'server'");
        }
        List<String> serverIds = new ArrayList<>();
        if (body.has("serverIds") && body.get("serverIds").isJsonArray()) {
            for (JsonElement e : body.getAsJsonArray("serverIds")) {
                serverIds.add(e.getAsString());
            }
        }

        String displayName = dashboardUserId;
        String avatarUrl = null;
        if (discordUserId != null) {
            User user = Bot.jda.getUserById(discordUserId);
            if (user != null) {
                displayName = user.getEffectiveName();
                avatarUrl = user.getEffectiveAvatarUrl();
            }
        }

        JsonObject row = body.has("listing") && body.get("listing").isJsonObject()
                ? body.getAsJsonObject("listing")
                : body;

        long now = System.currentTimeMillis();
        String uploadId = "manual";
        CcuListing listing = buildListingFromRow(row, uploadId, dashboardUserId, policy, visibility,
                serverIds, displayName, avatarUrl, now);

        ShipCatalogResolver shipResolver = ShipCatalogResolver.load(Bot.database.getCollection(SHIPS_COL));
        shipResolver.applyToListing(listing, 0);

        if (listing.id == null || listing.id.isBlank()) {
            listing.id = "manual:" + dashboardUserId + ":" + now;
        }

        MongoCollection<Document> listingsCol = Bot.database.getCollection(LISTINGS_COL);
        if (listingsCol.find(and(eq("userId", dashboardUserId), eq("id", listing.id))).first() != null) {
            throw new IllegalArgumentException("A listing with this id already exists; change id or remove the duplicate.");
        }

        Document doc = Document.parse(GSON.toJson(listing));
        doc.remove("listingId");
        listingsCol.insertOne(doc);
        String listingId = doc.getObjectId("_id").toHexString();

        saveUserPricingPolicy(dashboardUserId, policy, now);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("listingId", listingId);
        return result;
    }

    public static void patchListing(String dashboardUserId, String listingIdHex, JsonObject body) {
        ObjectId oid;
        try {
            oid = new ObjectId(listingIdHex);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid listingId");
        }
        MongoCollection<Document> col = Bot.database.getCollection(LISTINGS_COL);
        Document existing = col.find(and(eq("_id", oid), eq("userId", dashboardUserId))).first();
        if (existing == null) {
            throw new IllegalArgumentException("Listing not found");
        }
        long now = System.currentTimeMillis();
        Document updates = new Document();
        if (body.has("purchaseUsdOverride")) {
            if (body.get("purchaseUsdOverride").isJsonNull()) {
                updates.append("purchaseUsdOverride", null);
            } else {
                updates.append("purchaseUsdOverride", body.get("purchaseUsdOverride").getAsDouble());
            }
        }
        if (body.has("title") && !body.get("title").isJsonNull()) {
            updates.append("title", body.get("title").getAsString());
        }
        if (body.has("count") && !body.get("count").isJsonNull()) {
            updates.append("count", body.get("count").getAsInt());
        }
        if (body.has("visibility") && !body.get("visibility").isJsonNull()) {
            String visibility = body.get("visibility").getAsString();
            if (!visibility.equals("public") && !visibility.equals("server")) {
                throw new IllegalArgumentException("visibility must be 'public' or 'server'");
            }
            updates.append("visibility", visibility);
            if ("public".equals(visibility)) {
                updates.append("serverIds", new ArrayList<String>());
            } else if (body.has("serverIds") && body.get("serverIds").isJsonArray()) {
                List<String> serverIds = new ArrayList<>();
                for (JsonElement e : body.getAsJsonArray("serverIds")) {
                    serverIds.add(e.getAsString());
                }
                updates.append("serverIds", serverIds);
            }
        } else if (body.has("serverIds") && body.get("serverIds").isJsonArray()) {
            List<String> serverIds = new ArrayList<>();
            for (JsonElement e : body.getAsJsonArray("serverIds")) {
                serverIds.add(e.getAsString());
            }
            updates.append("serverIds", serverIds);
        }
        if (body.has("fromMsrp") && !body.get("fromMsrp").isJsonNull()) {
            updates.append("fromMsrp", body.get("fromMsrp").getAsDouble());
        }
        if (body.has("toMsrp") && !body.get("toMsrp").isJsonNull()) {
            updates.append("toMsrp", body.get("toMsrp").getAsDouble());
        }
        if (body.has("pledge") && !body.get("pledge").isJsonNull()) {
            updates.append("pledge", body.get("pledge").getAsDouble());
        }
        boolean deriveSaving = (body.has("pledge") && !body.get("pledge").isJsonNull())
                || (body.has("fromMsrp") && !body.get("fromMsrp").isJsonNull())
                || (body.has("toMsrp") && !body.get("toMsrp").isJsonNull());
        if (deriveSaving) {
            double effFrom = updates.containsKey("fromMsrp")
                    ? ((Number) updates.get("fromMsrp")).doubleValue()
                    : getDocDouble(existing, "fromMsrp");
            double effTo = updates.containsKey("toMsrp")
                    ? ((Number) updates.get("toMsrp")).doubleValue()
                    : getDocDouble(existing, "toMsrp");
            double effPledge = updates.containsKey("pledge")
                    ? ((Number) updates.get("pledge")).doubleValue()
                    : getDocDouble(existing, "pledge");
            updates.append("saving", (effTo - effFrom) - effPledge);
        } else if (body.has("saving") && !body.get("saving").isJsonNull()) {
            updates.append("saving", body.get("saving").getAsDouble());
        }
        if (updates.containsKey("pledge") || updates.containsKey("saving")
                || updates.containsKey("fromMsrp") || updates.containsKey("toMsrp")) {
            double effectivePledge = updates.containsKey("pledge")
                    ? ((Number) updates.get("pledge")).doubleValue()
                    : getDocDouble(existing, "pledge");
            double effectiveSaving = updates.containsKey("saving")
                    ? ((Number) updates.get("saving")).doubleValue()
                    : getDocDouble(existing, "saving");
            Object polObj = existing.get("pricingPolicy");
            CcuPricingPolicy pol = null;
            if (polObj instanceof Document) {
                pol = GSON.fromJson(((Document) polObj).toJson(), CcuPricingPolicy.class);
            } else if (polObj != null) {
                pol = GSON.fromJson(GSON.toJson(polObj), CcuPricingPolicy.class);
            }
            updates.append("purchaseUsd", computePurchaseUsd(effectivePledge, effectiveSaving, pol));
        }
        if (updates.isEmpty()) {
            throw new IllegalArgumentException("No supported fields to update");
        }
        updates.append("updatedAt", now);
        col.updateOne(and(eq("_id", oid), eq("userId", dashboardUserId)), new Document("$set", updates));
    }

    public static boolean deleteListing(String dashboardUserId, String listingIdHex) {
        ObjectId oid;
        try {
            oid = new ObjectId(listingIdHex);
        } catch (IllegalArgumentException ex) {
            return false;
        }
        return Bot.database.getCollection(LISTINGS_COL)
                .deleteOne(and(eq("_id", oid), eq("userId", dashboardUserId)))
                .getDeletedCount() > 0;
    }

    private static CcuListing buildListingFromRow(JsonObject row, String uploadId, String userId,
                                                  CcuPricingPolicy policy, String visibility,
                                                  List<String> serverIds, String displayName,
                                                  String avatarUrl, long now) {
        CcuListing listing = new CcuListing();
        listing.uploadId = uploadId;
        listing.userId = userId;
        listing.id = getStringField(row, "id", "");
        listing.count = getIntField(row, "count", 1);
        listing.from = getStringField(row, "from", "");
        listing.to = getStringField(row, "to", "");
        listing.insurance = row.has("insurance") && !row.get("insurance").isJsonNull()
                ? row.get("insurance").getAsString() : null;
        listing.fromMsrp = getDoubleField(row, "fromMsrp", 0);
        listing.toMsrp = getDoubleField(row, "toMsrp", 0);
        listing.pledge = getDoubleField(row, "pledge", 0);
        listing.saving = (listing.toMsrp - listing.fromMsrp) - listing.pledge;
        listing.title = getStringField(row, "title", "");
        listing.purchaseUsd = computePurchaseUsd(listing.pledge, listing.saving, policy);
        if (row.has("purchaseUsdOverride") && !row.get("purchaseUsdOverride").isJsonNull()) {
            listing.purchaseUsdOverride = row.get("purchaseUsdOverride").getAsDouble();
        } else {
            listing.purchaseUsdOverride = null;
        }
        listing.visibility = visibility;
        listing.serverIds = new ArrayList<>(serverIds);
        listing.sellerDisplayName = displayName;
        listing.sellerAvatarUrl = avatarUrl;
        listing.pricingPolicy = policy;
        listing.createdAt = now;
        listing.updatedAt = now;
        return listing;
    }

    /**
     * Resolves CSV / RSI naming variants (e.g. "Aurora Mk I LX" → "Aurora LX", "C2 Hercules Starlifter" → "C2 Hercules")
     * to canonical catalog names and enforces allowedAsSource / allowedAsTarget.
     */
    private static final class ShipCatalogResolver {
        private final Map<String, Document> byExactName;
        private final Map<String, String> lowerToExact;
        private final boolean enforced;

        static ShipCatalogResolver load(MongoCollection<Document> shipsCol) {
            List<Document> docs = shipsCol.find().sort(new Document("name", 1)).into(new ArrayList<>());
            if (docs.isEmpty()) {
                return new ShipCatalogResolver(Collections.emptyMap(), Collections.emptyMap(), false);
            }
            Map<String, Document> by = new LinkedHashMap<>();
            Map<String, String> lower = new HashMap<>();
            for (Document d : docs) {
                String n = d.getString("name");
                if (n == null || n.isBlank()) {
                    continue;
                }
                by.put(n, d);
                lower.put(n.toLowerCase(Locale.ROOT), n);
            }
            return new ShipCatalogResolver(by, lower, true);
        }

        private ShipCatalogResolver(Map<String, Document> byExactName,
                                    Map<String, String> lowerToExact,
                                    boolean enforced) {
            this.byExactName = byExactName;
            this.lowerToExact = lowerToExact;
            this.enforced = enforced;
        }

        void applyToListing(CcuListing listing, int rowIndex) {
            if (!enforced) {
                return;
            }
            String rawFrom = listing.from;
            String rawTo = listing.to;
            if (rawFrom == null || rawFrom.isBlank() || rawTo == null || rawTo.isBlank()) {
                throw new IllegalArgumentException("from and to ship names are required");
            }
            listing.from = requireSourceShip(rawFrom);
            listing.to = requireTargetShip(rawTo);
            rebaselineListingIdIfCcuPattern(listing, rowIndex);
        }

        private String requireSourceShip(String raw) {
            String canon = resolveShipName(raw);
            if (canon == null) {
                throw new IllegalArgumentException("Source ship is not in the catalog: " + raw.trim());
            }
            Document fromDoc = byExactName.get(canon);
            boolean okFrom = !fromDoc.containsKey("allowedAsSource")
                    || Boolean.TRUE.equals(fromDoc.getBoolean("allowedAsSource"));
            if (!okFrom) {
                throw new IllegalArgumentException("Source ship is not allowed for CCUs: " + canon);
            }
            return canon;
        }

        private String requireTargetShip(String raw) {
            String canon = resolveShipName(raw);
            if (canon == null) {
                throw new IllegalArgumentException("Target ship is not in the catalog: " + raw.trim());
            }
            Document toDoc = byExactName.get(canon);
            boolean okTo = !toDoc.containsKey("allowedAsTarget")
                    || Boolean.TRUE.equals(toDoc.getBoolean("allowedAsTarget"));
            if (!okTo) {
                throw new IllegalArgumentException("Target ship is not allowed for CCUs: " + canon);
            }
            return canon;
        }

        private String resolveShipName(String raw) {
            String t = raw.trim();
            if (t.isEmpty()) {
                return null;
            }
            for (String candidate : generateNameVariants(t)) {
                if (byExactName.containsKey(candidate)) {
                    return candidate;
                }
                String mapped = lowerToExact.get(candidate.toLowerCase(Locale.ROOT));
                if (mapped != null) {
                    return mapped;
                }
            }
            return null;
        }

        private static List<String> generateNameVariants(String raw) {
            LinkedHashSet<String> out = new LinkedHashSet<>();
            String trimmed = normalizeShipNameSpaces(raw.trim());
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
            String collapsed = trimmed.replaceAll("\\s+", " ").trim();
            if (!collapsed.isEmpty()) {
                out.add(collapsed);
            }
            String noStarlifter = trimmed.replaceAll("(?i)\\s+Starlifter\\s*$", "").trim();
            if (!noStarlifter.isEmpty() && !noStarlifter.equals(trimmed)) {
                out.add(noStarlifter);
                out.add(noStarlifter.replaceAll("\\s+", " ").trim());
            }
            // Trailing Mk I / Mk 1: avoids \\b-after-final-letter edge cases on end-of-string.
            String noTrailingMk1 = trimmed.replaceAll("(?i)\\s+Mk\\.?\\s*[I1]\\s*$", "")
                    .replaceAll("\\s+", " ")
                    .trim();
            if (!noTrailingMk1.isEmpty() && !noTrailingMk1.equals(collapsed)) {
                out.add(noTrailingMk1);
            }
            String noMk1 = trimmed.replaceAll("(?i)\\bMk\\.?\\s*I\\b", "")
                    .replaceAll("(?i)\\bMk\\.?\\s*1\\b", "")
                    .replaceAll("\\s+", " ")
                    .trim();
            if (!noMk1.isEmpty() && !noMk1.equals(collapsed)) {
                out.add(noMk1);
            }
            String noMk1Combo = noTrailingMk1.replaceAll("(?i)\\bMk\\.?\\s*I\\b", "")
                    .replaceAll("(?i)\\bMk\\.?\\s*1\\b", "")
                    .replaceAll("\\s+", " ")
                    .trim();
            if (!noMk1Combo.isEmpty()
                    && !noMk1Combo.equals(noTrailingMk1)
                    && !noMk1Combo.equals(collapsed)) {
                out.add(noMk1Combo);
            }
            String noMk2 = trimmed.replaceAll("(?i)\\bMk\\.?\\s*II\\b", "")
                    .replaceAll("\\s+", " ")
                    .trim();
            if (!noMk2.isEmpty() && !noMk2.equals(collapsed)) {
                out.add(noMk2);
            }
            return new ArrayList<>(out);
        }

        /** NBSP / narrow no-break space → ASCII space so Mk-I patterns match RSI CSV exports. */
        private static String normalizeShipNameSpaces(String s) {
            if (s == null || s.isEmpty()) {
                return "";
            }
            return s.replace('\u00A0', ' ')
                    .replace('\u202F', ' ')
                    .replace('\u2007', ' ')
                    .replace('\u2009', ' ')
                    .trim();
        }

        private static void rebaselineListingIdIfCcuPattern(CcuListing listing, int rowIndex) {
            String id = listing.id;
            if (id == null || id.isBlank()) {
                return;
            }
            int arrow = id.indexOf("->");
            int colon = id.lastIndexOf(':');
            if (arrow > 0 && colon > arrow) {
                String suffix = id.substring(colon + 1);
                if (suffix.matches("\\d+")) {
                    listing.id = listing.from + "->" + listing.to + ":" + suffix;
                } else {
                    listing.id = listing.from + "->" + listing.to + ":" + rowIndex;
                }
            }
        }
    }

    private static String resolveToImageUrl(String toShip) {
        if (toShip == null || toShip.isBlank()) return null;
        Document doc = Bot.database.getCollection(SHIPS_COL).find(eq("name", toShip)).first();
        if (doc == null) return null;
        String url = doc.getString("imageUrl");
        return url != null && !url.isBlank() ? url : null;
    }

    // -------------------------------------------------------------------------
    // Pricing policy update
    // -------------------------------------------------------------------------

    /**
     * Updates the stored pricing policy for a dashboard user.
     *
     * @param dashboardUserId Dashboard user ID.
     * @param body            Request body containing a {@code pricingPolicy} field.
     */
    public static void updatePricingPolicy(String dashboardUserId, JsonObject body) {
        if (!body.has("pricingPolicy") || body.get("pricingPolicy").isJsonNull()) {
            throw new IllegalArgumentException("pricingPolicy is required");
        }
        CcuPricingPolicy policy = GSON.fromJson(body.get("pricingPolicy"), CcuPricingPolicy.class);
        validatePricingPolicy(policy);
        saveUserPricingPolicy(dashboardUserId, policy, System.currentTimeMillis());
    }

    // -------------------------------------------------------------------------
    // Server visibility
    // -------------------------------------------------------------------------

    /**
     * Updates server CCU listing visibility.
     *
     * @param serverId        Discord guild ID.
     * @param enabled         Whether to enable listings for this server.
     * @param updatedByUserId Dashboard user ID of the requester.
     */
    public static void updateServerVisibility(String serverId, boolean enabled, String updatedByUserId) {
        var guildConfig = dev.coolbot.bot.db.dbutils.GuildsUtils.findGuildByID(serverId);
        var feature = guildConfig.getFeature(dev.coolbot.bot.managers.guild.features.GuildFeatureType.CCU_LISTINGS);
        feature.enabled = enabled;
        guildConfig.updateFeature(feature);
        CcuServerSettings settings = new CcuServerSettings();
        settings.serverId = serverId;
        settings.listingEnabled = enabled;
        settings.updatedBy = updatedByUserId;
        settings.updatedAt = System.currentTimeMillis();

        Document doc = Document.parse(GSON.toJson(settings));
        Bot.database.getCollection(SERVER_SETTINGS_COL).replaceOne(
                eq("serverId", serverId),
                doc,
                new ReplaceOptions().upsert(true)
        );
    }

    // -------------------------------------------------------------------------
    // Community feed
    // -------------------------------------------------------------------------

    /**
     * Returns the community CCU feed.
     *
     * @param scope              "public", "servers", or "mine"
     * @param filterServerIds    Server IDs to filter by (for scope=servers).
     * @param requestingUserId   Dashboard user ID of the requester (may be null for public).
     * @param requestingDiscordId Discord user ID of the requester (may be null).
     * @param includeOfficial    Whether to include official listings (future use).
     * @return CcuCommunityFeed map.
     *         For {@code scope=servers}, returns server-only listings for the candidate guilds plus all
     *         {@code visibility=public} listings (public feed + server views). For {@code scope=public},
     *         returns only public listings.
     */
    public static Map<String, Object> getCommunityFeed(String scope,
                                                        List<String> filterServerIds,
                                                        String requestingUserId,
                                                        String requestingDiscordId,
                                                        boolean includeOfficial) {
        MongoCollection<Document> listingsCol = Bot.database.getCollection(LISTINGS_COL);
        List<Map<String, Object>> resultListings = new ArrayList<>();

        if ("mine".equals(scope)) {
            // Return all listings for the authenticated user regardless of visibility
            for (Document doc : listingsCol.find(eq("userId", requestingUserId))) {
                resultListings.add(documentToCommunityListingMap(doc));
            }
        } else if ("servers".equals(scope)) {
            // Listings visible to the requesting user via shared servers
            Set<String> userGuildIds = getGuildIdsForDiscordUser(requestingDiscordId);
            Set<String> enabledServerIds = getEnabledServerIds(userGuildIds);

            if (!enabledServerIds.isEmpty()) {
                // Filter by requested server IDs if provided
                List<String> candidateServers = filterServerIds.isEmpty()
                        ? new ArrayList<>(enabledServerIds)
                        : filterServerIds.stream()
                                .filter(enabledServerIds::contains)
                                .collect(Collectors.toList());

                if (!candidateServers.isEmpty()) {
                    // Server-only listings appear on their chosen guilds; public listings appear on the
                    // global feed and are also visible inside server CCU views.
                    for (Document doc : listingsCol.find(
                            or(
                                    and(eq("visibility", "server"), in("serverIds", candidateServers)),
                                    eq("visibility", "public")
                            ))) {
                        resultListings.add(documentToCommunityListingMap(doc));
                    }
                }
            }
        } else {
            // scope=public (default)
            for (Document doc : listingsCol.find(eq("visibility", "public"))) {
                resultListings.add(documentToCommunityListingMap(doc));
            }
        }

        // Build availableServers: every mutual guild with visibility flags the dashboard expects
        List<Map<String, Object>> availableServers = new ArrayList<>();
        if (requestingDiscordId != null) {
            Set<String> userGuildIds = getGuildIdsForDiscordUser(requestingDiscordId);

            Set<String> serversWithUserListing = new HashSet<>();
            if (requestingUserId != null) {
                for (Document doc : listingsCol.find(eq("userId", requestingUserId))) {
                    if (!"server".equals(doc.getString("visibility"))) {
                        continue;
                    }
                    List<String> sids = doc.getList("serverIds", String.class);
                    if (sids != null) {
                        serversWithUserListing.addAll(sids);
                    }
                }
            }

            for (String guildId : userGuildIds) {
                Guild guild = Bot.jda.getGuildById(guildId);
                if (guild == null) {
                    continue;
                }
                GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
                if (guildConfig == null || !guildConfig.getFeature(GuildFeatureType.CCU_LISTINGS).isEnabled()) {
                    continue;
                }
                String gname = guild.getName();
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("serverId", guildId);
                summary.put("name", gname);
                summary.put("serverName", gname);
                summary.put("iconUrl", guild.getIconUrl());
                summary.put("serverListingEnabled", true);
                summary.put("userHasListingInServer", serversWithUserListing.contains(guildId));
                availableServers.add(summary);
            }
        }

        Map<String, Object> feed = new LinkedHashMap<>();
        feed.put("listings", resultListings);
        feed.put("total", resultListings.size());
        feed.put("availableServers", availableServers);
        return feed;
    }

    // -------------------------------------------------------------------------
    // User listing profile
    // -------------------------------------------------------------------------

    /**
     * Returns a public-facing user listing profile.
     * Server-scoped listings are omitted unless the requesting user is in a qualifying server.
     *
     * @param targetUserId         Dashboard user ID of the profile owner.
     * @param requestingDiscordId  Discord user ID of the viewer (may be null).
     * @return CcuUserListingProfile map.
     */
    public static Map<String, Object> getUserListingProfile(String targetUserId,
                                                             String requestingDiscordId) {
        MongoCollection<Document> listingsCol = Bot.database.getCollection(LISTINGS_COL);

        LinkedHashSet<String> candidateIds = new LinkedHashSet<>();
        String tid = targetUserId == null ? "" : targetUserId.trim();
        if (!tid.isEmpty()) {
            candidateIds.add(tid);
            try {
                String discordForDash = UsersUtils.findUserByDashId(tid);
                if (discordForDash != null && !discordForDash.isBlank()) {
                    candidateIds.add(discordForDash.trim());
                }
            } catch (Exception ignored) {
                // ignore
            }
            String dashForDiscord = UsersUtils.findDashIdFromSnowflake(tid);
            if (dashForDiscord != null && !dashForDiscord.isBlank()) {
                candidateIds.add(dashForDiscord.trim());
            }
        }

        // Determine servers the viewer can access
        Set<String> viewerGuildIds = requestingDiscordId != null
                ? getGuildIdsForDiscordUser(requestingDiscordId)
                : Set.of();
        Set<String> enabledServerIds = getEnabledServerIds(viewerGuildIds);

        List<Map<String, Object>> listings = new ArrayList<>();
        double totalSavingUsd = 0;
        double totalPurchaseUsd = 0;

        List<String> idList = new ArrayList<>(candidateIds);
        if (!idList.isEmpty()) {
            for (Document doc : listingsCol.find(in("userId", idList))) {
                String vis = doc.getString("visibility");
                if ("server".equals(vis)) {
                    // Only include if requesting user shares an enabled server
                    List<String> docServerIds = doc.getList("serverIds", String.class);
                    if (docServerIds == null || docServerIds.stream().noneMatch(enabledServerIds::contains)) {
                        continue;
                    }
                }
                Map<String, Object> listing = documentToCommunityListingMap(doc);
                listings.add(listing);
                totalSavingUsd += doc.getDouble("saving") != null ? doc.getDouble("saving") : 0;
                Object pu = listing.get("purchaseUsd");
                if (pu instanceof Number) {
                    totalPurchaseUsd += ((Number) pu).doubleValue();
                }
            }
        }

        // Fetch seller info from the first listing (or JDA)
        Map<String, Object> seller = new LinkedHashMap<>();
        if (!listings.isEmpty()) {
            @SuppressWarnings("unchecked")
            Map<String, Object> s = (Map<String, Object>) listings.get(0).get("seller");
            if (s != null) {
                seller = s;
            }
        } else {
            seller.put("userId", tid);
            seller.put("displayName", tid);
            seller.put("avatarUrl", null);
        }

        for (Map<String, Object> listing : listings) {
            @SuppressWarnings("unchecked")
            Map<String, Object> sm = (Map<String, Object>) listing.get("seller");
            enrichSellerProfileFromDiscord(sm, candidateIds);
        }
        enrichSellerProfileFromDiscord(seller, candidateIds);

        // Fetch pricing policy (try dashboard id and linked ids)
        CcuPricingPolicy policy = null;
        for (String uid : candidateIds) {
            if (uid == null || uid.isBlank()) {
                continue;
            }
            policy = getUserPricingPolicy(uid);
            if (policy != null) {
                break;
            }
        }
        Object policyObj = policy != null ? GSON.toJsonTree(policy) : null;

        // Stats
        int total = listings.size();
        double avgSaving = total > 0 ? totalSavingUsd / total : 0;
        double avgPurchase = total > 0 ? totalPurchaseUsd / total : 0;

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalListings", total);
        stats.put("averageSavingUsd", round2(avgSaving));
        stats.put("averagePurchaseUsd", round2(avgPurchase));

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("seller", seller);
        profile.put("listings", listings);
        profile.put("pricingPolicy", policyObj);
        profile.put("stats", stats);
        return profile;
    }

    /**
     * Resolves a Discord snowflake from dashboard id, snowflake, or linked ids in {@code candidateIds}.
     */
    private static String resolveDiscordIdForCcuCandidates(Collection<String> candidateIds) {
        if (candidateIds == null) {
            return null;
        }
        for (String id : candidateIds) {
            if (id == null || id.isBlank()) {
                continue;
            }
            String trimmed = id.trim();
            try {
                MiscUtil.parseSnowflake(trimmed);
                return trimmed;
            } catch (Exception ignored) {
                String d = UsersUtils.findUserByDashId(trimmed);
                if (d != null && !d.isBlank()) {
                    return d.trim();
                }
            }
        }
        return null;
    }

    /**
     * Sets {@code discordUserId} for DM/profile links, and overwrites display name and avatar when JDA has the user.
     */
    private static void enrichSellerProfileFromDiscord(Map<String, Object> seller, Collection<String> candidateIds) {
        if (seller == null) {
            return;
        }
        String discordId = resolveDiscordIdForCcuCandidates(candidateIds);
        if (discordId != null) {
            seller.put("discordUserId", discordId);
        }
        if (Bot.jda == null) {
            return;
        }
        try {
            if (discordId == null) {
                return;
            }
            User u = Bot.jda.getUserById(discordId);
            if (u == null) {
                return;
            }
            String global = u.getGlobalName();
            String display = global != null && !global.isBlank()
                    ? global.trim()
                    : (u.getName() != null && !u.getName().isBlank() ? u.getName().trim() : u.getEffectiveName());
            seller.put("displayName", display);
            String av = u.getEffectiveAvatarUrl();
            if (av != null) {
                seller.put("avatarUrl", av);
            }
        } catch (Exception ignored) {
            // keep stored listing seller fields; discordUserId may still be set
        }
    }

    // -------------------------------------------------------------------------
    // Pricing calculation (section 7 of contract)
    // -------------------------------------------------------------------------

    /**
     * Computes the purchaseUsd for a listing row according to the pricing policy.
     *
     * <ol>
     *   <li>baseFee = pledge &le; pledgeCutoffUsd ? baseFeeLowUsd : baseFeeHighUsd</li>
     *   <li>Choose first threshold where saving &le; maxSavingInclusive</li>
     *   <li>savingsShare = saving &le; 0 ? 0 : ceil(saving * rate)</li>
     *   <li>raw = pledge + baseFee + savingsShare</li>
     *   <li>purchaseUsd = roundToHalfDollar ? round(raw * 2) / 2 : raw</li>
     * </ol>
     */
    public static double computePurchaseUsd(double pledge, double saving, CcuPricingPolicy policy) {
        if (policy == null) return pledge;

        double baseFee = pledge <= policy.pledgeCutoffUsd ? policy.baseFeeLowUsd : policy.baseFeeHighUsd;

        double rate = 0;
        if (policy.savingsThresholds != null) {
            for (CcuPricingPolicy.SavingsThreshold threshold : policy.savingsThresholds) {
                if (saving <= threshold.maxSavingInclusive) {
                    rate = threshold.rate;
                    break;
                }
            }
        }

        double savingsShare = saving <= 0 ? 0 : Math.ceil(saving * rate);
        double raw = pledge + baseFee + savingsShare;

        if (policy.roundToHalfDollar) {
            return Math.round(raw * 2) / 2.0;
        }
        return raw;
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    private static void saveUserPricingPolicy(String userId, CcuPricingPolicy policy, long now) {
        CcuUserProfile profile = new CcuUserProfile();
        profile.userId = userId;
        profile.pricingPolicy = policy;
        profile.updatedAt = now;

        Document doc = Document.parse(GSON.toJson(profile));
        Bot.database.getCollection(PROFILES_COL).replaceOne(
                eq("userId", userId),
                doc,
                new ReplaceOptions().upsert(true)
        );
    }

    private static CcuPricingPolicy getUserPricingPolicy(String userId) {
        Document doc = Bot.database.getCollection(PROFILES_COL)
                .find(eq("userId", userId)).first();
        if (doc == null) return null;
        return GSON.fromJson(doc.toJson(), CcuUserProfile.class).pricingPolicy;
    }

    /** Returns the set of Discord guild IDs the given Discord user is a member of (JDA cache). */
    private static Set<String> getGuildIdsForDiscordUser(String discordUserId) {
        if (discordUserId == null) return Set.of();
        return Bot.jda.getMutualGuilds(Bot.jda.getUserById(discordUserId) != null
                        ? Bot.jda.getUserById(discordUserId)
                        : null)
                .stream()
                .map(g -> g.getId())
                .collect(Collectors.toSet());
    }

    /**
     * Guilds where the Server CCUs feature is enabled. Server-scoped listing visibility follows this guild
     * feature (not {@code ccu_server_settings.listingEnabled}).
     */
    private static Set<String> getEnabledServerIds(Set<String> guildIds) {
        if (guildIds.isEmpty()) {
            return Set.of();
        }
        Set<String> enabled = new HashSet<>();
        for (String guildId : guildIds) {
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
            if (guildConfig != null && guildConfig.getFeature(GuildFeatureType.CCU_LISTINGS).isEnabled()) {
                enabled.add(guildId);
            }
        }
        return enabled;
    }

    /** Converts a ccu_listings Document to the CcuCommunityListing response map. */
    private static Map<String, Object> documentToCommunityListingMap(Document doc) {
        Map<String, Object> m = new LinkedHashMap<>();

        // Core CcuListing fields
        m.put("id", doc.getString("id"));
        m.put("count", doc.getInteger("count", 0));
        m.put("from", doc.getString("from"));
        m.put("to", doc.getString("to"));
        m.put("insurance", doc.getString("insurance"));
        m.put("fromMsrp", getDocDouble(doc, "fromMsrp"));
        m.put("toMsrp", getDocDouble(doc, "toMsrp"));
        m.put("pledge", getDocDouble(doc, "pledge"));
        m.put("saving", getDocDouble(doc, "saving"));
        m.put("title", doc.getString("title"));

        // CcuCommunityListing extended fields
        m.put("listingId", doc.getObjectId("_id") != null
                ? doc.getObjectId("_id").toHexString()
                : doc.getString("listingId"));
        m.put("uploadId", doc.getString("uploadId"));
        double storedComputedPurchase = getDocDouble(doc, "purchaseUsd");
        Object ovrRaw = doc.get("purchaseUsdOverride");
        Double ovr = null;
        if (ovrRaw instanceof Number) {
            ovr = ((Number) ovrRaw).doubleValue();
        }
        m.put("purchaseUsdOverride", ovr);
        m.put("computedPurchaseUsd", storedComputedPurchase);
        m.put("purchaseUsd", ovr != null ? ovr : storedComputedPurchase);
        m.put("toImageUrl", resolveToImageUrl(doc.getString("to")));
        m.put("visibility", doc.getString("visibility"));
        m.put("serverIds", doc.getList("serverIds", String.class));
        m.put("createdAt", toIso(doc.getLong("createdAt")));
        m.put("updatedAt", toIso(doc.getLong("updatedAt")));

        // Seller
        Map<String, Object> seller = new LinkedHashMap<>();
        seller.put("userId", doc.getString("userId"));
        seller.put("displayName", doc.getString("sellerDisplayName") != null
                ? doc.getString("sellerDisplayName") : doc.getString("userId"));
        seller.put("avatarUrl", doc.getString("sellerAvatarUrl"));
        m.put("seller", seller);

        // Pricing policy
        Object policy = doc.get("pricingPolicy");
        m.put("pricingPolicy", policy);

        return m;
    }

    private static double getDocDouble(Document doc, String key) {
        Object val = doc.get(key);
        if (val instanceof Number) return ((Number) val).doubleValue();
        return 0;
    }

    private static String toIso(Long epochMs) {
        if (epochMs == null) return null;
        return java.time.Instant.ofEpochMilli(epochMs).toString();
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static String getStringField(JsonObject obj, String key, String defaultVal) {
        if (obj.has(key) && !obj.get(key).isJsonNull()) return obj.get(key).getAsString();
        return defaultVal;
    }

    private static int getIntField(JsonObject obj, String key, int defaultVal) {
        if (obj.has(key) && !obj.get(key).isJsonNull()) return obj.get(key).getAsInt();
        return defaultVal;
    }

    private static double getDoubleField(JsonObject obj, String key, double defaultVal) {
        if (obj.has(key) && !obj.get(key).isJsonNull()) return obj.get(key).getAsDouble();
        return defaultVal;
    }

    private static void validatePricingPolicy(CcuPricingPolicy p) {
        if (p == null) throw new IllegalArgumentException("pricingPolicy must not be null");
        if (p.savingsThresholds == null) {
            throw new IllegalArgumentException("pricingPolicy.savingsThresholds must not be null");
        }
    }
}
