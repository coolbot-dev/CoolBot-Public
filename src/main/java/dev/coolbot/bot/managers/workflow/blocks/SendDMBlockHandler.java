package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import dev.coolbot.bot.messages.MessageTemplate;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.entities.User;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Handler for the "send_dm" block type.
 * Sends a direct message to a user.
 */
public class SendDMBlockHandler {

    public static void register(WorkflowBlockRegistry registry) {
        registry.registerBlock("send_dm", SendDMBlockHandler::execute);

        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "send_dm",
            "send_dm",
            "Send DM",
            "Discord",
            "Send a direct message to a user",
            "#3B82F6",
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("user_id", "template", "User", "The user to send a DM to (supports Liquid templates)", true),
                new WorkflowBlockDefinition.BlockInput("message", "template", "Message", "The message content (supports Liquid templates)", false),
                new WorkflowBlockDefinition.BlockInput("use_embed", "boolean", "Use Embed", "Send as an embed instead of plain text", false, false, null),
                new WorkflowBlockDefinition.BlockInput("embed_title", "template", "Embed Title", "Embed title (if use_embed is true)", false),
                new WorkflowBlockDefinition.BlockInput("embed_description", "template", "Embed Description", "Embed description (if use_embed is true)", false),
                new WorkflowBlockDefinition.BlockInput("embed_color", "string", "Embed Color", "Embed color (hex format, e.g., #FF0000)", false, "#5865F2", null),
                new WorkflowBlockDefinition.BlockInput("embed_footer", "template", "Embed Footer", "Embed footer text", false),
                new WorkflowBlockDefinition.BlockInput("embed_thumbnail", "template", "Embed Thumbnail URL", "Image URL for thumbnail", false),
                new WorkflowBlockDefinition.BlockInput("embed_image", "template", "Embed Image URL", "Image URL for main image", false),
                new WorkflowBlockDefinition.BlockInput("use_components", "boolean", "Use Components", "Add buttons, select menu, or modal", false, false, null),
                new WorkflowBlockDefinition.BlockInput("buttons", "array", "Buttons", "Array of button definitions: {label, workflow_id, style}", false),
                new WorkflowBlockDefinition.BlockInput("select_menu", "object", "Select Menu", "Select menu definition: {placeholder, workflow_id, options: [{label, value}]}", false),
                new WorkflowBlockDefinition.BlockInput("modal", "object", "Modal", "Modal definition: {title, fields: [{label, placeholder, required}]}", false)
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
            LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
            Map<String, Object> templateContext = engine.buildContext(context);

            Object userIdObj = nodeData.get("user_id");
            if (userIdObj == null) {
                context.logError("Send DM block missing 'user_id' field");
                return outputs;
            }
            String userId = engine.render(userIdObj.toString(), templateContext);
            if (userId != null) {
                userId = userId.trim();
            }
            if (userId == null || userId.isEmpty()) {
                context.logError("Send DM block: User ID is empty after rendering");
                return outputs;
            }

            User user = context.getGuild().getJDA().getUserById(userId);
            if (user == null) {
                try {
                    user = context.getGuild().getJDA().retrieveUserById(userId).complete();
                } catch (Exception e) {
                    context.logError("Send DM block: User not found: " + userId);
                    return outputs;
                }
            }
            if (user == null) {
                context.logError("Send DM block: User not found: " + userId);
                return outputs;
            }

            MessageTemplate messageTemplate = WorkflowMessageTemplateSupport.resolveMessageTemplate(nodeData, context, false);
            List<ActionRow> actionRows = WorkflowComponentBuilder.buildActionRows(nodeData, context, engine, templateContext);

            if (context.isDryRun()) {
                Map<String, Object> preview = WorkflowMessageTemplateSupport.buildPreview(messageTemplate);
                preview.put("userId", user.getId());
                preview.put("userName", user.getName());
                preview.put("components", WorkflowComponentBuilder.describeComponents(nodeData));
                context.addSideEffectPreview("send_dm", preview);
                outputs.put("success", true);
                outputs.put("flow_out", true);
                return outputs;
            }

            if (!WorkflowMessageTemplateSupport.sendDirectMessage(user, context, messageTemplate, actionRows, outputs)) {
                return outputs;
            }

            outputs.put("success", true);
            outputs.put("flow_out", true);
        } catch (Exception e) {
            context.logError("Error in send_dm block", e);
            throw e;
        }

        return outputs;
    }
}
