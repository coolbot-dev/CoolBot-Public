package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.RosterFeedbackOptin;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.utils.Log.logInfo;

public class RosterFeedbackOptinUtils {

    public static boolean getOptinStatus(String userId, String guildId) {
        MongoCollection<Document> optins = Bot.database.getCollection("roster_feedback_optins");
        String compositeKey = userId + ":" + guildId;
        Document doc = optins.find(eq("snowflakeID", compositeKey)).first();
        
        if (doc != null) {
            RosterFeedbackOptin optin = GsonUtils.getGson().fromJson(doc.toJson(), RosterFeedbackOptin.class);
            return optin.isOptedIn();
        }
        
        return true; // Default to opted-in
    }

    public static void setOptinStatus(String userId, String guildId, boolean optedIn) {
        MongoCollection<Document> optins = Bot.database.getCollection("roster_feedback_optins");
        RosterFeedbackOptin optin = new RosterFeedbackOptin(userId, guildId);
        optin.setOptedIn(optedIn);
        
        Document doc = Document.parse(GsonUtils.getGson().toJson(optin));
        optins.replaceOne(eq("snowflakeID", optin.getSnowflakeID()), doc, new com.mongodb.client.model.ReplaceOptions().upsert(true));
        logInfo("Updated feedback optin status for " + optin.getSnowflakeID() + " to " + optedIn);
    }

    public static List<String> getOptedInUsers(String guildId) {
        MongoCollection<Document> optins = Bot.database.getCollection("roster_feedback_optins");
        List<String> result = new ArrayList<>();
        
        for (Document doc : optins.find()) {
            RosterFeedbackOptin optin = GsonUtils.getGson().fromJson(doc.toJson(), RosterFeedbackOptin.class);
            if (optin.isOptedIn() && optin.getSnowflakeID().endsWith(":" + guildId)) {
                // Extract userId from composite key
                String key = optin.getSnowflakeID();
                String userId = key.substring(0, key.lastIndexOf(":"));
                result.add(userId);
            }
        }
        
        return result;
    }
}

