package dev.coolbot.bot.db.objects;

import java.util.List;
import java.util.UUID;

public class RosterChangelog extends DBObject {
    private String rosterId;
    private String editorId;
    private long timestamp;
    private List<FieldChange> changes;

    public static class FieldChange {
        private String fieldName;
        private String oldValue;
        private String newValue;

        public FieldChange(String fieldName, String oldValue, String newValue) {
            this.fieldName = fieldName;
            this.oldValue = oldValue;
            this.newValue = newValue;
        }

        public String getFieldName() {
            return fieldName;
        }

        public void setFieldName(String fieldName) {
            this.fieldName = fieldName;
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

    public RosterChangelog(String rosterId, String editorId, List<FieldChange> changes) {
        super(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.rosterId = rosterId;
        this.editorId = editorId;
        this.changes = changes;
        this.timestamp = System.currentTimeMillis();
    }

    public String getRosterId() {
        return rosterId;
    }

    public void setRosterId(String rosterId) {
        this.rosterId = rosterId;
    }

    public String getEditorId() {
        return editorId;
    }

    public void setEditorId(String editorId) {
        this.editorId = editorId;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public List<FieldChange> getChanges() {
        return changes;
    }

    public void setChanges(List<FieldChange> changes) {
        this.changes = changes;
    }
}

