package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Handler for the "timeout_member" block type.
 * Times out (mutes) a member for a specified duration.
 */
public class TimeoutMemberBlockHandler {
    
    public static void register(WorkflowBlockRegistry registry) {
        // Register handler
        registry.registerBlock("timeout_member", TimeoutMemberBlockHandler::execute);
        
        // Register definition
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "timeout_member",
            "timeout_member",
            "Timeout Member",
            "Discord",
            "Timeout (mute) a member for a duration",
            "#3B82F6", // Discord - Blue
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("member_id", "template", "Member", "The member to timeout (supports Liquid templates)", true),
                new WorkflowBlockDefinition.BlockInput("duration_minutes", "number", "Duration (Minutes)", "Timeout duration in minutes (max 28 days)", true),
                new WorkflowBlockDefinition.BlockInput("reason", "template", "Reason", "Reason for the timeout (optional)", false)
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
                context.logError("Timeout member block: No guild available");
                return outputs;
            }
            
            LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
            Map<String, Object> templateContext = engine.buildContext(context);
            
            // Get member ID
            Object memberIdObj = nodeData.get("member_id");
            if (memberIdObj == null) {
                context.logError("Timeout member block missing 'member_id' field");
                return outputs;
            }
            String memberId = engine.render(memberIdObj.toString(), templateContext);
            
            // Get duration
            Object durationObj = nodeData.get("duration_minutes");
            if (durationObj == null) {
                context.logError("Timeout member block missing 'duration_minutes' field");
                return outputs;
            }
            int durationMinutesValue = 0;
            if (durationObj instanceof Number) {
                durationMinutesValue = ((Number) durationObj).intValue();
            } else {
                try {
                    durationMinutesValue = Integer.parseInt(durationObj.toString());
                } catch (NumberFormatException e) {
                    context.logError("Invalid duration_minutes value");
                    return outputs;
                }
            }
            
            // Clamp to max 28 days (40320 minutes)
            final int durationMinutes = Math.max(0, Math.min(40320, durationMinutesValue));
            
            // Get reason (optional)
            String reason = null;
            Object reasonObj = nodeData.get("reason");
            if (reasonObj != null) {
                reason = engine.render(reasonObj.toString(), templateContext);
            }
            
            // Get member
            Member member = guild.getMemberById(memberId);
            if (member == null) {
                context.logError("Timeout member block: Member not found: " + memberId);
                return outputs;
            }
            
            // Calculate timeout end time
            java.time.OffsetDateTime timeoutUntil = java.time.OffsetDateTime.now().plusMinutes(durationMinutes);
            
            // Timeout member
            member.timeoutUntil(timeoutUntil)
                .reason(reason)
                .queue(
                    success -> context.log("Successfully timed out member " + member.getEffectiveName() + " for " + durationMinutes + " minutes"),
                    failure -> context.logError("Failed to timeout member: " + failure.getMessage(), failure)
                );
            
            outputs.put("success", true);
            outputs.put("flow_out", true);
            
        } catch (Exception e) {
            context.logError("Error in timeout_member block", e);
            throw e;
        }
        
        return outputs;
    }
}

