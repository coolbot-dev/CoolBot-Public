package dev.coolbot.bot.db.objects.metrics;

import dev.coolbot.bot.db.objects.DBObject;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Base class for all metrics events
 */
public abstract class MetricsEvent extends DBObject {
    private String eventId;
    private String eventType;
    private long timestamp;
    private Map<String, Object> metadata;

    public MetricsEvent(String eventType) {
        super(UUID.randomUUID().toString());
        this.eventId = this.snowflakeID;
        this.eventType = eventType;
        this.timestamp = System.currentTimeMillis();
        this.metadata = new HashMap<>();
    }

    // Getters
    public String getEventId() {
        return eventId;
    }

    public String getEventType() {
        return eventType;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public Map<String, Object> getMetadata() {
        return metadata;
    }

    // Setters
    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public void setMetadata(Map<String, Object> metadata) {
        this.metadata = metadata != null ? new HashMap<>(metadata) : new HashMap<>();
    }

    public void addMetadata(String key, Object value) {
        if (this.metadata == null) {
            this.metadata = new HashMap<>();
        }
        // Only add non-null values to keep metadata clean
        if (value != null) {
            this.metadata.put(key, value);
        }
    }
}

