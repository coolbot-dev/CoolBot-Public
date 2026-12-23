package dev.coolbot.bot.managers.guild.guildsync;

import java.util.HashMap;
import java.util.Map;

public class GuildSyncConfig {

    public Map<String, String> channelsSyncFrom;
    public Map<String, String> enabledSyncChannels;
    public Map<String, String> whereToSyncChannels;

    public GuildSyncConfig() {
        this.channelsSyncFrom = new HashMap<>();
        this.enabledSyncChannels = new HashMap<>();
        this.whereToSyncChannels = new HashMap<>();
    }

    public boolean isEnabled() {
        return !channelsSyncFrom.isEmpty() || !enabledSyncChannels.isEmpty();
    }

}
