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
 * Handler for the "send_message" block type.
 * Sends a message to a channel (not a reply).
 */
public class SendChannelMessageBlockHandler {

    public static void register(WorkflowBlockRegistry registry) {
        registry.registerBlock("send_message", SendChannelMessageBlockHandler::execute);

        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
                "send_message",
                "send_message",
                "Send To Channel",
                "Discord",
                "Send a message to a specific channel. Use Send Current Message to post in the current workflow context.",
                "#3B82F6",
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockInput("channel_id", "template", "Channel", "The channel to send the message to (supports Liquid templates)", true),
                        new WorkflowBlockDefinition.BlockInput("message", "template", "Message", "The message content (supports Liquid templates)", false),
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
                        new WorkflowBlockDefinition.BlockOutput("message_id", "string", "Message ID"),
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

            Object channelIdObj = nodeData.get("channel_id");
            if (channelIdObj == null) {
                context.logError("Send message block missing 'channel_id' field");
                return outputs;
            }

            String channelId = engine.render(channelIdObj.toString(), templateContext);
            channelId = channelId != null ? channelId.trim() : null;
            if (channelId == null || channelId.isEmpty()) {
                context.logError("Send message block: Channel ID is empty after rendering");
                return outputs;
            }

            MessageTemplate messageTemplate = WorkflowMessageTemplateSupport.resolveMessageTemplate(nodeData, context, false);
            List<ActionRow> actionRows = WorkflowComponentBuilder.buildActionRows(nodeData, context, engine, templateContext);

            if (context.isDryRun()) {
                Map<String, Object> preview = WorkflowMessageTemplateSupport.buildPreview(messageTemplate);
                preview.put("channelId", channelId);
                preview.put("components", WorkflowComponentBuilder.describeComponents(nodeData));
                context.addSideEffectPreview("send_message", preview);
                outputs.put("flow_out", true);
                return outputs;
            }

            net.dv8tion.jda.api.entities.channel.concrete.TextChannel channel = context.getGuild().getTextChannelById(channelId);
            if (channel == null) {
                context.logError("Send message block: Channel not found: " + channelId);
                return outputs;
            }

            if (!WorkflowMessageTemplateSupport.sendToMessageChannel(channel, context, messageTemplate, actionRows, outputs)) {
                return outputs;
            }

            outputs.put("flow_out", true);
        } catch (Exception e) {
            context.logError("Error in send_message block", e);
            throw e;
        }

        return outputs;
    }
}
