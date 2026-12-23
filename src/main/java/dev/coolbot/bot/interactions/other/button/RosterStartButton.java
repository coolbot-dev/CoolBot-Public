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

public class RosterStartButton implements IButtonInteraction {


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

        GuildFeature feature = ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER);
        String defaultStartCategoryId = feature.getOption("default_start_category").getValue();
        List<SelectOption> categoryOptions = RosterChannelOptions.startCategoryOptions(ctx.getGuild(), ctx.getMember(), defaultStartCategoryId);
        if (categoryOptions.isEmpty()) {
            ctx.respond("There are no categories available for roster voice channels.", true);
            return;
        }

        Modal.Builder modal = Modal.create(String.format("roster_modal_start:%s", rosterByID.get().getSnowflakeID()), "Start Roster");

        StringSelectMenu.Builder pttBuilder = StringSelectMenu.create("roster_start_ptt_mode")
                .addOptions(List.of(
                        SelectOption.of("Use VC Group Setting", "use_group_config"),
                        SelectOption.of("Force PTT On", "force_on"),
                        SelectOption.of("Force PTT Off", "force_off")
                ))
                .setDefaultOptions(SelectOption.of("Use VC Group Setting", "use_group_config"))
                .setMinValues(1)
                .setMaxValues(1)
                .setRequired(true);

        StringSelectMenu.Builder cateBuilder = StringSelectMenu.create("roster_start_category")
                .addOptions(categoryOptions)
                .setRequired(true)
                .setMinValues(1)
                .setMaxValues(1);

        modal.addComponents(Label.of("Reference Category", cateBuilder.build()));
        modal.addComponents(Label.of("Push to Talk", pttBuilder.build()));
        ctx.getEvent().replyModal(modal.build()).queue();
    }

    @Override
    public String getName() {
        return "roster_start";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}
