package dev.coolbot.bot.db.dbutils;

import com.google.gson.Gson;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.Reminder;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.utils.Log.logInfo;

public class ReminderUtils {

    public static void addReminderToDB(Reminder reminder) {
        MongoCollection<Document> reminders = Bot.database.getCollection("reminders");
        Gson gson = GsonUtils.getGson();
        Document doc = Document.parse(gson.toJson(reminder));
        reminders.insertOne(doc);
        logInfo("Added reminder " + reminder.toString() + " to database!");
    }

    public static ArrayList<Reminder> getAllRemindersFromDB() {
        MongoCollection<Document> reminders = Bot.database.getCollection("reminders");

        ArrayList<Reminder> reminderList = new ArrayList<>();

        for (Document doc : reminders.find()) {
            reminderList.add((GsonUtils.getGson()).fromJson(doc.toJson(), Reminder.class));
        }

        return reminderList;
    }

    public static void removeReminderByDBObject(Reminder reminder) {
        MongoCollection<Document> reminders = Bot.database.getCollection("reminders");
        Gson gson = GsonUtils.getGson();
        reminders.findOneAndDelete(eq("reminderID", reminder.getReminderID()));
        logInfo("Removed reminder " + reminder + " to database!");
    }

}
