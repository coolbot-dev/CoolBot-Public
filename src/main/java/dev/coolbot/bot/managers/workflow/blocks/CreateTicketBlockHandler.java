package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.db.objects.TicketCategory;
import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import dev.coolbot.bot.messages.MessageTemplate;
import dev.coolbot.bot.services.TicketService;
import net.dv8tion.jda.api.entities.Guild;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Handler for the "create_ticket" block type.
 */
public class CreateTicketBlockHandler {

    public static void register(WorkflowBlockRegistry registry) {
        registry.registerBlock("create_ticket", CreateTicketBlockHandler::execute);
        registry.registerBlockDefinition(new WorkflowBlockDefinition(
                "create_ticket",
                "create_ticket",
                "Create Ticket",
                "Discord",
                "Create a ticket for a specific user in a ticket category",
                "#3B82F6",
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockInput("categoryId", "template", "Category", "Pick the ticket category to create this ticket in.", true)
                                .withEditorKind("entity_picker")
                                .withResourceType("ticket_category")
                                .withAllowTemplate(true),
                        new WorkflowBlockDefinition.BlockInput("requesterUserId", "template", "Requester", "Pick the member this ticket should be opened for.", true)
                                .withEditorKind("entity_picker")
                                .withResourceType("member")
                                .withAllowTemplate(true),
                        new WorkflowBlockDefinition.BlockInput("requesterDisplayName", "template", "Requester Name", "Optional display name override for the requester", false)
                                .withEditorKind("text")
                                .withAllowTemplate(true),
                        new WorkflowBlockDefinition.BlockInput("subject", "template", "Subject", "Optional ticket subject", false)
                                .withEditorKind("text")
                                .withAllowTemplate(true),
                        new WorkflowBlockDefinition.BlockInput("openMessageOverride", "template", "Open Message Override", "Optional custom opener message", false)
                                .withEditorKind("template")
                                .withAllowTemplate(true),
                        new WorkflowBlockDefinition.BlockInput("additionalUserIds", "array", "Additional Users", "Optional extra users to involve in the ticket", false)
                                .withEditorKind("entity_multi_picker")
                                .withResourceType("member")
                                .withAllowTemplate(true)
                                .withMultiValue(true),
                        new WorkflowBlockDefinition.BlockInput("autoAssignHandlerUserId", "template", "Auto Assign Handler", "Optional staff user to assign immediately", false)
                                .withEditorKind("entity_picker")
                                .withResourceType("member")
                                .withAllowTemplate(true),
                        new WorkflowBlockDefinition.BlockInput("renameWithHandler", "boolean", "Rename With Handler", "Append handler name to the channel if auto-assigned", false, false, null)
                                .withEditorKind("toggle"),
                        new WorkflowBlockDefinition.BlockInput("transcriptChannelOverride", "template", "Transcript Channel Override", "Optional transcript channel override for this ticket", false)
                                .withEditorKind("entity_picker")
                                .withResourceType("text_channel")
                                .withAllowTemplate(true)
                ),
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockOutput("ticketId", "string", "Ticket ID"),
                        new WorkflowBlockDefinition.BlockOutput("ticketChannelId", "string", "Ticket Channel ID"),
                        new WorkflowBlockDefinition.BlockOutput("ticketNumber", "number", "Ticket Number"),
                        new WorkflowBlockDefinition.BlockOutput("ticketStatus", "string", "Ticket Status"),
                        new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
                )
        ));
    }

    private static Map<String, Object> execute(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        try {
            Guild guild = context.getGuild();
            if (guild == null) {
                context.logError("Create ticket block: No guild available");
                return outputs;
            }

            LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
            Map<String, Object> templateContext = engine.buildContext(context);
            TicketService.TicketCreateRequest request = new TicketService.TicketCreateRequest()
                    .setRequesterUserId(renderRequired(nodeData.get("requesterUserId"), "requesterUserId", context, engine, templateContext))
                    .setRequesterDisplayName(renderOptional(nodeData.get("requesterDisplayName"), context, engine, templateContext))
                    .setSubject(renderOptional(nodeData.get("subject"), context, engine, templateContext))
                    .setOpenMessageOverride(renderOptional(nodeData.get("openMessageOverride"), context, engine, templateContext))
                    .setOpenMessageTemplateOverride(resolveStructuredOpenMessageOverride(nodeData, context))
                    .setAutoAssignHandlerUserId(renderOptional(nodeData.get("autoAssignHandlerUserId"), context, engine, templateContext))
                    .setTranscriptChannelOverride(renderOptional(nodeData.get("transcriptChannelOverride"), context, engine, templateContext))
                    .setRenameWithHandler(parseBoolean(nodeData.get("renameWithHandler")));
            request.setAdditionalUserIds(renderArray(nodeData.get("additionalUserIds"), context, engine, templateContext));

            String categoryId = renderRequired(nodeData.get("categoryId"), "categoryId", context, engine, templateContext);
            if (context.isDryRun()) {
                context.addLiveRead("create_ticket", "Ticket category read", "Loaded the live ticket category configuration for preview.", Map.of("categoryId", categoryId));
            }
            TicketCategory category = dev.coolbot.bot.db.dbutils.TicketCategoryUtils.findById(categoryId).orElse(null);
            if (category == null) {
                context.logError("Create ticket block: Ticket category not found: " + categoryId);
                return outputs;
            }

            if (context.isDryRun()) {
                TicketService.TicketCreationPreview preview = TicketService.previewForCategory(guild, category, request);
                Map<String, Object> previewMap = new HashMap<>();
                previewMap.put("categoryId", preview.getCategoryId());
                previewMap.put("ticketNumber", preview.getTicketNumber());
                previewMap.put("channelName", preview.getChannelName());
                previewMap.put("requesterUserId", preview.getRequesterUserId());
                previewMap.put("requesterDisplayName", preview.getRequesterDisplayName());
                previewMap.put("openMessage", preview.getOpenMessage());
                previewMap.put("additionalUserIds", preview.getAdditionalUserIds());
                previewMap.put("autoAssignHandlerUserId", preview.getAutoAssignHandlerUserId());
                previewMap.put("transcriptChannelId", preview.getTranscriptChannelId());
                previewMap.put("title", "Create ticket");
                previewMap.put("summary", "Would create ticket #" + preview.getTicketNumber() + " in " + preview.getChannelName() + ".");
                previewMap.put("details", Map.of(
                        "categoryId", preview.getCategoryId(),
                        "requesterUserId", preview.getRequesterUserId(),
                        "requesterDisplayName", preview.getRequesterDisplayName(),
                        "additionalUserIds", preview.getAdditionalUserIds(),
                        "autoAssignHandlerUserId", preview.getAutoAssignHandlerUserId(),
                        "transcriptChannelId", preview.getTranscriptChannelId()
                ));
                context.addSideEffectPreview("create_ticket", previewMap);
                outputs.put("ticketNumber", preview.getTicketNumber());
                outputs.put("ticketStatus", "WAITING_FIRST_RESPONSE");
                outputs.put("flow_out", true);
                return outputs;
            }

            TicketService.CreatedTicketResult result = TicketService.createForCategory(guild, category, request);
            outputs.put("ticketId", result.ticket.getSnowflakeID());
            outputs.put("ticketChannelId", result.channel.getId());
            outputs.put("ticketNumber", result.ticket.getNumber());
            outputs.put("ticketStatus", result.ticket.getStatus().name());
            outputs.put("flow_out", true);
            return outputs;
        } catch (Exception e) {
            context.logError("Error in create_ticket block", e);
            throw e;
        }
    }

    private static MessageTemplate resolveStructuredOpenMessageOverride(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        if (nodeData == null || !nodeData.containsKey("messageTemplate")) {
            return null;
        }
        Map<String, Object> wrapper = new HashMap<>();
        wrapper.put("messageTemplate", nodeData.get("messageTemplate"));
        MessageTemplate template = WorkflowMessageTemplateSupport.resolveMessageTemplate(wrapper, context, false);
        return template != null && !template.isEmpty() ? template : null;
    }

    private static String renderRequired(Object rawValue, String fieldName, WorkflowExecutionContext context, LiquidTemplateEngine engine, Map<String, Object> templateContext) {
        String value = renderOptional(rawValue, context, engine, templateContext);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Create ticket block missing required field '" + fieldName + "'");
        }
        return value.trim();
    }

    private static String renderOptional(Object rawValue, WorkflowExecutionContext context, LiquidTemplateEngine engine, Map<String, Object> templateContext) {
        if (rawValue == null) {
            return null;
        }
        String value = rawValue.toString();
        if (engine.isTemplate(value)) {
            value = engine.render(value, templateContext, context.getCurrentBlockId(), "create_ticket");
        }
        return value != null ? value.trim() : null;
    }

    private static List<String> renderArray(Object rawValue, WorkflowExecutionContext context, LiquidTemplateEngine engine, Map<String, Object> templateContext) {
        List<String> values = new ArrayList<>();
        if (!(rawValue instanceof List<?> list)) {
            return values;
        }
        for (Object item : list) {
            String rendered = renderOptional(item, context, engine, templateContext);
            if (rendered != null && !rendered.isBlank()) {
                values.add(rendered);
            }
        }
        return values;
    }

    private static boolean parseBoolean(Object value) {
        if (value instanceof Boolean boolValue) {
            return boolValue;
        }
        if (value instanceof String stringValue) {
            return Boolean.parseBoolean(stringValue);
        }
        return false;
    }
}
