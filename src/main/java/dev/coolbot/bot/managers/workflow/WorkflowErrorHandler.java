package dev.coolbot.bot.managers.workflow;

import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.db.objects.WorkflowExecutionLog;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent;

/**
 * Handles errors during workflow execution.
 * Provides global error handling and user-friendly error messages.
 */
public class WorkflowErrorHandler {
    
    /**
     * Handles an error that occurred during workflow execution.
     * 
     * @param context The workflow execution context
     * @param error The error that occurred
     * @param blockId The ID of the block where the error occurred (can be null)
     */
    public static void handleError(WorkflowExecutionContext context, Throwable error, String blockId) {
        try {
            // Log error details
            String errorMessage = getUserFriendlyErrorMessage(error);
            
            // Set error in context
            if (blockId != null) {
                context.setError(blockId, error);
            } else {
                context.setError(error);
            }
            
            // Log to execution log if available
            WorkflowExecutionLog executionLog = context.getExecutionLog();
            if (executionLog != null) {
                executionLog.setStatus(WorkflowExecutionLog.ExecutionStatus.ERROR);
                
                // Store error in error details
                WorkflowExecutionLog.ErrorDetails errorDetails = new WorkflowExecutionLog.ErrorDetails();
                errorDetails.setMessage(errorMessage);
                if (blockId != null) {
                    errorDetails.setBlockId(blockId);
                }
                executionLog.setError(errorDetails);
            }
            
            // Log to system logs
            Log.error("Workflow execution error in workflow: " + context.getWorkflow().getName() + 
                     (blockId != null ? ", block: " + blockId : ""), error);
            
        } catch (Exception e) {
            // If error handling itself fails, log it
            Log.error("Failed to handle workflow error", e);
        }
    }
    
    /**
     * Gets a user-friendly error message from an exception.
     */
    private static String getUserFriendlyErrorMessage(Throwable error) {
        if (error == null) {
            return "Unknown error occurred";
        }
        
        String message = error.getMessage();
        if (message != null && !message.trim().isEmpty()) {
            // Always sanitize template errors before replying to users
            if (message.contains("Template rendering error") || message.contains("Conversion")) {
                String blockContext = extractBlockContext(error);
                String contextMsg = blockContext.isEmpty() ? "" : " " + blockContext;

                return String.format(
                    "Template rendering error%s: Unable to convert a value. This usually means a variable is null or the wrong type " +
                    "(e.g., trying to use a filter like 'round' on a null or non-numeric value). " +
                    "Check your template expressions and ensure values exist before applying filters.",
                    contextMsg
                );
            }
            return message;
        }
        
        // Fall back to class name with more context
        String className = error.getClass().getSimpleName();
        String blockContext = extractBlockContext(error);
        String contextMsg = blockContext.isEmpty() ? "" : " " + blockContext;
        
        if (className.contains("Liquid") || className.contains("Template")) {
            return "Template rendering error occurred" + contextMsg + ". Check your template syntax and variable references.";
        }
        if (className.contains("NullPointer")) {
            return "Null value error" + contextMsg + ": A required value was missing. Check that all template variables are defined and not null.";
        }
        return className + " occurred" + contextMsg;
    }
    
    /**
     * Extracts block context from exception message or cause chain.
     */
    private static String extractBlockContext(Throwable error) {
        if (error == null) return "";
        
        // Check the error message first
        String message = error.getMessage();
        if (message != null && message.contains(" in block ")) {
            // Extract block context from message like "Template rendering error in block 'node_1', field 'message'"
            int blockIndex = message.indexOf(" in block ");
            if (blockIndex >= 0) {
                int endIndex = message.indexOf(".", blockIndex);
                if (endIndex < 0) endIndex = message.length();
                return message.substring(blockIndex, endIndex);
            }
        }
        
        // Check cause chain
        Throwable cause = error.getCause();
        if (cause != null) {
            return extractBlockContext(cause);
        }
        
        return "";
    }
    
    /**
     * Handles a timeout error during workflow execution.
     */
    public static void handleTimeout(WorkflowExecutionContext context) {
        try {
            String errorMessage = "Workflow execution exceeded maximum time limit (15 seconds)";
            
            context.setError(new RuntimeException(errorMessage));
            
            WorkflowExecutionLog executionLog = context.getExecutionLog();
            if (executionLog != null) {
                executionLog.setStatus(WorkflowExecutionLog.ExecutionStatus.TIMEOUT);
                
                WorkflowExecutionLog.ErrorDetails errorDetails = new WorkflowExecutionLog.ErrorDetails();
                errorDetails.setMessage(errorMessage);
                executionLog.setError(errorDetails);
            }
            
            Log.warn("Workflow execution timeout: " + context.getWorkflow().getName());
            
        } catch (Exception e) {
            Log.error("Failed to handle workflow timeout", e);
        }
    }
    
    /**
     * Sends an error reply to the interaction if no reply was already sent.
     * This ensures users always get feedback when a workflow fails.
     */
    public static void sendErrorReplyIfNeeded(WorkflowExecutionContext context) {
        if (context == null || !context.hasError()) {
            return;
        }
        
        // Don't send error reply if a reply was already sent
        if (context.isReplySent()) {
            return;
        }
        
        GenericInteractionCreateEvent event = context.getEvent();
        if (event == null) {
            return;
        }
        
        // Don't send error reply for scheduled workflows (no interaction)
        if (context.getWorkflow().getType() == Workflow.WorkflowType.SCHEDULED) {
            return;
        }
        
        try {
            String errorMessage = getUserFriendlyErrorMessage(context.getError());
            String userMessage = "❌ An error occurred while executing the workflow: " + errorMessage;
            
            // Limit message length to Discord's 2000 character limit
            if (userMessage.length() > 2000) {
                userMessage = userMessage.substring(0, 1997) + "...";
            }
            
            if (event instanceof SlashCommandInteractionEvent slashEvent) {
                if (!slashEvent.isAcknowledged()) {
                    slashEvent.reply(userMessage).setEphemeral(true).queue();
                } else if (slashEvent.getHook() != null) {
                    slashEvent.getHook().sendMessage(userMessage).setEphemeral(true).queue();
                }
            } else if (event instanceof ButtonInteractionEvent buttonEvent) {
                if (!buttonEvent.isAcknowledged()) {
                    buttonEvent.reply(userMessage).setEphemeral(true).queue();
                } else if (buttonEvent.getHook() != null) {
                    buttonEvent.getHook().sendMessage(userMessage).setEphemeral(true).queue();
                }
            } else if (event instanceof ModalInteractionEvent modalEvent) {
                if (!modalEvent.isAcknowledged()) {
                    modalEvent.reply(userMessage).setEphemeral(true).queue();
                } else if (modalEvent.getHook() != null) {
                    modalEvent.getHook().sendMessage(userMessage).setEphemeral(true).queue();
                }
            } else if (event instanceof StringSelectInteractionEvent selectEvent) {
                if (!selectEvent.isAcknowledged()) {
                    selectEvent.reply(userMessage).setEphemeral(true).queue();
                } else if (selectEvent.getHook() != null) {
                    selectEvent.getHook().sendMessage(userMessage).setEphemeral(true).queue();
                }
            }
            
            context.markReplySent();
            
        } catch (Exception e) {
            Log.error("Failed to send error reply", e);
        }
    }
}

