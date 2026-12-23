package dev.coolbot.bot.api.realtime;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.Bot;
import io.jsonwebtoken.Claims;
import net.dv8tion.jda.api.entities.Guild;
import org.eclipse.jetty.websocket.api.Session;
import org.eclipse.jetty.websocket.api.annotations.OnWebSocketClose;
import org.eclipse.jetty.websocket.api.annotations.OnWebSocketConnect;
import org.eclipse.jetty.websocket.api.annotations.OnWebSocketMessage;
import org.eclipse.jetty.websocket.api.annotations.WebSocket;

import dev.coolbot.bot.utils.Log;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

@WebSocket
public class DashboardWebSocket {

    private static final long AUTH_EXPIRY_WARN_LEAD_MS = 5_000L;
    private static final long AUTH_EXPIRY_GRACE_MS = 15_000L;
    private static final int AUTH_EXPIRED_CLOSE_CODE = 4401;
    private static final Map<Session, Long> SESSION_EXPIRY_MS = new ConcurrentHashMap<>();
    private static final Map<Session, ScheduledFuture<?>> SESSION_WARN_TASKS = new ConcurrentHashMap<>();
    private static final Map<Session, ScheduledFuture<?>> SESSION_EXPIRE_TASKS = new ConcurrentHashMap<>();

    @OnWebSocketConnect
    public void onConnect(Session session) {
        RealtimeSocketHub.onConnect(session);
    }

    @OnWebSocketClose
    public void onClose(Session session, int statusCode, String reason) {
        clearAuthTimers(session);
        RealtimeSocketHub.onClose(session);
    }

    @OnWebSocketMessage
    public void onMessage(Session session, String message) {
        RealtimeSocketHub.ClientConnection connection = RealtimeSocketHub.getConnection(session);
        if (connection == null) {
            return;
        }

        JsonObject body;
        try {
            body = JsonParser.parseString(message).getAsJsonObject();
        } catch (Exception ignored) {
            sendError(connection, "INVALID_MESSAGE", "Message must be valid JSON");
            return;
        }

        String type = body.has("type") && body.get("type").isJsonPrimitive() ? body.get("type").getAsString() : "";

        switch (type) {
            case RealtimeEventSchema.MessageType.AUTH -> handleAuth(connection, body, false);
            case RealtimeEventSchema.MessageType.REAUTH -> handleAuth(connection, body, true);
            case RealtimeEventSchema.MessageType.REQUEST -> handleRequest(connection, body);
            case RealtimeEventSchema.MessageType.SUBSCRIBE -> handleSubscribe(connection, body);
            case RealtimeEventSchema.MessageType.UNSUBSCRIBE -> handleUnsubscribe(connection, body);
            case RealtimeEventSchema.MessageType.COLLAB_SUBSCRIBE -> CollaborationManager.handleSubscribe(connection, body);
            case RealtimeEventSchema.MessageType.COLLAB_UNSUBSCRIBE -> CollaborationManager.handleUnsubscribe(connection, body);
            case RealtimeEventSchema.MessageType.COLLAB_PRESENCE -> CollaborationManager.handlePresence(connection, body);
            case RealtimeEventSchema.MessageType.COLLAB_CURSOR -> CollaborationManager.handleCursor(connection, body);
            case RealtimeEventSchema.MessageType.COLLAB_CONTENT -> CollaborationManager.handleContent(connection, body);
            case RealtimeEventSchema.MessageType.COLLAB_LOCK -> CollaborationManager.handleLock(connection, body);
            case RealtimeEventSchema.MessageType.COLLAB_UNLOCK -> CollaborationManager.handleUnlock(connection, body);
            case RealtimeEventSchema.MessageType.PING -> handlePing(connection);
            default -> sendError(connection, "UNKNOWN_TYPE", "Unknown message type: " + type);
        }
    }

