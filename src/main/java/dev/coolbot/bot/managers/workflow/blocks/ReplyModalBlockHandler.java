package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.textinput.TextInput;
import net.dv8tion.jda.api.components.textinput.TextInputStyle;
import net.dv8tion.jda.api.modals.Modal;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Handler for the "reply_modal" block type.
 * Shows a modal dialog to the user.
 */
public class ReplyModalBlockHandler {
    
    public static void register(WorkflowBlockRegistry registry) {
        // Register handler for reply_modal
        registry.registerBlock("reply_modal", ReplyModalBlockHandler::execute);
        
        // Register definition
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "reply_modal",
            "reply_modal",
            "Reply Modal",
            "Discord",
            "Show a modal dialog to the user",
            "#3B82F6", // Discord - Blue
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("modal_id", "string", "Modal ID", "Unique identifier for this modal (used to identify the response). Leave empty to auto-generate.", false),
                new WorkflowBlockDefinition.BlockInput("title", "template", "Title", "Modal title (max 45 characters, supports Liquid templates)", true),
                new WorkflowBlockDefinition.BlockInput("fields", "array", "Fields", "Array of text input fields: {label, placeholder, required, style, default_value, max_length, min_length}", true)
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
            GenericInteractionCreateEvent event = context.getEvent();
            if (event == null && !context.isDryRun()) {
                context.logError("Reply modal block: No interaction event available");
                return outputs;
            }
            
            // Get modal ID - auto-generate if not provided
            Object modalIdObj = nodeData.get("modal_id");
            String modalId;
            if (modalIdObj == null || modalIdObj.toString().trim().isEmpty()) {
                // Auto-generate modal ID based on workflow
                // The modal should be handled by the child workflow (MODAL_HANDLER type)
                // Check if there's a workflow_id in the node data (for reply_modal blocks)
                Workflow currentWorkflow = context.getWorkflow();
                String workflowId;
                
                Object workflowIdObj = nodeData.get("workflow_id");
                if (workflowIdObj != null && !workflowIdObj.toString().trim().isEmpty()) {
                    // Use the child workflow ID (the MODAL_HANDLER workflow)
                    workflowId = workflowIdObj.toString();
                } else if (currentWorkflow != null && currentWorkflow.getType() == Workflow.WorkflowType.MODAL_HANDLER) {
                    // We're already in a modal handler workflow, use its ID
                    workflowId = currentWorkflow.getSnowflakeID();
                } else if (currentWorkflow != null) {
                    // Fallback to current workflow ID (shouldn't happen in normal flow)
                    workflowId = currentWorkflow.getSnowflakeID();
                    context.log("Warning: No workflow_id specified for modal, using current workflow: " + workflowId);
                } else {
                    workflowId = "unknown";
                    context.logError("Cannot determine workflow ID for modal");
                }
                
                // Use workflow: prefix format for workflow modal handler
                modalId = "workflow:" + workflowId;
                context.log("Auto-generated modal ID: " + modalId);
            } else {
                modalId = modalIdObj.toString();
                // If the provided modal_id doesn't start with "workflow:", convert it
                if (!modalId.startsWith("workflow:")) {
                    // Extract workflow ID from the modal_id if it's in the old format
                    // Format: modal_{workflowId}_{nodeId} -> workflow:{workflowId}
                    if (modalId.startsWith("modal_")) {
                        String[] parts = modalId.split("_");
                        if (parts.length >= 2) {
                            // Try to extract workflow ID (parts[1] should be the workflow ID)
                            String extractedWorkflowId = parts[1];
                            modalId = "workflow:" + extractedWorkflowId;
                            context.log("Converted modal ID format: " + modalId);
                        } else {
                            // Fallback: use workflow_id from node data or current workflow
                            Object workflowIdObj = nodeData.get("workflow_id");
                            if (workflowIdObj != null && !workflowIdObj.toString().trim().isEmpty()) {
                                modalId = "workflow:" + workflowIdObj.toString();
                            } else {
                                Workflow currentWorkflow = context.getWorkflow();
                                if (currentWorkflow != null) {
                                    modalId = "workflow:" + currentWorkflow.getSnowflakeID();
                                }
                            }
                        }
                    } else {
                        // If it's a custom modal ID, try to find the workflow_id
                        Object workflowIdObj = nodeData.get("workflow_id");
                        if (workflowIdObj != null && !workflowIdObj.toString().trim().isEmpty()) {
                            modalId = "workflow:" + workflowIdObj.toString();
                        } else {
                            // Use current workflow as fallback
                            Workflow currentWorkflow = context.getWorkflow();
                            if (currentWorkflow != null) {
                                modalId = "workflow:" + currentWorkflow.getSnowflakeID();
                            }
                        }
                    }
                }
            }
            
            // Get title
            Object titleObj = nodeData.get("title");
            if (titleObj == null || titleObj.toString().trim().isEmpty()) {
                context.logError("Reply modal block: Missing 'title' field");
                return outputs;
            }
            
            // Render title template if needed
            dev.coolbot.bot.managers.workflow.LiquidTemplateEngine engine = 
                dev.coolbot.bot.managers.workflow.LiquidTemplateEngine.getInstance();
            Map<String, Object> templateContext = engine.buildContext(context);
            String title = engine.render(titleObj.toString(), templateContext);
            
            // Validate title length (Discord limit: 45 characters)
            if (title.length() > 45) {
                title = title.substring(0, 45);
                context.log("Modal title truncated to 45 characters");
            }
            
            // Get fields
            Object fieldsObj = nodeData.get("fields");
            if (fieldsObj == null || !(fieldsObj instanceof List)) {
                context.logError("Reply modal block: Missing or invalid 'fields' array");
                return outputs;
            }
            
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> fields = (List<Map<String, Object>>) fieldsObj;
            
            if (fields.isEmpty()) {
                context.logError("Reply modal block: Fields array is empty (must have at least 1 field, max 5)");
                return outputs;
            }
            
            if (fields.size() > 5) {
                context.logError("Reply modal block: Too many fields (max 5, got " + fields.size() + ")");
                return outputs;
            }

            if (context.isDryRun()) {
                Map<String, Object> preview = new HashMap<>();
                preview.put("modalId", modalId);
                preview.put("title", title);
                preview.put("fields", fields);
                context.addSideEffectPreview("reply_modal", preview);
                outputs.put("flow_out", true);
                return outputs;
            }
            
            // Build modal
            Modal.Builder modalBuilder = Modal.create(modalId, title);
            
            for (int i = 0; i < fields.size(); i++) {
                Map<String, Object> fieldDef = fields.get(i);
                
                // Get field properties
                Object labelObj = fieldDef.get("label");
                if (labelObj == null || labelObj.toString().trim().isEmpty()) {
                    context.logError("Reply modal block: Field " + i + " missing 'label'");
                    continue;
                }
                String label = engine.render(labelObj.toString(), templateContext);
                
                // Validate label length (Discord limit: 45 characters)
                if (label.length() > 45) {
                    label = label.substring(0, 45);
                }
                
                Object placeholderObj = fieldDef.get("placeholder");
                String placeholder = placeholderObj != null ? engine.render(placeholderObj.toString(), templateContext) : "";
                
                // Validate placeholder length (Discord limit: 100 characters)
                if (placeholder.length() > 100) {
                    placeholder = placeholder.substring(0, 100);
                }
                
                boolean required = false;
                Object requiredObj = fieldDef.get("required");
                if (requiredObj instanceof Boolean) {
                    required = (Boolean) requiredObj;
                } else if (requiredObj instanceof String) {
                    required = Boolean.parseBoolean((String) requiredObj);
                }
                
                // Get style (SHORT or PARAGRAPH)
                TextInputStyle style = TextInputStyle.SHORT; // Default
                Object styleObj = fieldDef.get("style");
                if (styleObj != null) {
                    String styleStr = styleObj.toString().toLowerCase();
                    if ("paragraph".equals(styleStr) || "long".equals(styleStr)) {
                        style = TextInputStyle.PARAGRAPH;
                    }
                }
                
                // Get default value
                Object defaultValueObj = fieldDef.get("default_value");
                String defaultValue = defaultValueObj != null ? engine.render(defaultValueObj.toString(), templateContext) : null;
                
                // Get max length (Discord limits: SHORT max 4000, PARAGRAPH max 4000)
                int maxLength = style == TextInputStyle.SHORT ? 4000 : 4000;
                Object maxLengthObj = fieldDef.get("max_length");
                if (maxLengthObj instanceof Number) {
                    maxLength = Math.min(((Number) maxLengthObj).intValue(), 4000);
                } else if (maxLengthObj instanceof String) {
                    try {
                        maxLength = Math.min(Integer.parseInt((String) maxLengthObj), 4000);
                    } catch (NumberFormatException e) {
                        // Use default
                    }
                }
                
                // Get min length
                int minLength = 0;
                Object minLengthObj = fieldDef.get("min_length");
                if (minLengthObj instanceof Number) {
                    minLength = Math.max(((Number) minLengthObj).intValue(), 0);
                } else if (minLengthObj instanceof String) {
                    try {
                        minLength = Math.max(Integer.parseInt((String) minLengthObj), 0);
                    } catch (NumberFormatException e) {
                        // Use default
                    }
                }
                
                // Build text input
                TextInput.Builder inputBuilder = TextInput.create("field_" + i, style)
                    .setRequired(required)
                    .setMaxLength(maxLength)
                    .setMinLength(minLength);
                
                if (placeholder != null && !placeholder.isEmpty()) {
                    inputBuilder.setPlaceholder(placeholder);
                }
                
                if (defaultValue != null && !defaultValue.isEmpty()) {
                    inputBuilder.setValue(defaultValue);
                }
                
                // Wrap in Label and add to modal
                modalBuilder.addComponents(Label.of(label, inputBuilder.build()));
            }
            
            Modal modal = modalBuilder.build();
            
            // Show modal based on interaction type
            // Modals can only be shown from command, button, or select menu interactions
            if (event instanceof SlashCommandInteractionEvent) {
                SlashCommandInteractionEvent slashEvent = (SlashCommandInteractionEvent) event;
                if (!slashEvent.isAcknowledged()) {
                    slashEvent.replyModal(modal).queue();
                    context.markReplySent(); // Modal counts as a reply
                } else {
                    context.logError("Reply modal block: Interaction already acknowledged, cannot show modal");
                }
            } else if (event instanceof ButtonInteractionEvent) {
                ButtonInteractionEvent buttonEvent = (ButtonInteractionEvent) event;
                if (!buttonEvent.isAcknowledged()) {
                    buttonEvent.replyModal(modal).queue();
                    context.markReplySent(); // Modal counts as a reply
                } else {
                    context.logError("Reply modal block: Interaction already acknowledged, cannot show modal");
                }
            } else if (event instanceof StringSelectInteractionEvent) {
                StringSelectInteractionEvent selectEvent = (StringSelectInteractionEvent) event;
                if (!selectEvent.isAcknowledged()) {
                    selectEvent.replyModal(modal).queue();
                    context.markReplySent(); // Modal counts as a reply
                } else {
                    context.logError("Reply modal block: Interaction already acknowledged, cannot show modal");
                }
            } else {
                context.logError("Reply modal block: Unsupported interaction type: " + event.getClass().getName() + 
                    ". Modals can only be shown from slash commands, buttons, or select menus.");
            }
            
            outputs.put("flow_out", true);
            
        } catch (Exception e) {
            context.logError("Error in reply_modal block", e);
            throw e;
        }
        
        return outputs;
    }
}
