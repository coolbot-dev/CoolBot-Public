package dev.coolbot.bot.api.v1.middleware;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.db.objects.metrics.RequestEvent;
import dev.coolbot.bot.managers.MetricsManager;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

public class RequestLoggingMiddleware implements Middleware {
    
    /**
     * Normalize endpoint paths by replacing dynamic segments with placeholders
     * Examples:
     * - /api/v1/analytics/users/123456/789012 -> /api/v1/analytics/users/{id}/{id}
     * - /api/v1/guilds/123456 -> /api/v1/guilds/{id}
     * - /api/v2/rosters/125914bf009a44ff/leave/a1b2c3d4-e5f6-7890-abcd -> /api/v2/rosters/{rosterId}/leave/{uuid}
     * - /api/v1/users/memberships/manage -> /api/v1/users/memberships/manage (unchanged)
     */
    private static String normalizeEndpoint(String endpoint) {
        if (endpoint == null) return endpoint;
        
        // Replace common ID patterns with placeholders
        String normalized = endpoint
            // Discord snowflake IDs (17-19 digits)
            .replaceAll("/\\d{17,19}/", "/{id}/")
            .replaceAll("/\\d{17,19}$", "/{id}")
            // UUIDs (8-4-4-4-12 format)
            .replaceAll("/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}/", "/{uuid}/")
            .replaceAll("/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$", "/{uuid}")
            // Hex IDs (16 characters, like roster IDs: UUID first 16 chars without dashes)
            .replaceAll("/[0-9a-fA-F]{16}/", "/{rosterId}/")
            .replaceAll("/[0-9a-fA-F]{16}$", "/{rosterId}")
            // Other hex IDs (8-15 or 17+ hex chars that might be hashes or IDs)
            .replaceAll("/[0-9a-fA-F]{8,15}/", "/{hexId}/")
            .replaceAll("/[0-9a-fA-F]{8,15}$", "/{hexId}")
            // Other numeric IDs (6+ digits)
            .replaceAll("/\\d{6,}/", "/{id}/")
            .replaceAll("/\\d{6,}$", "/{id}");
        
        return normalized;
    }
    
    @Override
    public Object handle(Request request, Response response) {
        // Generate and store request ID for tracing
        String requestId = UUID.randomUUID().toString();
        request.attribute("_requestId", requestId);

        // Store start time for execution time calculation
        request.attribute("_startTime", System.currentTimeMillis());
        
        // Store query parameters (available in handle method)
        Map<String, String> queryParams = new HashMap<>();
        request.queryMap().toMap().forEach((key, values) -> {
            if (values != null && values.length > 0) {
                queryParams.put(key, String.join(",", values));
            }
        });
        request.attribute("_queryParams", queryParams);
        
        // Note: Request body will be read in afterAfter handler to avoid consuming stream early

        // Add request ID to response headers for client-side tracing
        response.header("X-Request-ID", requestId);

        return null;
    }
    
    /**
     * Sanitize request body to remove sensitive information
     */
    private static String sanitizeRequestBody(String body) {
        if (body == null || body.isEmpty()) {
            return body;
        }
        
        try {
            // Try to parse as JSON and sanitize sensitive fields
            @SuppressWarnings("unchecked")
            Map<String, Object> bodyMap = GsonUtils.getGson().fromJson(body, Map.class);
            if (bodyMap != null) {
                sanitizeMap(bodyMap);
                return GsonUtils.getGson().toJson(bodyMap);
            }
        } catch (Exception e) {
            // If not JSON, return as-is (will be stored as string)
        }
        
        return body;
    }
    
