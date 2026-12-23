package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Message;

import java.util.Optional;

public class RosterSwapStatusButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        // Parse: roster_swap_status:rosterId
        String rosterId = ctx.getArg(1);
        
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        if (rosterOpt.isEmpty()) {
            ctx.respond("Could not find that roster!", true);
            return;
        }
        
        Roster roster = rosterOpt.get();
        String userId = ctx.getAuthorId();
        
        // Find user's current role and status
        String currentVcGroupId = null;
        String currentRoleId = null;
        String currentSubRoleId = null;
        boolean isTentative = false;
        boolean found = false;
        
        if (roster.getVcGroups() != null) {
            for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
                for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                    // Check if user is in this role directly
                    if (role.getMemberIDs().contains(userId)) {
                        currentVcGroupId = vcGroup.getId();
                        currentRoleId = role.getId();
                        currentSubRoleId = null;
                        isTentative = false;
                        found = true;
                        break;
                    } else if (role.getTentativeMemberIDs().contains(userId)) {
                        currentVcGroupId = vcGroup.getId();
                        currentRoleId = role.getId();
                        currentSubRoleId = null;
                        isTentative = true;
                        found = true;
                        break;
                    }
                    
                    // Check sub-roles
                    if (role.getSubRoles() != null) {
                        for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                            if (subRole.getMemberIDs().contains(userId)) {
                                currentVcGroupId = vcGroup.getId();
                                currentRoleId = role.getId();
                                currentSubRoleId = subRole.getId();
                                isTentative = false;
                                found = true;
                                break;
                            } else if (subRole.getTentativeMemberIDs().contains(userId)) {
                                currentVcGroupId = vcGroup.getId();
                                currentRoleId = role.getId();
                                currentSubRoleId = subRole.getId();
                                isTentative = true;
                                found = true;
                                break;
                            }
                        }
                        if (found) break;
                    }
                }
                if (found) break;
            }
        }
        
        if (!found) {
            ctx.respond("You are not in any role on this roster!", true);
            return;
        }
        
        // Get the member object for addUserToRole
        APIMember apiMember = new APIMember(ctx.getMember());
        
        // Use addUserToRole to swap status (it handles status changes internally)
        boolean newTentative = !isTentative;
        
        // Check if switching to confirmed and role might be full
        Roster.VCGroup vcGroup = roster.getVcGroups().get(currentVcGroupId);
        if (vcGroup == null) {
            ctx.respond("Could not find your VC group!", true);
            return;
        }
        
        Roster.RosterRole role = vcGroup.getRoles().get(currentRoleId);
        if (role == null) {
            ctx.respond("Could not find your role!", true);
            return;
        }
        
        Roster.RosterRole targetRole = role;
        if (currentSubRoleId != null && role.getSubRoles() != null) {
            targetRole = role.getSubRoles().get(currentSubRoleId);
            if (targetRole == null) {
                ctx.respond("Could not find your sub-role!", true);
                return;
            }
        }
        
        // Check if switching to confirmed and role is full
        if (!newTentative && targetRole.getMaxMembers() > 0 && 
            targetRole.getMemberIDs().size() >= targetRole.getMaxMembers()) {
            ctx.respond("Cannot switch to confirmed - the role is full!", true);
            return;
        }
        
        // Remove user from current role first, then add with new status
        roster.removeUserFromRoles(userId);
        
        // Add user back with new status
        roster.addUserToRole(currentVcGroupId, currentRoleId, currentSubRoleId, userId, apiMember, newTentative);
        
        // Sync and save
        roster.syncRolesMapFromVCGroups();
        roster.updateSelf();

        RealtimeEvents.publishRosterJoin(roster.getGuildID(), userId, roster.getSnowflakeID(), newTentative, currentRoleId);
        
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
        
        String statusText = newTentative ? "tentative" : "confirmed";
        ctx.respond("✓ Your status has been changed to **" + statusText + "**.", true);
    }

    @Override
    public String getName() {
        return "roster_swap_status";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}

