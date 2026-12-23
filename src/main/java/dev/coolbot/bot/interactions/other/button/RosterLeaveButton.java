package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Message;

import java.util.Optional;

public class RosterLeaveButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        // Parse: roster_leave:rosterId
        String rosterId = ctx.getArg(1);
        
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        if (rosterOpt.isEmpty()) {
            ctx.respond("Could not find that roster!", true);
            return;
        }
        
        Roster roster = rosterOpt.get();
        String userId = ctx.getAuthorId();
        
        // Check if user is in any role before removing
        boolean wasInRoster = false;
        if (roster.getVcGroups() != null) {
            for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
                for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                    if (role.getMemberIDs().contains(userId) || role.getTentativeMemberIDs().contains(userId)) {
                        wasInRoster = true;
                        break;
                    }
                    // Check sub-roles
                    if (role.getSubRoles() != null) {
                        for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                            if (subRole.getMemberIDs().contains(userId) || subRole.getTentativeMemberIDs().contains(userId)) {
                                wasInRoster = true;
                                break;
                            }
                        }
                        if (wasInRoster) break;
                    }
                }
                if (wasInRoster) break;
            }
        }
        
        if (!wasInRoster) {
            ctx.respond("You are not in any role on this roster!", true);
            return;
        }
        
        // Remove user from all roles
        roster.removeUserFromRoles(userId);
        
        // Sync and save
        roster.syncRolesMapFromVCGroups();
        roster.updateSelf();

        RealtimeEvents.publishRosterLeave(ctx.getGuild().getId(), userId, roster.getSnowflakeID());
        
        // Update the message
        try {
            Message message = ctx.getMessage();
            if (message != null) {
                message.editMessage("")
                       .useComponentsV2()
                       .setComponents(roster.asContainer())
                       .queue(
                           success -> {},
                           error -> Log.error("Failed to update roster message: " + error.getMessage())
                       );
            }
        } catch (Exception e) {
            Log.error("Failed to edit roster message: " + e.getMessage());
        }
        
        ctx.respond("✓ You have left all roles on this roster.", true);
    }

    @Override
    public String getName() {
        return "roster_leave";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}
