package dev.coolbot.bot.managers.guild.guildsync;

public class GuildSyncChannel {
    String snowflakeID;
    String guildID;

    public GuildSyncChannel(String snowflakeID, String guildID) {
        this.snowflakeID = snowflakeID;
        this.guildID = guildID;
    }

    public String toString() {
        return snowflakeID + " " + guildID;
    }
}
