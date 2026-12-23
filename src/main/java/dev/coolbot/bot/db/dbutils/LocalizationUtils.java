package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.LocalizationEntry;
import dev.coolbot.bot.db.objects.LocalizationSuggestion;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;

/**
 * Database utility methods for localization entries and suggestions.
 */
public class LocalizationUtils {

    /**
     * Finds a localization entry by key and category
     * @param key The internal key to look up
     * @param category "weapon" or "vehicle"
     * @return The localization entry, or null if not found
     */
    public static LocalizationEntry findByKey(String key, String category) {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("localization");
            Document doc = collection.find(and(eq("key", key), eq("category", category))).first();
            
            if (doc == null) {
                return null;
            }
            
            return GsonUtils.getGson().fromJson(doc.toJson(), LocalizationEntry.class);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return null;
        }
    }

    /**
     * Finds all localization entries for a given category
     * @param category "weapon" or "vehicle"
     * @return List of localization entries
     */
    public static List<LocalizationEntry> findByCategory(String category) {
        List<LocalizationEntry> entries = new ArrayList<>();
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("localization");
            FindIterable<Document> docs = collection.find(eq("category", category));
            
            for (Document doc : docs) {
                entries.add(GsonUtils.getGson().fromJson(doc.toJson(), LocalizationEntry.class));
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
        return entries;
    }

    /**
     * Finds a localization suggestion by snowflake ID
     * @param snowflakeID The snowflake ID of the suggestion
     * @return The suggestion, or null if not found
     */
    public static LocalizationSuggestion findSuggestionById(String snowflakeID) {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("localization_suggestions");
            Document doc = collection.find(eq("snowflakeID", snowflakeID)).first();
            
            if (doc == null) {
                return null;
            }
            
            return GsonUtils.getGson().fromJson(doc.toJson(), LocalizationSuggestion.class);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return null;
        }
    }

    /**
     * Finds all suggestions by status
     * @param status "pending", "approved", or "rejected"
     * @return List of suggestions
     */
    public static List<LocalizationSuggestion> findSuggestionsByStatus(String status) {
        List<LocalizationSuggestion> suggestions = new ArrayList<>();
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("localization_suggestions");
            FindIterable<Document> docs = collection.find(eq("status", status));
            
            for (Document doc : docs) {
                suggestions.add(GsonUtils.getGson().fromJson(doc.toJson(), LocalizationSuggestion.class));
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
        return suggestions;
    }

    /**
     * Finds all suggestions submitted by a specific user
     * @param userId Discord user ID
     * @return List of suggestions
     */
    public static List<LocalizationSuggestion> findSuggestionsByUser(String userId) {
        List<LocalizationSuggestion> suggestions = new ArrayList<>();
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("localization_suggestions");
            FindIterable<Document> docs = collection.find(eq("submittedBy", userId));
            
            for (Document doc : docs) {
                suggestions.add(GsonUtils.getGson().fromJson(doc.toJson(), LocalizationSuggestion.class));
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
        return suggestions;
    }

    /**
     * Checks if a localization entry exists for a given key and category
     * @param key The internal key
     * @param category "weapon" or "vehicle"
     * @return true if entry exists
     */
    public static boolean entryExists(String key, String category) {
        return findByKey(key, category) != null;
    }

    /**
     * Deletes a localization suggestion
     * @param snowflakeID The snowflake ID of the suggestion
     * @return true if deleted successfully
     */
    public static boolean deleteSuggestion(String snowflakeID) {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("localization_suggestions");
            collection.deleteOne(eq("snowflakeID", snowflakeID));
            return true;
        } catch (Exception e) {
            Log.logStackTrace(e);
            return false;
        }
    }
}






