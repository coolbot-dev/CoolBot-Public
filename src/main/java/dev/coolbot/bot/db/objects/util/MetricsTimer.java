package dev.coolbot.bot.db.objects.util;

import dev.coolbot.bot.db.objects.DBObject;
import java.util.Map;
import java.util.HashMap;
import java.util.List;
import java.util.ArrayList;

/**
 * MongoDB-backed timer metric for storing timing data
 */
public class MetricsTimer extends DBObject {
    private String metricName;
    private Map<String, String> tags;
    private long count;
    private long totalTimeMs;
    private long minTimeMs;
    private long maxTimeMs;
    private double averageTimeMs;
    private List<Long> recentSamples; // Keep last 100 samples for percentile calculations
    private long createdAt;

    public MetricsTimer(String metricName, Map<String, String> tags) {
        super(generateId(metricName, tags));
        this.metricName = metricName;
        this.tags = tags != null ? new HashMap<>(tags) : new HashMap<>();
        this.count = 0;
        this.totalTimeMs = 0;
        this.minTimeMs = Long.MAX_VALUE;
        this.maxTimeMs = 0;
        this.averageTimeMs = 0.0;
        this.recentSamples = new ArrayList<>();
        this.createdAt = System.currentTimeMillis();
        // Note: lastUpdated will be set automatically by DBUtils when saved
    }

    private static String generateId(String metricName, Map<String, String> tags) {
        StringBuilder id = new StringBuilder(metricName);
        if (tags != null && !tags.isEmpty()) {
            tags.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> id.append(":").append(entry.getKey()).append("=").append(entry.getValue()));
        }
        return id.toString();
    }

    public void record(long durationMs) {
        this.count++;
        this.totalTimeMs += durationMs;
        // Note: lastUpdated will be set automatically by DBUtils when updateSelf() is called

        // Update min/max
        if (durationMs < this.minTimeMs) {
            this.minTimeMs = durationMs;
        }
        if (durationMs > this.maxTimeMs) {
            this.maxTimeMs = durationMs;
        }

        // Update average
        this.averageTimeMs = (double) this.totalTimeMs / this.count;

        // Keep recent samples for percentiles (limit to last 100)
        this.recentSamples.add(durationMs);
        if (this.recentSamples.size() > 100) {
            this.recentSamples.remove(0);
        }
    }

    public double getPercentile(double percentile) {
        if (recentSamples.isEmpty()) return 0.0;

        List<Long> sorted = new ArrayList<>(recentSamples);
        sorted.sort(Long::compareTo);

        int index = (int) Math.ceil(percentile / 100.0 * sorted.size()) - 1;
        if (index < 0) index = 0;
        if (index >= sorted.size()) index = sorted.size() - 1;

        return sorted.get(index).doubleValue();
    }

    // Getters
    public String getMetricName() { return metricName; }
    public Map<String, String> getTags() { return tags; }
    public long getCount() { return count; }
    public long getTotalTimeMs() { return totalTimeMs; }
    public long getMinTimeMs() { return minTimeMs == Long.MAX_VALUE ? 0 : minTimeMs; }
    public long getMaxTimeMs() { return maxTimeMs; }
    public double getAverageTimeMs() { return averageTimeMs; }
    public List<Long> getRecentSamples() { return recentSamples; }
    public long getCreatedAt() { return createdAt; }

    // Setters
    public void setMetricName(String metricName) { this.metricName = metricName; }
    public void setTags(Map<String, String> tags) { this.tags = tags; }
    public void setCount(long count) { this.count = count; }
    public void setTotalTimeMs(long totalTimeMs) { this.totalTimeMs = totalTimeMs; }
    public void setMinTimeMs(long minTimeMs) { this.minTimeMs = minTimeMs; }
    public void setMaxTimeMs(long maxTimeMs) { this.maxTimeMs = maxTimeMs; }
    public void setAverageTimeMs(double averageTimeMs) { this.averageTimeMs = averageTimeMs; }
    public void setRecentSamples(List<Long> recentSamples) { this.recentSamples = recentSamples; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
}
