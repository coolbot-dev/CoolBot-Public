package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.roster.RosterChannelOptions;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.interactions.other.handler.IModalInteraction;
import dev.coolbot.bot.interactions.other.handler.ModalInteractionContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.RosterActions;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.interactions.modals.ModalMapping;

import java.util.Optional;

public class RosterEndModal implements IModalInteraction {

    @Override
    public void handle(ModalInteractionContext ctx) {
        ModalMapping rosterMoveChannel = ctx.getRawValue("roster_move_channel");
        String moveChannelId = rosterMoveChannel.getAsStringList().getFirst();


        String rosterID = ctx.getArg(1);
        Optional<Roster> rosterByID = DBUtils.findRosterByID(rosterID);
        if(rosterByID.isEmpty()){
            ctx.respond(String.format("Cannot find the roster %s", rosterID));
            return;
        }
        Roster roster = rosterByID.get();
        if(!RosterChecks.canManage(roster, ctx)){
            ctx.respond("You cannot perform commands on this roster!");
            return;
        }
        if(!RosterChecks.canEnd(roster)){
            ctx.respond("This roster has not been started yet!");
            return;
        }

        GuildFeature feature = ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER);
        String defaultEndChannelId = feature.getOption("default_end_channel").getValue();
        if (!RosterChannelOptions.isAllowedEndVoiceChannel(ctx.getGuild(), ctx.getMember(), roster, moveChannelId, defaultEndChannelId)) {
            ctx.respond("That voice channel is no longer available for ending this roster.");
            return;
        }

        VoiceChannel moveto = ctx.getGuild().getVoiceChannelById(moveChannelId);

        Guild guild = ctx.getGuild();

        String res = RosterActions.EndRoster(moveto, guild, roster);
        ctx.respond(res);
    }

    @Override
    public String getName() {
        return "roster_modal_end";
    }

    @Override
    public boolean canDefer() {
        return false;
    }


}
