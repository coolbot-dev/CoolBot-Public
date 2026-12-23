package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.CustomComponentsV2;
import dev.coolbot.bot.interactions.other.handler.EntitySelectInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IEntitySelectInteraction;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.exceptions.HierarchyException;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class ComponentsV2EntitySelectHandler implements IEntitySelectInteraction {

    @Override
    public void handle(EntitySelectInteractionContext ctx) {
        String customId = ctx.getId();
        
        // Handle entity select: componentsv2_es_{componentsV2Id}_{selectIndex}
        if (!customId.startsWith("componentsv2_es_")) {
            ctx.respond("Invalid entity select format!", true);
            return;
        }
        
        String[] parts = customId.split("_");
        if (parts.length < 4) {
            ctx.respond("Invalid entity select format!", true);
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
        
        // Check required role
        if (selectData.getRequiredRole() != null) {
            Role requiredRole = ctx.getGuild().getRoleById(selectData.getRequiredRole());
            if (requiredRole == null || !ctx.getMember().getRoles().contains(requiredRole)) {
                ctx.respond("You don't have the required role to use this select menu!", true);
                return;
            }
        }
        
        // Get selected entities based on type
        List<net.dv8tion.jda.api.entities.ISnowflake> selectedEntities = new ArrayList<>();
        String entityType = selectData.getEntityType().toLowerCase();
        
        switch (entityType) {
            case "user":
                selectedEntities.addAll(ctx.getEvent().getMentions().getUsers());
                break;
            case "role":
                selectedEntities.addAll(ctx.getEvent().getMentions().getRoles());
                break;
            default:
                ctx.respond("Unsupported entity type!", true);
                return;
        }
        
        if (selectedEntities.isEmpty()) {
            ctx.respond("No entities selected!", true);
            return;
        }
        
        Member interactingMember = ctx.getMember();
        
        // For role selects, directly toggle roles on the user who selected them
        if ("role".equals(entityType)) {
            List<Role> rolesAdded = new ArrayList<>();
            List<Role> rolesRemoved = new ArrayList<>();
            
            try {
                for (net.dv8tion.jda.api.entities.ISnowflake entity : selectedEntities) {
                    Role role = ctx.getGuild().getRoleById(entity.getId());
                    if (role != null) {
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
            return;
        }
        
        // For user selects, show action buttons (existing behavior)
        // Build ephemeral message with action buttons for each selected entity
        StringBuilder messageBuilder = new StringBuilder();
        messageBuilder.append("**Selected ").append(selectData.getEntityType()).append("(s):**\n");
        
        List<Button> allButtons = new ArrayList<>();
        
        for (net.dv8tion.jda.api.entities.ISnowflake entity : selectedEntities) {
            String entityId = entity.getId();
            String entityDisplay = getEntityDisplay(ctx, entity, selectData.getEntityType());
            messageBuilder.append("• ").append(entityDisplay).append("\n");
            
            // Add action buttons for this entity
            if (selectData.getActionButtons() != null) {
                for (int i = 0; i < selectData.getActionButtons().size(); i++) {
                    CustomComponentsV2.ButtonActionData buttonData = selectData.getActionButtons().get(i);
                    
                    // Build customId: componentsv2_es_btn_{componentsV2Id}_{selectIndex}_{buttonIndex}_{actionType}_{entityId}
                    String buttonCustomId = String.format("componentsv2_es_btn_%s_%s_%d_%s_%s",
                        componentsV2Id, selectIndex, i, buttonData.getActionType(), entityId);
                    
                    ButtonStyle style = ButtonStyle.PRIMARY;
                    if (buttonData.getStyle() != null) {
                        switch (buttonData.getStyle().toLowerCase()) {
                            case "primary":
                                style = ButtonStyle.PRIMARY;
                                break;
                            case "secondary":
                                style = ButtonStyle.SECONDARY;
                                break;
                            case "success":
                                style = ButtonStyle.SUCCESS;
                                break;
                            case "danger":
                                style = ButtonStyle.DANGER;
                                break;
                        }
                    }
                    
                    // Discord requires buttons to have either a label or emoji
                    String label = buttonData.getLabel();
                    String emoji = buttonData.getEmoji();
                    
                    // Use default label if both are missing
                    if ((label == null || label.isEmpty()) && (emoji == null || emoji.isEmpty())) {
                        // Default label based on action type
                        if (buttonData.getActionType() != null) {
                            switch (buttonData.getActionType()) {
                                case "add_role":
                                    label = "Add Role";
                                    break;
                                case "remove_role":
                                    label = "Remove Role";
                                    break;
                                case "kick_user":
                                    label = "Kick User";
                                    break;
                                case "timeout_user":
                                    label = "Timeout User";
                                    break;
                                default:
                                    label = "Action";
                                    break;
                            }
                        } else {
                            label = "Button";
                        }
                    }
                    
                    // Use empty string as fallback if label is null (but emoji exists)
                    if (label == null || label.isEmpty()) {
                        label = "";
                    }
                    
                    Button button = Button.of(style, buttonCustomId, label);
                    
                    // Add emoji if present
                    if (emoji != null && !emoji.isEmpty()) {
                        try {
                            // Try to parse as Unicode emoji or custom emoji
                            button = button.withEmoji(net.dv8tion.jda.api.entities.emoji.Emoji.fromUnicode(emoji));
                        } catch (Exception e) {
                            // If Unicode parsing fails, try as custom emoji format (e.g., <:name:id>)
                            try {
                                button = button.withEmoji(net.dv8tion.jda.api.entities.emoji.Emoji.fromFormatted(emoji));
                            } catch (Exception e2) {
                                // If both fail, just use the label (button will still be valid if label exists)
                                Log.warn("Failed to parse emoji: " + emoji);
                            }
                        }
                    }
                    
                    allButtons.add(button);
                }
            }
        }
        
        // Build action rows (max 5 buttons per row)
        List<ActionRow> actionRows = new ArrayList<>();
        for (int i = 0; i < allButtons.size(); i += 5) {
            int endIndex = Math.min(i + 5, allButtons.size());
            actionRows.add(ActionRow.of(allButtons.subList(i, endIndex)));
        }
        
        // Send ephemeral follow-up with action buttons
        ctx.getEvent().getHook().sendMessage(messageBuilder.toString())
            .setEphemeral(true)
            .setComponents(actionRows)
            .queue(
                success -> {},
                error -> {
                    Log.logStackTrace(error);
                    ctx.respond("Failed to show action buttons: " + error.getMessage(), true);
                }
            );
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
    
    private String getEntityDisplay(EntitySelectInteractionContext ctx, net.dv8tion.jda.api.entities.ISnowflake entity, String entityType) {
        switch (entityType.toLowerCase()) {
            case "user":
                Member member = ctx.getGuild().getMemberById(entity.getId());
                if (member != null) {
                    return member.getAsMention() + " (" + member.getUser().getName() + ")";
                }
                return "User " + entity.getId();
            case "role":
                Role role = ctx.getGuild().getRoleById(entity.getId());
                if (role != null) {
                    return role.getAsMention() + " (" + role.getName() + ")";
                }
                return "Role " + entity.getId();
            default:
                return entity.getId();
        }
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

