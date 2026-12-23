package dev.coolbot.bot.services;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Sorts;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEventSchema;
import dev.coolbot.bot.api.realtime.RealtimeSocketHub;
import dev.coolbot.bot.db.objects.GuildAuditEntry;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.lt;

public final class GuildAuditService {
    public static final String COLLECTION = "guild_audit_log";
    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 200;
    /** Upper bound for CSV export (plan-gated). */
    public static final int EXPORT_MAX_LIMIT = 5000;
    private static final int MAX_VALUE_LENGTH = 500;
    private static final Set<String> REDACTED_KEYS = Set.of(
        "token", "secret", "password", "authorization", "apiKey", "apikey", "jwt", "bearer"
    );
    private static final AtomicBoolean INDEXES_READY = new AtomicBoolean(false);

    private GuildAuditService() {
    }

    public static GuildAuditEntry record(
        String guildId,
        String entityType,
        String entityId,
        String entityLabel,
        String action,
        String actorUserId,
        String actorKind,
        String source,
        List<GuildAuditEntry.Change> changes,
        Map<String, Object> metadata
    ) {
        if (guildId == null || guildId.isBlank() || entityType == null || entityType.isBlank() || action == null || action.isBlank()) {
            return null;
        }

        ensureIndexes();

        GuildAuditEntry entry = new GuildAuditEntry()
            .setGuildId(guildId)
            .setEntityType(normalizeIdentifier(entityType))
            .setEntityId(blankToNull(entityId))
            .setEntityLabel(blankToNull(truncate(entityLabel, MAX_VALUE_LENGTH)))
            .setAction(normalizeAction(action))
            .setActorUserId(blankToNull(actorUserId))
            .setActorKind(normalizeActorKind(actorKind, source, actorUserId))
            .setSource(normalizeSource(source))
            .setChanges(sanitizeChanges(changes))
            .setMetadata(sanitizeMetadata(metadata));

        try {
            collection().insertOne(Document.parse(GsonUtils.toJson(entry)));
            publishAppended(entry);
            return entry;
        } catch (Exception e) {
            Log.error("Failed to record guild audit entry: " + e.getMessage());
            Log.logStackTrace(e);
            return null;
        }
    }

    public static List<GuildAuditEntry> list(
        String guildId,
        Long before,
        Integer limit,
        String entityType,
        String entityId,
        String actorUserId,
        String action,
        String source
    ) {
        return listWithMaxCap(guildId, before, limit, entityType, entityId, actorUserId, action, source, MAX_LIMIT);
    }

    /**
     * Same filters as {@link #list} but allows a higher cap for authenticated export downloads.
     */
    public static List<GuildAuditEntry> listForExport(
        String guildId,
        Long before,
        Integer limit,
        String entityType,
        String entityId,
        String actorUserId,
        String action,
        String source
    ) {
        return listWithMaxCap(guildId, before, limit, entityType, entityId, actorUserId, action, source, EXPORT_MAX_LIMIT);
    }

    private static List<GuildAuditEntry> listWithMaxCap(
        String guildId,
        Long before,
        Integer limit,
        String entityType,
        String entityId,
        String actorUserId,
        String action,
        String source,
        int maxCap
    ) {
        ensureIndexes();

        List<Bson> filters = new ArrayList<>();
        filters.add(eq("guildId", guildId));
        if (before != null && before > 0) {
            filters.add(lt("createdAt", before));
        }
        if (!isBlank(entityType)) {
            filters.add(eq("entityType", normalizeIdentifier(entityType)));
        }
        if (!isBlank(entityId)) {
            filters.add(eq("entityId", entityId));
        }
        if (!isBlank(actorUserId)) {
            filters.add(eq("actorUserId", actorUserId));
        }
        if (!isBlank(action)) {
            filters.add(eq("action", normalizeAction(action)));
        }
        if (!isBlank(source)) {
            filters.add(eq("source", normalizeSource(source)));
        }

        int defaultCap = Math.min(DEFAULT_LIMIT, maxCap);
        int resolvedLimit = limit == null ? defaultCap : Math.max(1, Math.min(maxCap, limit));
        FindIterable<Document> docs = collection()
            .find(filters.size() == 1 ? filters.get(0) : and(filters))
            .sort(Sorts.descending("createdAt"))
            .limit(resolvedLimit);

        List<GuildAuditEntry> entries = new ArrayList<>();
        for (Document doc : docs) {
            entries.add(GsonUtils.getGson().fromJson(doc.toJson(), GuildAuditEntry.class));
        }
        return entries;
    }

    public static Map<String, Object> toMetadata(Object... keyValues) {
        if (keyValues == null || keyValues.length == 0) {
            return Collections.emptyMap();
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            Object key = keyValues[i];
            if (key == null) {
                continue;
            }
            metadata.put(String.valueOf(key), keyValues[i + 1]);
        }
        return metadata;
    }

