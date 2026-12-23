package dev.coolbot.bot.db.objects;

public class VoiceTimelineTag extends DBObject {
    private String guildId;
    private String timelineId;
    private String channelId;
    private String label;
    private String tagType;
    private String note;
    private String createdByUserId;
    private long createdAt;

    public VoiceTimelineTag() {
        super(null);
        this.createdAt = System.currentTimeMillis();
    }

    public VoiceTimelineTag(String id, String guildId, String timelineId, String channelId, String label, String tagType, String note, String createdByUserId) {
        super(id);
        this.guildId = guildId;
        this.timelineId = timelineId;
        this.channelId = channelId;
        this.label = label;
        this.tagType = tagType;
        this.note = note;
        this.createdByUserId = createdByUserId;
        this.createdAt = System.currentTimeMillis();
    }

    public String getGuildId() {
        return guildId;
    }

    public void setGuildId(String guildId) {
        this.guildId = guildId;
    }

    public String getTimelineId() {
        return timelineId;
    }

    public void setTimelineId(String timelineId) {
        this.timelineId = timelineId;
    }

    public String getChannelId() {
        return channelId;
    }

    public void setChannelId(String channelId) {
        this.channelId = channelId;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getTagType() {
        return tagType;
    }

    public void setTagType(String tagType) {
        this.tagType = tagType;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public String getCreatedByUserId() {
        return createdByUserId;
    }

    public void setCreatedByUserId(String createdByUserId) {
        this.createdByUserId = createdByUserId;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    @Override
    public int getCurrentVersion() {
        return 1;
    }
}