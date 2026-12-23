package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Projections;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.List;

public class RosterUtils {
    
    /**
     * Find rosters by guild with pagination and filtering
     * @param guildId The guild ID
     * @param page Page number (1-based)
     * @param pageSize Number of results per page
     * @param template Filter by template status (null = no filter)
     * @param draft Filter by draft status (null = no filter)
     * @param linked Filter by linked status - linked means draft=false (null = no filter)
     * @return List of rosters
     */
    public static List<Roster> findRostersByGuild(String guildId, int page, int pageSize, Boolean template, Boolean draft, Boolean linked) {
        MongoCollection<Document> collection = Bot.database.getCollection("roster");
        
        // Build filter
        List<Bson> filterList = new ArrayList<>();
        filterList.add(Filters.eq("guildID", guildId));
        
        if (template != null) {
            filterList.add(Filters.eq("template", template));
        }
        
        if (draft != null) {
            filterList.add(Filters.eq("draft", draft));
        } else if (linked != null) {
            // linked=true means draft=false (published rosters)
            // linked=false means draft=true
            filterList.add(Filters.eq("draft", !linked));
        }
        
        Bson filter = Filters.and(filterList);
        
        // Calculate skip
        int skip = (page - 1) * pageSize;
        
        // Find and paginate
        FindIterable<Document> docs = collection.find(filter).skip(skip).limit(pageSize);
        
        List<Roster> rosters = new ArrayList<>();
        for (Document doc : docs) {
            rosters.add(GsonUtils.getGson().fromJson(doc.toJson(), Roster.class));
        }
        
        return rosters;
    }
    
    /**
     * Find archived rosters by guild with pagination
     * @param guildId The guild ID
     * @param page Page number (1-based)
     * @param pageSize Number of results per page
     * @return List of rosters
     */
    public static List<Roster> findArchiveRostersByGuild(String guildId, int page, int pageSize) {
        MongoCollection<Document> collection = Bot.database.getCollection("roster_archive");
        
        Bson filter = Filters.eq("guildID", guildId);
        
        // Calculate skip
        int skip = (page - 1) * pageSize;
        
        // Find and paginate
        FindIterable<Document> docs = collection.find(filter).skip(skip).limit(pageSize);
        
        List<Roster> rosters = new ArrayList<>();
        for (Document doc : docs) {
            rosters.add(GsonUtils.getGson().fromJson(doc.toJson(), Roster.class));
        }
        
        return rosters;
    }
    
    /**
     * Count rosters by guild with filtering
     * @param guildId The guild ID
     * @param template Filter by template status
     * @param draft Filter by draft status
     * @param linked Filter by linked status
     * @return Total count
     */
    public static long countRostersByGuild(String guildId, Boolean template, Boolean draft, Boolean linked) {
        MongoCollection<Document> collection = Bot.database.getCollection("roster");
        
        // Build filter
        List<Bson> filterList = new ArrayList<>();
        filterList.add(Filters.eq("guildID", guildId));
        
        if (template != null) {
            filterList.add(Filters.eq("template", template));
        }
        
        if (draft != null) {
            filterList.add(Filters.eq("draft", draft));
        } else if (linked != null) {
            filterList.add(Filters.eq("draft", !linked));
        }
        
        Bson filter = Filters.and(filterList);
        
        return collection.countDocuments(filter);
    }
    
    /**
     * Count archived rosters by guild
     * @param guildId The guild ID
     * @return Total count
     */
    public static long countArchiveRostersByGuild(String guildId) {
        MongoCollection<Document> collection = Bot.database.getCollection("roster_archive");
        Bson filter = Filters.eq("guildID", guildId);
        return collection.countDocuments(filter);
    }

    /**
     * All archived rosters for a guild (no limit). Used for attendance history that must not depend on {@code user_analytics}.
     */
    public static List<Roster> findAllArchiveRostersForGuild(String guildId) {
        MongoCollection<Document> collection = Bot.database.getCollection("roster_archive");
        Bson filter = Filters.eq("guildID", guildId);
        // Attendance scan only needs VC timeline inputs + sort/display fields; avoids pulling huge vcGroups/memberMap blobs.
        Bson projection = Projections.include(
                "snowflakeID",
                "guildID",
                "voiceTimelines",
                "voiceChannels",
                "startTime",
                "name",
                "version");
        List<Roster> rosters = new ArrayList<>();
        for (Document document : collection.find(filter).projection(projection)) {
            rosters.add(GsonUtils.getGson().fromJson(document.toJson(), Roster.class));
        }
        return rosters;
    }
}



