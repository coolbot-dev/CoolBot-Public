package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.RosterNotificationService;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.Optional;

public class RosterLinkCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String rosterID = ctx.getOptions("rosterid").getAsString();
        Optional<Roster> rosterByID = DBUtils.findRosterByID(rosterID);
        if(rosterByID.isEmpty()){
            ctx.respondE(String.format("Cannot find the roster %s", rosterID));
            return;
        }
        Roster roster = rosterByID.get();
        if(!RosterChecks.canManage(roster, ctx)){
            ctx.respondE("You cannot perform commands on this roster!");
            return;
        }
        if(roster.isTemplate()){
            ctx.respondE(String.format("You can't link a template, idiot!"));
            return;
        }

        if(!roster.isDraft()){
            ctx.respondE(String.format("This roster is already linked at https://discord.com/channels/%s/%s/%s", roster.getGuildID(), roster.getChannelID(), roster.getMessageID()));
            return;
        }

        roster.setChannelID(ctx.getChannel().getId());
        roster.setRoleID(ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER).getOption("role").getValue());
        roster.setDraft(false);
        try{
            ctx.getChannel().sendMessage("").useComponentsV2().setComponents(roster.asContainer()).queue(message -> {
                roster.setMessageID(message.getId()).updateSelf();
                RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "published", ctx.getAuthorId(), roster);
            });
        } catch (Exception e){
            Log.logStackTrace(e);
        }

        //ctx.getAuthor().openPrivateChannel().queue(chan -> chan.sendMessage("").useComponentsV2().setComponents(roster.asNotificationContainer()).queue());

        // Send DM notifications to opted-in users
        RosterNotificationService.sendLinkNotifications(roster, ctx.getGuild());

        ctx.respondE("Roster linked! Refresh the page on web");
    }

    @Override
    public String getName() {
        return "roster link";
    }

    @Override
    public String getHelp() {
        return "Link a roster that was created on web";
    }

    @Override
    public String category() {
        return "Roster";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "rosterid", "The id of the roster to link", true));
    }
}
