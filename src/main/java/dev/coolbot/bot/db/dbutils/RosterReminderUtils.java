package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.RosterReminder;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.utils.Log.logInfo;

public class RosterReminderUtils {

    public static RosterReminder getRosterReminder(String userId, String rosterId) {
        MongoCollection<Document> reminders = Bot.database.getCollection("roster_reminders");
        String compositeKey = userId + ":" + rosterId;
        Document doc = reminders.find(eq("snowflakeID", compositeKey)).first();
        
        if (doc != null) {
            return GsonUtils.getGson().fromJson(doc.toJson(), RosterReminder.class);
        }
        
        // Create default reminder preferences
        return new RosterReminder(userId, rosterId, getGuildIdFromRoster(rosterId));
    }

    public static void deleteRosterReminder(String userId, String rosterId) {
        MongoCollection<Document> reminders = Bot.database.getCollection("roster_reminders");
        String compositeKey = userId + ":" + rosterId;
        reminders.deleteOne(eq("snowflakeID", compositeKey));
        logInfo("Deleted roster reminder " + compositeKey + " from database");
    }

    public static void deleteAllRemindersForRoster(String rosterId) {
        MongoCollection<Document> reminders = Bot.database.getCollection("roster_reminders");
        long deletedCount = reminders.deleteMany(eq("rosterId", rosterId)).getDeletedCount();
        logInfo("Deleted " + deletedCount + " reminder(s) for roster " + rosterId + " from database");
    }

    public static List<RosterReminder> getRemindersByRoster(String rosterId) {
        MongoCollection<Document> reminders = Bot.database.getCollection("roster_reminders");
        List<RosterReminder> result = new ArrayList<>();
        
        for (Document doc : reminders.find(eq("rosterId", rosterId))) {
            result.add(GsonUtils.getGson().fromJson(doc.toJson(), RosterReminder.class));
        }
        
        return result;
    }

    public static List<RosterReminder> getRemindersByUser(String userId, String guildId) {
        MongoCollection<Document> reminders = Bot.database.getCollection("roster_reminders");
        List<RosterReminder> result = new ArrayList<>();
        
        for (Document doc : reminders.find(and(eq("guildId", guildId), eq("snowflakeID", java.util.regex.Pattern.compile(userId + ":"))))) {
            RosterReminder reminder = GsonUtils.getGson().fromJson(doc.toJson(), RosterReminder.class);
            if (reminder.getSnowflakeID().startsWith(userId + ":")) {
                result.add(reminder);
            }
        }
        
        return result;
    }

    private static String getGuildIdFromRoster(String rosterId) {
        try {
            var rosterOpt = DBUtils.findRosterByID(rosterId);
            if (rosterOpt.isPresent()) {
                return rosterOpt.get().getGuildID();
            }
        } catch (Exception e) {
            logInfo("Could not fetch guild ID for roster " + rosterId);
        }
        return "unknown";
    }
}

