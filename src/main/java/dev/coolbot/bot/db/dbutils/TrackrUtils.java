package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.TrackrKill;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.List;

/**
 * Database utility methods for Trackr V2 API with pagination support
 */
public class TrackrUtils {
    
    /**
     * Find kills by multiple user IDs using batch query with MongoDB $in operator
     * This is much more efficient than N individual queries
     * 
     * @param userIds List of user IDs to query
     * @param page Page number (1-based)
     * @param pageSize Number of results per page
     * @param startTime Unix timestamp (seconds) - filter kills >= startTime (null = no filter)
     * @param endTime Unix timestamp (seconds) - filter kills <= endTime (null = no filter)
     * @return List of TrackrKill objects
     */
    public static List<TrackrKill> findKillsByUserIds(List<String> userIds, int page, int pageSize, Long startTime, Long endTime) {
        MongoCollection<Document> collection = Bot.database.getCollection("trackr");
        
        // Build filter
        List<Bson> filterList = new ArrayList<>();
        filterList.add(Filters.in("userID", userIds));
        
        if (startTime != null) {
            filterList.add(Filters.gte("time", String.valueOf(startTime)));
        }
        if (endTime != null) {
            filterList.add(Filters.lte("time", String.valueOf(endTime)));
        }
        
        Bson filter = Filters.and(filterList);
        
        // Calculate skip
        int skip = (page - 1) * pageSize;
        
        // Find and paginate
        FindIterable<Document> docs = collection.find(filter)
            .sort(Sorts.descending("time"))
            .skip(skip)
            .limit(pageSize);
        
        List<TrackrKill> kills = new ArrayList<>();
        for (Document doc : docs) {
            kills.add(GsonUtils.getGson().fromJson(doc.toJson(), TrackrKill.class));
        }
        
        return kills;
    }
    
    /**
     * Find kills by single user ID with pagination and time filtering
     * 
     * @param userId The user ID to query
     * @param page Page number (1-based)
     * @param pageSize Number of results per page
     * @param startTime Unix timestamp (seconds) - filter kills >= startTime (null = no filter)
     * @param endTime Unix timestamp (seconds) - filter kills <= endTime (null = no filter)
     * @return List of TrackrKill objects
     */
    public static List<TrackrKill> findKillsByUserId(String userId, int page, int pageSize, Long startTime, Long endTime) {
        MongoCollection<Document> collection = Bot.database.getCollection("trackr");
        
        // Build filter
        List<Bson> filterList = new ArrayList<>();
        filterList.add(Filters.eq("userID", userId));
        
        if (startTime != null) {
            filterList.add(Filters.gte("time", String.valueOf(startTime)));
        }
        if (endTime != null) {
            filterList.add(Filters.lte("time", String.valueOf(endTime)));
        }
        
        Bson filter = Filters.and(filterList);
        
        // Calculate skip
        int skip = (page - 1) * pageSize;
        
        // Find and paginate
        FindIterable<Document> docs = collection.find(filter)
            .sort(Sorts.descending("time"))
            .skip(skip)
            .limit(pageSize);
        
        List<TrackrKill> kills = new ArrayList<>();
        for (Document doc : docs) {
            kills.add(GsonUtils.getGson().fromJson(doc.toJson(), TrackrKill.class));
        }
        
        return kills;
    }
    
    /**
     * Find kills by victim name with pagination and time filtering
     * 
     * @param victimName The victim name to query
     * @param page Page number (1-based)
     * @param pageSize Number of results per page
     * @param startTime Unix timestamp (seconds) - filter kills >= startTime (null = no filter)
     * @param endTime Unix timestamp (seconds) - filter kills <= endTime (null = no filter)
     * @return List of TrackrKill objects (deaths)
     */
    public static List<TrackrKill> findKillsByVictim(String victimName, int page, int pageSize, Long startTime, Long endTime) {
        MongoCollection<Document> collection = Bot.database.getCollection("trackr");
        
        // Build filter
        List<Bson> filterList = new ArrayList<>();
        filterList.add(Filters.eq("victim", victimName));
        
        if (startTime != null) {
            filterList.add(Filters.gte("time", String.valueOf(startTime)));
        }
        if (endTime != null) {
            filterList.add(Filters.lte("time", String.valueOf(endTime)));
        }
        
        Bson filter = Filters.and(filterList);
        
        // Calculate skip
        int skip = (page - 1) * pageSize;
        
        // Find and paginate
        FindIterable<Document> docs = collection.find(filter)
            .sort(Sorts.descending("time"))
            .skip(skip)
            .limit(pageSize);
        
        List<TrackrKill> kills = new ArrayList<>();
        for (Document doc : docs) {
            kills.add(GsonUtils.getGson().fromJson(doc.toJson(), TrackrKill.class));
        }
        
        return kills;
    }
    
    /**
     * Find recent kills by multiple user IDs (for feed endpoint)
     * Returns the most recent N kills sorted by time descending
     * 
     * @param userIds List of user IDs to query
     * @param limit Maximum number of results to return
     * @return List of TrackrKill objects sorted by time descending
     */
    public static List<TrackrKill> findRecentKillsByUserIds(List<String> userIds, int limit) {
        MongoCollection<Document> collection = Bot.database.getCollection("trackr");
        
        // Build filter
        Bson filter = Filters.in("userID", userIds);
        
        // Find, sort by time descending, and limit
        FindIterable<Document> docs = collection.find(filter)
            .sort(Sorts.descending("time"))
            .limit(limit);
        
        List<TrackrKill> kills = new ArrayList<>();
        for (Document doc : docs) {
            kills.add(GsonUtils.getGson().fromJson(doc.toJson(), TrackrKill.class));
        }
        
        return kills;
    }
    
    /**
     * Count kills by user ID with time filtering
     * 
     * @param userId The user ID to count
     * @param startTime Unix timestamp (seconds) - filter kills >= startTime (null = no filter)
     * @param endTime Unix timestamp (seconds) - filter kills <= endTime (null = no filter)
     * @return Total count
     */
    public static long countKillsByUserId(String userId, Long startTime, Long endTime) {
        MongoCollection<Document> collection = Bot.database.getCollection("trackr");
        
        // Build filter
        List<Bson> filterList = new ArrayList<>();
        filterList.add(Filters.eq("userID", userId));
        
        if (startTime != null) {
            filterList.add(Filters.gte("time", String.valueOf(startTime)));
        }
        if (endTime != null) {
            filterList.add(Filters.lte("time", String.valueOf(endTime)));
        }
        
        Bson filter = Filters.and(filterList);
        
        return collection.countDocuments(filter);
    }
    
    /**
     * Count kills by victim name with time filtering
     * 
     * @param victimName The victim name to count
     * @param startTime Unix timestamp (seconds) - filter kills >= startTime (null = no filter)
     * @param endTime Unix timestamp (seconds) - filter kills <= endTime (null = no filter)
     * @return Total count
     */
    public static long countKillsByVictim(String victimName, Long startTime, Long endTime) {
        MongoCollection<Document> collection = Bot.database.getCollection("trackr");
        
        // Build filter
        List<Bson> filterList = new ArrayList<>();
        filterList.add(Filters.eq("victim", victimName));
        
        if (startTime != null) {
            filterList.add(Filters.gte("time", String.valueOf(startTime)));
        }
        if (endTime != null) {
            filterList.add(Filters.lte("time", String.valueOf(endTime)));
        }
        
        Bson filter = Filters.and(filterList);
        
        return collection.countDocuments(filter);
    }
}