    public static List<GuildAuditEntry.Change> diffFields(
        Map<String, ?> before,
        Map<String, ?> after,
        Collection<String> fields
    ) {
        if (fields == null || fields.isEmpty()) {
            return Collections.emptyList();
        }

        List<GuildAuditEntry.Change> changes = new ArrayList<>();
        for (String field : fields) {
            Object beforeValue = before != null ? before.get(field) : null;
            Object afterValue = after != null ? after.get(field) : null;
            if (Objects.equals(beforeValue, afterValue)) {
                continue;
            }
            changes.add(new GuildAuditEntry.Change(
                field,
                stringifyValue(field, beforeValue),
                stringifyValue(field, afterValue)
            ));
        }
        return changes;
    }

    public static String stringifyValue(String field, Object value) {
        if (value == null) {
            return null;
        }
        if (field != null && shouldRedact(field)) {
            return "[redacted]";
        }
        if (value instanceof String s) {
            return truncate(s, MAX_VALUE_LENGTH);
        }
        if (value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        if (value instanceof Collection<?> collection) {
            List<String> items = new ArrayList<>();
            int count = 0;
            for (Object item : collection) {
                if (count >= 8) {
                    items.add("... +" + (collection.size() - count) + " more");
                    break;
                }
                items.add(truncate(String.valueOf(item), 60));
                count++;
            }
            return truncate(String.join(", ", items), MAX_VALUE_LENGTH);
        }
        String json = GsonUtils.toJson(value);
        return truncate(json, MAX_VALUE_LENGTH);
    }

    private static MongoCollection<Document> collection() {
        return Bot.database.getCollection(COLLECTION);
    }

    private static void ensureIndexes() {
        if (Bot.database == null || INDEXES_READY.get()) {
            return;
        }
        if (!INDEXES_READY.compareAndSet(false, true)) {
            return;
        }
        try {
            MongoCollection<Document> coll = collection();
            coll.createIndex(
                Indexes.compoundIndex(Indexes.ascending("guildId"), Indexes.descending("createdAt")),
                new IndexOptions().background(true)
            );
            coll.createIndex(
                Indexes.compoundIndex(Indexes.ascending("guildId"), Indexes.ascending("entityType"), Indexes.ascending("entityId"), Indexes.descending("createdAt")),
                new IndexOptions().background(true)
            );
            coll.createIndex(
                Indexes.compoundIndex(Indexes.ascending("guildId"), Indexes.ascending("actorUserId"), Indexes.descending("createdAt")),
                new IndexOptions().background(true)
            );
        } catch (Exception e) {
            INDEXES_READY.set(false);
            Log.error("Failed to create guild audit indexes: " + e.getMessage());
            Log.logStackTrace(e);
        }
    }

    private static void publishAppended(GuildAuditEntry entry) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("entry", GsonUtils.getGson().fromJson(
            GsonUtils.toJson(entry),
            Document.class
        ));
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, entry.getSource());
        payload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, entry.getGuildId());
        RealtimeSocketHub.publishGuild(entry.getGuildId(), RealtimeEventSchema.EventType.AUDIT_APPENDED, payload);
    }

    private static List<GuildAuditEntry.Change> sanitizeChanges(List<GuildAuditEntry.Change> changes) {
        if (changes == null || changes.isEmpty()) {
            return Collections.emptyList();
        }

        List<GuildAuditEntry.Change> sanitized = new ArrayList<>();
        for (GuildAuditEntry.Change change : changes) {
            if (change == null || isBlank(change.getField())) {
                continue;
            }
            String field = normalizeIdentifier(change.getField());
            sanitized.add(new GuildAuditEntry.Change(
                field,
                stringifyValue(field, change.getOldValue()),
                stringifyValue(field, change.getNewValue())
            ));
        }
        return sanitized;
    }

    private static Map<String, Object> sanitizeMetadata(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, Object> sanitized = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : metadata.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            sanitized.put(entry.getKey(), sanitizeMetadataValue(entry.getKey(), entry.getValue(), 0));
        }
        return sanitized;
    }

    private static Object sanitizeMetadataValue(String key, Object value, int depth) {
        if (value == null) {
            return null;
        }
        if (shouldRedact(key)) {
            return "[redacted]";
        }
        if (depth > 3) {
            return truncate(String.valueOf(value), MAX_VALUE_LENGTH);
        }
        if (value instanceof String || value instanceof Number || value instanceof Boolean) {
            return truncate(String.valueOf(value), MAX_VALUE_LENGTH);
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new LinkedHashMap<>();
            int count = 0;
            for (Map.Entry<?, ?> nestedEntry : map.entrySet()) {
                if (count >= 12) {
                    nested.put("_summary", "truncated");
                    break;
                }
                String nestedKey = String.valueOf(nestedEntry.getKey());
                nested.put(nestedKey, sanitizeMetadataValue(nestedKey, nestedEntry.getValue(), depth + 1));
                count++;
            }
            return nested;
        }
        if (value instanceof Collection<?> collection) {
            List<Object> nested = new ArrayList<>();
            int count = 0;
            for (Object item : collection) {
                if (count >= 12) {
                    nested.add("truncated");
                    break;
                }
                nested.add(sanitizeMetadataValue(key, item, depth + 1));
                count++;
            }
            return nested;
        }
        return truncate(String.valueOf(value), MAX_VALUE_LENGTH);
    }

    private static String normalizeAction(String action) {
        String normalized = normalizeIdentifier(action);
        return switch (normalized) {
            case "join" -> "joined";
            case "leave" -> "left";
            case "vote", "poll_vote" -> "voted";
            case "close" -> "closed";
            case "archive" -> "archived";
            case "restore" -> "restored";
            case "publish" -> "published";
            case "transfer", "owner_transferred" -> "transferred";
            case "deactivate" -> "deactivated";
            case "draw" -> "drawn";
            case "reroll" -> "rerolled";
            case "claim" -> "claimed";
            case "update" -> "updated";
            case "create" -> "created";
            case "delete" -> "deleted";
            default -> normalized;
        };
    }

    private static String normalizeSource(String source) {
        if (isBlank(source)) {
            return "system";
        }
        return normalizeIdentifier(source);
    }

    private static String normalizeActorKind(String actorKind, String source, String actorUserId) {
        if (!isBlank(actorKind)) {
            return normalizeIdentifier(actorKind);
        }
        String normalizedSource = normalizeSource(source);
        if ("scheduler".equals(normalizedSource)) {
            return "scheduler";
        }
        if ("api_key".equals(normalizedSource)) {
            return "api_key";
        }
        if (actorUserId == null || actorUserId.isBlank()) {
            return "system";
        }
        return "user";
    }

    private static boolean shouldRedact(String key) {
        String normalized = normalizeIdentifier(key);
        for (String redactedKey : REDACTED_KEYS) {
            if (normalized.contains(normalizeIdentifier(redactedKey))) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeIdentifier(String value) {
        if (value == null) {
            return "";
        }
        return value.trim()
            .replace('-', '_')
            .replace(' ', '_')
            .toLowerCase(Locale.ROOT);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, Math.max(0, maxLength - 3)) + "...";
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String blankToNull(String value) {
        return isBlank(value) ? null : value;
    }

    public static String deriveEntityLabel(Object payload, String fallback) {
        if (payload == null) {
            return fallback;
        }
        Map<String, Object> map;
        if (payload instanceof Map<?, ?> existing) {
            map = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : existing.entrySet()) {
                if (entry.getKey() != null) {
                    map.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
        } else {
            map = GsonUtils.getGson().fromJson(
                GsonUtils.toJson(payload),
                Document.class
            );
        }
        for (String key : List.of("name", "title", "displayPath", "path", "slug")) {
            Object value = map.get(key);
            if (value instanceof String s && !s.isBlank()) {
                return truncate(s, MAX_VALUE_LENGTH);
            }
        }
        return fallback;
    }

    public static Map<String, Object> singletonMetadata(String key, Object value) {
        if (key == null) {
            return Collections.emptyMap();
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put(key, value);
        return metadata;
    }

    public static Map<String, Object> compactMetadata(Map<String, Object> base, Object... keyValues) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (base != null && !base.isEmpty()) {
            out.putAll(base);
        }
        if (keyValues != null) {
            for (int i = 0; i + 1 < keyValues.length; i += 2) {
                Object key = keyValues[i];
                if (key == null) {
                    continue;
                }
                out.put(String.valueOf(key), keyValues[i + 1]);
            }
        }
        return out;
    }

    public static List<GuildAuditEntry.Change> diffSimpleFields(Object before, Object after, String... fields) {
        if (fields == null || fields.length == 0) {
            return Collections.emptyList();
        }
        Map<String, Object> beforeMap = before == null
            ? Collections.emptyMap()
            : GsonUtils.getGson().fromJson(GsonUtils.toJson(before), Document.class);
        Map<String, Object> afterMap = after == null
            ? Collections.emptyMap()
            : GsonUtils.getGson().fromJson(GsonUtils.toJson(after), Document.class);
        Set<String> requested = new LinkedHashSet<>();
        Collections.addAll(requested, fields);
        return diffFields(beforeMap, afterMap, requested);
    }
}
