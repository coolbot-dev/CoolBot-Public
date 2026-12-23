package dev.coolbot.bot.utils;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.objects.Roster;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import org.bson.Document;

/**
 * Scheduled task that updates the owner APIMember field for all rosters
 * in both the roster and roster_archive collections with the most current
 * APIMember data from Discord.
 * 
 * This task runs once daily to ensure roster owners have up-to-date
 * display names, avatars, and other member information.
 */
public class RosterOwnerUpdateTask implements Runnable {

    @Override
    public void run() {

        try {
            Log.info("Starting roster owner update task");
            
            int updatedActive = updateRostersInCollection("roster");
            int updatedArchived = updateRostersInCollection("roster_archive");
            
            Log.info(String.format(
                "Roster owner update task completed: %d active rosters updated, %d archived rosters updated",
                updatedActive, updatedArchived
            ));
            
        } catch (Exception e) {
            Log.error("Error in roster owner update task: " + e.getMessage());
            Log.logStackTrace(e);
        }
    }
    
    /**
     * Updates owner APIMember for all rosters in the specified collection.
     * 
     * @param collectionName The name of the MongoDB collection ("roster" or "roster_archive")
     * @return The number of rosters that were successfully updated
     */
    private int updateRostersInCollection(String collectionName) {
        int updatedCount = 0;
        int skippedCount = 0;
        int errorCount = 0;
        
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(collectionName);
            FindIterable<Document> rosters = collection.find();
            
            for (Document doc : rosters) {
                try {
                    Roster roster = GsonUtils.getGson().fromJson(doc.toJson(), Roster.class);
                    
                    // Skip if roster doesn't have an ownerID
                    if (roster.getOwnerID() == null || roster.getOwnerID().isEmpty()) {
                        skippedCount++;
                        continue;
                    }
                    
                    // Get the guild for this roster
                    Guild guild = Bot.jda.getGuildById(roster.getGuildID());
                    if (guild == null) {
                        // Guild not found (possibly deleted) - skip this roster
                        skippedCount++;
                        continue;
                    }
                    
                    // Get the current member from Discord
                    Member member = guild.getMemberById(roster.getOwnerID());
                    if (member == null) {
                        // Member not found in guild (possibly left) - skip this roster
                        skippedCount++;
                        continue;
                    }
                    
                    // Create new APIMember with current data
                    APIMember currentOwner = new APIMember(member);
                    
                    // Update the roster's owner field
                    roster.setOwner(currentOwner);
                    
                    // Save the updated roster back to the database
                    roster.updateSelf();
                    
                    updatedCount++;
                    
                } catch (Exception e) {
                    errorCount++;
                    Log.warn("Error updating roster owner for roster " + 
                        (doc.getString("snowflakeID") != null ? doc.getString("snowflakeID") : "unknown") + 
                        ": " + e.getMessage());
                }
            }
            
            if (errorCount > 0) {
                Log.warn(String.format(
                    "Roster owner update for %s collection: %d updated, %d skipped, %d errors",
                    collectionName, updatedCount, skippedCount, errorCount
                ));
            }
            
        } catch (Exception e) {
            Log.error("Error processing " + collectionName + " collection: " + e.getMessage());
            Log.logStackTrace(e);
        }
        
        return updatedCount;
    }
}





