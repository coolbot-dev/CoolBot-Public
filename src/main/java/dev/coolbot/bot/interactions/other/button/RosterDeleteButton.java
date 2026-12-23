package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterReminderUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.Log;

import java.util.Optional;

public class RosterDeleteButton implements IButtonInteraction {



    @Override
    public void handle(ButtonInteractionContext ctx) {
        try{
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
        if(!RosterChecks.canArchive(rosterByID.get())){
            ctx.respond("Cannot archive a roster that has been started but not ended!", true);
            return;
        }
        
        Roster roster = rosterByID.get();
        
        // Clean up all reminder preferences for this roster before archiving
        RosterReminderUtils.deleteAllRemindersForRoster(roster.getSnowflakeID());
        
        DBUtils.archiveRoster(roster);

        RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "archived", ctx.getAuthorId(), roster);


        ctx.getEvent().getMessage().delete().queue();
            ctx.respond("bye bye!", true);

        } catch (Exception e){
            Log.logStackTrace(e);
        }
    }

    @Override
    public String getName() {
        return "roster_realdelete";
    }

    @Override
    public boolean canDefer() {
        return true;
    }

}
