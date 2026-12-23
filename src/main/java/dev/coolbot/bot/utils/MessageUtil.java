package dev.coolbot.bot.utils;

import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class MessageUtil {

    /**
     * Tries to update a message.
     *
     * @param guild      the Guild where the channel resides
     * @param messageId  the ID of the message to update
     * @param channelId  the ID of the channel where the message resides
     * @param newMessage the new content of the message
     * @param newEmbed   the new embed of the message
     * @return true if the message was successfully updated, false otherwise
     */
    public static boolean tryUpdateMessage(Guild guild, String messageId, String channelId, String newMessage, MessageEmbed newEmbed) {
        Optional<Message> messageOptional = tryGetMessage(guild, messageId, channelId);
        if (messageOptional.isPresent()) {
            Message message = messageOptional.get();
            message.editMessage(newMessage).setEmbeds(newEmbed).queue();
            return true;
        }
        return false;
    }

    /**
     * Try to update a message
     *
     * @param guild      the Guild where the channel resides
     * @param messageId  the id of the message
     * @param channelId  the channel id of the message
     * @param newMessage the new message content
     * @return true if the message was successfully updated, false otherwise
     */
    public static boolean tryUpdateMessage(Guild guild, String messageId, String channelId, String newMessage) {
        Optional<Message> messageOptional = tryGetMessage(guild, messageId, channelId);
        if (messageOptional.isPresent()) {
            Message message = messageOptional.get();
            message.editMessage(newMessage).queue();
            return true;
        }
        return false;
    }

    public static void tryUpdateMessage(Message message, MessageEmbed newEmbed) {
        message.editMessage(message.getContentRaw()).setEmbeds(newEmbed).queue();
    }

    public static void tryUpdateMessage(Message message, MessageEmbed newEmbed, int time, TimeUnit timeUnit) {
        message.editMessage(message.getContentRaw()).setEmbeds(newEmbed).queueAfter(time, timeUnit);
    }


    public static Optional<MessageChannel> tryGetChannel(Guild guild, String channelId) {
        MessageChannel channel = guild.getTextChannelById(channelId);
        if (channel == null) {
            channel = guild.getThreadChannelById(channelId);
            if(channel == null){
                channel = guild.getNewsChannelById(channelId);
                if(channel == null){
                    return Optional.empty();
                }
            }

        }
        return Optional.of(channel);
    }

    public static boolean sendMessage(Guild guild, String channelID, String message, MessageEmbed embed){
        Optional<MessageChannel> messageChannel = tryGetChannel(guild, channelID);
        if(messageChannel.isEmpty()){
            return false;
        }
        try {
            messageChannel.get().sendMessage(message).setEmbeds(embed).queue();
            return true;
        } catch (Exception e){
            Log.logStackTrace(e, guild);
            return false;
        }

    }

    /**
     * Tries to retrieve a message from the given guild, message ID, and channel ID.
     * Uses retrieveMessageById() for efficiency instead of iterating through history.
     *
     * @param guild     the guild where the message belongs
     * @param messageId the ID of the message
     * @param channelId the ID of the channel where the message resides
     * @return an Optional containing the message if found, or an empty Optional if not found
     */
    public static Optional<Message> tryGetMessage(Guild guild, String messageId, String channelId) {
        try{
            MessageChannel channel = guild.getTextChannelById(channelId);
            if (channel == null) {
                channel = guild.getThreadChannelById(channelId);
                if(channel == null){
                    channel = guild.getNewsChannelById(channelId);
                    if(channel == null){
                        return Optional.empty();
                    }
                }
            }
            
            // Use retrieveMessageById (direct API call, more efficient than iterating history)
            // This is async, but we need sync behavior for compatibility
            try {
                java.util.concurrent.CompletableFuture<Message> future = new java.util.concurrent.CompletableFuture<>();
                channel.retrieveMessageById(messageId).queue(
                    future::complete,
                    error -> future.complete(null)
                );
                // Wait up to 2 seconds for the message
                Message message = future.get(2, java.util.concurrent.TimeUnit.SECONDS);
                if (message != null) {
                    return Optional.of(message);
                }
            } catch (Exception e) {
                // retrieveMessageById failed, fall back to history iteration as last resort
                // This is less efficient but maintains backward compatibility
            }
            
            // Fallback: iterate history (only if retrieveMessageById failed)
            // Limit to 50 messages to avoid excessive API calls
            return channel.getIterableHistory().stream()
                .limit(50)
                .filter(message -> message.getId().equals(messageId))
                .findFirst();
        } catch (Exception e){
            return Optional.empty();
        }
}


}
