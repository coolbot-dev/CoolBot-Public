package dev.coolbot.bot.managers;

import dev.coolbot.bot.Bot;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.MessageEmbed;

/**
 * Routes embeds to this guild's {@link DebouncedChannelEmbedBatcher} on {@link Bot#guildManagers},
 * or sends a single embed immediately when no manager is registered yet (startup race).
 */
public final class GuildDebouncedEmbeds {

    private GuildDebouncedEmbeds() {
    }

    /**
     * Queue one embed for debounced delivery to {@code channelId}.
     */
    public static void enqueue(Guild guild, String channelId, MessageEmbed embed) {
        if (guild == null || channelId == null || channelId.isBlank() || embed == null) {
            return;
        }

        GuildManager manager = Bot.guildManagers != null ? Bot.guildManagers.get(guild.getId()) : null;
        if (manager != null) {
            manager.getDebouncedChannelEmbedBatcher().enqueue(channelId, embed);
            return;
        }

        DebouncedChannelEmbedBatcher.sendImmediate(guild, channelId, embed);
    }
}
