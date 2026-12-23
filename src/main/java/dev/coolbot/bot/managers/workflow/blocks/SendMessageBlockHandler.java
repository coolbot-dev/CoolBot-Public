package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import dev.coolbot.bot.messages.MessageTemplate;
import net.dv8tion.jda.api.components.actionrow.ActionRow;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Handler for the "send_reply" block type.
 * Sends a message as a reply to the interaction.
 */
public class SendMessageBlockHandler {

    public static void register(WorkflowBlockRegistry registry) {
        registry.registerBlock("send_reply", SendMessageBlockHandler::execute);

        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "send_reply",
            "send_reply",
            "Send Current Message",
            "Discord",
            "Send using the current workflow context. Interactions reply normally; message triggers post in the current channel.",
            "#3B82F6",
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("message", "template", "Message", "The message content (supports Liquid templates)", false),
                new WorkflowBlockDefinition.BlockInput("ephemeral", "boolean", "Ephemeral", "Only visible to the user who triggered the command", false, false, null),
                new WorkflowBlockDefinition.BlockInput("use_embed", "boolean", "Use Embed", "Send as an embed instead of plain text", false, false, null),
                new WorkflowBlockDefinition.BlockInput("embed_title", "template", "Embed Title", "Embed title (if use_embed is true)", false),
                new WorkflowBlockDefinition.BlockInput("embed_description", "template", "Embed Description", "Embed description (if use_embed is true)", false),
                new WorkflowBlockDefinition.BlockInput("embed_color", "string", "Embed Color", "Embed color (hex format, e.g., #FF0000)", false, "#5865F2", null),
                new WorkflowBlockDefinition.BlockInput("embed_footer", "template", "Embed Footer", "Embed footer text", false),
                new WorkflowBlockDefinition.BlockInput("embed_thumbnail", "template", "Embed Thumbnail URL", "Image URL for thumbnail", false),
                new WorkflowBlockDefinition.BlockInput("embed_image", "template", "Embed Image URL", "Image URL for main image", false),
                new WorkflowBlockDefinition.BlockInput("use_components", "boolean", "Use Components", "Add buttons or select menu", false, false, null),
                new WorkflowBlockDefinition.BlockInput("buttons", "array", "Buttons", "Array of button definitions: {label, workflow_id, style}", false),
                new WorkflowBlockDefinition.BlockInput("select_menu", "object", "Select Menu", "Select menu definition: {placeholder, workflow_id, options: [{label, value}]}", false)
            ),
            Arrays.asList(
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

            boolean ephemeral = false;
            Object ephemeralObj = nodeData.get("ephemeral");
            if (ephemeralObj instanceof Boolean boolValue) {
                ephemeral = boolValue;
            } else if (ephemeralObj instanceof String stringValue) {
                ephemeral = Boolean.parseBoolean(stringValue);
            }

            MessageTemplate messageTemplate = WorkflowMessageTemplateSupport.resolveMessageTemplate(nodeData, context, true);
            List<ActionRow> actionRows = WorkflowComponentBuilder.buildActionRows(nodeData, context, engine, templateContext);

            if (context.isDryRun()) {
                Map<String, Object> preview = WorkflowMessageTemplateSupport.buildPreview(messageTemplate);
                preview.put("ephemeral", ephemeral);
                preview.put("components", WorkflowComponentBuilder.describeComponents(nodeData));
                context.addSideEffectPreview("send_reply", preview);
                outputs.put("flow_out", true);
                return outputs;
            }

            if (!WorkflowMessageTemplateSupport.sendCurrentContextMessage(context, messageTemplate, actionRows, ephemeral, outputs)) {
                return outputs;
            }

            outputs.put("flow_out", true);
        } catch (Exception e) {
            context.logError("Error in send_reply block", e);
            throw e;
        }

        return outputs;
    }
}
