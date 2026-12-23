package dev.coolbot.bot.api.realtime;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.eclipse.jetty.websocket.api.Session;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import dev.coolbot.bot.api.realtime.LogRingBuffer.LogEntry;

public final class RealtimeSocketHub {

    private RealtimeSocketHub() {}

    private static final Set<ClientConnection> CONNECTIONS = ConcurrentHashMap.newKeySet();
    private static final Map<Session, ClientConnection> CONNECTION_BY_SESSION = new ConcurrentHashMap<>();

    public static void onConnect(Session session) {
        ClientConnection connection = new ClientConnection(session);
        CONNECTIONS.add(connection);
        CONNECTION_BY_SESSION.put(session, connection);

        JsonObject hello = new JsonObject();
        hello.addProperty("type", RealtimeEventSchema.MessageType.HELLO);
        hello.addProperty("status", "connected");
        hello.addProperty("requiresAuth", true);
        hello.addProperty("supports", String.join(",",
            RealtimeEventSchema.MessageType.AUTH,
            RealtimeEventSchema.MessageType.REAUTH,
            RealtimeEventSchema.MessageType.REQUEST,
            RealtimeEventSchema.MessageType.RESPONSE,
            RealtimeEventSchema.MessageType.SUBSCRIBE,
            RealtimeEventSchema.MessageType.UNSUBSCRIBE,
            RealtimeEventSchema.MessageType.COLLAB_SUBSCRIBE,
            RealtimeEventSchema.MessageType.COLLAB_UNSUBSCRIBE,
            RealtimeEventSchema.MessageType.COLLAB_PRESENCE,
            RealtimeEventSchema.MessageType.COLLAB_CURSOR,
            RealtimeEventSchema.MessageType.COLLAB_LOCK,
            RealtimeEventSchema.MessageType.COLLAB_UNLOCK,
            RealtimeEventSchema.MessageType.PING));
        send(connection, hello.toString());
    }

    public static void onClose(Session session) {
        ClientConnection connection = CONNECTION_BY_SESSION.remove(session);
        if (connection != null) {
            CollaborationManager.onConnectionClosed(connection);
            CONNECTIONS.remove(connection);
        }
    }

    public static ClientConnection getConnection(Session session) {
        return CONNECTION_BY_SESSION.get(session);
    }

    public static void sendToConnection(ClientConnection connection, String type, JsonObject data) {
        if (connection == null) {
            return;
        }

        JsonObject envelope = new JsonObject();
        envelope.addProperty("type", type);
        envelope.add("data", data != null ? data : new JsonObject());
        envelope.addProperty("ts", System.currentTimeMillis());
        send(connection, envelope.toString());
    }

    public static void sendResponse(ClientConnection connection, String requestId, String action, boolean success, JsonObject data, JsonObject error) {
        if (connection == null) {
            return;
        }

        JsonObject envelope = new JsonObject();
        envelope.addProperty("type", RealtimeEventSchema.MessageType.RESPONSE);
        if (requestId != null) {
            envelope.addProperty(RealtimeEventSchema.PayloadKey.REQUEST_ID, requestId);
        }
        if (action != null) {
            envelope.addProperty(RealtimeEventSchema.PayloadKey.ACTION, action);
        }
        envelope.addProperty(RealtimeEventSchema.PayloadKey.SUCCESS, success);
        envelope.add("data", data != null ? data : new JsonObject());
        envelope.add("error", error != null ? error : new JsonObject());
        envelope.addProperty("ts", System.currentTimeMillis());
        send(connection, envelope.toString());
    }

    public static void publishGuild(String guildId, String eventType, Map<String, Object> payload) {
        if (guildId == null || guildId.isBlank()) {
            return;
        }

        String jsonPayload = GsonUtils.toJson(payload != null ? payload : Collections.emptyMap());
        for (ClientConnection connection : CONNECTIONS) {
            if (!connection.authenticated || !connection.guildSubscriptions.contains(guildId)) {
                continue;
            }
            send(connection, buildEventMessage(eventType, guildId, null, jsonPayload));
        }
    }

