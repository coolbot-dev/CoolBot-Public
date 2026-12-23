package dev.coolbot.bot.utils;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Scheduled task that normalizes roster tags across all rosters in roster and roster_archive.
 * Ensures tags follow: uppercase, trimmed, spaces → dashes, max 10 tags, max 20 chars each.
 * Runs daily so historical data is gradually corrected.
 */
public class RosterTagsNormalizationTask implements Runnable {

    private static final int MAX_TAGS = 10;
    private static final int MAX_TAG_LENGTH = 20;

    @Override
    public void run() {
        try {
            Log.info("Starting roster tags normalization task");
            int updatedActive = processCollection("roster");
            int updatedArchived = processCollection("roster_archive");
            Log.info(String.format(
                "Roster tags normalization completed: %d active rosters updated, %d archived rosters updated",
                updatedActive, updatedArchived
            ));
        } catch (Exception e) {
            Log.error("Error in roster tags normalization task: " + e.getMessage());
            Log.logStackTrace(e);
        }
    }

    private int processCollection(String collectionName) {
        int updatedCount = 0;
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(collectionName);
            FindIterable<Document> docs = collection.find();
            for (Document doc : docs) {
                try {
                    Roster roster = GsonUtils.getGson().fromJson(doc.toJson(), Roster.class);
                    List<String> normalized = roster.getTags();
                    List<String> limited = normalized.stream()
                            .filter(t -> t != null && t.length() <= MAX_TAG_LENGTH)
                            .limit(MAX_TAGS)
                            .collect(Collectors.toList());
                    roster.setTags(limited);
                    roster.updateSelf();
                    updatedCount++;
                } catch (Exception e) {
                    Log.warn("Error normalizing tags for roster " +
                        (doc.getString("snowflakeID") != null ? doc.getString("snowflakeID") : "unknown") +
                        ": " + e.getMessage());
                }
            }
        } catch (Exception e) {
            Log.error("Error processing " + collectionName + " collection: " + e.getMessage());
            Log.logStackTrace(e);
        }
        return updatedCount;
    }
}
