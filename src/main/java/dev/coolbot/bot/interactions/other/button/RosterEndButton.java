package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.roster.RosterChannelOptions;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.selections.SelectOption;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.modals.Modal;

import java.util.List;
import java.util.Optional;

public class RosterEndButton implements IButtonInteraction {


    @Override
    public void handle(ButtonInteractionContext ctx) {
        Optional<Roster> rosterByID = DBUtils.findRosterByID(ctx.getArg(1));
        if(rosterByID.isEmpty()){
            ctx.respond("Could not find that roster!", true);
            return;
        }
        boolean canManage = RosterChecks.canManage(rosterByID.get(), ctx);
        if(!canManage){
            ctx.respond("You cannot manage that roster!", true);
            return;
        }
        if(!RosterChecks.canEnd(rosterByID.get())){
            ctx.respond("This roster has not been started yet!", true);
            return;
        }

        GuildFeature feature = ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER);
        String defaultEndChannelId = feature.getOption("default_end_channel").getValue();
        List<SelectOption> channelOptions = RosterChannelOptions.endVoiceChannelOptions(ctx.getGuild(), ctx.getMember(), rosterByID.get(), defaultEndChannelId);
        if (channelOptions.isEmpty()) {
            ctx.respond("There are no voice channels available to move roster members to.", true);
            return;
        }

        StringSelectMenu.Builder channelBuilder = StringSelectMenu.create("roster_move_channel")
                .addOptions(channelOptions)
                .setRequired(true)
                .setMinValues(1)
                .setMaxValues(1);

        Modal.Builder modal = Modal.create(String.format("roster_modal_end:%s", rosterByID.get().getSnowflakeID()), "End Roster");
        modal.addComponents(Label.of("Move To", channelBuilder.build()));
        ctx.getEvent().replyModal(modal.build()).queue();
    }

    @Override
    public String getName() {
        return "roster_delete";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}
