package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Set;

import static dev.coolbot.bot.db.dbutils.DBUtils.getAllDocumentsInColl;

public class BotInfoCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.setColor(48751889);
        eb.setTitle("Statistics");
        eb.setAuthor(ctx.getSelfMember().getEffectiveName(), null, ctx.getSelfMember().getEffectiveAvatarUrl());
        eb.setTimestamp(ZonedDateTime.now());
        eb.addField("Total guilds", String.valueOf(Bot.guildManagers.size()), false);
        Set<String> members = new HashSet<>();
        Set<String> channels = new HashSet<>();
        Set<String> roles = new HashSet<>();
        for (GuildManager manager : Bot.guildManagers.values()) {
            for (Member member : manager.getMembers()) {
                members.add(member.getId());
            }
            for (GuildChannel channel : manager.getChannels()) {
                channels.add(channel.getId());
            }
            for (Role role : manager.getRoles()) {
                roles.add(role.getId());
            }
        }
        eb.addField("Total unique users", String.valueOf(members.size()), false);
        eb.addField("Total unique channels", String.valueOf(channels.size()), false);
        eb.addField("Total unique roles", String.valueOf(roles.size()), false);
        RuntimeMXBean bean = ManagementFactory.getRuntimeMXBean();
        String uptime = GeneralUtils.getUptime(bean.getUptime());
        eb.addField("Uptime", uptime, false);
        eb.addField("Total cached messages", String.valueOf(getAllDocumentsInColl("guildmessages").estimatedDocumentCount()), false);
        eb.addField("Total starred messages", String.valueOf(getAllDocumentsInColl("starboard").estimatedDocumentCount()), false);

        String implementationVersion = getClass().getPackage().getImplementationVersion();
        if (implementationVersion == null) {
            implementationVersion = "Development";
        }
        eb.addField("Version", implementationVersion, false);

        ctx.respondEmbed(eb.build());
    }

    @Override
    public String getName() {
        return "bot info";
    }

    @Override
    public String category() {
        return "Misc";
    }

    @Override
    public String getHelp() {
        return "Returns statistics about the bot\nUsage: /bot info";
    }
}
