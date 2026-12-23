package dev.coolbot.bot.services.guildtransfer;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoCursor;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Writes and reads per-collection JSON arrays inside a guild export zip.
 */
public final class GuildExportZipHelper {

    private static final Gson GSON = GsonUtils.getGson();
    private static final String USER_STORAGE_SLICE = "userstorage_guild_slice.json";
    private static final String MANIFEST = "manifest.json";

    private GuildExportZipHelper() {
    }

    public static Map<String, Object> buildManifest(String guildId, List<Map<String, Object>> collectionStats) {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("schema", "coolbot-guild-export");
        manifest.put("version", 1);
        manifest.put("sourceGuildId", guildId);
        manifest.put("createdAt", java.time.Instant.now().toString());
        manifest.put("idRemap", false);
        manifest.put("collections", collectionStats);
        List<String> files = new ArrayList<>();
        files.add(MANIFEST);
        for (Map<String, Object> stat : collectionStats) {
            files.add(stat.get("file").toString());
        }
        if (!files.contains(USER_STORAGE_SLICE)) files.add(USER_STORAGE_SLICE);
        manifest.put("files", files);
        return manifest;
    }

    public static void writeZip(Path zipPath, String guildId, GuildExportContext ctx) throws IOException {
        writeArchive(zipPath, guildId, ctx, false);
    }

    static void writeRawZip(Path zipPath, GuildExportContext ctx) throws IOException {
        writeArchive(zipPath, ctx.guildId(), ctx, true);
    }

