package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.roster.RosterChannelOptions;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.interactions.other.handler.IModalInteraction;
import dev.coolbot.bot.interactions.other.handler.ModalInteractionContext;
import dev.coolbot.bot.utils.RosterActions;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.interactions.modals.ModalMapping;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class RosterStartModal implements IModalInteraction {
    @Override
    public void handle(ModalInteractionContext ctx) {

        ModalMapping rosterStartCategory = ctx.getRawValue("roster_start_category");
        ModalMapping rosterStartPTTMode = ctx.getRawValue("roster_start_ptt_mode");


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


        String categoryId = rosterStartCategory.getAsStringList().getFirst();
        GuildFeature feature = ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER);
        String defaultStartCategoryId = feature.getOption("default_start_category").getValue();
        if (!RosterChannelOptions.isAllowedStartCategory(ctx.getGuild(), ctx.getMember(), categoryId, defaultStartCategoryId)) {
            ctx.respond("That category is no longer available for starting this roster.");
            return;
        }

        Category category = ctx.getGuild().getCategoryById(categoryId);
        RosterActions.StartPttMode pttMode = RosterActions.StartPttMode.fromValue(rosterStartPTTMode.getAsStringList().getFirst());
        Guild guild = ctx.getGuild();

        String msg = RosterActions.StartRoster(category, pttMode, guild, roster);
        ctx.respond("Channel creation complete, moving members...");
        ctx.getGuild().getTextChannelById(roster.getChannelID()).sendMessage(msg).queue(message -> message.delete().queueAfter(15, TimeUnit.MINUTES));
    }

    @Override
    public String getName() {
        return "roster_modal_start";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}
