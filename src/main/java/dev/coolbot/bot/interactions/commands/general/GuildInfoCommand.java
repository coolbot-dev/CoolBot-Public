package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.db.dbutils.GuildBasicUserStatsUtils;
import dev.coolbot.bot.db.dbutils.StarboardUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.GuildBasicUserStats;
import dev.coolbot.bot.db.objects.StarredMessage;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GeneralUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;

import java.util.Date;
import java.util.concurrent.TimeUnit;

public class GuildInfoCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        Guild guild = ctx.getGuild();
        GuildConfig guildConfig = ctx.getGuildConfig();
        EmbedBuilder eb = EmbedUtils.getBuilder();

        GuildBasicUserStats stats = GuildBasicUserStatsUtils.findByGuildId(guild.getId()).orElse(null);
        int totalMessages = 0;
        int activeUsers48h = 0;
        int activeUsers1w = 0;
        if (stats != null) {
            for (int userMessage : stats.getMessagesSent().values()) {
                totalMessages += userMessage;
            }
            Date now = new Date();
            for (Long user : stats.getLastMessageSent().values()) {
                long diffMs = Math.abs(now.getTime() - user);
                long diff = TimeUnit.HOURS.convert(diffMs, TimeUnit.MILLISECONDS);
                if (diff < 48) {
                    activeUsers48h++;
                }
                if (diff < 168) {
                    activeUsers1w++;
                }
            }
        }

        int mostStarCount = 0;
        StarredMessage mostStarred = null;
        for (StarredMessage starredMessage : StarboardUtils.getAllStarredMessagesByGuildID(guild.getId())) {
            if (starredMessage.getStars() > mostStarCount) {
                mostStarCount = starredMessage.getStars();
                mostStarred = starredMessage;
            }
        }
        long totalVCTime = 0;
        if (stats != null) {
            for (Long t : stats.getTimeInVC().values()) {
                totalVCTime += t;
            }
        }


        eb.setTitle(guild.getName() + " statistics");
        eb.setThumbnail(guild.getIconUrl());
        eb.addField("Guild owner", guild.getOwner().getEffectiveName(), false);
        eb.addField("Time created", guild.getTimeCreated().toString(), false);
        eb.addField("Total users", String.valueOf(guild.getMembers().size()), false);
        eb.addField("Total messages sent in this server", String.valueOf(totalMessages), false);
        eb.addField("Active users (48h)", String.valueOf(activeUsers48h), false);
        eb.addField("Active users (1w)", String.valueOf(activeUsers1w), false);
        eb.addField("Total channels", String.valueOf(guild.getChannels().size()), false);
        eb.addField("Total time spent in VC by all members", GeneralUtils.getUptime(totalVCTime), false);
        if (guildConfig.isStarboard() && mostStarred != null) {
            eb.addField("Most starred message", mostStarred.getURI(), false);
        }

        ctx.respondEmbed(eb.build());


    }

    @Override
    public String getName() {
        return "guild-info";
    }

    @Override
    public String category() {
        return "Management";
    }

    @Override
    public String getHelp() {
        return "Returns information about the guild it is ran in\nUsage: /guild info";
    }
}
