package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.MessageUtil;
import dev.coolbot.bot.utils.RosterActions;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class RosterVCButton implements IButtonInteraction {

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
        if(!rosterByID.get().isStarted()){
            ctx.respond("This roster has not been started yet!", true);
            return;
        }
        if(rosterByID.get().isEnded()){
            ctx.respond("This roster has already ended!", true);
            return;
        }

        Roster roster = rosterByID.get();
        Guild guild = ctx.getGuild();

        String msg = RosterActions.UpdateRosterVCs(guild, roster);
        ctx.respond("Updating voice channels...", false);
                
        // Update the roster message to reflect any changes
        if (!roster.isDraft() && roster.getMessageID() != null && roster.getChannelID() != null) {
            Optional<Message> message = MessageUtil.tryGetMessage(guild, roster.getMessageID(), roster.getChannelID());
            message.ifPresent(m -> m.editMessage("").useComponentsV2().setComponents(roster.asContainer()).queue());
        }
    }

    @Override
    public String getName() {
        return "roster_vc";
    }

    @Override
    public boolean canDefer() {
        return true;
    }
}










