package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import dev.coolbot.bot.messages.MessageTemplate;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Handler for the "update_message" block type.
 * Updates the original message that triggered the interaction.
 */
public class UpdateMessageBlockHandler {

    public static void register(WorkflowBlockRegistry registry) {
        registry.registerBlock("update_message", UpdateMessageBlockHandler::execute);

        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "update_message",
            "update_message",
            "Update Message",
            "Discord",
            "Update the original message that triggered this interaction",
            "#3B82F6",
            Arrays.asList(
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
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        );
        registry.registerBlockDefinition(definition);
    }

    private static Map<String, Object> execute(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();

        try {
            Workflow.WorkflowType workflowType = context.getWorkflow().getType();
            if (workflowType != Workflow.WorkflowType.BUTTON_HANDLER && workflowType != Workflow.WorkflowType.SELECT_HANDLER) {
                context.logError("Update message block can only be used in BUTTON_HANDLER or SELECT_HANDLER workflows. Current workflow type: " + workflowType);
                return outputs;
            }

            GenericInteractionCreateEvent event = context.getEvent();
            if (event == null) {
                context.logError("Update message block: No interaction event available");
                return outputs;
            }

            LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
            Map<String, Object> templateContext = engine.buildContext(context);
            MessageTemplate messageTemplate = WorkflowMessageTemplateSupport.resolveMessageTemplate(nodeData, context, false);
            List<ActionRow> actionRows = WorkflowComponentBuilder.buildActionRows(nodeData, context, engine, templateContext);

            if (context.isDryRun()) {
                Map<String, Object> preview = WorkflowMessageTemplateSupport.buildPreview(messageTemplate);
                preview.put("components", WorkflowComponentBuilder.describeComponents(nodeData));
                context.addSideEffectPreview("update_message", preview);
                outputs.put("flow_out", true);
                return outputs;
            }

            if (event instanceof ButtonInteractionEvent buttonEvent) {
                WorkflowMessageTemplateSupport.editButtonInteractionMessage(buttonEvent, context, messageTemplate, actionRows);
            } else if (event instanceof SlashCommandInteractionEvent slashEvent) {
                context.log("Update message block: Slash commands don't support editing the original source message directly; editing the interaction response instead.");
                if (context.getHook() != null || slashEvent.isAcknowledged() || context.isDeferredReply()) {
                    WorkflowMessageTemplateSupport.editOriginalViaHook(context.getHook() != null ? context.getHook() : slashEvent.getHook(), context, messageTemplate, actionRows);
                } else if (!WorkflowMessageTemplateSupport.sendCurrentContextMessage(context, messageTemplate, actionRows, false, outputs)) {
                    return outputs;
                }
            } else {
                context.logError("Update message block: Unsupported interaction type: " + event.getClass().getName());
                return outputs;
            }

            outputs.put("flow_out", true);
        } catch (Exception e) {
            context.logError("Error in update_message block", e);
            throw e;
        }

        return outputs;
    }
}