    private void handleRequest(RealtimeSocketHub.ClientConnection connection, JsonObject body) {
        if (!connection.isAuthenticated()) {
            sendError(connection, "NOT_AUTHENTICATED", "Send auth first");
            return;
        }

        String requestId = body.has(RealtimeEventSchema.PayloadKey.REQUEST_ID) && body.get(RealtimeEventSchema.PayloadKey.REQUEST_ID).isJsonPrimitive()
                ? body.get(RealtimeEventSchema.PayloadKey.REQUEST_ID).getAsString() : null;
        String action = body.has(RealtimeEventSchema.PayloadKey.ACTION) && body.get(RealtimeEventSchema.PayloadKey.ACTION).isJsonPrimitive()
                ? body.get(RealtimeEventSchema.PayloadKey.ACTION).getAsString() : null;

        if (action == null || action.isBlank()) {
            JsonObject error = new JsonObject();
            error.addProperty("code", "VALIDATION_ERROR");
            error.addProperty("message", "action is required");
            RealtimeSocketHub.sendResponse(connection, requestId, action, false, new JsonObject(), error);
            return;
        }

        JsonObject payload = body.has("payload") && body.get("payload").isJsonObject()
                ? body.getAsJsonObject("payload") : new JsonObject();
        try {
            if (action.startsWith("roster.")) {
                RosterRealtimeCommands.handle(connection, requestId, action, payload);
                return;
            }
            if (action.startsWith("ticket_categories.")) {
                TicketCategoryRealtimeCommands.handle(connection, requestId, action, payload);
                return;
            }
            if (action.startsWith("tickets.")) {
                TicketRealtimeCommands.handle(connection, requestId, action, payload);
                return;
            }
            if (action.startsWith("rsi_compare.")) {
                RsiCompareRealtimeCommands.handle(connection, requestId, action, payload);
                return;
            }
            if (action.startsWith("lifecycle.")) {
                LifecycleRealtimeCommands.handle(connection, requestId, action, payload);
                return;
            }
            if (action.startsWith("ops.")) {
                OpsRealtimeCommands.handle(connection, requestId, action, payload);
                return;
            }
            JsonObject error = new JsonObject();
            error.addProperty("code", "UNKNOWN_ACTION");
            error.addProperty("message", "Unknown action: " + action);
            RealtimeSocketHub.sendResponse(connection, requestId, action, false, new JsonObject(), error);
        } catch (Exception ex) {
            Log.error(String.format("[WS] Request handler crashed | action=%s | requestId=%s | userId=%s | payload=%s",
                action,
                requestId,
                connection.getUserId(),
                payload), ex);

            JsonObject error = new JsonObject();
            error.addProperty("code", "INTERNAL_ERROR");
            error.addProperty("message", "Realtime request failed");
            RealtimeSocketHub.sendResponse(connection, requestId, action, false, new JsonObject(), error);
        }
    }

    private void handleAuth(RealtimeSocketHub.ClientConnection connection, JsonObject body, boolean isReauth) {
        if (isReauth && !connection.isAuthenticated()) {
            sendError(connection, "NOT_AUTHENTICATED", "Send auth first");
            return;
        }

        String token = body.has("token") && body.get("token").isJsonPrimitive() ? body.get("token").getAsString() : null;
        if (token == null || token.isBlank()) {
            Log.warn("[WS] AUTH_FAILED: token is required");
            sendError(connection, "AUTH_REQUIRED", "token is required");
            return;
        }

        JwtUtils.JwtValidationResult validationResult = JwtUtils.validateJWTDetailed(token);
        if (validationResult.isExpired()) {
            Log.warn("[WS] AUTH_FAILED: token expired");
            sendError(connection, "AUTH_EXPIRED", "token expired");
            return;
        }
        if (!validationResult.isValid()) {
            Log.warn("[WS] AUTH_FAILED: invalid token");
            sendError(connection, "AUTH_FAILED", "invalid token");
            return;
        }

        Claims claims = validationResult.getClaims();

        Object dashboardUserIdObj = claims.get("userId");
        if (dashboardUserIdObj == null) {
            Log.warn("[WS] AUTH_FAILED: token missing userId claim");
            sendError(connection, "AUTH_FAILED", "token missing userId claim");
            return;
        }

        String dashboardUserId = dashboardUserIdObj.toString();
        String discordUserId = ParamValidator.convertUserID(dashboardUserId);
        if (discordUserId == null || discordUserId.equals("invalid")) {
            Log.fatal("[WS] AUTH_FAILED: failed to map dashboard user to Discord user | dashboardUserId=%s | convertResult=%s",
                dashboardUserId, discordUserId == null ? "null" : discordUserId);
            sendError(connection, "AUTH_FAILED", "failed to map dashboard user to discord user");
            return;
        }

        connection.setAuthenticatedUser(discordUserId);
        scheduleAuthExpiryLifecycle(connection, validationResult.getExpirationEpochMs());

        JsonObject data = new JsonObject();
        data.addProperty("status", "ok");
        data.addProperty("userId", discordUserId);
        RealtimeSocketHub.sendToConnection(connection, RealtimeEventSchema.MessageType.AUTH_OK, data);
    }

