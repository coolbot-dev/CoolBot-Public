package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.CustomComponentsV2;
import dev.coolbot.bot.interactions.other.handler.ISSMInteraction;
import dev.coolbot.bot.interactions.other.handler.SSMInteractionContext;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.exceptions.HierarchyException;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class ComponentsV2StringSelectHandler implements ISSMInteraction {

    @Override
    public void handle(SSMInteractionContext ctx) {
        String customId = ctx.getId();
        
        // Handle string select for role selects with allowed roles: componentsv2_es_{componentsV2Id}_{selectIndex}
        if (!customId.startsWith("componentsv2_es_")) {
            return; // Not our handler
        }
        
        String[] parts = customId.split("_");
        if (parts.length < 4) {
            ctx.respond("Invalid select format!", true);
            return;
        }
        
        String componentsV2Id = parts[2];
        String selectIndex = parts[3];
        
        Optional<CustomComponentsV2> componentsV2Opt = DBUtils.findComponentsV2ByID(componentsV2Id);
        if (componentsV2Opt.isEmpty()) {
            ctx.respond("ComponentsV2 message not found!", true);
            return;
        }
        
        CustomComponentsV2 componentsV2 = componentsV2Opt.get();
        
        // Find the entity select configuration
        CustomComponentsV2.EntitySelectActionData selectData = findEntitySelectData(componentsV2, Integer.parseInt(selectIndex));
        if (selectData == null) {
            ctx.respond("Entity select configuration not found!", true);
            return;
        }
        
        // Only handle role selects
        if (!"role".equals(selectData.getEntityType().toLowerCase())) {
            return;
        }
        
        // Check required role
        if (selectData.getRequiredRole() != null) {
            Role requiredRole = ctx.getGuild().getRoleById(selectData.getRequiredRole());
            if (requiredRole == null || !ctx.getMember().getRoles().contains(requiredRole)) {
                ctx.respond("You don't have the required role to use this select menu!", true);
                return;
            }
        }
        
        // Get selected role IDs from string select values
        List<String> selectedRoleIds = ctx.getEvent().getValues();
        if (selectedRoleIds.isEmpty()) {
            ctx.respond("No roles selected!", true);
            return;
        }
        
        Member interactingMember = ctx.getMember();
        List<Role> rolesAdded = new ArrayList<>();
        List<Role> rolesRemoved = new ArrayList<>();
        
        try {
            for (String roleId : selectedRoleIds) {
                Role role = ctx.getGuild().getRoleById(roleId);
                if (role != null) {
                    // Validate role is in allowed list if configured
                    if (selectData.getAllowedRoles() != null && !selectData.getAllowedRoles().isEmpty()) {
                        if (!selectData.getAllowedRoles().contains(roleId)) {
                            continue; // Skip roles not in allowed list
                        }
                    }
                    
                    if (interactingMember.getRoles().contains(role)) {
                        ctx.getGuild().removeRoleFromMember(interactingMember, role).queue();
                        rolesRemoved.add(role);
                    } else {
                        ctx.getGuild().addRoleToMember(interactingMember, role).queue();
                        rolesAdded.add(role);
                    }
                }
            }
            
            StringBuilder response = new StringBuilder();
            if (!rolesAdded.isEmpty()) {
                response.append("✓ Added roles: ");
                for (int i = 0; i < rolesAdded.size(); i++) {
                    if (i > 0) response.append(", ");
                    response.append(rolesAdded.get(i).getAsMention());
                }
                response.append("\n");
            }
            if (!rolesRemoved.isEmpty()) {
                response.append("✓ Removed roles: ");
                for (int i = 0; i < rolesRemoved.size(); i++) {
                    if (i > 0) response.append(", ");
                    response.append(rolesRemoved.get(i).getAsMention());
                }
            }
            
            if (response.length() == 0) {
                response.append("No roles were modified.");
            }
            
            ctx.respond(response.toString(), true);
        } catch (InsufficientPermissionException e) {
            ctx.respond("Bot doesn't have permission to modify roles!", true);
            Log.logStackTrace(e);
        } catch (HierarchyException e) {
            ctx.respond("Cannot modify roles higher than the bot's highest role!", true);
            Log.logStackTrace(e);
        } catch (Exception e) {
            ctx.respond("An error occurred: " + e.getMessage(), true);
            Log.logStackTrace(e);
        }
    }
    
    private CustomComponentsV2.EntitySelectActionData findEntitySelectData(CustomComponentsV2 componentsV2, int selectIndex) {
        if (componentsV2.getActionRows() == null) {
            return null;
        }
        
        int currentIndex = 0;
        for (CustomComponentsV2.ActionRowData row : componentsV2.getActionRows()) {
            if (row.getEntitySelects() != null) {
                for (CustomComponentsV2.EntitySelectActionData select : row.getEntitySelects()) {
                    if (currentIndex == selectIndex) {
                        return select;
                    }
                    currentIndex++;
                }
            }
        }
        return null;
    }

    @Override
    public String getName() {
        return "componentsv2_es";
    }

    @Override
    public boolean canDefer() {
        return true;
    }
}