    /**
     * Recursively sanitize map to remove sensitive fields
     */
    private static void sanitizeMap(Map<String, Object> map) {
        if (map == null) {
            return;
        }
        
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            String key = entry.getKey().toLowerCase();
            if (key.contains("password") || key.contains("passphrase") || key.contains("token") || key.contains("secret") ||
                key.contains("apikey") || key.contains("api_key") || key.contains("auth")) {
                entry.setValue("***REDACTED***");
            } else if (entry.getValue() instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> nestedMap = (Map<String, Object>) entry.getValue();
                sanitizeMap(nestedMap);
            }
        }
    }

    private static volatile boolean afterAfterRegistered = false;
    private static final Object registrationLock = new Object();
    
    public static void registerAfterAfter() {
        // Prevent double registration with thread-safe check
        if (afterAfterRegistered) {
            return;
        }
        
        synchronized (registrationLock) {
            // Double-check after acquiring lock
            if (afterAfterRegistered) {
                Log.debug("RequestLoggingMiddleware.afterAfter already registered, skipping");
                return;
            }
            afterAfterRegistered = true;
            Log.debug("Registering RequestLoggingMiddleware.afterAfter handler");
        }
        
        Spark.afterAfter((request, response) -> {
            // Prevent duplicate logging by checking if we've already logged this request
            String requestId = request.attribute("_requestId") != null ? (String) request.attribute("_requestId") : "unknown";
            Boolean alreadyLogged = (Boolean) request.attribute("_afterAfterLogged");
            if (Boolean.TRUE.equals(alreadyLogged)) {
                return; // Already logged, skip
            }
            request.attribute("_afterAfterLogged", true);
            
            String auth = request.headers("Authorization");
            boolean authSuccess = auth != null && auth.equals(String.format("Bearer %s", Bot.config.getAPIBearer()));
            String params = request.queryMap().toMap().entrySet().stream()
                    .map(e -> e.getKey() + "=" + String.join(",", e.getValue()))
                    .collect(Collectors.joining(", "));
            long start = request.attribute("_startTime") != null ? (long) request.attribute("_startTime") : -1;
            long execTime = start != -1 ? (System.currentTimeMillis() - start) : -1;
            int status = response.status();

            // Check if this request was blocked by bot protection (skip metrics)
            boolean botProtectionBlocked = request.attribute("_botProtectionBlocked") != null && 
                                          (boolean) request.attribute("_botProtectionBlocked");

            // Record API metrics (but skip if blocked by bot protection)
            if (!botProtectionBlocked) {
                try {
                    String method = request.requestMethod();
                    String endpoint = request.pathInfo();
                    String normalizedEndpoint = normalizeEndpoint(endpoint);
                    long responseTime = execTime > 0 ? execTime : 0;

                    // Record request with normalized endpoint (aggregated metrics)
                    MetricsManager.apiRequest(method, normalizedEndpoint);

                    // Parse response body to extract envelope information
                    int code = status;
                    boolean success = status >= 200 && status < 400;
                    String errorCode = null;
                    String errorMessage = null;
                    String errorField = null;
                    
                    try {
                        String responseBody = response.body();
                        if (responseBody != null && !responseBody.isEmpty()) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> responseMap = GsonUtils.getGson().fromJson(responseBody, Map.class);
                            if (responseMap != null) {
                                // Check for success: false in envelope
                                if (responseMap.containsKey("success")) {
                                    Object successValue = responseMap.get("success");
                                    if (successValue instanceof Boolean) {
                                        success = (Boolean) successValue;
                                        if (!success) {
                                            code = 999; // Custom code for envelope errors
                                        }
                                    }
                                }
                                
                                // Extract error information from envelope
                                if (responseMap.containsKey("error")) {
                                    Object errorObj = responseMap.get("error");
                                    if (errorObj instanceof Map) {
                                        @SuppressWarnings("unchecked")
                                        Map<String, Object> errorMap = (Map<String, Object>) errorObj;
                                        errorCode = errorMap.containsKey("code") ? String.valueOf(errorMap.get("code")) : null;
                                        errorMessage = errorMap.containsKey("message") ? String.valueOf(errorMap.get("message")) : null;
                                        errorField = errorMap.containsKey("field") ? String.valueOf(errorMap.get("field")) : null;
                                    } else if (errorObj instanceof String) {
                                        errorMessage = (String) errorObj;
                                    }
                                }
                                // Also check for error field (alternative error format)
                                else if (responseMap.containsKey("error") && !(responseMap.get("error") instanceof Map)) {
                                    errorMessage = String.valueOf(responseMap.get("error"));
                                    code = 999;
                                }
                            }
                        }
                    } catch (Exception e) {
                        // If we can't parse the response body, use the original status code
                        // This handles cases where the response isn't JSON or parsing fails
                    }
                    
                    // Log errors for debugging (include IP for blocking bad actors)
                    if (status >= 400) {
                        String clientIp = ClientAddress.from(request);
                        Log.info("API Error: " + method + " " + endpoint + " -> " + status + " (tracked as " + code + ") from IP: " + clientIp);
                    }
                    
                    // Record aggregated metrics
                    MetricsManager.apiResponse(method, normalizedEndpoint, code, responseTime);
                    
                    // Read request body if configured (in afterAfter, body should be available)
                    String requestBody = null;
                    if (dev.coolbot.bot.db.dbutils.MetricsEventUtils.STORE_REQUEST_BODY &&
                        ("POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method))) {
                        try {
                            String body = request.body();
                            if (body != null && body.length() > 0) {
                                // Limit request body size (configurable) to prevent storage bloat
                                int maxSize = dev.coolbot.bot.db.dbutils.MetricsEventUtils.MAX_REQUEST_BODY_SIZE;
                                if (body.length() > maxSize) {
                                    body = body.substring(0, maxSize) + "... (truncated)";
                                }
                                requestBody = sanitizeRequestBody(body);
                            }
                        } catch (Exception e) {
                            // Ignore errors reading request body (might not be available)
                            Log.debug("Failed to read request body in afterAfter: " + e.getMessage());
                        }
                    }
                    
                    // Create and store request event
                    RequestEvent requestEvent = new RequestEvent(method, endpoint, normalizedEndpoint);
                    // Use requestId as the event ID for correlation
                    requestEvent.setEventId(requestId);
                    requestEvent.snowflakeID = requestId; // Also set snowflakeID for DB storage
                    @SuppressWarnings("unchecked")
                    Map<String, String> queryParams = (Map<String, String>) request.attribute("_queryParams");
                    requestEvent.setQueryParams(queryParams);
                    requestEvent.setRequestBody(requestBody);
                    requestEvent.setResponseCode(status);
                    requestEvent.setResponseStatus(String.valueOf(status));
                    requestEvent.setSuccess(success);
                    requestEvent.setErrorCode(errorCode);
                    requestEvent.setErrorMessage(errorMessage);
                    requestEvent.setErrorField(errorField);
                    requestEvent.setExecutionTimeMs(responseTime);
                    requestEvent.setIp(ClientAddress.from(request));
                    requestEvent.setUserAgent(request.headers("User-Agent"));
                    
                    String userId = (String) request.attribute("_userId");
                    requestEvent.setUserId(userId);
                    
                    // Add useful metadata (only non-null values will be stored)
                    if (request.contentLength() > 0) {
                        requestEvent.addMetadata("requestSize", request.contentLength());
                    }
                    if (response.body() != null) {
                        requestEvent.addMetadata("responseSize", response.body().length());
                    }
                    if (request.contentType() != null) {
                        requestEvent.addMetadata("contentType", request.contentType());
                    }
                    String acceptHeader = request.headers("Accept");
                    if (acceptHeader != null && !acceptHeader.isEmpty()) {
                        requestEvent.addMetadata("acceptHeader", acceptHeader);
                    }
                    String referer = request.headers("Referer");
                    if (referer != null && !referer.isEmpty()) {
                        requestEvent.addMetadata("referer", referer);
                    }
                    String origin = request.headers("Origin");
                    if (origin != null && !origin.isEmpty()) {
                        requestEvent.addMetadata("origin", origin);
                    }
                    if (request.host() != null) {
                        requestEvent.addMetadata("host", request.host());
                    }
                    if (request.protocol() != null) {
                        requestEvent.addMetadata("protocol", request.protocol());
                    }
                    if (request.scheme() != null) {
                        requestEvent.addMetadata("scheme", request.scheme());
                    }
                    if (authSuccess) {
                        requestEvent.addMetadata("authMethod", "Bearer");
                    }
                    
                    // Store request event
                    MetricsManager.storeRequestEvent(requestEvent);

                } catch (Exception e) {
                    Log.error("Failed to record API metrics: " + e.getMessage());
                }
            }

            String normalizedEndpoint = normalizeEndpoint(request.pathInfo());
            Log.format(LogLevel.API, String.format("[%s] %s %s (%s) from %s | Auth: %s | Params: %s | Status: %d | Time: %dms",
                    requestId,
                    request.requestMethod(),
                    request.pathInfo(),
                    normalizedEndpoint,
                    ClientAddress.from(request),
                    authSuccess ? "SUCCESS" : "FAILURE",
                    params.isEmpty() ? "(none)" : params,
                    status,
                    execTime));
        });
    }
}