    private void handleSubscribe(RealtimeSocketHub.ClientConnection connection, JsonObject body) {
        if (!connection.isAuthenticated()) {
            sendError(connection, "NOT_AUTHENTICATED", "Send auth first");
            return;
        }

        JsonArray guildIds = body.has("guildIds") && body.get("guildIds").isJsonArray() ? body.getAsJsonArray("guildIds") : null;
        boolean userStream = body.has("user") && body.get("user").isJsonPrimitive() && body.get("user").getAsBoolean();
        boolean logStream = body.has("log") && body.get("log").isJsonPrimitive() && body.get("log").getAsBoolean();

        connection.subscribeGuilds(filterAuthorizedGuildIds(connection, guildIds));
        if (userStream) {
            connection.setUserStreamEnabled(true);
        }
        if (logStream) {
            String connUserId = connection.getUserId();
            String ownerId = Bot.config.getOwnerID();
            boolean isOwner = connUserId != null && connUserId.equals(ownerId);
            connection.setLogStreamEnabled(isOwner);
            dev.coolbot.bot.utils.Log.debug("Live-log subscribe: userId=" + connUserId + " ownerId=" + ownerId + " isOwner=" + isOwner + " logEnabled=" + connection.isLogStreamEnabled());
        }

        JsonObject data = new JsonObject();
        data.addProperty("status", "ok");
        data.add("guildIds", JsonParser.parseString(dev.coolbot.bot.utils.GsonUtils.toJson(connection.getGuildSubscriptionsSnapshot())).getAsJsonArray());
        data.addProperty("user", connection.isUserStreamEnabled());
        data.addProperty("log", connection.isLogStreamEnabled());
        RealtimeSocketHub.sendToConnection(connection, RealtimeEventSchema.MessageType.SUBSCRIBE_OK, data);

        if (connection.isLogStreamEnabled()) {
            java.util.List<dev.coolbot.bot.api.realtime.LogRingBuffer.LogEntry> tail =
                LogRingBuffer.getInstance().getTail(LogRingBuffer.TAIL_CAPACITY);
            RealtimeSocketHub.sendLogSnapshot(connection, tail);
        }
    }

    private JsonArray filterAuthorizedGuildIds(RealtimeSocketHub.ClientConnection connection, JsonArray guildIds) {
        JsonArray authorizedGuildIds = new JsonArray();
        if (guildIds == null || Bot.jda == null) {
            return authorizedGuildIds;
        }

        String userId = connection.getUserId();
        if (userId == null || userId.isBlank()) {
            return authorizedGuildIds;
        }

        for (int i = 0; i < guildIds.size(); i++) {
            if (!guildIds.get(i).isJsonPrimitive()) {
                continue;
            }

            String guildId = guildIds.get(i).getAsString();
            if (guildId == null || guildId.isBlank()) {
                continue;
            }

            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild != null && guild.getMemberById(userId) != null) {
                authorizedGuildIds.add(guildId);
            }
        }

