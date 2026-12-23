package dev.coolbot.bot.db.objects.util;

import dev.coolbot.bot.db.objects.DBObject;
import java.util.Date;
import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * MongoDB-backed counter metric
 */
public class MetricsCounter extends DBObject {
    private String metricName;
    private Map<String, String> tags;
    private long value;
    private long createdAt;

    public MetricsCounter(String metricName, Map<String, String> tags) {
        super(generateId(metricName, tags));
        this.metricName = metricName;
        this.tags = tags != null ? new HashMap<>(tags) : new HashMap<>();
        this.value = 0;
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

    public void increment() {
        this.value++;
        // Note: lastUpdated will be set automatically by DBUtils when updateSelf() is called
    }

    public void increment(long amount) {
        this.value += amount;
        // Note: lastUpdated will be set automatically by DBUtils when updateSelf() is called
    }

    public void setValue(long value) {
        this.value = value;
        // Note: lastUpdated will be set automatically by DBUtils when updateSelf() is called
    }

    // Getters
    public String getMetricName() { return metricName; }
    public Map<String, String> getTags() { return tags; }
    public long getValue() { return value; }
    public long getCreatedAt() { return createdAt; }

    // Setters
    public void setMetricName(String metricName) { this.metricName = metricName; }
    public void setTags(Map<String, String> tags) { this.tags = tags; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
}
