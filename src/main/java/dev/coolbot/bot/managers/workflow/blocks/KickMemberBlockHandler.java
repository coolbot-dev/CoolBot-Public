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
 * Handler for the "kick_member" block type.
 * Kicks a member from the guild.
 */
public class KickMemberBlockHandler {
    
    public static void register(WorkflowBlockRegistry registry) {
        // Register handler
        registry.registerBlock("kick_member", KickMemberBlockHandler::execute);
        
        // Register definition
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "kick_member",
            "kick_member",
            "Kick Member",
            "Discord",
            "Kick a member from the server",
            "#3B82F6", // Discord - Blue
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("member_id", "template", "Member", "The member to kick (supports Liquid templates)", true),
                new WorkflowBlockDefinition.BlockInput("reason", "template", "Reason", "Reason for the kick (optional)", false)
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
                context.logError("Kick member block: No guild available");
                return outputs;
            }
            
            LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
            Map<String, Object> templateContext = engine.buildContext(context);
            
            // Get member ID
            Object memberIdObj = nodeData.get("member_id");
            if (memberIdObj == null) {
                context.logError("Kick member block missing 'member_id' field");
                return outputs;
            }
            String memberId = engine.render(memberIdObj.toString(), templateContext);
            
            // Get reason (optional)
            String reason = null;
            Object reasonObj = nodeData.get("reason");
            if (reasonObj != null) {
                reason = engine.render(reasonObj.toString(), templateContext);
            }
            
            // Get member
            Member member = guild.getMemberById(memberId);
            if (member == null) {
                context.logError("Kick member block: Member not found: " + memberId);
                return outputs;
            }
            
            // Kick member
            guild.kick(member.getUser()).reason(reason).queue(
                success -> context.log("Successfully kicked member " + member.getEffectiveName()),
                failure -> context.logError("Failed to kick member: " + failure.getMessage(), failure)
            );
            
            outputs.put("success", true);
            outputs.put("flow_out", true);
            
        } catch (Exception e) {
            context.logError("Error in kick_member block", e);
            throw e;
        }
        
        return outputs;
    }
}

