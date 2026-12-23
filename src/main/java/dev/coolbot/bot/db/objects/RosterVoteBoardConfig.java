package dev.coolbot.bot.db.objects;

/**
 * Per-guild persistent roster vote board link.
 * Collection: roster_vote_board_config.
 */
public class RosterVoteBoardConfig extends DBObject {

    private String guildId;
    private String channelId;
    private String messageId;
    private long updatedAtMs;

    public RosterVoteBoardConfig(String guildId) {
        super(guildId);
        this.guildId = guildId;
    }

    public String getGuildId() {
        return guildId;
    }

    public void setGuildId(String guildId) {
        this.guildId = guildId;
        setSnowflakeID(guildId);
    }

    public String getChannelId() {
        return channelId;
    }

    public void setChannelId(String channelId) {
        this.channelId = channelId;
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public long getUpdatedAtMs() {
        return updatedAtMs;
    }

    public void setUpdatedAtMs(long updatedAtMs) {
        this.updatedAtMs = updatedAtMs;
    }
}
