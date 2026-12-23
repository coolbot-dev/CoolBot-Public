package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import net.dv8tion.jda.api.utils.messages.MessageCreateBuilder;
import net.dv8tion.jda.api.utils.messages.MessagePollBuilder;
import net.dv8tion.jda.api.utils.messages.MessagePollData;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Handler for the "send_poll" block type.
 * Sends a poll message to a channel.
 */
public class SendPollBlockHandler {
    
    public static void register(WorkflowBlockRegistry registry) {
        // Register handler
        registry.registerBlock("send_poll", SendPollBlockHandler::execute);
        
        // Register definition
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "send_poll",
            "send_poll",
            "Send Poll",
            "Discord",
            "Send a poll to a channel",
            "#3B82F6", // Discord - Blue
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("channel_id", "template", "Channel", "The channel to send the poll to (supports Liquid templates)", true),
                new WorkflowBlockDefinition.BlockInput("poll_title", "template", "Poll Title", "The poll question/title (supports Liquid templates, max 300 chars)", true),
                new WorkflowBlockDefinition.BlockInput("poll_answers", "array", "Answers", "Array of answer strings (2-10 answers, max 55 chars each)", true),
                new WorkflowBlockDefinition.BlockInput("multi_answer", "boolean", "Allow Multiple Answers", "Whether users can select multiple answers", false, false, null),
                new WorkflowBlockDefinition.BlockInput("duration_hours", "number", "Duration (Hours)", "How long the poll lasts (1-168 hours, default: 24)", false, 24, null)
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
            
            // Get channel ID
            Object channelIdObj = nodeData.get("channel_id");
            if (channelIdObj == null) {
                context.logError("Send poll block missing 'channel_id' field");
                return outputs;
            }
            String channelId = engine.render(channelIdObj.toString(), templateContext);
            if (channelId != null) {
                channelId = channelId.trim();
            }
            if (channelId == null || channelId.isEmpty()) {
                context.logError("Send poll block: Channel ID is empty after rendering");
                return outputs;
            }
            
            // Get channel
            net.dv8tion.jda.api.entities.channel.concrete.TextChannel channel = 
                context.getGuild().getTextChannelById(channelId);
            if (channel == null) {
                context.logError("Send poll block: Channel not found: " + channelId);
                return outputs;
            }
            
            // Get poll title
            Object pollTitleObj = nodeData.get("poll_title");
            if (pollTitleObj == null) {
                context.logError("Send poll block missing 'poll_title' field");
                return outputs;
            }
            String pollTitle = engine.render(pollTitleObj.toString(), templateContext);
            
            // Validate poll title length (Discord limit: 300 characters)
            if (pollTitle.length() > 300) {
                context.logError("Send poll block: Poll title exceeds 300 characters");
                return outputs;
            }
            
            // Get poll answers
            Object answersObj = nodeData.get("poll_answers");
            if (answersObj == null) {
                context.logError("Send poll block missing 'poll_answers' field");
                return outputs;
            }
            
            List<String> answers = new ArrayList<>();
            if (answersObj instanceof List) {
                @SuppressWarnings("unchecked")
                List<Object> answersList = (List<Object>) answersObj;
                for (Object answer : answersList) {
                    if (answer != null) {
                        String renderedAnswer = engine.render(answer.toString(), templateContext);
                        // Validate answer length (Discord limit: 55 characters)
                        if (renderedAnswer.length() > 55) {
                            context.logError("Send poll block: Answer exceeds 55 characters: " + renderedAnswer);
                            return outputs;
                        }
                        answers.add(renderedAnswer);
                    }
                }
            } else {
                context.logError("Send poll block: 'poll_answers' must be an array");
                return outputs;
            }
            
            // Validate answer count (Discord limit: 2-10 answers)
            if (answers.size() < 2 || answers.size() > 10) {
                context.logError("Send poll block: Must have between 2 and 10 answers (got " + answers.size() + ")");
                return outputs;
            }
            
            // Check for multi-answer
            boolean multiAnswer = false;
            Object multiAnswerObj = nodeData.get("multi_answer");
            if (multiAnswerObj instanceof Boolean) {
                multiAnswer = (Boolean) multiAnswerObj;
            } else if (multiAnswerObj instanceof String) {
                multiAnswer = Boolean.parseBoolean((String) multiAnswerObj);
            }
            
            // Get duration in hours (default: 24 hours)
            long durationHours = 24;
            Object durationObj = nodeData.get("duration_hours");
            if (durationObj != null) {
                if (durationObj instanceof Number) {
                    durationHours = ((Number) durationObj).longValue();
                } else if (durationObj instanceof String) {
                    try {
                        durationHours = Long.parseLong((String) durationObj);
                    } catch (NumberFormatException e) {
                        context.logError("Send poll block: Invalid duration_hours value");
                        return outputs;
                    }
                }
            }
            
            // Validate duration (Discord limit: 1-168 hours)
            if (durationHours < 1 || durationHours > 168) {
                context.logError("Send poll block: Duration must be between 1 and 168 hours");
                return outputs;
            }

            if (context.isDryRun()) {
                Map<String, Object> preview = new HashMap<>();
                preview.put("channelId", channelId);
                preview.put("pollTitle", pollTitle);
                preview.put("pollAnswers", answers);
                preview.put("multiAnswer", multiAnswer);
                preview.put("durationHours", durationHours);
                context.addSideEffectPreview("send_poll", preview);
                outputs.put("flow_out", true);
                return outputs;
            }
            
            // Build the poll
            MessagePollBuilder pollBuilder = new MessagePollBuilder(pollTitle);
            pollBuilder.setMultiAnswer(multiAnswer);
            pollBuilder.setDuration(Duration.ofHours(durationHours));
            
            // Add answers
            for (String answer : answers) {
                pollBuilder.addAnswer(answer);
            }
            
            MessagePollData poll = pollBuilder.build();
            
            // Send the poll
            channel.sendMessage(new MessageCreateBuilder().setPoll(poll).build())
                .queue(
                    sentMessage -> {
                        outputs.put("message_id", sentMessage.getId());
                        context.log("Successfully sent poll to channel");
                    },
                    failure -> context.logError("Failed to send poll: " + failure.getMessage(), failure)
                );
            
            outputs.put("flow_out", true);
            
        } catch (Exception e) {
            context.logError("Error in send_poll block", e);
            throw e;
        }
        
        return outputs;
    }
}
