package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Handler for the "add_reaction" block type.
 * Adds a reaction to a message.
 */
public class AddReactionBlockHandler {
    
    public static void register(WorkflowBlockRegistry registry) {
        // Register handler
        registry.registerBlock("add_reaction", AddReactionBlockHandler::execute);
        
        // Register definition
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "add_reaction",
            "add_reaction",
            "Add Reaction",
            "Discord",
            "Add a reaction to a message",
            "#3B82F6", // Discord - Blue
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("message_id", "template", "Message ID", "The ID of the message to react to (supports Liquid templates)", true),
                new WorkflowBlockDefinition.BlockInput("emoji", "template", "Emoji", "Emoji to add (unicode or custom emoji ID, e.g., '👍' or '<:name:123456789>')", true),
                new WorkflowBlockDefinition.BlockInput("channel_id", "template", "Channel ID", "The channel containing the message (optional, defaults to current channel)", false)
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
            
            // Get message ID
            Object messageIdObj = nodeData.get("message_id");
            if (messageIdObj == null) {
                context.logError("Add reaction block missing 'message_id' field");
                return outputs;
            }
            String messageId = engine.render(messageIdObj.toString(), templateContext);
            
            // Get emoji
            Object emojiObj = nodeData.get("emoji");
            if (emojiObj == null) {
                context.logError("Add reaction block missing 'emoji' field");
                return outputs;
            }
            String emojiStr = engine.render(emojiObj.toString(), templateContext);
            
            // Get channel (default to current channel)
            MessageChannel channel = context.getChannel();
            Object channelIdObj = nodeData.get("channel_id");
            if (channelIdObj != null) {
                String channelId = engine.render(channelIdObj.toString(), templateContext);
                if (channelId != null) {
                    channelId = channelId.trim();
                }
                if (channelId != null && !channelId.isEmpty()) {
                    net.dv8tion.jda.api.entities.channel.concrete.TextChannel textChannel = context.getGuild().getTextChannelById(channelId);
                    if (textChannel != null) {
                        channel = textChannel;
                    } else {
                        context.logError("Add reaction block: Channel not found: " + channelId);
                        return outputs;
                    }
                }
            }
            
            if (channel == null) {
                context.logError("Add reaction block: No channel available");
                return outputs;
            }

            if (context.isDryRun()) {
                Map<String, Object> preview = new HashMap<>();
                preview.put("messageId", messageId);
                preview.put("emoji", emojiStr);
                preview.put("channelId", channel.getId());
                context.addSideEffectPreview("add_reaction", preview);
                outputs.put("success", true);
                outputs.put("flow_out", true);
                return outputs;
            }
            
            // Parse emoji
            Emoji emoji = Emoji.fromFormatted(emojiStr);
            
            // Add reaction
            channel.retrieveMessageById(messageId)
                .flatMap(message -> message.addReaction(emoji))
                .queue(
                    success -> context.log("Successfully added reaction to message " + messageId),
                    failure -> context.logError("Failed to add reaction: " + failure.getMessage(), failure)
                );
            
            outputs.put("success", true);
            outputs.put("flow_out", true);
            
        } catch (Exception e) {
            context.logError("Error in add_reaction block", e);
            throw e;
        }
        
        return outputs;
    }
}
