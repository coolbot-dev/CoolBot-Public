package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.section.Section;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class RosterListCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (ctx.getGuild() == null) {
            ctx.respondE("This command only works in a guild!");
            return;
        }
        
        // Check if user has view_rosters permission
        if (!RosterChecks.canUsePublicRosterSlashCommands(ctx.getGuild(), ctx.getMember())) {
            ctx.respondE("You don't have permission to use roster commands!");
            return;
        }

        String guildId = ctx.getGuild().getId();
        
        // Get all non-draft rosters for this guild
        List<Roster> allRosters = DBUtils.findRostersByServer(guildId);
        
        // Filter to upcoming rosters (not draft, not archived, has start time in future)
        long nowMs = System.currentTimeMillis();
        List<Roster> upcomingRosters = new ArrayList<>();

        for (Roster roster : allRosters) {
            if (!roster.isDraft() && !roster.isArchived() && roster.getStartTimeMs() >= nowMs) {
                upcomingRosters.add(roster);
            }
        }

        // Sort by start time (ascending)
        upcomingRosters.sort(Comparator.comparingLong(Roster::getStartTimeMs));
        
        // Take only the first 10
        List<Roster> nextTen = upcomingRosters.subList(0, Math.min(10, upcomingRosters.size()));
        
        if (nextTen.isEmpty()) {
            ctx.respondE("No upcoming rosters found for this server.");
            return;
        }
        
        // Build components v2 container
        List<ContainerChildComponent> children = new ArrayList<>();
        
        // Header
        children.add(TextDisplay.of("# 📋 Upcoming Rosters"));
        children.add(Separator.create(true, Separator.Spacing.LARGE));
        
        for (int i = 0; i < nextTen.size(); i++) {
            Roster roster = nextTen.get(i);

            int signedUpCount = 0;
            for (Roster.RosterRole role : roster.getRoles().values()) {
                if (!role.getId().equals("none")) {
                    signedUpCount += role.getMemberIDs().size();
                }
            }

            TextDisplay start = TextDisplay.of("## " + roster.getName() + "\n**Start:** <t:" + roster.getStartTimeSeconds() + ":F>\n**Organizer:** <@" + roster.getOwnerID() + ">\n**Signed Up:** " + signedUpCount);

            if (roster.getChannelID() != null && !roster.getChannelID().isEmpty()
                && roster.getMessageID() != null && !roster.getMessageID().isEmpty()) {
                String discordLink = String.format(
                        "https://discord.com/channels/%s/%s/%s",
                        roster.getGuildID(),
                        roster.getChannelID(),
                        roster.getMessageID()
                );

                Section rosterSection = Section.of(
                        Button.link(discordLink, "Open Roster"),
                        start
                );

                children.add(rosterSection);
                children.add(Separator.create(true, Separator.Spacing.SMALL));
            }
        }
        
        // Footer
        children.add(TextDisplay.of(String.format("-# Showing %d of %d upcoming rosters", 
            nextTen.size(), upcomingRosters.size())));
        
        ctx.getEvent().reply("").useComponentsV2().setComponents(Container.of(children)).setEphemeral(true).queue();
    }

    @Override
    public String getName() {
        return "rstr list";
    }

    @Override
    public String getHelp() {
        return "View upcoming rosters for this server";
    }

    @Override
    public String category() {
        return "Roster";
    }
}

