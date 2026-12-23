package dev.coolbot.bot.db.objects;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class RosterTimelineEntry extends DBObject {
    private String guildId;
    private String rosterId;
    private String entryType;
    private String label;
    private String body;
    private String authorId;
    private long eventAt;
    private long createdAt;
    private Map<String, Object> metadata;

    public RosterTimelineEntry() {
        super(newSnowflakeId());
        long now = System.currentTimeMillis();
        this.eventAt = now;
        this.createdAt = now;
        this.metadata = new HashMap<>();
        this.entryType = "note";
    }

    public RosterTimelineEntry(
            String snowflakeId,
            String guildId,
            String rosterId,
            String entryType,
            String label,
            String body,
            String authorId,
            long eventAt
    ) {
        super(snowflakeId == null || snowflakeId.isBlank() ? newSnowflakeId() : snowflakeId);
        this.guildId = guildId;
        this.rosterId = rosterId;
        this.entryType = entryType == null ? "note" : entryType;
        this.label = label;
        this.body = body;
        this.authorId = authorId;
        long now = System.currentTimeMillis();
        this.eventAt = eventAt > 0 ? eventAt : now;
        this.createdAt = now;
        this.metadata = new HashMap<>();
    }

    private static String newSnowflakeId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    public String getGuildId() {
        return guildId;
    }

    public void setGuildId(String guildId) {
        this.guildId = guildId;
    }

    public String getRosterId() {
        return rosterId;
    }

    public void setRosterId(String rosterId) {
        this.rosterId = rosterId;
    }

    public String getEntryType() {
        return entryType;
    }

    public void setEntryType(String entryType) {
        this.entryType = entryType;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public String getAuthorId() {
        return authorId;
    }

    public void setAuthorId(String authorId) {
        this.authorId = authorId;
    }

    public long getEventAt() {
        return eventAt;
    }

    public void setEventAt(long eventAt) {
        this.eventAt = eventAt;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public Map<String, Object> getMetadata() {
        if (metadata == null) {
            metadata = new HashMap<>();
        }
        return metadata;
    }

    public void setMetadata(Map<String, Object> metadata) {
        this.metadata = metadata == null ? new HashMap<>() : metadata;
    }

    @Override
    public int getCurrentVersion() {
        return 1;
    }
}