        return authorizedGuildIds;
    }

    private void handleUnsubscribe(RealtimeSocketHub.ClientConnection connection, JsonObject body) {
        if (!connection.isAuthenticated()) {
            sendError(connection, "NOT_AUTHENTICATED", "Send auth first");
            return;
        }

        JsonArray guildIds = body.has("guildIds") && body.get("guildIds").isJsonArray() ? body.getAsJsonArray("guildIds") : null;
        boolean disableUserStream = body.has("user") && body.get("user").isJsonPrimitive() && body.get("user").getAsBoolean();
        boolean disableLogStream = body.has("log") && body.get("log").isJsonPrimitive() && body.get("log").getAsBoolean();

        connection.unsubscribeGuilds(guildIds);
        if (disableUserStream) {
            connection.setUserStreamEnabled(false);
        }
        if (disableLogStream) {
            connection.setLogStreamEnabled(false);
        }

        JsonObject data = new JsonObject();
        data.addProperty("status", "ok");
        data.add("guildIds", JsonParser.parseString(dev.coolbot.bot.utils.GsonUtils.toJson(connection.getGuildSubscriptionsSnapshot())).getAsJsonArray());
        data.addProperty("user", connection.isUserStreamEnabled());
        data.addProperty("log", connection.isLogStreamEnabled());
        RealtimeSocketHub.sendToConnection(connection, RealtimeEventSchema.MessageType.UNSUBSCRIBE_OK, data);
    }

    private void handlePing(RealtimeSocketHub.ClientConnection connection) {
        JsonObject data = new JsonObject();
        data.addProperty("status", "ok");
        RealtimeSocketHub.sendToConnection(connection, RealtimeEventSchema.MessageType.PONG, data);
    }

    private void sendError(RealtimeSocketHub.ClientConnection connection, String code, String message) {
        JsonObject data = new JsonObject();
        data.addProperty("code", code);
        data.addProperty("message", message);
        RealtimeSocketHub.sendToConnection(connection, RealtimeEventSchema.MessageType.ERROR, data);
    }

    private void sendAuthExpiring(RealtimeSocketHub.ClientConnection connection, long graceMs) {
        JsonObject data = new JsonObject();
        data.addProperty("code", "AUTH_EXPIRED");
        data.addProperty("message", "token expiring");
        data.addProperty("graceMs", graceMs);
        RealtimeSocketHub.sendToConnection(connection, RealtimeEventSchema.MessageType.AUTH_EXPIRING, data);
    }

    private void scheduleAuthExpiryLifecycle(RealtimeSocketHub.ClientConnection connection, Long expirationEpochMs) {
        Session session = connection.getSession();
        if (session == null) {
            return;
        }

        clearAuthTimers(session);
        if (expirationEpochMs == null) {
            return;
        }

        SESSION_EXPIRY_MS.put(session, expirationEpochMs);
        long now = System.currentTimeMillis();
        long warningAt = expirationEpochMs - AUTH_EXPIRY_WARN_LEAD_MS;
        long warningDelayMs = Math.max(0L, warningAt - now);
        long expireDelayMs = Math.max(0L, (expirationEpochMs + AUTH_EXPIRY_GRACE_MS) - now);

        ScheduledFuture<?> warnTask = Bot.scheduler.schedule(() -> {
            if (!session.isOpen()) {
                clearAuthTimers(session);
                return;
            }
            Long currentExpiry = SESSION_EXPIRY_MS.get(session);
            if (currentExpiry == null || currentExpiry.longValue() != expirationEpochMs.longValue()) {
                return;
            }
            sendAuthExpiring(connection, AUTH_EXPIRY_GRACE_MS);
        }, warningDelayMs, TimeUnit.MILLISECONDS);
        SESSION_WARN_TASKS.put(session, warnTask);

        ScheduledFuture<?> expireTask = Bot.scheduler.schedule(() -> {
            if (!session.isOpen()) {
                clearAuthTimers(session);
                return;
            }
            Long currentExpiry = SESSION_EXPIRY_MS.get(session);
            if (currentExpiry == null || currentExpiry.longValue() != expirationEpochMs.longValue()) {
                return;
            }

            sendError(connection, "AUTH_EXPIRED", "token expired");
            try {
                session.close(AUTH_EXPIRED_CLOSE_CODE, "token expired");
            } finally {
                clearAuthTimers(session);
            }
        }, expireDelayMs, TimeUnit.MILLISECONDS);
        SESSION_EXPIRE_TASKS.put(session, expireTask);
    }

    private void clearAuthTimers(Session session) {
        SESSION_EXPIRY_MS.remove(session);

        ScheduledFuture<?> warnTask = SESSION_WARN_TASKS.remove(session);
        if (warnTask != null) {
            warnTask.cancel(false);
        }

        ScheduledFuture<?> expireTask = SESSION_EXPIRE_TASKS.remove(session);
        if (expireTask != null) {
            expireTask.cancel(false);
        }
    }
}
