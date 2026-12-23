package dev.coolbot.bot.api.v1.middleware;

import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.utils.Log;
import spark.Request;
import spark.Response;

/**
 * Rate limiting middleware to prevent abuse.
 * Uses RateLimiter via reflection so deployment works even if RateLimiter.class is missing from the JAR (e.g. older build).
 */
public class RateLimitMiddleware implements Middleware {
    private static final Object RATE_LIMIT_ALLOWED;
    private static final boolean RATE_LIMITER_AVAILABLE;

    static {
        Object allowed = null;
        boolean available = false;
        try {
            Class<?> rateLimiter = Class.forName("dev.coolbot.bot.api.v1.RateLimiter");
            java.lang.reflect.Method check = rateLimiter.getMethod("checkRateLimits", String.class, String.class);
            for (Object c : check.getReturnType().getEnumConstants()) {
                if ("ALLOWED".equals(c.toString())) {
                    allowed = c;
                    break;
                }
            }
            if (allowed == null) allowed = check.getReturnType().getEnumConstants()[0];
            available = true;
        } catch (Throwable t) {
            Log.warn("RateLimiter not available, rate limiting disabled: " + t.getMessage());
        }
        RATE_LIMIT_ALLOWED = allowed;
        RATE_LIMITER_AVAILABLE = available;
    }

    private static Object checkRateLimits(String userId, String ipAddress) {
        if (!RATE_LIMITER_AVAILABLE) return null;
        try {
            Class<?> rateLimiter = Class.forName("dev.coolbot.bot.api.v1.RateLimiter");
            java.lang.reflect.Method check = rateLimiter.getMethod("checkRateLimits", String.class, String.class);
            return check.invoke(null, userId, ipAddress);
        } catch (Throwable t) {
            Log.warn("Rate limit check failed: " + t.getMessage());
            return RATE_LIMIT_ALLOWED; // allow on reflection failure
        }
    }

    private static boolean isHealthEndpoint(Request request) {
        if (request == null) return false;
        String path = request.pathInfo();
        String uri = request.uri();
        if (path != null && ("/api/v1/health".equals(path) || "/api/health".equals(path) || "/health".equals(path))) {
            return true;
        }
        return uri != null && ("/api/v1/health".equals(uri) || "/api/health".equals(uri) || "/health".equals(uri));
    }

    @Override
    public Object handle(Request request, Response response) {
        // Health endpoints must never be rate limited (used by external monitors / k8s probes).
        if (isHealthEndpoint(request)) {
            return null;
        }
        if (!RATE_LIMITER_AVAILABLE) {
            return null; // allow request when RateLimiter class is missing
        }
        // Get user ID from JWT (set by JwtAuthMiddleware)
        String userId = (String) request.attribute("_userId");
        String ipAddress = ClientAddress.from(request);

        Object result = checkRateLimits(userId, ipAddress);
        if (result == null) return null;
        if (RATE_LIMIT_ALLOWED != null && result.equals(RATE_LIMIT_ALLOWED)) {
            return null;
        }

        String resultStr = result.toString();
        switch (resultStr) {
            case "ALLOWED":
                return null;

            case "USER_EXCEEDED":
                Log.warn(String.format("Rate limit exceeded for user %s from IP %s", userId, ipAddress));
                response.status(429);
                response.header("Retry-After", "60");
                return ApiResponse.error("RATE_LIMIT_EXCEEDED",
                    "Too many requests from this user. Please try again later.",
                    null, request.pathInfo());

            case "IP_EXCEEDED":
                Log.warn(String.format("Rate limit exceeded for IP %s (user: %s)", ipAddress, userId));
                response.status(429);
                response.header("Retry-After", "60");
                return ApiResponse.error("RATE_LIMIT_EXCEEDED",
                    "Too many requests from this IP address. Please try again later.",
                    null, request.pathInfo());

            case "BOTH_EXCEEDED":
                Log.warn(String.format("Rate limit exceeded for both user %s and IP %s", userId, ipAddress));
                response.status(429);
                response.header("Retry-After", "60");
                return ApiResponse.error("RATE_LIMIT_EXCEEDED",
                    "Too many requests. Please try again later.",
                    null, request.pathInfo());

            default:
                return null;
        }
    }
}
