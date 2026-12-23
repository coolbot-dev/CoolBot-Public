package dev.coolbot.bot.services;

import dev.coolbot.bot.db.objects.GuildConfig;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel;

import org.jetbrains.annotations.Nullable;

/**
 * Resolves where to post bot system messages for a guild. Order: stored id (if accessible),
 * safety-alerts channel (reserved; none today), {@link Guild#getDefaultChannel()}, then first
 * bot-visible text channel in Discord order (matches dashboard client default channel logic).
 */
public final class BotNotificationsChannelResolver {

    private BotNotificationsChannelResolver() {
    }

    @Nullable
    public static String resolve(Guild guild, GuildConfig config) {
        if (guild == null || config == null) {
            return null;
        }
        String stored = config.getBotNotificationsChannelId();
        if (stored != null && !stored.isBlank()) {
            GuildMessageChannel ch = guild.getChannelById(GuildMessageChannel.class, stored);
            if (ch != null && guild.getSelfMember() != null && guild.getSelfMember().hasAccess(ch)) {
                return ch.getId();
            }
        }
        // Future: GuildConfig or feature-backed safety-alerts channel would be checked here.
        GuildMessageChannel def = null;
        var defaultUnion = guild.getDefaultChannel();
        if (defaultUnion != null) {
            def = defaultUnion.asStandardGuildMessageChannel();
        }
        if (def != null && guild.getSelfMember() != null && guild.getSelfMember().hasAccess(def)) {
            return def.getId();
        }
        return firstBotVisibleTextChannelId(guild);
    }

    @Nullable
    private static String firstBotVisibleTextChannelId(Guild guild) {
        if (guild.getSelfMember() == null) {
            return null;
        }
        return guild.getChannels().stream()
            .filter(c -> c instanceof GuildMessageChannel)
            .filter(c -> guild.getSelfMember().hasAccess(c))
            .map(GuildChannel::getId)
            .findFirst()
            .orElse(null);
    }
}
