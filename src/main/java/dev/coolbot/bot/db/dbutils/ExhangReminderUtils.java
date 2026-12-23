package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.ExhangReminder;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.utils.Log.logInfo;

public class ExhangReminderUtils {

    public static ExhangReminder getExhangReminder(String userId, String openTimestamp, String guildId) {
        MongoCollection<Document> reminders = Bot.database.getCollection("exhang_reminders");
        String compositeKey = userId + ":" + openTimestamp;
        Document doc = reminders.find(eq("snowflakeID", compositeKey)).first();
        
        if (doc != null) {
            return GsonUtils.getGson().fromJson(doc.toJson(), ExhangReminder.class);
        }
        
        // Create default reminder preferences
        ExhangReminder reminder = new ExhangReminder(userId, openTimestamp, guildId);
        reminder.updateSelf();
        return reminder;
    }

    public static void deleteExhangReminder(String userId, String openTimestamp) {
        MongoCollection<Document> reminders = Bot.database.getCollection("exhang_reminders");
        String compositeKey = userId + ":" + openTimestamp;
        reminders.deleteOne(eq("snowflakeID", compositeKey));
        logInfo("Deleted exhang reminder " + compositeKey + " from database");
    }

    public static List<ExhangReminder> getRemindersByOpenTime(String openTimestamp) {
        MongoCollection<Document> reminders = Bot.database.getCollection("exhang_reminders");
        List<ExhangReminder> result = new ArrayList<>();
        
        for (Document doc : reminders.find(eq("openTimestamp", openTimestamp))) {
            result.add(GsonUtils.getGson().fromJson(doc.toJson(), ExhangReminder.class));
        }
        
        return result;
    }

    public static List<ExhangReminder> getRemindersByUser(String userId, String guildId) {
        MongoCollection<Document> reminders = Bot.database.getCollection("exhang_reminders");
        List<ExhangReminder> result = new ArrayList<>();
        
        for (Document doc : reminders.find(and(eq("guildId", guildId), eq("snowflakeID", java.util.regex.Pattern.compile(userId + ":"))))) {
            ExhangReminder reminder = GsonUtils.getGson().fromJson(doc.toJson(), ExhangReminder.class);
            if (reminder.getSnowflakeID().startsWith(userId + ":")) {
                result.add(reminder);
            }
        }
        
        return result;
    }
}







