package dev.coolbot.bot.db.objects;

/**
 * Slot-based roster vote record: one per (guildId, slotId, userId).
 * Collection: roster_votes.
 */
public class RosterVote extends DBObject {

    private String guildId;
    private String userId;   // Discord ID
    private String templateId;
    private String timeslotId;
    private String slotId;
    private long updatedAt;

    public RosterVote(String guildId, String userId) {
        super(guildId + "_" + userId);
        this.guildId = guildId;
        this.userId = userId;
    }

    /** For slot-based vote: snowflakeID = guildId + "_slot_" + slotId + "_" + userId */
    public static String slotVoteId(String guildId, String slotId, String userId) {
        return guildId + "_slot_" + slotId + "_" + userId;
    }

    public String getSlotId() {
        return slotId;
    }

    public void setSlotId(String slotId) {
        this.slotId = slotId;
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

    public String getTemplateId() {
        return templateId;
    }

    public void setTemplateId(String templateId) {
        this.templateId = templateId;
    }

    public String getTimeslotId() {
        return timeslotId;
    }

    public void setTimeslotId(String timeslotId) {
        this.timeslotId = timeslotId;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }
}