    private static void writeArchive(Path zipPath, String guildId, GuildExportContext ctx, boolean raw) throws IOException {
        List<Map<String, Object>> stats = new ArrayList<>();

        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipPath), StandardCharsets.UTF_8)) {
            for (GuildExportCollection entry : raw ? GuildExportRegistry.rawCollections() : GuildExportRegistry.collections()) {
                Bson filter = entry.filterSupplier().apply(ctx);
                if (filter == null) {
                    continue;
                }
                String fileName = entry.collectionName() + ".json";
                long count = writeCollectionEntry(zos, entry.collectionName(), fileName, filter, raw);
                Map<String, Object> stat = new LinkedHashMap<>();
                stat.put("collection", entry.collectionName());
                stat.put("file", fileName);
                stat.put("count", count);
                stats.add(stat);
            }

            long sliceCount = writeUserStorageSlice(zos, guildId);
            Map<String, Object> sliceStat = new LinkedHashMap<>();
            sliceStat.put("collection", "userstorage_guild_slice");
            sliceStat.put("file", USER_STORAGE_SLICE);
            sliceStat.put("count", sliceCount);
            stats.add(sliceStat);

            Map<String, Object> manifest = buildManifest(guildId, stats);
            if (raw) {
                if (stats.stream().noneMatch(stat -> ((Number) stat.get("count")).longValue() > 0)) {
                    throw new IOException("No retained data found for guild " + guildId + ".");
                }
                manifest.put("schema", "coolbot-guild-raw");
            }
            putJsonEntry(zos, MANIFEST, GSON.toJson(manifest));
        }
    }

    private static long writeCollectionEntry(ZipOutputStream zos, String collectionName, String fileName, Bson filter, boolean raw) throws IOException {
        MongoCollection<Document> coll = Bot.database.getCollection(collectionName);
        zos.putNextEntry(new ZipEntry(fileName));
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(zos, StandardCharsets.UTF_8));
        writer.write('[');
        long count = 0;
        try (MongoCursor<Document> cursor = coll.find(filter).iterator()) {
            while (cursor.hasNext()) {
                if (count > 0) {
                    writer.write(',');
                }
                Document document = cursor.next();
                if (raw && "rsi_links".equals(collectionName)) document.remove("code");
                writer.write(document.toJson());
                count++;
            }
        }
        writer.write(']');
        writer.flush();
        zos.closeEntry();
        return count;
    }

    private static long writeUserStorageSlice(ZipOutputStream zos, String guildId) throws IOException {
        String prefix = guildId + ":";
        List<Map<String, Object>> slices = new ArrayList<>();
        MongoCollection<Document> coll = Bot.database.getCollection("userstorage");
        try (MongoCursor<Document> cursor = coll.find(com.mongodb.client.model.Filters.regex("startedTickets", "^" + java.util.regex.Pattern.quote(prefix)))
                .projection(com.mongodb.client.model.Projections.include("snowflakeID", "startedTickets")).iterator()) {
            while (cursor.hasNext()) {
                Document doc = cursor.next();
                List<String> startedTickets = doc.getList("startedTickets", String.class);
                if (startedTickets == null || startedTickets.isEmpty()) {
                    continue;
                }
                List<String> guildTickets = new ArrayList<>();
                for (String ticket : startedTickets) {
                    if (ticket != null && ticket.startsWith(prefix)) {
                        guildTickets.add(ticket);
                    }
                }
                if (guildTickets.isEmpty()) {
                    continue;
                }
                Map<String, Object> slice = new LinkedHashMap<>();
                slice.put("userId", doc.getString("snowflakeID"));
                slice.put("startedTickets", guildTickets);
                slices.add(slice);
            }
        }
        putJsonEntry(zos, USER_STORAGE_SLICE, GSON.toJson(slices));
        return slices.size();
    }

    private static void putJsonEntry(ZipOutputStream zos, String name, String json) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(json.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    public static Map<String, Object> readManifest(Path zipPath) throws IOException {
        try (ZipInputStream zis = new dev.coolbot.bot.utils.SafeZip(Files.newInputStream(zipPath), false)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (MANIFEST.equals(entry.getName())) {
                    String json = new String(zis.readAllBytes(), StandardCharsets.UTF_8);
                    @SuppressWarnings("unchecked")
                    Map<String, Object> manifest = GSON.fromJson(json, Map.class);
                    return manifest;
                }
            }
        }
        throw new IOException("Manifest not found in export package");
    }

    public static void extractZip(Path zipPath, Path destDir) throws IOException {
        try (var stream = new dev.coolbot.bot.utils.SafeZip(Files.newInputStream(zipPath), false)) {
            stream.extract(destDir);
        }
    }

    public static void importFromExtractedDir(Path extractedDir, String expectedGuildId) throws IOException {
        Path manifestPath = extractedDir.resolve(MANIFEST);
        if (!Files.exists(manifestPath)) {
            throw new IOException("Manifest not found");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> manifest = GSON.fromJson(Files.readString(manifestPath), Map.class);
        String sourceGuildId = String.valueOf(manifest.get("sourceGuildId"));
        if (!expectedGuildId.equals(sourceGuildId)) {
            throw new IOException("Export source guild " + sourceGuildId + " does not match target guild " + expectedGuildId);
        }

        for (GuildExportCollection entry : GuildExportRegistry.collections()) {
            if ("stripe_customers".equals(entry.collectionName())) {
                continue;
            }
            Path file = extractedDir.resolve(entry.collectionName() + ".json");
            if (!Files.exists(file)) {
                continue;
            }
            importCollectionFile(entry, file);
        }

        Path sliceFile = extractedDir.resolve(USER_STORAGE_SLICE);
        if (Files.exists(sliceFile)) {
            importUserStorageSlice(sliceFile, expectedGuildId);
        }

        GuildImportCacheRefresh.refresh(expectedGuildId);
    }

    private static void importCollectionFile(GuildExportCollection entry, Path file) throws IOException {
        MongoCollection<Document> coll = Bot.database.getCollection(entry.collectionName());
        String idField = entry.idField();
        JsonArray array = JsonParser.parseReader(Files.newBufferedReader(file)).getAsJsonArray();
        for (JsonElement element : array) {
            JsonObject obj = element.getAsJsonObject();
            Document doc = prepareForUpsert(Document.parse(obj.toString()));
            Object idValue = doc.get(idField);
            if (idValue == null) {
                coll.insertOne(doc);
            } else {
                coll.replaceOne(new Document(idField, idValue), doc, new com.mongodb.client.model.ReplaceOptions().upsert(true));
            }
        }
    }

    /**
     * Exported BSON includes {@code _id} from the source database. Stripping it lets MongoDB keep the
     * existing {@code _id} on replace, or assign a new one on insert.
     */
    private static Document prepareForUpsert(Document doc) {
        doc.remove("_id");
        return doc;
    }

    private static void importUserStorageSlice(Path sliceFile, String guildId) throws IOException {
        JsonArray slices = JsonParser.parseReader(Files.newBufferedReader(sliceFile)).getAsJsonArray();
        String prefix = guildId + ":";
        for (JsonElement element : slices) {
            JsonObject slice = element.getAsJsonObject();
            String userId = slice.get("userId").getAsString();
            List<String> importedTickets = new ArrayList<>();
            slice.getAsJsonArray("startedTickets").forEach(t -> importedTickets.add(t.getAsString()));

            Document existing = Bot.database.getCollection("userstorage").find(new Document("snowflakeID", userId)).first();
            if (existing == null) {
                Document doc = new Document("snowflakeID", userId)
                        .append("startedTickets", importedTickets)
                        .append("version", 0);
                Bot.database.getCollection("userstorage").insertOne(doc);
                continue;
            }

            List<String> startedTickets = existing.getList("startedTickets", String.class);
            if (startedTickets == null) {
                startedTickets = new ArrayList<>();
            }
            List<String> merged = new ArrayList<>();
            for (String ticket : startedTickets) {
                if (ticket == null || !ticket.startsWith(prefix)) {
                    merged.add(ticket);
                }
            }
            merged.addAll(importedTickets);
            existing.put("startedTickets", merged);
            Bot.database.getCollection("userstorage").replaceOne(new Document("snowflakeID", userId), existing);
        }
    }

    public static byte[] readEncryptedPackage(InputStream in) throws IOException {
        return in.readAllBytes();
    }
}
