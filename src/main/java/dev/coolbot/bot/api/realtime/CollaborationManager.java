package dev.coolbot.bot.api.realtime;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.coolbot.bot.utils.GsonUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class CollaborationManager {

    private CollaborationManager() {}

    private static final long DEFAULT_LOCK_TTL_MS = 30_000;
    private static final long MAX_LOCK_TTL_MS = 120_000;

    private static final Map<String, CollaborationAdapter> ADAPTERS = new ConcurrentHashMap<>();
    private static final Map<RealtimeSocketHub.CollabTarget, Map<String, PresenceState>> PRESENCE_BY_TARGET = new ConcurrentHashMap<>();
    private static final Map<RealtimeSocketHub.CollabTarget, Map<String, LockState>> LOCKS_BY_TARGET = new ConcurrentHashMap<>();
    /** Latest content per field for each target (for snapshot so new joiners get up-to-date state). */
    private static final Map<RealtimeSocketHub.CollabTarget, Map<String, Map<String, Object>>> CONTENT_BY_TARGET = new ConcurrentHashMap<>();

    static {
        registerAdapter(RealtimeEventSchema.EntityType.ROSTER, new RosterCollaborationAdapter());
        registerAdapter(RealtimeEventSchema.EntityType.GUILD_KB_ARTICLE, new GuildKbCollaborationAdapter());
    }

    public static void registerAdapter(String entityType, CollaborationAdapter adapter) {
        if (entityType == null || entityType.isBlank() || adapter == null) {
            return;
        }
        ADAPTERS.put(entityType, adapter);
    }

    public static void handleSubscribe(RealtimeSocketHub.ClientConnection connection, JsonObject body) {
        if (!connection.isAuthenticated()) {
            sendError(connection, "NOT_AUTHENTICATED", "Send auth first");
            return;
        }

        JsonArray targets = body.has(RealtimeEventSchema.PayloadKey.TARGETS) && body.get(RealtimeEventSchema.PayloadKey.TARGETS).isJsonArray()
                ? body.getAsJsonArray(RealtimeEventSchema.PayloadKey.TARGETS) : null;

        if (targets == null || targets.isEmpty()) {
            sendError(connection, "VALIDATION_ERROR", "targets[] is required");
            return;
        }

        List<Map<String, String>> accepted = new ArrayList<>();
        Map<String, String> rejected = new HashMap<>();
        JsonArray acceptedTargets = new JsonArray();

        for (JsonElement element : targets) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject item = element.getAsJsonObject();
            String entityType = getString(item, RealtimeEventSchema.PayloadKey.ENTITY_TYPE);
            String rawEntityId = getString(item, RealtimeEventSchema.PayloadKey.ENTITY_ID);

            if (entityType == null || entityType.isBlank() || rawEntityId == null || rawEntityId.isBlank()) {
                rejected.put(keyFor(entityType, rawEntityId), "Invalid target");
                continue;
            }

            CollaborationAdapter adapter = ADAPTERS.get(entityType);
            if (adapter == null) {
                rejected.put(keyFor(entityType, rawEntityId), "Unsupported entityType");
                continue;
            }

            String entityId = adapter.normalizeEntityId(rawEntityId);
            CollaborationAdapter.AccessResult access = adapter.canAccess(connection.getUserId(), entityId);
            if (!access.isOk()) {
                rejected.put(keyFor(entityType, entityId), access.getReason());
                continue;
            }

            JsonObject acceptedTarget = new JsonObject();
            acceptedTarget.addProperty(RealtimeEventSchema.PayloadKey.ENTITY_TYPE, entityType);
            acceptedTarget.addProperty(RealtimeEventSchema.PayloadKey.ENTITY_ID, entityId);
            acceptedTargets.add(acceptedTarget);

            Map<String, String> acceptedOut = new HashMap<>();
            acceptedOut.put(RealtimeEventSchema.PayloadKey.ENTITY_TYPE, entityType);
            acceptedOut.put(RealtimeEventSchema.PayloadKey.ENTITY_ID, entityId);
            accepted.add(acceptedOut);
        }

        connection.subscribeCollaborationTargets(acceptedTargets);

        JsonObject data = new JsonObject();
        data.addProperty(RealtimeEventSchema.PayloadKey.STATUS, "ok");
        data.add(RealtimeEventSchema.PayloadKey.TARGETS,
                GsonUtils.getGson().fromJson(GsonUtils.toJson(connection.getCollaborationSubscriptionsSnapshot()), JsonArray.class));
        data.add(RealtimeEventSchema.PayloadKey.ACCEPTED,
                GsonUtils.getGson().fromJson(GsonUtils.toJson(accepted), JsonArray.class));
        data.add(RealtimeEventSchema.PayloadKey.REJECTED,
                GsonUtils.getGson().fromJson(GsonUtils.toJson(rejected), JsonObject.class));
        RealtimeSocketHub.sendToConnection(connection, RealtimeEventSchema.MessageType.COLLAB_SUBSCRIBE_OK, data);

        for (Map<String, String> target : accepted) {
            publishSnapshot(connection, target.get(RealtimeEventSchema.PayloadKey.ENTITY_TYPE), target.get(RealtimeEventSchema.PayloadKey.ENTITY_ID));
        }
    }

    public static void handleUnsubscribe(RealtimeSocketHub.ClientConnection connection, JsonObject body) {
        if (!connection.isAuthenticated()) {
            sendError(connection, "NOT_AUTHENTICATED", "Send auth first");
            return;
        }

        JsonArray targets = body.has(RealtimeEventSchema.PayloadKey.TARGETS) && body.get(RealtimeEventSchema.PayloadKey.TARGETS).isJsonArray()
                ? body.getAsJsonArray(RealtimeEventSchema.PayloadKey.TARGETS) : null;

        if (targets == null) {
            sendError(connection, "VALIDATION_ERROR", "targets[] is required");
            return;
        }

        Set<RealtimeSocketHub.CollabTarget> targetsToCleanup = toTargetSet(targets);
        connection.unsubscribeCollaborationTargets(targets);
        cleanupPresenceAndLocks(connection.getUserId(), targetsToCleanup);

        JsonObject data = new JsonObject();
        data.addProperty(RealtimeEventSchema.PayloadKey.STATUS, "ok");
        data.add(RealtimeEventSchema.PayloadKey.TARGETS,
                GsonUtils.getGson().fromJson(GsonUtils.toJson(connection.getCollaborationSubscriptionsSnapshot()), JsonArray.class));
        RealtimeSocketHub.sendToConnection(connection, RealtimeEventSchema.MessageType.COLLAB_UNSUBSCRIBE_OK, data);
    }

    public static void handlePresence(RealtimeSocketHub.ClientConnection connection, JsonObject body) {
        RealtimeSocketHub.CollabTarget target = parseTarget(body);
        if (!isSubscribed(connection, target)) {
            sendError(connection, "NOT_SUBSCRIBED", "Subscribe to target first");
            return;
        }

        String status = getString(body, RealtimeEventSchema.PayloadKey.STATUS);
        if (status == null || status.isBlank()) {
            status = "active";
        }

        PresenceState state = new PresenceState(connection.getUserId(), status, System.currentTimeMillis());
        PRESENCE_BY_TARGET.computeIfAbsent(target, ignored -> new ConcurrentHashMap<>()).put(connection.getUserId(), state);

        Map<String, Object> payload = collabBasePayload(target, connection.getUserId());
        payload.put(RealtimeEventSchema.PayloadKey.STATUS, status);
        payload.put("ts", state.updatedAt);

        RealtimeSocketHub.publishCollaboration(target.entityType(), target.entityId(), RealtimeEventSchema.EventType.COLLAB_PRESENCE, payload);
    }

    public static void handleCursor(RealtimeSocketHub.ClientConnection connection, JsonObject body) {
        RealtimeSocketHub.CollabTarget target = parseTarget(body);
        if (!isSubscribed(connection, target)) {
            sendError(connection, "NOT_SUBSCRIBED", "Subscribe to target first");
            return;
        }

        String field = getString(body, RealtimeEventSchema.PayloadKey.FIELD);
        Integer position = getInt(body, RealtimeEventSchema.PayloadKey.POSITION);
        Integer selectionStart = getInt(body, RealtimeEventSchema.PayloadKey.SELECTION_START);
        Integer selectionEnd = getInt(body, RealtimeEventSchema.PayloadKey.SELECTION_END);

        if (field == null || field.isBlank()) {
            sendError(connection, "VALIDATION_ERROR", "field is required");
            return;
        }

        Map<String, Object> payload = collabBasePayload(target, connection.getUserId());
        payload.put(RealtimeEventSchema.PayloadKey.FIELD, field);
        payload.put(RealtimeEventSchema.PayloadKey.POSITION, position != null ? position : 0);
        payload.put(RealtimeEventSchema.PayloadKey.SELECTION_START, selectionStart != null ? selectionStart : 0);
        payload.put(RealtimeEventSchema.PayloadKey.SELECTION_END, selectionEnd != null ? selectionEnd : 0);
        payload.put("ts", System.currentTimeMillis());
        if (body.has("context") && body.get("context").isJsonObject()) {
            JsonObject ctx = body.getAsJsonObject("context");
            Map<String, Object> contextMap = new HashMap<>();
            if (ctx.has("vcGroupIndex") && ctx.get("vcGroupIndex").isJsonPrimitive()) {
                try {
                    contextMap.put("vcGroupIndex", ctx.get("vcGroupIndex").getAsInt());
                } catch (Exception ignored) {
                    contextMap.put("vcGroupIndex", 0);
                }
            }
            if (ctx.has("roleId") && ctx.get("roleId").isJsonPrimitive()) {
                contextMap.put("roleId", ctx.get("roleId").getAsString());
            }
            if (!contextMap.isEmpty()) {
                payload.put("context", contextMap);
            }
        }

        RealtimeSocketHub.publishCollaboration(target.entityType(), target.entityId(), RealtimeEventSchema.EventType.COLLAB_CURSOR, payload);
    }

    public static void handleContent(RealtimeSocketHub.ClientConnection connection, JsonObject body) {
        RealtimeSocketHub.CollabTarget target = parseTarget(body);
        if (!isSubscribed(connection, target)) {
            sendError(connection, "NOT_SUBSCRIBED", "Subscribe to target first");
            return;
        }

        String field = getString(body, RealtimeEventSchema.PayloadKey.FIELD);
        String content = body.has(RealtimeEventSchema.PayloadKey.CONTENT) ? body.get(RealtimeEventSchema.PayloadKey.CONTENT).getAsString() : null;

        if (field == null || field.isBlank()) {
            sendError(connection, "VALIDATION_ERROR", "field is required");
            return;
        }

        long ts = System.currentTimeMillis();
        Map<String, Object> payload = collabBasePayload(target, connection.getUserId());
        payload.put(RealtimeEventSchema.PayloadKey.FIELD, field);
        payload.put(RealtimeEventSchema.PayloadKey.CONTENT, content != null ? content : "");
        payload.put("ts", ts);

        Map<String, Object> contentEntry = new HashMap<>();
        contentEntry.put(RealtimeEventSchema.PayloadKey.CONTENT, content != null ? content : "");
        contentEntry.put(RealtimeEventSchema.PayloadKey.USER_ID, connection.getUserId());
        contentEntry.put("ts", ts);
        CONTENT_BY_TARGET.computeIfAbsent(target, k -> new ConcurrentHashMap<>()).put(field, contentEntry);

        RealtimeSocketHub.publishCollaboration(target.entityType(), target.entityId(), RealtimeEventSchema.EventType.COLLAB_CONTENT, payload);
    }

    public static void handleLock(RealtimeSocketHub.ClientConnection connection, JsonObject body) {
        RealtimeSocketHub.CollabTarget target = parseTarget(body);
        if (!isSubscribed(connection, target)) {
            sendError(connection, "NOT_SUBSCRIBED", "Subscribe to target first");
            return;
        }

        String section = getString(body, RealtimeEventSchema.PayloadKey.SECTION);
        if (section == null || section.isBlank()) {
            sendError(connection, "VALIDATION_ERROR", "section is required");
            return;
        }

        CollaborationAdapter adapter = ADAPTERS.get(target.entityType());
        if (adapter == null) {
            sendError(connection, "UNSUPPORTED_TARGET", "Unsupported entityType");
            return;
        }

        CollaborationAdapter.AccessResult access = adapter.canManage(connection.getUserId(), target.entityId());
        if (!access.isOk()) {
            sendError(connection, "FORBIDDEN", access.getReason());
            return;
        }

        long now = System.currentTimeMillis();
        long ttl = getLong(body, "ttlMs", DEFAULT_LOCK_TTL_MS);
        ttl = Math.max(1_000, Math.min(ttl, MAX_LOCK_TTL_MS));
        long expiresAt = now + ttl;

        Map<String, LockState> targetLocks = LOCKS_BY_TARGET.computeIfAbsent(target, ignored -> new ConcurrentHashMap<>());
        LockState existing = targetLocks.get(section);
        if (existing != null && !existing.isExpired(now) && !existing.userId.equals(connection.getUserId())) {
            sendError(connection, "LOCK_HELD", "Section is locked by another user");
            return;
        }

        targetLocks.put(section, new LockState(connection.getUserId(), section, expiresAt));

        Map<String, Object> payload = collabBasePayload(target, connection.getUserId());
        payload.put(RealtimeEventSchema.PayloadKey.SECTION, section);
        payload.put(RealtimeEventSchema.PayloadKey.LOCKED, true);
        payload.put(RealtimeEventSchema.PayloadKey.EXPIRES_AT, expiresAt);

        RealtimeSocketHub.publishCollaboration(target.entityType(), target.entityId(), RealtimeEventSchema.EventType.COLLAB_LOCK, payload);
    }

    public static void handleUnlock(RealtimeSocketHub.ClientConnection connection, JsonObject body) {
        RealtimeSocketHub.CollabTarget target = parseTarget(body);
        if (!isSubscribed(connection, target)) {
            sendError(connection, "NOT_SUBSCRIBED", "Subscribe to target first");
            return;
        }

        String section = getString(body, RealtimeEventSchema.PayloadKey.SECTION);
        if (section == null || section.isBlank()) {
            sendError(connection, "VALIDATION_ERROR", "section is required");
            return;
        }

        CollaborationAdapter adapter = ADAPTERS.get(target.entityType());
        if (adapter == null) {
            sendError(connection, "UNSUPPORTED_TARGET", "Unsupported entityType");
            return;
        }

        Map<String, LockState> targetLocks = LOCKS_BY_TARGET.getOrDefault(target, Collections.emptyMap());
        LockState existing = targetLocks.get(section);
        if (existing == null) {
            return;
        }

        boolean isOwner = existing.userId.equals(connection.getUserId());
        boolean hasManage = adapter.canManage(connection.getUserId(), target.entityId()).isOk();
        if (!isOwner && !hasManage) {
            sendError(connection, "FORBIDDEN", "Only lock owner or manager can unlock");
            return;
        }

        targetLocks.remove(section);

        Map<String, Object> payload = collabBasePayload(target, connection.getUserId());
        payload.put(RealtimeEventSchema.PayloadKey.SECTION, section);
        payload.put(RealtimeEventSchema.PayloadKey.LOCKED, false);

        RealtimeSocketHub.publishCollaboration(target.entityType(), target.entityId(), RealtimeEventSchema.EventType.COLLAB_LOCK, payload);
    }

    public static void onConnectionClosed(RealtimeSocketHub.ClientConnection connection) {
        if (connection == null || connection.getUserId() == null) {
            return;
        }
        cleanupPresenceAndLocks(connection.getUserId(), connection.getCollaborationSubscriptions());
    }

    private static void publishSnapshot(RealtimeSocketHub.ClientConnection connection, String entityType, String entityId) {
        RealtimeSocketHub.CollabTarget target = new RealtimeSocketHub.CollabTarget(entityType, entityId);

        Map<String, Object> payload = new HashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.ENTITY_TYPE, entityType);
        payload.put(RealtimeEventSchema.PayloadKey.ENTITY_ID, entityId);
        payload.put(RealtimeEventSchema.PayloadKey.PRESENCE, PRESENCE_BY_TARGET.getOrDefault(target, Collections.emptyMap()));

        Map<String, Object> lockOut = new HashMap<>();
        long now = System.currentTimeMillis();
        for (Map.Entry<String, LockState> entry : LOCKS_BY_TARGET.getOrDefault(target, Collections.emptyMap()).entrySet()) {
            if (!entry.getValue().isExpired(now)) {
                Map<String, Object> lock = new HashMap<>();
                lock.put(RealtimeEventSchema.PayloadKey.USER_ID, entry.getValue().userId);
                lock.put(RealtimeEventSchema.PayloadKey.EXPIRES_AT, entry.getValue().expiresAt);
                lockOut.put(entry.getKey(), lock);
            }
        }
        payload.put(RealtimeEventSchema.PayloadKey.LOCKS, lockOut);

        Map<String, Map<String, Object>> contentByField = CONTENT_BY_TARGET.getOrDefault(target, Collections.emptyMap());
        if (!contentByField.isEmpty()) {
            payload.put(RealtimeEventSchema.PayloadKey.CONTENT, contentByField);
        }

        RealtimeSocketHub.sendEventToConnection(connection, RealtimeEventSchema.EventType.COLLAB_SNAPSHOT, payload);
    }

    private static void cleanupPresenceAndLocks(String userId, Set<RealtimeSocketHub.CollabTarget> targets) {
        if (targets == null || targets.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();
        for (RealtimeSocketHub.CollabTarget target : targets) {
            Map<String, PresenceState> presenceMap = PRESENCE_BY_TARGET.get(target);
            if (presenceMap != null) {
                presenceMap.remove(userId);
                if (presenceMap.isEmpty()) {
                    PRESENCE_BY_TARGET.remove(target);
                }

                Map<String, Object> presencePayload = collabBasePayload(target, userId);
                presencePayload.put(RealtimeEventSchema.PayloadKey.STATUS, "offline");
                presencePayload.put("ts", now);
                RealtimeSocketHub.publishCollaboration(target.entityType(), target.entityId(), RealtimeEventSchema.EventType.COLLAB_PRESENCE, presencePayload);
            }

            Map<String, LockState> lockMap = LOCKS_BY_TARGET.get(target);
            if (lockMap != null) {
                List<String> released = new ArrayList<>();
                for (Map.Entry<String, LockState> entry : lockMap.entrySet()) {
                    if (entry.getValue().userId.equals(userId) || entry.getValue().isExpired(now)) {
                        released.add(entry.getKey());
                    }
                }

                for (String section : released) {
                    lockMap.remove(section);
                    Map<String, Object> payload = collabBasePayload(target, userId);
                    payload.put(RealtimeEventSchema.PayloadKey.SECTION, section);
                    payload.put(RealtimeEventSchema.PayloadKey.LOCKED, false);
                    RealtimeSocketHub.publishCollaboration(target.entityType(), target.entityId(), RealtimeEventSchema.EventType.COLLAB_LOCK, payload);
                }

                if (lockMap.isEmpty()) {
                    LOCKS_BY_TARGET.remove(target);
                }
            }
        }
    }

    private static Map<String, Object> collabBasePayload(RealtimeSocketHub.CollabTarget target, String userId) {
        Map<String, Object> payload = new HashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.ENTITY_TYPE, target.entityType());
        payload.put(RealtimeEventSchema.PayloadKey.ENTITY_ID, target.entityId());
        payload.put(RealtimeEventSchema.PayloadKey.USER_ID, userId);
        return payload;
    }

    private static RealtimeSocketHub.CollabTarget parseTarget(JsonObject body) {
        return new RealtimeSocketHub.CollabTarget(
                getString(body, RealtimeEventSchema.PayloadKey.ENTITY_TYPE),
                getString(body, RealtimeEventSchema.PayloadKey.ENTITY_ID)
        );
    }

    private static boolean isSubscribed(RealtimeSocketHub.ClientConnection connection, RealtimeSocketHub.CollabTarget target) {
        return connection != null
                && connection.isAuthenticated()
                && target != null
                && target.entityType() != null
                && target.entityId() != null
                && connection.hasCollaborationSubscription(target.entityType(), target.entityId());
    }

    private static Set<RealtimeSocketHub.CollabTarget> toTargetSet(JsonArray array) {
        Set<RealtimeSocketHub.CollabTarget> out = new HashSet<>();
        if (array == null) {
            return out;
        }

        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject item = element.getAsJsonObject();
            String entityType = getString(item, RealtimeEventSchema.PayloadKey.ENTITY_TYPE);
            String entityId = getString(item, RealtimeEventSchema.PayloadKey.ENTITY_ID);
            if (entityType != null && !entityType.isBlank() && entityId != null && !entityId.isBlank()) {
                out.add(new RealtimeSocketHub.CollabTarget(entityType, entityId));
            }
        }
        return out;
    }

    private static String keyFor(String entityType, String entityId) {
        return (entityType != null ? entityType : "unknown") + ":" + (entityId != null ? entityId : "unknown");
    }

    private static String getString(JsonObject body, String key) {
        if (body == null || !body.has(key) || !body.get(key).isJsonPrimitive()) {
            return null;
        }
        return body.get(key).getAsString();
    }

    private static Integer getInt(JsonObject body, String key) {
        if (body == null || !body.has(key) || !body.get(key).isJsonPrimitive()) {
            return null;
        }
        try {
            return body.get(key).getAsInt();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static long getLong(JsonObject body, String key, long fallback) {
        if (body == null || !body.has(key) || !body.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            return body.get(key).getAsLong();
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static void sendError(RealtimeSocketHub.ClientConnection connection, String code, String message) {
        JsonObject data = new JsonObject();
        data.addProperty("code", code);
        data.addProperty("message", message);
        RealtimeSocketHub.sendToConnection(connection, RealtimeEventSchema.MessageType.ERROR, data);
    }

    private static final class PresenceState {
        private final String userId;
        private final String status;
        private final long updatedAt;

        private PresenceState(String userId, String status, long updatedAt) {
            this.userId = userId;
            this.status = status;
            this.updatedAt = updatedAt;
        }
    }

    private static final class LockState {
        private final String userId;
        private final String section;
        private final long expiresAt;

        private LockState(String userId, String section, long expiresAt) {
            this.userId = userId;
            this.section = section;
            this.expiresAt = expiresAt;
        }

        private boolean isExpired(long now) {
            return expiresAt <= now;
        }
    }
}