    /** For private domain events, a guild subscription alone is not authorization. */
    public static void publishGuildAuthorized(String guildId,String eventType,Map<String,Object> payload,java.util.function.Predicate<String> authorized) {
        String jsonPayload=GsonUtils.toJson(payload);
        for(ClientConnection connection:CONNECTIONS) {
            if(connection.authenticated&&connection.guildSubscriptions.contains(guildId)&&authorized.test(connection.userId))
                send(connection,buildEventMessage(eventType,guildId,null,jsonPayload));
        }
    }

    public static void publishUser(String userId, String eventType, Map<String, Object> payload) {
        if (userId == null || userId.isBlank()) {
            return;
        }

        String jsonPayload = GsonUtils.toJson(payload != null ? payload : Collections.emptyMap());
        for (ClientConnection connection : CONNECTIONS) {
            if (!connection.authenticated || !connection.userStreamEnabled) {
                continue;
            }
            if (!userId.equals(connection.userId)) {
                continue;
            }
            send(connection, buildEventMessage(eventType, null, userId, jsonPayload));
        }
    }

    public static void sendEventToConnection(ClientConnection connection, String eventType, Map<String, Object> payload) {
        if (connection == null || !connection.authenticated) {
            return;
        }

        String jsonPayload = GsonUtils.toJson(payload != null ? payload : Collections.emptyMap());
        send(connection, buildEventMessage(eventType, null, null, jsonPayload));
    }

