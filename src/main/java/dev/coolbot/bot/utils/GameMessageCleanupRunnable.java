package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.FindIterable;
import org.bson.Document;

import static com.mongodb.client.model.Filters.*;
import static dev.coolbot.bot.utils.Log.*;

/**
 * Runnable that cleans up old game messages after 15 minutes of inactivity.
 * Runs every minute to check for games that haven't been updated in 15+ minutes.
 */
public class GameMessageCleanupRunnable implements Runnable {
    
    private static final long INACTIVITY_THRESHOLD_MS = 15 * 60 * 1000; // 15 minutes
    
    @Override
    public void run() {
        try {
            long currentTime = System.currentTimeMillis();
            long cutoffTime = currentTime - INACTIVITY_THRESHOLD_MS;
            
            MongoCollection<Document> gamesCollection = Bot.database.getCollection("games");
            
            // Find all games that haven't been updated in 15+ minutes and have a messageID
            // Also include games without lastUpdated field (legacy games) - treat them as stale
            FindIterable<Document> staleGames = gamesCollection.find(
                and(
                    or(
                        lt("lastUpdated", cutoffTime),
                        exists("lastUpdated", false) // Games without lastUpdated field (legacy)
                    ),
                    exists("messageID"),
                    ne("messageID", null),
                    ne("messageID", "")
                )
            );
            
            int deletedCount = 0;
            int errorCount = 0;
            
            for (Document doc : staleGames) {
                try {
                    String gameID = doc.getString("gameID");
                    String messageID = doc.getString("messageID");
                    String guildID = doc.getString("guildID");
                    String channelID = doc.getString("channelID");
                    String gameType = doc.getString("type");
                    
                    if (messageID == null || messageID.isEmpty() || 
                        guildID == null || channelID == null) {
                        continue;
                    }
                    
                    // Attempt to delete the message
                    Guild guild = Bot.jda.getGuildById(guildID);
                    if (guild != null) {
                        TextChannel channel = guild.getTextChannelById(channelID);
                        if (channel != null) {
                            channel.retrieveMessageById(messageID).queue(
                                message -> {
                                    message.delete().queue(
                                        success -> log(LogLevel.DEBUG, String.format("Deleted stale game message for %s game %s", gameType, gameID)),
                                        failure -> log(LogLevel.DEBUG, String.format("Failed to delete message for game %s: %s", gameID, failure.getMessage()))
                                    );
                                },
                                failure -> {
                                    // Message might already be deleted, that's okay
                                    log(LogLevel.DEBUG, String.format("Message not found for game %s (may already be deleted)", gameID));
                                }
                            );
                        }
                    }
                    
                    // Optionally remove the game from database if it's ended
                    String state = doc.getString("state");
                    if (state != null && state.equals("ENDED")) {
                        // Remove ended games from database
                        gamesCollection.deleteOne(eq("gameID", gameID));
                        log(LogLevel.DEBUG, String.format("Removed ended game %s from database", gameID));
                    } else {
                        // Just clear the messageID for ongoing games
                        // Also set lastUpdated if it doesn't exist (for legacy games)
                        Document updateDoc = new Document("$unset", new Document("messageID", ""));
                        if (!doc.containsKey("lastUpdated")) {
                            // Set lastUpdated to current time for legacy games
                            updateDoc.append("$set", new Document("lastUpdated", currentTime));
                        }
                        gamesCollection.updateOne(eq("gameID", gameID), updateDoc);
                    }
                    
                    deletedCount++;
                } catch (Exception e) {
                    errorCount++;
                    log(LogLevel.ERROR, String.format("Error cleaning up game message: %s", e.getMessage()));
                    logStackTrace(e);
                }
            }
            
            if (deletedCount > 0 || errorCount > 0) {
                log(LogLevel.INFO, String.format("Game message cleanup: %d messages processed, %d errors", deletedCount, errorCount));
            }
        } catch (Exception e) {
            log(LogLevel.ERROR, String.format("Error in GameMessageCleanupRunnable: %s", e.getMessage()));
            logStackTrace(e);
        }
    }
}