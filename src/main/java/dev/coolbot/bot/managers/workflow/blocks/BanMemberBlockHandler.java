package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Handler for the "ban_member" block type.
 * Bans a member from the guild.
 */
public class BanMemberBlockHandler {
    
    public static void register(WorkflowBlockRegistry registry) {
        // Register handler
        registry.registerBlock("ban_member", BanMemberBlockHandler::execute);
        
        // Register definition
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "ban_member",
            "ban_member",
            "Ban Member",
            "Discord",
            "Ban a member from the server",
            "#3B82F6", // Discord - Blue
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("member_id", "template", "Member", "The member to ban (supports Liquid templates)", true),
                new WorkflowBlockDefinition.BlockInput("reason", "template", "Reason", "Reason for the ban (optional)", false),
                new WorkflowBlockDefinition.BlockInput("delete_days", "number", "Delete Days", "Number of days of messages to delete (0-7, default: 0)", false, 0, null)
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("success", "boolean", "Success"),
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        );
        registry.registerBlockDefinition(definition);
    }
    
    private static Map<String, Object> execute(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        
        try {
            Guild guild = context.getGuild();
            if (guild == null) {
                context.logError("Ban member block: No guild available");
                return outputs;
            }
            
            LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
            Map<String, Object> templateContext = engine.buildContext(context);
            
            // Get member ID
            Object memberIdObj = nodeData.get("member_id");
            if (memberIdObj == null) {
                context.logError("Ban member block missing 'member_id' field");
                return outputs;
            }
            String memberId = engine.render(memberIdObj.toString(), templateContext);
            
            // Get reason (optional)
            String reason = null;
            Object reasonObj = nodeData.get("reason");
            if (reasonObj != null) {
                reason = engine.render(reasonObj.toString(), templateContext);
            }
            
            // Get delete days (default: 0)
            int deleteDays = 0;
            Object deleteDaysObj = nodeData.get("delete_days");
            if (deleteDaysObj != null) {
                if (deleteDaysObj instanceof Number) {
                    deleteDays = ((Number) deleteDaysObj).intValue();
                } else {
                    try {
                        deleteDays = Integer.parseInt(deleteDaysObj.toString());
                    } catch (NumberFormatException e) {
                        context.log("Invalid delete_days value, using 0");
                    }
                }
            }
            // Clamp to 0-7
            deleteDays = Math.max(0, Math.min(7, deleteDays));
            
            // Get user (can be member or just user ID)
            final User user;
            User tempUser = guild.getJDA().getUserById(memberId);
            if (tempUser == null) {
                // Try as member first
                Member member = guild.getMemberById(memberId);
                if (member != null) {
                    tempUser = member.getUser();
                } else {
                    // Ban by ID even if not in guild
                    try {
                        tempUser = guild.getJDA().retrieveUserById(memberId).complete();
                    } catch (Exception e) {
                        context.logError("Ban member block: User not found: " + memberId);
                        return outputs;
                    }
                }
            }
            
            if (tempUser == null) {
                context.logError("Ban member block: User not found: " + memberId);
                return outputs;
            }
            
            user = tempUser;

            if (context.isDryRun()) {
                Map<String, Object> preview = new HashMap<>();
                preview.put("memberId", user.getId());
                preview.put("memberName", user.getName());
                preview.put("reason", reason);
                preview.put("deleteDays", deleteDays);
                context.addSideEffectPreview("ban_member", preview);
                outputs.put("success", true);
                outputs.put("flow_out", true);
                return outputs;
            }
            
            // Ban user
            guild.ban(user, deleteDays, java.util.concurrent.TimeUnit.DAYS)
                .reason(reason)
                .queue(
                    success -> context.log("Successfully banned user " + user.getName()),
                    failure -> context.logError("Failed to ban user: " + failure.getMessage(), failure)
                );
            
            outputs.put("success", true);
            outputs.put("flow_out", true);
            
        } catch (Exception e) {
            context.logError("Error in ban_member block", e);
            throw e;
        }
        
        return outputs;
    }
}
