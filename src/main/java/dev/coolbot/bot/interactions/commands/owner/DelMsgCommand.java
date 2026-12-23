package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class DelMsgCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String channelId = ctx.getOptions("channel").getAsString();
        String messageId = ctx.getOptions("message").getAsString();
        
        // Get the guild from context
        if (ctx.getGuild() == null) {
            ctx.respondE("This command can only be used in a guild.");
            return;
        }
        
        // Get the channel
        TextChannel channel = ctx.getGuild().getTextChannelById(channelId);
        if (channel == null) {
            ctx.respondE("Channel not found. Please provide a valid channel ID.");
            return;
        }
        
        // Retrieve the message
        channel.retrieveMessageById(messageId).queue(
            message -> {
                // Validate that the message was sent by the bot
                if (!message.getAuthor().equals(Bot.jda.getSelfUser())) {
                    ctx.respondE("Cannot delete message: The message was not sent by the bot. Only bot messages can be deleted.");
                    return;
                }
                
                // Delete the message
                message.delete().queue(
                    success -> ctx.respondE("Message deleted successfully."),
                    failure -> ctx.respondE("Failed to delete message: " + failure.getMessage())
                );
            },
            failure -> {
                ctx.respondE("Failed to retrieve message: " + failure.getMessage() + ". Make sure the message ID is correct and the message exists in the specified channel.");
            }
        );
    }

    @Override
    public String getName() {
        return "owner delmsg";
    }

    @Override
    public String category() {
        return "Owner";
    }

    @Override
    public String getHelp() {
        return "Delete a bot message by channel and message ID\nUsage: /owner delmsg channel:<channel_id> message:<message_id>";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.STRING, "channel", "The channel ID where the message is located", true),
            new OptionData(OptionType.STRING, "message", "The message ID to delete", true)
        );
    }
}

