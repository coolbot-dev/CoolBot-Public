package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Handler for the "remove_role" block type.
 * Removes a role from a member.
 */
public class RemoveRoleBlockHandler {
    
    public static void register(WorkflowBlockRegistry registry) {
        // Register handler
        registry.registerBlock("remove_role", RemoveRoleBlockHandler::execute);
        
        // Register definition
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "remove_role",
            "remove_role",
            "Remove Role",
            "Discord",
            "Remove a role from a user",
            "#3B82F6", // Discord - Blue
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("role_id", "role", "Role", "The role to remove", true),
                new WorkflowBlockDefinition.BlockInput("member_id", "user", "Member", "The member to remove the role from (defaults to command user)", false)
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
                context.logError("Remove role block: No guild available");
                return outputs;
            }
            
            // Get role ID (can be template)
            Object roleIdObj = nodeData.get("role_id");
            if (roleIdObj == null) {
                context.logError("Remove role block missing 'role_id' field");
                return outputs;
            }
            String roleId = roleIdObj.toString();
            
            // Render if template
            if (roleId.contains("{{") || roleId.contains("{%")) {
                LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
                Map<String, Object> templateContext = engine.buildContext(context);
                roleId = engine.render(roleId, templateContext);
            }
            
            // Get target member (default to command user)
            Member targetMember = context.getMember();
            Object memberIdObj = nodeData.get("member_id");
            if (memberIdObj != null) {
                String memberId = memberIdObj.toString();
                if (memberId.contains("{{") || memberId.contains("{%")) {
                    LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
                    Map<String, Object> templateContext = engine.buildContext(context);
                    memberId = engine.render(memberId, templateContext);
                }
                Member foundMember = guild.getMemberById(memberId);
                if (foundMember == null) {
                    context.logError("Remove role block: Member not found: " + memberId);
                    return outputs;
                }
                targetMember = foundMember;
            }
            
            if (targetMember == null) {
                context.logError("Remove role block: No target member available");
                return outputs;
            }
            
            // Get role
            Role role = guild.getRoleById(roleId);
            if (role == null) {
                context.logError("Remove role block: Role not found: " + roleId);
                return outputs;
            }

            if (context.isDryRun()) {
                Map<String, Object> preview = new HashMap<>();
                preview.put("roleId", role.getId());
                preview.put("roleName", role.getName());
                preview.put("memberId", targetMember.getId());
                preview.put("memberName", targetMember.getEffectiveName());
                context.addSideEffectPreview("remove_role", preview);
                outputs.put("success", true);
                outputs.put("flow_out", true);
                return outputs;
            }
            
            // Store final references for lambda
            final Member finalTargetMember = targetMember;
            final Role finalRole = role;
            
            // Remove role
            guild.removeRoleFromMember(finalTargetMember, finalRole).queue(
                success -> context.log("Successfully removed role " + finalRole.getName() + " from " + finalTargetMember.getEffectiveName()),
                failure -> context.logError("Failed to remove role: " + failure.getMessage(), failure)
            );
            
            outputs.put("success", true);
            outputs.put("flow_out", true);
            
        } catch (Exception e) {
            context.logError("Error in remove_role block", e);
            throw e;
        }
        
        return outputs;
    }
}
