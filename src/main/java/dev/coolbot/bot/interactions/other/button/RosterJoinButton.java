package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.selections.SelectOption;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.modals.Modal;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public class RosterJoinButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        String buttonId = ctx.getId();
        
        // Check if this is the new VC group button format
        if (buttonId.startsWith("roster_join_vcgroup:")) {
            // Parse: roster_join_vcgroup:rosterId:vcGroupId
            String[] parts = buttonId.split(":");
            if (parts.length < 3) {
                ctx.respond("Invalid button format!", true);
                return;
            }
            String rosterId = parts[1];
            String vcGroupId = parts[2];
            
            Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                ctx.respond("Could not find that roster!", true);
                return;
            }
            
            Roster roster = rosterOpt.get();
            
            // Find the VC group
            Roster.VCGroup vcGroup = roster.getVcGroups().get(vcGroupId);
            if (vcGroup == null) {
                ctx.respond("Could not find that VC group!", true);
                return;
            }
            
            // Find user's current role and status in this VC group
            String userId = ctx.getAuthorId();
            String currentRoleValue = null; // Format: "roleId" or "roleId:subRoleId"
            String currentStatus = null;
            
            // Build a set of sub-role IDs to skip them
            Set<String> subRoleIds = new HashSet<>();
            for (Roster.RosterRole parentRole : vcGroup.getRoles().values()) {
                if (parentRole.getSubRoles() != null && !parentRole.getSubRoles().isEmpty()) {
                    for (Roster.RosterRole subRole : parentRole.getSubRoles().values()) {
                        subRoleIds.add(subRole.getId());
                    }
                }
            }
            
            // Find which role the user is currently in
            for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                // Skip sub-roles
                if (subRoleIds.contains(role.getId())) {
                    continue;
                }
                
                // Check if user is in this role directly
                if (role.getMemberIDs().contains(userId)) {
                    currentRoleValue = role.getId();
                    currentStatus = "confirmed";
                    break;
                } else if (role.getTentativeMemberIDs().contains(userId)) {
                    currentRoleValue = role.getId();
                    currentStatus = "tentative";
                    break;
                }
                
                // Check sub-roles if they exist
                if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                    for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                        if (subRole.getMemberIDs().contains(userId)) {
                            currentRoleValue = role.getId() + ":" + subRole.getId();
                            currentStatus = "confirmed";
                            break;
                        } else if (subRole.getTentativeMemberIDs().contains(userId)) {
                            currentRoleValue = role.getId() + ":" + subRole.getId();
                            currentStatus = "tentative";
                            break;
                        }
                    }
                    if (currentRoleValue != null) {
                        break;
                    }
                }
            }
            
            // Build modal with single role/sub-role selection
            Modal.Builder modal = Modal.create(
                String.format("roster_join_modal:%s:%s", rosterId, vcGroupId),
                "Join " + vcGroup.getName()
            );
            
            // Single role dropdown - includes both roles and sub-roles
            // Sub-roles show as "ParentRole -- SubRole"
            List<SelectOption> allRoleOptions = new ArrayList<>();
            SelectOption defaultRoleOption = null;
            
            for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                // Skip sub-roles (they'll be added separately with parent prefix)
                if (subRoleIds.contains(role.getId())) {
                    continue;
                }
                
                // Skip roles with maxMembers = 0
                if (role.getMaxMembers() == 0) {
                    continue;
                }
                
                // Add regular roles (without sub-roles)
                if (role.getSubRoles() == null || role.getSubRoles().isEmpty()) {
                    String roleLabel = role.getRoleName() + " [" + role.getMemberIDs().size() + "/" + role.getMaxMembers() + "]";
                    SelectOption roleOption = SelectOption.of(roleLabel, role.getId());
                    allRoleOptions.add(roleOption);
                    
                    if (currentRoleValue != null && currentRoleValue.equals(role.getId())) {
                        defaultRoleOption = roleOption;
                    }
                } else {
                    // For roles with sub-roles, add each sub-role with parent prefix
                    for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                        if (subRole.getMaxMembers() == 0) {
                            continue;
                        }
                        String subRoleLabel = role.getRoleName() + " -- " + subRole.getRoleName() + 
                            " [" + subRole.getMemberIDs().size() + "/" + subRole.getMaxMembers() + "]";
                        String subRoleValue = role.getId() + ":" + subRole.getId();
                        SelectOption subRoleOption = SelectOption.of(subRoleLabel, subRoleValue);
                        allRoleOptions.add(subRoleOption);
                        
                        if (currentRoleValue != null && currentRoleValue.equals(subRoleValue)) {
                            defaultRoleOption = subRoleOption;
                        }
                    }
                }
            }
            
            if (allRoleOptions.isEmpty()) {
                ctx.respond("No available roles in this VC group!", true);
                return;
            }
            
            StringSelectMenu.Builder roleSelectBuilder = StringSelectMenu.create("join_role")
                    .addOptions(allRoleOptions)
                    .setMinValues(1)
                    .setMaxValues(1)
                    .setRequired(true);
            
            if (defaultRoleOption != null) {
                roleSelectBuilder.setDefaultOptions(defaultRoleOption);
            }
            
            modal.addComponents(Label.of("Role", roleSelectBuilder.build()));
            
            // Status selection
            SelectOption confirmedOption = SelectOption.of("✓ Confirmed", "confirmed");
            SelectOption tentativeOption = SelectOption.of("? Tentative", "tentative");
            
            StringSelectMenu.Builder statusSelectBuilder = StringSelectMenu.create("join_status")
                    .addOptions(confirmedOption, tentativeOption)
                    .setMinValues(1)
                    .setMaxValues(1)
                    .setRequired(true);
            
            if (currentStatus != null) {
                SelectOption defaultStatusOption = currentStatus.equals("confirmed") ? confirmedOption : tentativeOption;
                statusSelectBuilder.setDefaultOptions(defaultStatusOption);
            }
            
            modal.addComponents(Label.of("Status", statusSelectBuilder.build()));
            
            ctx.getEvent().replyModal(modal.build()).queue();
        } else {
            // Legacy format - keep for backwards compatibility but shouldn't be used
            ctx.respond("This button format is deprecated. Please use the VC group join button.", true);
        }
    }

    @Override
    public String getName() {
        return "roster_join";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}
