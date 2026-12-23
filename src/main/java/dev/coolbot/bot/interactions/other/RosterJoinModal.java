package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterReminderUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.RosterReminder;
import dev.coolbot.bot.interactions.other.handler.IModalInteraction;
import dev.coolbot.bot.interactions.other.handler.ModalInteractionContext;
import dev.coolbot.bot.utils.MessageUtil;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.interactions.modals.ModalMapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class RosterJoinModal implements IModalInteraction {
    
    @Override
    public void handle(ModalInteractionContext ctx) {
        // Parse modal ID: roster_join_modal:rosterId:vcGroupId:roleId
        String rosterId = ctx.getArg(1);
        String vcGroupId = ctx.getArg(2);
        String roleId = ctx.getArg(3);
        
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        if (rosterOpt.isEmpty()) {
            ctx.respond("Could not find that roster!");
            return;
        }
        
        Roster roster = rosterOpt.get();
        
        // Get values from modal
        ModalMapping statusMapping = ctx.getRawValue("join_status");
        ModalMapping subRoleMapping = ctx.getRawValue("join_subrole");
        
        if (statusMapping == null) {
            ctx.respond("Status selection is required!");
            return;
        }
        
        String status = statusMapping.getAsStringList().getFirst();
        boolean tentative = status.equals("tentative");
        
        String subRoleId = null;
        if (subRoleMapping != null) {
            subRoleId = subRoleMapping.getAsStringList().getFirst();
        }
        
        // Verify role has sub-roles if subRoleId was provided/required
        Roster.VCGroup vcGroup = roster.getVcGroups().get(vcGroupId);
        if (vcGroup == null) {
            ctx.respond("Could not find that VC group!");
            return;
        }
        
        Roster.RosterRole role = vcGroup.getRoles().get(roleId);
        if (role == null) {
            ctx.respond("Could not find that role!");
            return;
        }
        
        // If role has sub-roles, subRoleId is required
        Roster.RosterRole targetRole = role;
        if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
            if (subRoleId == null || subRoleId.isEmpty()) {
                ctx.respond("You must select a sub-role!");
                return;
            }
            if (!role.getSubRoles().containsKey(subRoleId)) {
                ctx.respond("Invalid sub-role selected!");
                return;
            }
            targetRole = role.getSubRoles().get(subRoleId);
        }
        
        // Check if role is full (only confirmed members count)
        // maxMembers = 0 means unlimited, so never full
        // For roles with sub-roles, check aggregate confirmed count against parent role's maxMembers
        boolean isFull = false;
        if (role.getMaxMembers() > 0) {
            if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                int aggregateConfirmed = 0;
                for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                    if (subRole.getMaxMembers() > 0) {
                        aggregateConfirmed += subRole.getMemberIDs().size();
                    }
                }
                isFull = aggregateConfirmed >= role.getMaxMembers();
            } else {
                isFull = targetRole.getMemberIDs().size() >= targetRole.getMaxMembers();
            }
        }
        
        // If role is full and overflow is enabled, validate required first sub-role
        if (isFull && role.isAllowOverflow() && role.getRequiredFirstSubRoleId() != null && 
            !role.getRequiredFirstSubRoleId().isEmpty()) {
            if (!subRoleId.equals(role.getRequiredFirstSubRoleId())) {
                ctx.respond("This role is full! You can only join the **" + 
                    role.getSubRoles().get(role.getRequiredFirstSubRoleId()).getRoleName() + 
                    "** sub-role to create an overflow slot.");
                return;
            }
            // Verify the required sub-role has members (required for overflow)
            Roster.RosterRole requiredSubRole = role.getSubRoles().get(role.getRequiredFirstSubRoleId());
            if (requiredSubRole == null || requiredSubRole.getMemberIDs().isEmpty()) {
                ctx.respond("Cannot create overflow: the required sub-role must have at least one member.");
                return;
            }
        }
        
        if (isFull && tentative && !role.isAllowOverflow()) {
            ctx.respond("This role is full! You cannot join as tentative when the role is full and overflow is not enabled.");
            return;
        }
        
        // Validate required Discord roles before attempting to join (especially important for overflow)
        if (subRoleId != null && targetRole.getRequiredRoleIds() != null && !targetRole.getRequiredRoleIds().isEmpty()) {
            boolean hasRequiredRole = false;
            for (String requiredRoleId : targetRole.getRequiredRoleIds()) {
                net.dv8tion.jda.api.entities.Role discordRole = ctx.getGuild().getRoleById(requiredRoleId);
                if (discordRole != null && ctx.getMember().getRoles().contains(discordRole)) {
                    hasRequiredRole = true;
                    break;
                }
            }
            if (!hasRequiredRole) {
                // Build list of required role names for error message
                List<String> requiredRoleNames = new ArrayList<>();
                for (String requiredRoleId : targetRole.getRequiredRoleIds()) {
                    net.dv8tion.jda.api.entities.Role discordRole = ctx.getGuild().getRoleById(requiredRoleId);
                    if (discordRole != null) {
                        requiredRoleNames.add(discordRole.getName());
                    }
                }
                String roleList = String.join(", ", requiredRoleNames);
                ctx.respond("You do not have the required Discord role(s) for this sub-role: **" + roleList + "**");
                return;
            }
        }
        
        // Remove user from all roles first
        roster.removeUserFromRoles(ctx.getAuthorId());
        
        // Add user to selected role (this already calls syncRolesMapFromVCGroups internally)
        APIMember apiMember = new APIMember(ctx.getMember());
        roster.addUserToRole(vcGroupId, roleId, subRoleId, ctx.getAuthorId(), apiMember, tentative);
        
        // Ensure roles map is synced before saving
        roster.syncRolesMapFromVCGroups();
        
        // Verify user was actually added (important for overflow cases where creation might fail)
        // Check both the original role and any overflow roles that might have been created
        Roster.VCGroup updatedVcGroup = roster.getVcGroups().get(vcGroupId);
        boolean userWasAdded = false;
        Roster.RosterRole updatedRole = null;
        String actualRoleId = roleId;
        
        // First check the original role
        updatedRole = updatedVcGroup != null ? updatedVcGroup.getRoles().get(roleId) : null;
        if (updatedRole != null) {
            if (subRoleId != null && updatedRole.getSubRoles() != null) {
                Roster.RosterRole updatedSubRole = updatedRole.getSubRoles().get(subRoleId);
                if (updatedSubRole != null) {
                    userWasAdded = updatedSubRole.getMemberIDs().contains(ctx.getAuthorId()) ||
                                  (updatedSubRole.getTentativeMemberIDs() != null && 
                                   updatedSubRole.getTentativeMemberIDs().contains(ctx.getAuthorId()));
                }
            } else {
                userWasAdded = updatedRole.getMemberIDs().contains(ctx.getAuthorId()) ||
                              (updatedRole.getTentativeMemberIDs() != null && 
                               updatedRole.getTentativeMemberIDs().contains(ctx.getAuthorId()));
            }
        }
        
        // If not found in original role, check overflow roles (roles with baseRoleId pointing to original)
        if (!userWasAdded && updatedVcGroup != null) {
            for (Roster.RosterRole checkRole : updatedVcGroup.getRoles().values()) {
                if (checkRole.getBaseRoleId() != null && checkRole.getBaseRoleId().equals(roleId)) {
                    // This is an overflow role of the original
                    if (subRoleId != null && checkRole.getSubRoles() != null) {
                        // Find sub-role by matching name
                        Roster.RosterRole originalSubRole = role.getSubRoles().get(subRoleId);
                        if (originalSubRole != null) {
                            for (Roster.RosterRole overflowSubRole : checkRole.getSubRoles().values()) {
                                if (overflowSubRole.getRoleName().equals(originalSubRole.getRoleName())) {
                                    userWasAdded = overflowSubRole.getMemberIDs().contains(ctx.getAuthorId()) ||
                                                  (overflowSubRole.getTentativeMemberIDs() != null && 
                                                   overflowSubRole.getTentativeMemberIDs().contains(ctx.getAuthorId()));
                                    if (userWasAdded) {
                                        updatedRole = checkRole;
                                        actualRoleId = checkRole.getId();
                                        break;
                                    }
                                }
                            }
                        }
                    } else {
                        userWasAdded = checkRole.getMemberIDs().contains(ctx.getAuthorId()) ||
                                      (checkRole.getTentativeMemberIDs() != null && 
                                       checkRole.getTentativeMemberIDs().contains(ctx.getAuthorId()));
                        if (userWasAdded) {
                            updatedRole = checkRole;
                            actualRoleId = checkRole.getId();
                        }
                    }
                    if (userWasAdded) break;
                }
            }
        }
        
        if (!userWasAdded) {
            ctx.respond("Failed to join the role. This may be because:\n" +
                       "- The role is full and overflow creation failed\n" +
                       "- You don't have the required Discord roles\n" +
                       "- An error occurred during the join process");
            return;
        }
        
        // Save to database
        roster.updateSelf();

        RealtimeEvents.publishRosterJoin(
            ctx.getGuild().getId(),
            ctx.getAuthorId(),
            roster.getSnowflakeID(),
            tentative,
            actualRoleId
        );
        
        // Get role name from the updated role (use actualRoleId if we found user in overflow role)
        if (updatedRole == null) {
            updatedRole = updatedVcGroup != null ? updatedVcGroup.getRoles().get(actualRoleId) : null;
        }
        String roleName = updatedRole != null ? updatedRole.getRoleName() : role.getRoleName();
        if (subRoleId != null && updatedRole != null && updatedRole.getSubRoles() != null) {
            // Find sub-role by matching name (since IDs might differ for overflow roles)
            Roster.RosterRole originalSubRole = role.getSubRoles().get(subRoleId);
            if (originalSubRole != null) {
                for (Roster.RosterRole updatedSubRole : updatedRole.getSubRoles().values()) {
                    if (updatedSubRole.getRoleName().equals(originalSubRole.getRoleName())) {
                        roleName = updatedRole.getRoleName() + " - " + updatedSubRole.getRoleName();
                        break;
                    }
                }
            }
        }
        
        // Update the roster message with the updated roster (the roster object has the latest data)
        Optional<Message> messageOpt = MessageUtil.tryGetMessage(ctx.getGuild(), roster.getMessageID(), roster.getChannelID());
        if (messageOpt.isPresent()) {
            messageOpt.get().editMessage("").useComponentsV2().setComponents(roster.asContainer()).queue();
        }
        
        String statusText = tentative ? "tentatively" : "as confirmed";
        
        // Get or create reminder preferences
        RosterReminder reminder = RosterReminderUtils.getRosterReminder(ctx.getAuthorId(), rosterId);
        
        // Create buttons with current state
        Button btn60 = Button.success("roster_reminder_toggle:" + rosterId + ":60",
                reminder.isRemind60() ? "✓ 60 min" : "60 min");
        Button btn45 = Button.success("roster_reminder_toggle:" + rosterId + ":45",
                reminder.isRemind45() ? "✓ 45 min" : "45 min");
        Button btn30 = Button.success("roster_reminder_toggle:" + rosterId + ":30",
                reminder.isRemind30() ? "✓ 30 min" : "30 min");
        Button btn15 = Button.success("roster_reminder_toggle:" + rosterId + ":15",
                reminder.isRemind15() ? "✓ 15 min" : "15 min");
        Button btn5 = Button.success("roster_reminder_toggle:" + rosterId + ":5",
                reminder.isRemind5() ? "✓ 5 min" : "5 min");
        
        String rosterInfo = "**" + roster.getName() + "**\n" +
                "<t:" + roster.getStartTimeSeconds() + ":F>";
        
        // Combine join message with reminder selection
        String message = "✓ You have joined **" + roleName + "** " + statusText + "!\n\n" +
                rosterInfo + "\n\nSelect reminder intervals:";
        
        // Respond with combined message and reminder buttons
        ctx.getEvent().reply(message)
                .setEphemeral(true)
                .addComponents(ActionRow.of(btn60, btn45, btn30, btn15, btn5))
                .queue();
    }
    
    @Override
    public String getName() {
        return "roster_join_modal";
    }
}
