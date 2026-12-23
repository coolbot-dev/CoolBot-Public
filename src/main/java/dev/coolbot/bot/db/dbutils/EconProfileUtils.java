package dev.coolbot.bot.db.dbutils;

import com.google.gson.Gson;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.utils.Log.logInfo;

public class EconProfileUtils {

    public static void addEconProfileToDB(EconProfile profile) {
        if (!isEconProfileInDB(profile.getSnowflakeID())) {
            MongoCollection<Document> econprofiles = Bot.database.getCollection("econprofiles");
            Gson gson = GsonUtils.getGson();
            Document doc = Document.parse(gson.toJson(profile));
            econprofiles.insertOne(doc);
            logInfo("Added EconProfile " + profile.getSnowflakeID() + " to database!");
        } else {
            updateEconProfile(profile);
        }
    }

    public static EconProfile findEconProfileByID(String userID) {
        MongoCollection<Document> econprofiles = Bot.database.getCollection("econprofiles");
        Document doc = econprofiles.find(eq("snowflakeID", userID)).first();
        
        if (doc == null) {
            EconProfile profile = new EconProfile(userID);
            addEconProfileToDB(profile);
            return profile;
        }
        
        return GsonUtils.getGson().fromJson(doc.toJson(), EconProfile.class);
    }

    public static boolean isEconProfileInDB(String userID) {
        MongoCollection<Document> econprofiles = Bot.database.getCollection("econprofiles");
        Document doc = econprofiles.find(eq("snowflakeID", userID)).first();
        return doc != null;
    }

    public static void updateEconProfile(EconProfile profile) {
        MongoCollection<Document> collection = Bot.database.getCollection("econprofiles");
        Gson gson = GsonUtils.getGson();
        collection.findOneAndReplace(eq("snowflakeID", profile.getSnowflakeID()), Document.parse(gson.toJson(profile)));
        logInfo("Updated EconProfile " + profile.getSnowflakeID() + " in database!");
    }
}



