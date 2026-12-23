package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static com.mongodb.client.model.Filters.*;
import static dev.coolbot.bot.utils.Log.logInfo;

public class RecurringRosterUtils {

    public static List<Roster> getRecurringTemplates() {
        MongoCollection<Document> rosters = Bot.database.getCollection("roster");
        List<Roster> result = new ArrayList<>();
        
        for (Document doc : rosters.find(and(eq("template", true), exists("recurrence")))) {
            Roster roster = GsonUtils.getGson().fromJson(doc.toJson(), Roster.class);
            if (roster.getRecurrence() != null && roster.getRecurrence().isEnabled()) {
                result.add(roster);
            }
        }
        
        return result;
    }

    public static boolean hasInstanceForDate(String templateId, long startTime) {
        MongoCollection<Document> rosters = Bot.database.getCollection("roster");
        
        // Check if roster with parentTemplateId and templateScheduledStartTime already exists
        // Use templateScheduledStartTime instead of startTime so we can find it even if user edited the date
        long count = rosters.countDocuments(and(
            eq("parentTemplateId", templateId),
            eq("templateScheduledStartTime", startTime)
        ));
        
        if (count > 1) {
            logInfo("WARNING: Found " + count + " instances for template " + templateId + " at timestamp " + startTime + " (expected 0 or 1)");
        }
        
        return count > 0;
    }

    public static Roster createInstanceFromTemplate(Roster template, long startTime) {
        // Deep clone the template roster using Gson serialization/deserialization
        // This ensures all nested structures (vcGroups, roles, etc.) are properly copied
        String json = GsonUtils.getGson().toJson(template);
        Roster instance = GsonUtils.getGson().fromJson(json, Roster.class);
        
        // Generate a new ID for the instance
        instance.setSnowflakeID(java.util.UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        
        // Update fields specific to this instance
        instance.setStartTime(startTime);
        // Instance is not a template - use reflection to set the private field
        try {
            java.lang.reflect.Field templateField = Roster.class.getDeclaredField("template");
            templateField.setAccessible(true);
            templateField.set(instance, false);
        } catch (Exception e) {
            logInfo("Warning: Could not set template field to false: " + e.getMessage());
        }
        instance.setDraft(true); // Starts as a draft so organizer can edit it
        
        // Set parent template ID
        instance.setParentTemplateId(template.getSnowflakeID());
        
        // Store the original scheduled start time (for tracking even if user edits the date)
        instance.setTemplateScheduledStartTime(startTime);
        
        // Calculate when this roster should be auto-posted (5 days before the event)
        instance.setScheduledPostTime(startTime - (5L * 24 * 60 * 60));
        
        // Clear fields that shouldn't be copied
        instance.setMessageID(null); // No message yet
        instance.setRecurrence(null); // Instance doesn't recur
        instance.setArchived(false);
        instance.setStarted(false);
        instance.setEnded(false);
        
        // Clear voice channels and timelines (will be created when roster starts)
        instance.setVoiceChannels(new HashMap<>());
        instance.setVoiceTimelines(null);
        
        // Member map will be empty (populated as people join)
        // Note: memberMap is private, but Gson will have deserialized it, and it will be empty for new instances
        
        // Sync roles map from vcGroups (for backwards compatibility)
        instance.syncRolesMapFromVCGroups();
        
        logInfo("Created roster instance from template " + template.getSnowflakeID() + " for time " + startTime);
        
        return instance;
    }

    public static Roster getInstanceForDate(String templateId, long startTime) {
        MongoCollection<Document> rosters = Bot.database.getCollection("roster");
        
        // Find roster with parentTemplateId and templateScheduledStartTime
        // Use templateScheduledStartTime instead of startTime so we can find it even if user edited the date
        Document doc = rosters.find(and(
            eq("parentTemplateId", templateId),
            eq("templateScheduledStartTime", startTime)
        )).first();
        
        if (doc == null) {
            return null;
        }
        
        return GsonUtils.getGson().fromJson(doc.toJson(), Roster.class);
    }

    public static List<Roster> getInstancesNeedingPost(String templateId, long templateScheduledStartTime) {
        MongoCollection<Document> rosters = Bot.database.getCollection("roster");
        List<Roster> result = new ArrayList<>();
        
        // Find rosters with parentTemplateId and matching templateScheduledStartTime
        // This works even if the user edited the startTime
        for (Document doc : rosters.find(and(
            eq("parentTemplateId", templateId),
            eq("templateScheduledStartTime", templateScheduledStartTime)
        ))) {
            Roster roster = GsonUtils.getGson().fromJson(doc.toJson(), Roster.class);
            result.add(roster);
        }
        
        return result;
    }

    /**
     * Find all rosters that are ready to be posted based on scheduledPostTime.
     * This handles the fact that we only check once per day at 12:01 AM.
     * 
     * @param currentTimeSeconds Current time in seconds (UTC)
     * @return List of rosters that should be posted (scheduledPostTime has passed, messageID is null)
     */
    /**
     * Clears scheduledPostTime on an instance whose start time has passed so it is no longer
     * returned by {@link #getRostersReadyToPost(long)} on every run.
     */
    public static void markInstanceExpired(String snowflakeID) {
        try {
            Bot.database.getCollection("roster").updateOne(
                eq("snowflakeID", snowflakeID),
                com.mongodb.client.model.Updates.set("scheduledPostTime", 0L));
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.warn("Failed to mark roster instance " + snowflakeID + " expired: " + e.getMessage());
        }
    }

    public static List<Roster> getRostersReadyToPost(long currentTimeSeconds) {
        MongoCollection<Document> rosters = Bot.database.getCollection("roster");
        List<Roster> result = new ArrayList<>();
        
        // Find rosters where:
        // 1. scheduledPostTime > 0 (has a scheduled post time)
        // 2. scheduledPostTime <= currentTimeSeconds (time has passed)
        // 3. messageID is null or doesn't exist (hasn't been posted yet)
        // 4. parentTemplateId exists (is a recurring roster instance)
        for (Document doc : rosters.find(and(
            exists("parentTemplateId"),
            gt("scheduledPostTime", 0),
            lte("scheduledPostTime", currentTimeSeconds),
            or(eq("messageID", null), exists("messageID", false))
        ))) {
            Roster roster = GsonUtils.getGson().fromJson(doc.toJson(), Roster.class);
            // Double-check messageID is null (in case it was set after the query)
            if (roster.getMessageID() == null) {
                result.add(roster);
            }
        }
        
        return result;
    }

    /**
     * Get a template roster by its ID.
     * 
     * @param templateId The template roster ID
     * @return The template roster, or null if not found
     */
    public static Roster getTemplateById(String templateId) {
        if (templateId == null) {
            return null;
        }
        
        MongoCollection<Document> rosters = Bot.database.getCollection("roster");
        Document doc = rosters.find(and(
            eq("snowflakeID", templateId),
            eq("template", true)
        )).first();
        
        if (doc == null) {
            return null;
        }
        
        return GsonUtils.getGson().fromJson(doc.toJson(), Roster.class);
    }
}

