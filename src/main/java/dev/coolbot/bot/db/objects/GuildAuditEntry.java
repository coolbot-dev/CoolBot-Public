package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class GuildAuditEntry extends DBObject {
    private String guildId;
    private String entityType;
    private String entityId;
    private String entityLabel;
    private String action;
    private String actorUserId;
    private String actorKind;
    private String source;
    private List<Change> changes;
    private Map<String, Object> metadata;
    private long createdAt;

    public static class Change {
        private String field;
        private String oldValue;
        private String newValue;

        public Change() {
        }

        public Change(String field, String oldValue, String newValue) {
            this.field = field;
            this.oldValue = oldValue;
            this.newValue = newValue;
        }

        public String getField() {
            return field;
        }

        public void setField(String field) {
            this.field = field;
        }

        public String getOldValue() {
            return oldValue;
        }

        public void setOldValue(String oldValue) {
            this.oldValue = oldValue;
        }

        public String getNewValue() {
            return newValue;
        }

        public void setNewValue(String newValue) {
            this.newValue = newValue;
        }
    }

    public GuildAuditEntry() {
        super(UUID.randomUUID().toString().replace("-", ""));
        this.changes = new ArrayList<>();
        this.metadata = new LinkedHashMap<>();
        this.createdAt = System.currentTimeMillis();
    }

    public String getGuildId() {
        return guildId;
    }

    public GuildAuditEntry setGuildId(String guildId) {
        this.guildId = guildId;
        return this;
    }

    public String getEntityType() {
        return entityType;
    }

    public GuildAuditEntry setEntityType(String entityType) {
        this.entityType = entityType;
        return this;
    }

    public String getEntityId() {
        return entityId;
    }

    public GuildAuditEntry setEntityId(String entityId) {
        this.entityId = entityId;
        return this;
    }

    public String getEntityLabel() {
        return entityLabel;
    }

    public GuildAuditEntry setEntityLabel(String entityLabel) {
        this.entityLabel = entityLabel;
        return this;
    }

    public String getAction() {
        return action;
    }

    public GuildAuditEntry setAction(String action) {
        this.action = action;
        return this;
    }

    public String getActorUserId() {
        return actorUserId;
    }

    public GuildAuditEntry setActorUserId(String actorUserId) {
        this.actorUserId = actorUserId;
        return this;
    }

    public String getActorKind() {
        return actorKind;
    }

    public GuildAuditEntry setActorKind(String actorKind) {
        this.actorKind = actorKind;
        return this;
    }

    public String getSource() {
        return source;
    }

    public GuildAuditEntry setSource(String source) {
        this.source = source;
        return this;
    }

    public List<Change> getChanges() {
        if (changes == null) {
            changes = new ArrayList<>();
        }
        return changes;
    }

    public GuildAuditEntry setChanges(List<Change> changes) {
        this.changes = changes != null ? new ArrayList<>(changes) : new ArrayList<>();
        return this;
    }

    public Map<String, Object> getMetadata() {
        if (metadata == null) {
            metadata = new LinkedHashMap<>();
        }
        return metadata;
    }

    public GuildAuditEntry setMetadata(Map<String, Object> metadata) {
        this.metadata = metadata != null ? new LinkedHashMap<>(metadata) : new LinkedHashMap<>();
        return this;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public GuildAuditEntry setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
        return this;
    }
}
