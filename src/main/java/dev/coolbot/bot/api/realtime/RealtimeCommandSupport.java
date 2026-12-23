package dev.coolbot.bot.api.realtime;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.coolbot.bot.utils.GsonUtils;

import java.util.HashMap;
import java.util.Map;

public final class RealtimeCommandSupport {

    private static final Gson GSON = GsonUtils.getGson();

    private RealtimeCommandSupport() {}

    public static String getString(JsonObject payload, String key) {
        if (payload == null || !payload.has(key) || !payload.get(key).isJsonPrimitive()) {
            return null;
        }
        String value = payload.get(key).getAsString();
        return value != null && !value.isBlank() ? value : null;
    }

    public static String getString(Map<String, Object> payload, String key) {
        if (payload == null || !payload.containsKey(key)) {
            return null;
        }
        Object value = payload.get(key);
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isBlank() ? null : text;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> asMap(JsonObject payload) {
        if (payload == null) {
            return new HashMap<>();
        }
        return GSON.fromJson(payload, Map.class);
    }

    public static void sendSuccess(RealtimeSocketHub.ClientConnection connection, String requestId, String action, Object data) {
        JsonObject dataObj = data != null ? GSON.fromJson(GSON.toJson(data), JsonObject.class) : new JsonObject();
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, dataObj, null);
    }

    public static void sendSuccess(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject data) {
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data != null ? data : new JsonObject(), null);
    }

    public static void sendError(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String code, String message) {
        sendError(connection, requestId, action, code, message, null);
    }

    public static void sendError(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String code, String message, JsonObject data) {
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message);
        RealtimeSocketHub.sendResponse(connection, requestId, action, false, data, error);
    }
}