    /**
     * Send to all connections that have log stream enabled.
     */
    public static void publishLogEntry(String level, String message, long ts, String thread) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.LEVEL, level != null ? level : "");
        payload.put(RealtimeEventSchema.PayloadKey.MESSAGE, message != null ? message : "");
        payload.put("ts", Long.valueOf(ts));
        payload.put(RealtimeEventSchema.PayloadKey.THREAD, thread != null ? thread : "");
        String jsonPayload = GsonUtils.toJson(payload);
        for (ClientConnection connection : CONNECTIONS) {
            if (!connection.authenticated || !connection.logStreamEnabled) {
                continue;
            }
            send(connection, buildEventMessage(RealtimeEventSchema.EventType.LOG_ENTRY, null, null, jsonPayload));
        }
    }

    /** Chunk size for log snapshot to stay under typical WebSocket max message size (~64KB). */
    private static final int LOG_SNAPSHOT_CHUNK_SIZE = 200;

    /**
     * Send the last N log lines to a single connection (e.g. after log stream subscribe).
     * Sends in chunks so the full tail (e.g. 1000 lines) fits under WebSocket message size limits.
     */
    public static void sendLogSnapshot(ClientConnection connection, List<LogEntry> lines) {
        if (connection == null || !connection.authenticated || lines == null) {
            return;
        }
        List<Map<String, Object>> lineMaps = new ArrayList<>(lines.size());
        for (LogEntry e : lines) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put(RealtimeEventSchema.PayloadKey.LEVEL, e.level);
            m.put(RealtimeEventSchema.PayloadKey.MESSAGE, e.message);
            m.put("ts", Long.valueOf(e.ts));
            m.put(RealtimeEventSchema.PayloadKey.THREAD, e.thread);
            lineMaps.add(m);
        }
        int total = lineMaps.size();
        if (total <= LOG_SNAPSHOT_CHUNK_SIZE) {
            Map<String, Object> payload = new HashMap<>();
            payload.put(RealtimeEventSchema.PayloadKey.LINES, lineMaps);
            String jsonPayload = GsonUtils.toJson(payload);
            send(connection, buildEventMessage(RealtimeEventSchema.EventType.LOG_SNAPSHOT, null, null, jsonPayload));
            return;
        }
        int totalChunks = (total + LOG_SNAPSHOT_CHUNK_SIZE - 1) / LOG_SNAPSHOT_CHUNK_SIZE;
        for (int chunkIndex = 0; chunkIndex < totalChunks; chunkIndex++) {
            int from = chunkIndex * LOG_SNAPSHOT_CHUNK_SIZE;
            int to = Math.min(from + LOG_SNAPSHOT_CHUNK_SIZE, total);
            List<Map<String, Object>> chunk = lineMaps.subList(from, to);
            Map<String, Object> payload = new HashMap<>();
            payload.put(RealtimeEventSchema.PayloadKey.LINES, chunk);
            payload.put("chunkIndex", Integer.valueOf(chunkIndex));
            payload.put("totalChunks", Integer.valueOf(totalChunks));
            String jsonPayload = GsonUtils.toJson(payload);
            send(connection, buildEventMessage(RealtimeEventSchema.EventType.LOG_SNAPSHOT, null, null, jsonPayload));
        }
    }

    public static boolean hasLogStreamSubscribers() {
        for (ClientConnection c : CONNECTIONS) {
            if (c.authenticated && c.logStreamEnabled) {
                return true;
            }
        }
        return false;
    }

    public static void publishCollaboration(String entityType, String entityId, String eventType, Map<String, Object> payload) {
        if (entityType == null || entityType.isBlank() || entityId == null || entityId.isBlank()) {
            return;
        }

        CollabTarget target = new CollabTarget(entityType, entityId);
        String jsonPayload = GsonUtils.toJson(payload != null ? payload : Collections.emptyMap());
        for (ClientConnection connection : CONNECTIONS) {
            if (!connection.authenticated || !connection.collaborationSubscriptions.contains(target)) {
                continue;
            }
            send(connection, buildEventMessage(eventType, null, null, jsonPayload));
        }
    }

    public static String buildEventMessage(String eventType, String guildId, String userId, String payloadJson) {
        String safePayload = payloadJson != null ? payloadJson : "{}";
        String safeEventType = eventType != null ? eventType : "unknown";
        String safeGuildId = guildId != null ? guildId : "";
        String safeUserId = userId != null ? userId : "";

        return "{"
            + "\"type\":\"" + RealtimeEventSchema.MessageType.EVENT + "\"," 
                + "\"eventType\":\"" + escape(safeEventType) + "\"," 
                + "\"guildId\":\"" + escape(safeGuildId) + "\"," 
                + "\"userId\":\"" + escape(safeUserId) + "\"," 
                + "\"ts\":" + System.currentTimeMillis() + ","
                + "\"payload\":" + safePayload
                + "}";
    }

    private static String escape(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"");
    }

    private static void send(ClientConnection connection, String message) {
        if (connection == null || connection.session == null || !connection.session.isOpen()) {
            return;
        }

        try {
            connection.session.getRemote().sendStringByFuture(message);
        } catch (Exception e) {
            Log.warn("RealtimeSocketHub send failed: " + e.getMessage());
            onClose(connection.session);
        }
    }

    public static final class ClientConnection {
        private final Session session;
        private volatile boolean authenticated;
        private volatile String userId;
        private final Set<String> guildSubscriptions = ConcurrentHashMap.newKeySet();
        private final Set<CollabTarget> collaborationSubscriptions = ConcurrentHashMap.newKeySet();
        private volatile boolean userStreamEnabled;
        private volatile boolean logStreamEnabled;

        private ClientConnection(Session session) {
            this.session = session;
            this.authenticated = false;
            this.userId = null;
            this.userStreamEnabled = false;
            this.logStreamEnabled = false;
        }

        public Session getSession() {
            return session;
        }

        public boolean isAuthenticated() {
            return authenticated;
        }

        public String getUserId() {
            return userId;
        }

        public List<String> getGuildSubscriptionsSnapshot() {
            return new ArrayList<>(guildSubscriptions);
        }

        public boolean isUserStreamEnabled() {
            return userStreamEnabled;
        }

        public boolean isLogStreamEnabled() {
            return logStreamEnabled;
        }

        public void setLogStreamEnabled(boolean logStreamEnabled) {
            this.logStreamEnabled = logStreamEnabled;
        }

        public List<JsonObject> getCollaborationSubscriptionsSnapshot() {
            List<JsonObject> out = new ArrayList<>();
            for (CollabTarget target : collaborationSubscriptions) {
                JsonObject item = new JsonObject();
                item.addProperty(RealtimeEventSchema.PayloadKey.ENTITY_TYPE, target.entityType());
                item.addProperty(RealtimeEventSchema.PayloadKey.ENTITY_ID, target.entityId());
                out.add(item);
            }
            return out;
        }

        public void setAuthenticatedUser(String userId) {
            this.userId = userId;
            this.authenticated = userId != null && !userId.isBlank();
        }

        public void subscribeGuilds(JsonArray guildIds) {
            if (guildIds == null) {
                return;
            }

            for (JsonElement element : guildIds) {
                if (!element.isJsonPrimitive()) {
                    continue;
                }
                String guildId = element.getAsString();
                if (guildId != null && !guildId.isBlank()) {
                    guildSubscriptions.add(guildId);
                }
            }
        }

        public void unsubscribeGuilds(JsonArray guildIds) {
            if (guildIds == null) {
                return;
            }

            for (JsonElement element : guildIds) {
                if (!element.isJsonPrimitive()) {
                    continue;
                }
                String guildId = element.getAsString();
                if (guildId != null && !guildId.isBlank()) {
                    guildSubscriptions.remove(guildId);
                }
            }
        }

        public void setUserStreamEnabled(boolean userStreamEnabled) {
            this.userStreamEnabled = userStreamEnabled;
        }

        public void subscribeCollaborationTargets(JsonArray targets) {
            if (targets == null) {
                return;
            }

            for (JsonElement element : targets) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject item = element.getAsJsonObject();
                String entityType = item.has(RealtimeEventSchema.PayloadKey.ENTITY_TYPE) && item.get(RealtimeEventSchema.PayloadKey.ENTITY_TYPE).isJsonPrimitive()
                        ? item.get(RealtimeEventSchema.PayloadKey.ENTITY_TYPE).getAsString() : null;
                String entityId = item.has(RealtimeEventSchema.PayloadKey.ENTITY_ID) && item.get(RealtimeEventSchema.PayloadKey.ENTITY_ID).isJsonPrimitive()
                        ? item.get(RealtimeEventSchema.PayloadKey.ENTITY_ID).getAsString() : null;
                if (entityType != null && !entityType.isBlank() && entityId != null && !entityId.isBlank()) {
                    collaborationSubscriptions.add(new CollabTarget(entityType, entityId));
                }
            }
        }

        public void unsubscribeCollaborationTargets(JsonArray targets) {
            if (targets == null) {
                return;
            }

            for (JsonElement element : targets) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject item = element.getAsJsonObject();
                String entityType = item.has(RealtimeEventSchema.PayloadKey.ENTITY_TYPE) && item.get(RealtimeEventSchema.PayloadKey.ENTITY_TYPE).isJsonPrimitive()
                        ? item.get(RealtimeEventSchema.PayloadKey.ENTITY_TYPE).getAsString() : null;
                String entityId = item.has(RealtimeEventSchema.PayloadKey.ENTITY_ID) && item.get(RealtimeEventSchema.PayloadKey.ENTITY_ID).isJsonPrimitive()
                        ? item.get(RealtimeEventSchema.PayloadKey.ENTITY_ID).getAsString() : null;
                if (entityType != null && !entityType.isBlank() && entityId != null && !entityId.isBlank()) {
                    collaborationSubscriptions.remove(new CollabTarget(entityType, entityId));
                }
            }
        }

        public Set<CollabTarget> getCollaborationSubscriptions() {
            return new HashSet<>(collaborationSubscriptions);
        }

        public boolean hasCollaborationSubscription(String entityType, String entityId) {
            return collaborationSubscriptions.contains(new CollabTarget(entityType, entityId));
        }

        public Set<String> getGuildSubscriptions() {
            return new HashSet<>(guildSubscriptions);
        }
    }

    public static final class CollabTarget {
        private final String entityType;
        private final String entityId;

        public CollabTarget(String entityType, String entityId) {
            this.entityType = entityType;
            this.entityId = entityId;
        }

        public String entityType() {
            return entityType;
        }

        public String entityId() {
            return entityId;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (o == null || getClass() != o.getClass()) {
                return false;
            }
            CollabTarget that = (CollabTarget) o;
            return Objects.equals(entityType, that.entityType) && Objects.equals(entityId, that.entityId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(entityType, entityId);
        }
    }
}
