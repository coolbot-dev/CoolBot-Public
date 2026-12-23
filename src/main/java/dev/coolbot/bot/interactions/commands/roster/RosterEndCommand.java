package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.RosterActions;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.*;

public class RosterEndCommand extends CommandBase {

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
        if(!RosterChecks.canEnd(roster)){
            ctx.respondE("This roster has not been started yet!");
            return;
        }
        ctx.getEvent().deferReply(true).queue();

        VoiceChannel moveto = ctx.getOptions("moveto").getAsChannel().asVoiceChannel();
        GuildFeature feature = ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER);
        String defaultEndChannelId = feature.getOption("default_end_channel").getValue();
        if (!RosterChannelOptions.isAllowedEndVoiceChannel(ctx.getGuild(), ctx.getMember(), roster, moveto.getId(), defaultEndChannelId)) {
            ctx.respondE("That voice channel is not available for ending this roster.");
            return;
        }



        Guild guild = ctx.getGuild();
        String res = RosterActions.EndRoster(moveto, guild, roster);
        ctx.respond(res, true);
    }

    @Override
    public String getName() {
        return "roster end";
    }

    @Override
    public String getHelp() {
        return "End a roster";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "rosterid", "The ID of the roster", true),
                new OptionData(OptionType.CHANNEL, "moveto", "Move voice members to this channel", true)
                        .setChannelTypes(ChannelType.VOICE));
    }

}
