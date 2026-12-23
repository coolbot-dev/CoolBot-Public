package dev.coolbot.bot.services;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.GuildDebouncedEmbeds;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.awt.Color;

/**
 * Sends embeds to a guild's resolved bot-notification channel (system / federation / relay alerts).
 */
public final class BotGuildNotifications {

    private BotGuildNotifications() {
    }

    public static void sendEmbed(Guild guild, GuildConfig config, MessageEmbed embed) {
        if (guild == null || embed == null) {
            return;
        }
        GuildConfig cfg = config != null ? config : GuildsUtils.findGuildByID(guild.getId());
        String channelId = BotNotificationsChannelResolver.resolve(guild, cfg);
        if (channelId == null || channelId.isBlank()) {
            Log.warn("BotGuildNotifications: no channel for guild " + guild.getId());
            return;
        }
        GuildDebouncedEmbeds.enqueue(guild, channelId, embed);
    }

    public static void sendPlain(Guild guild, GuildConfig config, String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        sendEmbed(guild, config, new EmbedBuilder()
            .setDescription(text)
            .setColor(Color.DARK_GRAY)
            .build());
    }
}
