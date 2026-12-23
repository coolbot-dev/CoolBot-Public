package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Monitors Discord API latency by tracking recent request response times.
 * Provides methods to detect elevated latency conditions.
 */
public class DiscordApiLatencyMonitor {
    
    // Store recent response times (sliding window)
    private static final ConcurrentLinkedQueue<Long> recentResponseTimes = new ConcurrentLinkedQueue<>();
    private static final int WINDOW_SIZE = 50; // Track last 50 requests
    private static final long LATENCY_THRESHOLD_MS = 1000; // 1 second - consider elevated (normal is usually < 500ms)
    private static final long HIGH_LATENCY_THRESHOLD_MS = 2000; // 2 seconds - high latency (Discord API issues)
    
    // Statistics
    private static final AtomicLong totalRequests = new AtomicLong(0);
    private static final AtomicLong timeoutCount = new AtomicLong(0);
    
    /**
     * Records a response time for a Discord API request
     * @param responseTimeMs The response time in milliseconds
     */
    public static void recordResponseTime(long responseTimeMs) {
        totalRequests.incrementAndGet();
        recentResponseTimes.offer(responseTimeMs);
        
        // Maintain window size
        while (recentResponseTimes.size() > WINDOW_SIZE) {
            recentResponseTimes.poll();
        }
        
        // Track timeouts
        if (responseTimeMs > 30000) { // 30 seconds is likely a timeout
            timeoutCount.incrementAndGet();
        }
    }
    
    /**
     * Records a timeout (no response received)
     */
    public static void recordTimeout() {
        timeoutCount.incrementAndGet();
        recordResponseTime(30000); // Record as 30s for statistical purposes
    }
    
    /**
     * Gets the average response time over the recent window
     * @return Average response time in milliseconds, or 0 if no data
     */
    public static double getAverageLatency() {
        List<Long> times = new ArrayList<>(recentResponseTimes);
        if (times.isEmpty()) {
            return 0;
        }
        return times.stream().mapToLong(Long::longValue).average().orElse(0);
    }
    
    /**
     * Gets the median response time over the recent window
     * @return Median response time in milliseconds, or 0 if no data
     */
    public static long getMedianLatency() {
        List<Long> times = new ArrayList<>(recentResponseTimes);
        if (times.isEmpty()) {
            return 0;
        }
        times.sort(Long::compareTo);
        int size = times.size();
        if (size % 2 == 0) {
            return (times.get(size / 2 - 1) + times.get(size / 2)) / 2;
        } else {
            return times.get(size / 2);
        }
    }
    
    /**
     * Gets the 95th percentile latency
     * @return 95th percentile latency in milliseconds
     */
    public static long get95thPercentileLatency() {
        List<Long> times = new ArrayList<>(recentResponseTimes);
        if (times.isEmpty()) {
            return 0;
        }
        times.sort(Long::compareTo);
        int index = (int) Math.ceil(0.95 * times.size()) - 1;
        return times.get(Math.max(0, Math.min(index, times.size() - 1)));
    }
    
    /**
     * Checks if Discord API latency is currently elevated
     * @return true if average latency exceeds threshold
     */
    public static boolean isLatencyElevated() {
        double avgLatency = getAverageLatency();
        return avgLatency > LATENCY_THRESHOLD_MS && recentResponseTimes.size() >= 10; // Need at least 10 samples
    }
    
    /**
     * Checks if Discord API latency is high
     * @return true if average latency exceeds high threshold
     */
    public static boolean isLatencyHigh() {
        double avgLatency = getAverageLatency();
        return avgLatency > HIGH_LATENCY_THRESHOLD_MS && recentResponseTimes.size() >= 5; // Need at least 5 samples
    }
    
    /**
     * Gets the timeout rate (percentage of requests that timed out)
     * @return Timeout rate as a percentage (0-100)
     */
    public static double getTimeoutRate() {
        long total = totalRequests.get();
        if (total == 0) {
            return 0;
        }
        return (timeoutCount.get() * 100.0) / total;
    }
    
    /**
     * Gets current latency statistics
     * @return Map with latency statistics
     */
    public static java.util.Map<String, Object> getLatencyStats() {
        java.util.Map<String, Object> stats = new java.util.HashMap<>();
        stats.put("averageLatencyMs", getAverageLatency());
        stats.put("medianLatencyMs", getMedianLatency());
        stats.put("p95LatencyMs", get95thPercentileLatency());
        stats.put("elevated", isLatencyElevated());
        stats.put("high", isLatencyHigh());
        stats.put("sampleSize", recentResponseTimes.size());
        stats.put("totalRequests", totalRequests.get());
        stats.put("timeoutCount", timeoutCount.get());
        stats.put("timeoutRate", getTimeoutRate());
        
        // Add gateway ping if available
        try {
            if (Bot.jda != null && Bot.jda.getStatus() == net.dv8tion.jda.api.JDA.Status.CONNECTED) {
                stats.put("gatewayPingMs", Bot.jda.getGatewayPing());
            }
        } catch (Exception e) {
            // Ignore errors getting gateway ping
        }
        
        return stats;
    }
    
    /**
     * Gets recommended retry delay based on current latency conditions
     * @param baseDelayMs Base delay in milliseconds
     * @return Recommended delay in milliseconds
     */
    public static long getRecommendedRetryDelay(long baseDelayMs) {
        if (isLatencyHigh()) {
            // High latency - use longer delays
            return baseDelayMs * 3;
        } else if (isLatencyElevated()) {
            // Elevated latency - use moderate delays
            return baseDelayMs * 2;
        }
        // Normal latency - use base delay
        return baseDelayMs;
    }
    
    /**
     * Resets all statistics (useful for testing)
     */
    public static void reset() {
        recentResponseTimes.clear();
        totalRequests.set(0);
        timeoutCount.set(0);
    }
}

