package dev.coolbot.bot.services.guildtransfer;

import net.dv8tion.jda.api.entities.Guild;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Per-export context: guild id, Discord channel ids, and roster ids for derived filters.
 */
public final class GuildExportContext {

    private final String guildId;
    private final Guild guild;
    private final Set<String> channelIds;
    private final Set<String> rosterIds;
    private final Set<String> workflowIds;

    public GuildExportContext(String guildId, Guild guild, Set<String> channelIds, Set<String> rosterIds, Set<String> workflowIds) {
        this.guildId = guildId;
        this.guild = guild;
        this.channelIds = channelIds == null ? Set.of() : Collections.unmodifiableSet(new HashSet<>(channelIds));
        this.rosterIds = rosterIds == null ? Set.of() : Collections.unmodifiableSet(new HashSet<>(rosterIds));
        this.workflowIds = workflowIds == null ? Set.of() : Collections.unmodifiableSet(new HashSet<>(workflowIds));
    }

    public String guildId() {
        return guildId;
    }

    public Guild guild() {
        return guild;
    }

    public Set<String> channelIds() {
        return channelIds;
    }

    public Set<String> rosterIds() {
        return rosterIds;
    }

    public Set<String> workflowIds() {
        return workflowIds;
    }
}
