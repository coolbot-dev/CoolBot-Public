package dev.coolbot.bot.api.v1;

import com.google.gson.Gson;
import dev.coolbot.bot.utils.VersionUtils;
import spark.Request;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Standardized API response utility for consistent success and error responses
 */
public class ApiResponse {
    private static final Gson gson = new com.google.gson.Gson();

    /**
     * Create a standardized success response
     * @param data The response data
     * @param endpoint The API endpoint (optional)
     * @return JSON string of the standardized response
     */
    public static String success(Object data, String endpoint) {
        return success(data, endpoint, null);
    }

    /**
     * Create a standardized success response with request context
     * @param data The response data
     * @param endpoint The API endpoint (optional)
     * @param request The Spark request object (optional, for request ID)
     * @return JSON string of the standardized response
     */
    public static String success(Object data, String endpoint, Request request) {
        Map<String, Object> response = new HashMap<>();
        response.put("success", true);
        response.put("data", data);

        Map<String, Object> meta = new HashMap<>();
        // Use request ID from context if available, otherwise generate new one
        String requestId = (request != null && request.attribute("_requestId") != null)
            ? (String) request.attribute("_requestId")
            : UUID.randomUUID().toString();
        meta.put("requestId", requestId);
        meta.put("timestamp", System.currentTimeMillis());
        meta.put("version", VersionUtils.getPrefixedVersion());
        meta.put("versionDisplay", VersionUtils.getDisplayVersion());
        if (endpoint != null && !endpoint.isEmpty()) {
            meta.put("endpoint", endpoint);
        }

        response.put("meta", meta);
        return gson.toJson(response);
    }

    /**
     * Create a standardized success response without endpoint
     * @param data The response data
     * @return JSON string of the standardized response
     */
    public static String success(Object data) {
        return success(data, null);
    }

    /**
     * Create a standardized error response
     * @param code Error code
     * @param message Error message
     * @param field The field that caused the error (optional)
     * @param endpoint The API endpoint (optional)
     * @return JSON string of the standardized error response
     */
    public static String error(String code, String message, String field, String endpoint) {
        return error(code, message, field, endpoint, null);
    }

    /**
     * Create a standardized error response with request context
     * @param code Error code
     * @param message Error message
     * @param field The field that caused the error (optional)
     * @param endpoint The API endpoint (optional)
     * @param request The Spark request object (optional, for request ID)
     * @return JSON string of the standardized error response
     */
    public static String error(String code, String message, String field, String endpoint, Request request) {
        Map<String, Object> response = new HashMap<>();
        response.put("success", false);

        Map<String, Object> error = new HashMap<>();
        error.put("code", code);
        error.put("message", message);
        if (field != null && !field.isEmpty()) {
            error.put("field", field);
        }

        response.put("error", error);

        Map<String, Object> meta = new HashMap<>();
        // Use request ID from context if available, otherwise generate new one
        String requestId = (request != null && request.attribute("_requestId") != null)
            ? (String) request.attribute("_requestId")
            : UUID.randomUUID().toString();
        meta.put("requestId", requestId);
        meta.put("timestamp", System.currentTimeMillis());
        meta.put("version", VersionUtils.getPrefixedVersion());
        meta.put("versionDisplay", VersionUtils.getDisplayVersion());
        if (endpoint != null && !endpoint.isEmpty()) {
            meta.put("endpoint", endpoint);
        }

        response.put("meta", meta);
        return gson.toJson(response);
    }

    /**
     * Create a standardized error response
     * @param code Error code
     * @param message Error message
     * @return JSON string of the standardized error response
     */
    public static String error(String code, String message) {
        return error(code, message, null, null);
    }

    /**
     * Create a legacy error response for backward compatibility
     * @param cause Error message
     * @return Legacy error JSON format
     */
    public static String legacyError(String cause) {
        return String.format("{ \"error\" : \"%s\", \"info\" : \"bot_v=%s time=%s api_v=%s\" }",
                cause,
                VersionUtils.getDisplayVersion(),
                System.currentTimeMillis(),
                "1");
    }
}
