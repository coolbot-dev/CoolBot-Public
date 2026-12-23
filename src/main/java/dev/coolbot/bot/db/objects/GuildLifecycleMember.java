package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class GuildLifecycleMember extends DBObject {

    public enum LifecycleStage {
        NEW,
        PENDING_REVIEW,
        PROBATION,
        MEMBER,
        INACTIVE,
        REJECTED,
        ALUMNI;

        public static LifecycleStage parse(String raw, LifecycleStage fallback) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            try {
                return LifecycleStage.valueOf(raw.trim().toUpperCase());
            } catch (IllegalArgumentException ignored) {
                return fallback;
            }
        }

        public String getApiValue() {
            return name().toLowerCase();
        }
    }

    public static class HistoryEntry {
        private long at;
        private String fromStage;
        private String toStage;
        private String by;
        private String reason;
        private String ticketId;
        private String action;

        public HistoryEntry() {}

        public HistoryEntry(long at, LifecycleStage fromStage, LifecycleStage toStage, String by, String reason, String ticketId, String action) {
            this.at = at;
            this.fromStage = fromStage != null ? fromStage.getApiValue() : null;
            this.toStage = toStage != null ? toStage.getApiValue() : null;
            this.by = by;
            this.reason = reason;
            this.ticketId = ticketId;
            this.action = action;
        }

        public long getAt() {
            return at;
        }

        public void setAt(long at) {
            this.at = at;
        }

        public String getFromStage() {
            return fromStage;
        }

        public void setFromStage(String fromStage) {
            this.fromStage = fromStage;
        }

        public String getToStage() {
            return toStage;
        }

        public void setToStage(String toStage) {
            this.toStage = toStage;
        }

        public String getBy() {
            return by;
        }

        public void setBy(String by) {
            this.by = by;
        }

        public String getReason() {
            return reason;
        }

        public void setReason(String reason) {
            this.reason = reason;
        }

        public String getTicketId() {
            return ticketId;
        }

        public void setTicketId(String ticketId) {
            this.ticketId = ticketId;
        }

        public String getAction() {
            return action;
        }

        public void setAction(String action) {
            this.action = action;
        }
    }

    public static final int HISTORY_LIMIT = 50;
    public static final int STAFF_NOTES_LIMIT = 200;
    public static final int STAFF_NOTE_BODY_MAX = 4000;

    public static class StaffNote {
        private String id;
        private String body;
        private String authorUserId;
        private long createdAt;

        public StaffNote() {}

        public StaffNote(String id, String body, String authorUserId, long createdAt) {
            this.id = id;
            this.body = body;
            this.authorUserId = authorUserId;
            this.createdAt = createdAt;
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getBody() {
            return body;
        }

        public void setBody(String body) {
            this.body = body;
        }

        public String getAuthorUserId() {
            return authorUserId;
        }

        public void setAuthorUserId(String authorUserId) {
            this.authorUserId = authorUserId;
        }

        public long getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(long createdAt) {
            this.createdAt = createdAt;
        }
    }

    private String guildId;
    private String userId;
    private String stage;
    private String previousActiveStage;
    private long enteredStageAt;
    private String currentTicketId;
    private List<String> blockers = new ArrayList<>();
    private boolean automationPaused;
    private boolean protectedFromInactivity;
    private List<HistoryEntry> history = new ArrayList<>();
    private String activityProfileId;
    private Long lastReviewAt;
    /** Stage ids for which a track application was approved (e.g. "staff"). Used for role rules that require "approved for track X". */
    private List<String> approvedTrackStageIds = new ArrayList<>();
    private List<StaffNote> staffNotes = new ArrayList<>();

    public GuildLifecycleMember(String guildId, String userId) {
        super(snowflakeIdFor(guildId, userId));
        this.guildId = guildId;
        this.userId = userId;
        this.stage = LifecycleStage.MEMBER.getApiValue();
        this.previousActiveStage = LifecycleStage.MEMBER.getApiValue();
        this.enteredStageAt = System.currentTimeMillis();
        this.activityProfileId = guildId + ":" + userId;
    }

    public static String snowflakeIdFor(String guildId, String userId) {
        return guildId + ":" + userId;
    }

    public String getGuildId() {
        return guildId;
    }

    public void setGuildId(String guildId) {
        this.guildId = guildId;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public LifecycleStage getStage() {
        return LifecycleStage.parse(stage, LifecycleStage.MEMBER);
    }

    /** Raw stage string (for transition checks and custom slugs). Use getStage() for enum. */
    public String getStageValue() {
        return stage != null && !stage.isBlank() ? stage.trim().toLowerCase() : LifecycleStage.MEMBER.getApiValue();
    }

    public GuildLifecycleMember setStage(LifecycleStage stage) {
        this.stage = stage != null ? stage.getApiValue() : LifecycleStage.MEMBER.getApiValue();
        return this;
    }

    /** Sets the raw stage string (for migration when renaming slugs). Use getStage() for enum-based access. */
    public GuildLifecycleMember setStageValue(String stageValue) {
        this.stage = (stageValue != null && !stageValue.isBlank())
                ? stageValue.trim().toLowerCase()
                : LifecycleStage.MEMBER.getApiValue();
        return this;
    }

    public LifecycleStage getPreviousActiveStage() {
        return LifecycleStage.parse(previousActiveStage, LifecycleStage.MEMBER);
    }

    public GuildLifecycleMember setPreviousActiveStage(LifecycleStage previousActiveStage) {
        this.previousActiveStage = previousActiveStage != null
                ? previousActiveStage.getApiValue()
                : LifecycleStage.MEMBER.getApiValue();
        return this;
    }

    public long getEnteredStageAt() {
        return enteredStageAt;
    }

    public GuildLifecycleMember setEnteredStageAt(long enteredStageAt) {
        this.enteredStageAt = enteredStageAt;
        return this;
    }

    public String getCurrentTicketId() {
        return currentTicketId;
    }

    public GuildLifecycleMember setCurrentTicketId(String currentTicketId) {
        this.currentTicketId = currentTicketId;
        return this;
    }

    public List<String> getBlockers() {
        if (blockers == null) {
            blockers = new ArrayList<>();
        }
        return blockers;
    }

    public GuildLifecycleMember setBlockers(List<String> blockers) {
        Set<String> unique = new LinkedHashSet<>();
        if (blockers != null) {
            for (String blocker : blockers) {
                if (blocker != null && !blocker.isBlank()) {
                    unique.add(blocker.trim());
                }
            }
        }
        this.blockers = new ArrayList<>(unique);
        return this;
    }

    public GuildLifecycleMember addBlocker(String blocker) {
        List<String> current = new ArrayList<>(getBlockers());
        current.add(blocker);
        return setBlockers(current);
    }

    public GuildLifecycleMember removeBlocker(String blocker) {
        if (blocker == null || blocker.isBlank()) {
            return this;
        }
        List<String> current = new ArrayList<>(getBlockers());
        current.removeIf(existing -> blocker.equalsIgnoreCase(existing));
        return setBlockers(current);
    }

    public boolean isAutomationPaused() {
        return automationPaused;
    }

    public GuildLifecycleMember setAutomationPaused(boolean automationPaused) {
        this.automationPaused = automationPaused;
        return this;
    }

    public boolean isProtectedFromInactivity() {
        return protectedFromInactivity;
    }

    public GuildLifecycleMember setProtectedFromInactivity(boolean protectedFromInactivity) {
        this.protectedFromInactivity = protectedFromInactivity;
        return this;
    }

    public List<HistoryEntry> getHistory() {
        if (history == null) {
            history = new ArrayList<>();
        }
        return history;
    }

    public GuildLifecycleMember setHistory(List<HistoryEntry> history) {
        this.history = history != null ? new ArrayList<>(history) : new ArrayList<>();
        trimHistory();
        return this;
    }

    public GuildLifecycleMember addHistoryEntry(HistoryEntry entry) {
        if (entry == null) {
            return this;
        }
        getHistory().add(entry);
        trimHistory();
        return this;
    }

    private void trimHistory() {
        if (history == null) {
            history = new ArrayList<>();
            return;
        }
        while (history.size() > HISTORY_LIMIT) {
            history.remove(0);
        }
    }

    public String getActivityProfileId() {
        return activityProfileId;
    }

    public GuildLifecycleMember setActivityProfileId(String activityProfileId) {
        this.activityProfileId = activityProfileId;
        return this;
    }

    public Long getLastReviewAt() {
        return lastReviewAt;
    }

    public GuildLifecycleMember setLastReviewAt(Long lastReviewAt) {
        this.lastReviewAt = lastReviewAt;
        return this;
    }

    public List<String> getApprovedTrackStageIds() {
        if (approvedTrackStageIds == null) approvedTrackStageIds = new ArrayList<>();
        return approvedTrackStageIds;
    }

    public GuildLifecycleMember setApprovedTrackStageIds(List<String> approvedTrackStageIds) {
        this.approvedTrackStageIds = approvedTrackStageIds != null ? new ArrayList<>(approvedTrackStageIds) : new ArrayList<>();
        return this;
    }

    public GuildLifecycleMember addApprovedTrackStageId(String stageId) {
        if (stageId == null || stageId.isBlank()) return this;
        String normalized = stageId.trim().toLowerCase();
        List<String> list = new ArrayList<>(getApprovedTrackStageIds());
        if (!list.contains(normalized)) list.add(normalized);
        return setApprovedTrackStageIds(list);
    }

    public List<StaffNote> getStaffNotes() {
        if (staffNotes == null) {
            staffNotes = new ArrayList<>();
        }
        return staffNotes;
    }

    public GuildLifecycleMember setStaffNotes(List<StaffNote> staffNotes) {
        this.staffNotes = staffNotes != null ? new ArrayList<>(staffNotes) : new ArrayList<>();
        trimStaffNotes();
        return this;
    }

    public GuildLifecycleMember addStaffNote(StaffNote note) {
        if (note == null) {
            return this;
        }
        getStaffNotes().add(note);
        trimStaffNotes();
        return this;
    }

    public boolean removeStaffNoteById(String noteId) {
        if (noteId == null || noteId.isBlank()) {
            return false;
        }
        Iterator<StaffNote> it = getStaffNotes().iterator();
        while (it.hasNext()) {
            StaffNote n = it.next();
            if (n != null && noteId.equals(n.getId())) {
                it.remove();
                return true;
            }
        }
        return false;
    }

    private void trimStaffNotes() {
        if (staffNotes == null) {
            staffNotes = new ArrayList<>();
            return;
        }
        while (staffNotes.size() > STAFF_NOTES_LIMIT) {
            staffNotes.remove(0);
        }
    }
}
