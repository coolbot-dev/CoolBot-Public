package dev.coolbot.bot.utils;

import com.google.gson.Gson;

import java.io.IOException;
import java.util.Map;

/**
 * Utility class for making HTTP requests with proper error handling and configuration.
 * Used by the API Call block to make external API requests.
 */
public class HttpUtils {
    
    private static final Gson gson = new Gson();
    
    /**
     * Makes an HTTP request with the specified parameters.
     * 
     * @param url The URL to make the request to
     * @param method The HTTP method (GET, POST, PUT, DELETE, PATCH)
     * @param headers JSON string of headers to include (can be null)
     * @param body Request body for POST/PUT requests (can be null)
     * @param timeoutSeconds Timeout in seconds
     * @return ApiResponse containing the response data and metadata
     * @throws IOException if the request fails
     */
    public static ApiResponse makeRequest(String url, String method, String headers, String body, int timeoutSeconds) throws IOException {
        if (url == null || url.trim().isEmpty()) {
            throw new IllegalArgumentException("URL cannot be null or empty");
        }
        
        if (method == null || method.trim().isEmpty()) {
            throw new IllegalArgumentException("HTTP method cannot be null or empty");
        }
        
        // Validate URL format (basic validation)
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw new IllegalArgumentException("URL must start with http:// or https://");
        }
        
        try {
            Map<String, String> values = headers == null || headers.isBlank() ? Map.of()
                    : gson.fromJson(headers, new com.google.gson.reflect.TypeToken<Map<String,String>>() {}.getType());
            var response = GuardedHttp.send(url, method, values, body, timeoutSeconds);
            int code = response.statusCode();
            return new ApiResponse(response.body(), code, code >= 200 && code < 300, null);
        } catch (Exception e) {
            return new ApiResponse("", 0, false, "Request blocked or failed");
        }
    }

    public static class ApiResponse {
        private final String responseBody;
        private final int statusCode;
        private final boolean success;
        private final String errorMessage;
        
        public ApiResponse(String responseBody, int statusCode, boolean success, String errorMessage) {
            this.responseBody = responseBody != null ? responseBody : "";
            this.statusCode = statusCode;
            this.success = success;
            this.errorMessage = errorMessage;
        }
        
        public String getResponseBody() {
            return responseBody;
        }
        
        public int getStatusCode() {
            return statusCode;
        }
        
        public boolean isSuccess() {
            return success;
        }
        
        public String getErrorMessage() {
            return errorMessage;
        }
        
        @Override
        public String toString() {
            return "ApiResponse{" +
                    "statusCode=" + statusCode +
                    ", success=" + success +
                    ", responseBodyLength=" + responseBody.length() +
                    ", errorMessage='" + errorMessage + '\'' +
                    '}';
        }
    }
}
