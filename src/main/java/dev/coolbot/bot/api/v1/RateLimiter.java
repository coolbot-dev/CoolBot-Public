package dev.coolbot.bot.api.v1;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Simple in-memory rate limiter for API requests
 * Tracks requests per IP address and user
 */
public class RateLimiter {
    private static final Map<String, UserRateLimit> userLimits = new ConcurrentHashMap<>();
    private static final Map<String, IPRateLimit> ipLimits = new ConcurrentHashMap<>();

    // Rate limits per minute
    private static final int USER_REQUESTS_PER_MINUTE = 1200;
    private static final int IP_REQUESTS_PER_MINUTE = 3000;
    private static final long WINDOW_SIZE_MS = 60 * 1000; // 1 minute

    /**
     * Check if a user request should be allowed
     */
    public static boolean allowUserRequest(String userId) {
        if (userId == null || userId.isEmpty()) {
            return true; // Allow requests without user context
        }

        UserRateLimit limit = userLimits.computeIfAbsent(userId, k -> new UserRateLimit());
        return limit.allow();
    }

    /**
     * Check if an IP request should be allowed
     */
    public static boolean allowIPRequest(String ipAddress) {
        if (ipAddress == null || ipAddress.isEmpty()) {
            return true; // Allow requests without IP
        }

        IPRateLimit limit = ipLimits.computeIfAbsent(ipAddress, k -> new IPRateLimit());
        return limit.allow();
    }

    /**
     * Check both user and IP rate limits
     */
    public static RateLimitResult checkRateLimits(String userId, String ipAddress) {
        boolean userAllowed = allowUserRequest(userId);
        boolean ipAllowed = allowIPRequest(ipAddress);

        if (!userAllowed && !ipAllowed) {
            return RateLimitResult.BOTH_EXCEEDED;
        } else if (!userAllowed) {
            return RateLimitResult.USER_EXCEEDED;
        } else if (!ipAllowed) {
            return RateLimitResult.IP_EXCEEDED;
        }

        return RateLimitResult.ALLOWED;
    }

    /**
     * Get rate limit status for monitoring
     */
    public static Map<String, Object> getRateLimitStats() {
        Map<String, Object> stats = new ConcurrentHashMap<>();
        stats.put("activeUsers", userLimits.size());
        stats.put("activeIPs", ipLimits.size());
        stats.put("userLimitPerMinute", USER_REQUESTS_PER_MINUTE);
        stats.put("ipLimitPerMinute", IP_REQUESTS_PER_MINUTE);
        return stats;
    }

    /**
     * Clean up old entries periodically
     */
    public static void cleanup() {
        long now = System.currentTimeMillis();
        userLimits.entrySet().removeIf(entry -> now - entry.getValue().windowStart > WINDOW_SIZE_MS * 2);
        ipLimits.entrySet().removeIf(entry -> now - entry.getValue().windowStart > WINDOW_SIZE_MS * 2);
    }

    public enum RateLimitResult {
        ALLOWED,
        USER_EXCEEDED,
        IP_EXCEEDED,
        BOTH_EXCEEDED
    }

    private static class UserRateLimit {
        private final AtomicLong requestCount = new AtomicLong(0);
        private volatile long windowStart = System.currentTimeMillis();

        public boolean allow() {
            long now = System.currentTimeMillis();

            // Reset window if expired
            if (now - windowStart >= WINDOW_SIZE_MS) {
                synchronized (this) {
                    if (now - windowStart >= WINDOW_SIZE_MS) {
                        requestCount.set(0);
                        windowStart = now;
                    }
                }
            }

            // Check if under limit
            return requestCount.incrementAndGet() <= USER_REQUESTS_PER_MINUTE;
        }
    }

    private static class IPRateLimit {
        private final AtomicLong requestCount = new AtomicLong(0);
        private volatile long windowStart = System.currentTimeMillis();

        public boolean allow() {
            long now = System.currentTimeMillis();

            // Reset window if expired
            if (now - windowStart >= WINDOW_SIZE_MS) {
                synchronized (this) {
                    if (now - windowStart >= WINDOW_SIZE_MS) {
                        requestCount.set(0);
                        windowStart = now;
                    }
                }
            }

            // Check if under limit
            return requestCount.incrementAndGet() <= IP_REQUESTS_PER_MINUTE;
        }
    }
}
