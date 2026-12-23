package dev.coolbot.bot.db.objects;

/**
 * RSI account link for a Discord user in a guild.
 * Keyed by snowflakeID = guildId + "_" + discordUserId (guild-scoped).
 */
public class RsiLink extends DBObject {

    private String discordUserId;
    private String guildId;
    private String rsiHandle;
    private long verifiedAt;
    /** Start of enlisted day (UTC) from RSI profile; 0 if unknown. */
    private long rsiEnlistedAt;
    private String code; // pending verification code

    public RsiLink(String snowflakeID) {
        super(snowflakeID);
    }

    public RsiLink(String snowflakeID, String discordUserId, String guildId) {
        super(snowflakeID);
        this.discordUserId = discordUserId;
        this.guildId = guildId;
    }

    public static String makeSnowflakeID(String guildId, String discordUserId) {
        return guildId + "_" + discordUserId;
    }

    /** Alias for makeSnowflakeID used by RsiLinkRepository. */
    public static String snowflakeIdFor(String guildId, String discordUserId) {
        return makeSnowflakeID(guildId, discordUserId);
    }

    public String getDiscordUserId() { return discordUserId; }
    public void setDiscordUserId(String discordUserId) { this.discordUserId = discordUserId; }

    public String getGuildId() { return guildId; }
    public void setGuildId(String guildId) { this.guildId = guildId; }

    public String getRsiHandle() { return rsiHandle; }
    public void setRsiHandle(String rsiHandle) { this.rsiHandle = rsiHandle; }

    public long getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(long verifiedAt) { this.verifiedAt = verifiedAt; }

    public long getRsiEnlistedAt() { return rsiEnlistedAt; }
    public void setRsiEnlistedAt(long rsiEnlistedAt) { this.rsiEnlistedAt = rsiEnlistedAt; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public boolean isVerified() {
        return rsiHandle != null && !rsiHandle.isEmpty() && verifiedAt > 0;
    }
}
