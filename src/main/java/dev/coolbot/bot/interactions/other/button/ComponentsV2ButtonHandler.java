package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.CustomComponentsV2;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.exceptions.HierarchyException;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class ComponentsV2ButtonHandler implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        String customId = ctx.getId();
        
        // Handle self-service buttons: componentsv2_btn_{componentsV2Id}_{buttonIndex}_{actionType}
        // Note: actionType may contain underscores (e.g., "toggle_role_self"), so we need to parse carefully
        if (customId.startsWith("componentsv2_btn_")) {
            String[] parts = customId.split("_");
            if (parts.length < 5) {
                ctx.respond("Invalid button format!", true);
                return;
            }
            
            // Format: componentsv2_btn_{componentsV2Id}_{buttonIndex}_{actionType}
            // parts[0] = "componentsv2"
            // parts[1] = "btn"
            // parts[2] = componentsV2Id
            // parts[3] = buttonIndex
            // parts[4+] = actionType (may have underscores)
            
            String componentsV2Id = parts[2];
            String buttonIndex = parts[3];
            
            // Reconstruct actionType from remaining parts (parts[4] onwards)
            StringBuilder actionTypeBuilder = new StringBuilder();
            for (int i = 4; i < parts.length; i++) {
                if (i > 4) actionTypeBuilder.append("_");
                actionTypeBuilder.append(parts[i]);
            }
            String actionType = actionTypeBuilder.toString();
            
            Optional<CustomComponentsV2> componentsV2Opt = DBUtils.findComponentsV2ByID(componentsV2Id);
            if (componentsV2Opt.isEmpty()) {
                ctx.respond("ComponentsV2 message not found!", true);
                return;
            }
            
            CustomComponentsV2 componentsV2 = componentsV2Opt.get();
            
            // Find the button configuration
            CustomComponentsV2.ButtonActionData buttonData = findButtonData(componentsV2, Integer.parseInt(buttonIndex));
            if (buttonData == null) {
                ctx.respond("Button configuration not found!", true);
                return;
            }
            
            // Check required role
            if (buttonData.getConfig() != null && buttonData.getConfig().getRequiredRole() != null) {
                Role requiredRole = ctx.getGuild().getRoleById(buttonData.getConfig().getRequiredRole());
                if (requiredRole == null || !ctx.getMember().getRoles().contains(requiredRole)) {
                    ctx.respond("You don't have the required role to use this button!", true);
                    return;
                }
            }
            
            // Execute self-service action on the clicking user
            executeSelfServiceAction(ctx, actionType, buttonData.getConfig(), ctx.getMember());
            
        } 
        // Handle entity select action buttons: componentsv2_es_btn_{componentsV2Id}_{selectIndex}_{buttonIndex}_{actionType}_{entityId}
        else if (customId.startsWith("componentsv2_es_btn_")) {
            // Format: componentsv2_es_btn_{componentsV2Id}_{selectIndex}_{buttonIndex}_{actionType}_{entityId}
            // Note: actionType may contain underscores (e.g., "add_role"), so we need to parse carefully
            // The entityId is always the last part (a snowflake), so we can work backwards
            String[] parts = customId.split("_");
            if (parts.length < 8) {
                ctx.respond("Invalid button format!", true);
                return;
            }
            
            // Last part is always the entityId
            String entityId = parts[parts.length - 1];
            
            // Second-to-last part might be part of actionType or the full actionType
            // We know the structure: componentsv2_es_btn_{id}_{selectIdx}_{btnIdx}_{actionType}_{entityId}
            // So parts[0-2] are "componentsv2", "es", "btn"
            // parts[3] = componentsV2Id
            // parts[4] = selectIndex
            // parts[5] = buttonIndex
            // parts[6] to parts[length-2] = actionType (may have underscores)
            // parts[length-1] = entityId
            
            String componentsV2Id = parts[3];
            String selectIndex = parts[4];
            String buttonIndex = parts[5];
            
            // Reconstruct actionType from remaining parts (parts[6] to parts[length-2])
            StringBuilder actionTypeBuilder = new StringBuilder();
            for (int i = 6; i < parts.length - 1; i++) {
                if (i > 6) actionTypeBuilder.append("_");
                actionTypeBuilder.append(parts[i]);
            }
            String actionType = actionTypeBuilder.toString();
            
            Optional<CustomComponentsV2> componentsV2Opt = DBUtils.findComponentsV2ByID(componentsV2Id);
            if (componentsV2Opt.isEmpty()) {
                ctx.respond("ComponentsV2 message not found!", true);
                return;
            }
            
            CustomComponentsV2 componentsV2 = componentsV2Opt.get();
            
            // Find the entity select and button configuration
            CustomComponentsV2.EntitySelectActionData selectData = findEntitySelectData(componentsV2, Integer.parseInt(selectIndex));
            if (selectData == null) {
                ctx.respond("Entity select configuration not found!", true);
                return;
            }
            
            CustomComponentsV2.ButtonActionData buttonData = findButtonDataFromSelect(selectData, Integer.parseInt(buttonIndex));
            if (buttonData == null) {
                ctx.respond("Button configuration not found!", true);
                return;
            }
            
            // Check required role
            if (selectData.getRequiredRole() != null) {
                Role requiredRole = ctx.getGuild().getRoleById(selectData.getRequiredRole());
                if (requiredRole == null || !ctx.getMember().getRoles().contains(requiredRole)) {
                    ctx.respond("You don't have the required role to use this!", true);
                    return;
                }
            }
            
            // Get target entity based on entity type
            Member targetMember = null;
            Role targetRole = null;
            
            switch (selectData.getEntityType().toLowerCase()) {
                case "user":
                    targetMember = ctx.getGuild().getMemberById(entityId);
                    if (targetMember == null) {
                        ctx.respond("User not found!", true);
                        return;
                    }
                    break;
                case "role":
                    targetRole = ctx.getGuild().getRoleById(entityId);
                    if (targetRole == null) {
                        ctx.respond("Role not found!", true);
                        return;
                    }
                    break;
                default:
                    ctx.respond("Unsupported entity type!", true);
                    return;
            }
            
            // Execute action on target entity
            executeTargetAction(ctx, actionType, buttonData.getConfig(), targetMember, targetRole);
        } else {
            ctx.respond("Unknown button type!", true);
        }
    }
    
    private CustomComponentsV2.ButtonActionData findButtonData(CustomComponentsV2 componentsV2, int buttonIndex) {
        if (componentsV2.getActionRows() == null) {
            return null;
        }
        
        int currentIndex = 0;
        for (CustomComponentsV2.ActionRowData row : componentsV2.getActionRows()) {
            if (row.getButtons() != null) {
                for (CustomComponentsV2.ButtonActionData button : row.getButtons()) {
                    if (currentIndex == buttonIndex) {
                        return button;
                    }
                    currentIndex++;
                }
            }
        }
        return null;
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
    
    private CustomComponentsV2.ButtonActionData findButtonDataFromSelect(CustomComponentsV2.EntitySelectActionData selectData, int buttonIndex) {
        if (selectData.getActionButtons() == null || buttonIndex >= selectData.getActionButtons().size()) {
            return null;
        }
        return selectData.getActionButtons().get(buttonIndex);
    }
    
    private void executeSelfServiceAction(ButtonInteractionContext ctx, String actionType, 
                                         CustomComponentsV2.ButtonActionConfig config, Member targetMember) {
        if (config == null) {
            ctx.respond("Button configuration error!", true);
            return;
        }
        
        try {
            switch (actionType) {
                case "add_role_self":
                    if (config.getRolesToAdd() != null) {
                        for (String roleId : config.getRolesToAdd()) {
                            Role role = ctx.getGuild().getRoleById(roleId);
                            if (role != null) {
                                ctx.getGuild().addRoleToMember(targetMember, role).queue();
                            }
                        }
                        ctx.respond("✓ Roles added successfully!", true);
                    }
                    break;
                    
                case "remove_role_self":
                    if (config.getRolesToRemove() != null) {
                        for (String roleId : config.getRolesToRemove()) {
                            Role role = ctx.getGuild().getRoleById(roleId);
                            if (role != null) {
                                ctx.getGuild().removeRoleFromMember(targetMember, role).queue();
                            }
                        }
                        ctx.respond("✓ Roles removed successfully!", true);
                    }
                    break;
                    
                case "toggle_role_self":
                    if (config.getRoleToToggle() != null) {
                        Role role = ctx.getGuild().getRoleById(config.getRoleToToggle());
                        if (role != null) {
                            if (targetMember.getRoles().contains(role)) {
                                ctx.getGuild().removeRoleFromMember(targetMember, role).queue();
                                ctx.respond("✓ Role removed!", true);
                            } else {
                                ctx.getGuild().addRoleToMember(targetMember, role).queue();
                                ctx.respond("✓ Role added!", true);
                            }
                        }
                    }
                    break;
                    
                default:
                    ctx.respond("Unknown action type!", true);
            }
        } catch (InsufficientPermissionException e) {
            ctx.respond("Bot doesn't have permission to perform this action!", true);
            Log.logStackTrace(e);
        } catch (HierarchyException e) {
            ctx.respond("Cannot modify roles higher than the bot's highest role!", true);
            Log.logStackTrace(e);
        } catch (Exception e) {
            ctx.respond("An error occurred: " + e.getMessage(), true);
            Log.logStackTrace(e);
        }
    }
    
    private void executeTargetAction(ButtonInteractionContext ctx, String actionType,
                                    CustomComponentsV2.ButtonActionConfig config,
                                    Member targetMember, Role targetRole) {
        if (config == null) {
            ctx.respond("Button configuration error!", true);
            return;
        }
        
        // Check bot permissions for admin actions
        Member selfMember = ctx.getGuild().getSelfMember();
        if (actionType.equals("kick_user") || actionType.equals("timeout_user")) {
            if (!selfMember.hasPermission(Permission.KICK_MEMBERS) || !selfMember.hasPermission(Permission.MODERATE_MEMBERS)) {
                ctx.respond("Bot doesn't have permission to perform this action!", true);
                return;
            }
            if (targetMember == null) {
                ctx.respond("Target user not found!", true);
                return;
            }
            // Check if user has permission to perform admin actions
            if (!ctx.getMember().hasPermission(Permission.KICK_MEMBERS) && !ctx.getMember().hasPermission(Permission.ADMINISTRATOR)) {
                ctx.respond("You don't have permission to perform this action!", true);
                return;
            }
        }
        
        try {
            switch (actionType) {
                case "add_role":
                    if (targetMember != null && config.getRolesToAdd() != null) {
                        for (String roleId : config.getRolesToAdd()) {
                            Role role = ctx.getGuild().getRoleById(roleId);
                            if (role != null) {
                                ctx.getGuild().addRoleToMember(targetMember, role).queue();
                            }
                        }
                        ctx.respond("✓ Roles added to " + targetMember.getAsMention() + "!", true);
                    } else if (targetRole != null && config.getRolesToAdd() != null) {
                        // Add roles to all members with the target role
                        for (String roleId : config.getRolesToAdd()) {
                            Role roleToAdd = ctx.getGuild().getRoleById(roleId);
                            if (roleToAdd != null) {
                                for (Member member : ctx.getGuild().getMembersWithRoles(targetRole)) {
                                    ctx.getGuild().addRoleToMember(member, roleToAdd).queue();
                                }
                            }
                        }
                        ctx.respond("✓ Roles added to all members with " + targetRole.getAsMention() + "!", true);
                    }
                    break;
                    
                case "remove_role":
                    if (targetMember != null && config.getRolesToRemove() != null) {
                        for (String roleId : config.getRolesToRemove()) {
                            Role role = ctx.getGuild().getRoleById(roleId);
                            if (role != null) {
                                ctx.getGuild().removeRoleFromMember(targetMember, role).queue();
                            }
                        }
                        ctx.respond("✓ Roles removed from " + targetMember.getAsMention() + "!", true);
                    } else if (targetRole != null && config.getRolesToRemove() != null) {
                        // Remove roles from all members with the target role
                        for (String roleId : config.getRolesToRemove()) {
                            Role roleToRemove = ctx.getGuild().getRoleById(roleId);
                            if (roleToRemove != null) {
                                for (Member member : ctx.getGuild().getMembersWithRoles(targetRole)) {
                                    ctx.getGuild().removeRoleFromMember(member, roleToRemove).queue();
                                }
                            }
                        }
                        ctx.respond("✓ Roles removed from all members with " + targetRole.getAsMention() + "!", true);
                    }
                    break;
                    
                case "kick_user":
                    if (targetMember != null) {
                        ctx.getGuild().kick(targetMember).reason("Kicked via ComponentsV2 button").queue(
                            success -> ctx.respond("✓ " + targetMember.getAsMention() + " has been kicked!", true),
                            error -> ctx.respond("Failed to kick user: " + error.getMessage(), true)
                        );
                    }
                    break;
                    
                case "timeout_user":
                    if (targetMember != null && config.getTimeoutDuration() != null) {
                        long durationSeconds = config.getTimeoutDuration();
                        targetMember.timeoutFor(durationSeconds, TimeUnit.SECONDS).reason("Timed out via ComponentsV2 button").queue(
                            success -> ctx.respond("✓ " + targetMember.getAsMention() + " has been timed out for " + durationSeconds + " seconds!", true),
                            error -> ctx.respond("Failed to timeout user: " + error.getMessage(), true)
                        );
                    }
                    break;
                    
                default:
                    ctx.respond("Unknown action type!", true);
            }
        } catch (InsufficientPermissionException e) {
            ctx.respond("Bot doesn't have permission to perform this action!", true);
            Log.logStackTrace(e);
        } catch (HierarchyException e) {
            ctx.respond("Cannot modify roles higher than the bot's highest role!", true);
            Log.logStackTrace(e);
        } catch (Exception e) {
            ctx.respond("An error occurred: " + e.getMessage(), true);
            Log.logStackTrace(e);
        }
    }

    @Override
    public String getName() {
        return "componentsv2_btn";
    }

    @Override
    public boolean canDefer() {
        return true;
    }
}

