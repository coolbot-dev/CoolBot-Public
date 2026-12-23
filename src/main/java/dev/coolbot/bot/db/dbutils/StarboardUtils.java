package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.StarredMessage;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.db.dbutils.DBUtils.updateObjInDB;

public class StarboardUtils {

    public static void addStarredMessageToDB(StarredMessage starredMessage) {
/*        if (!isStarredMessageInDB(starredMessage.getSnowflakeID())) {
            MongoCollection<Document> starboard = Bot.database.getCollection("starboard");
            Gson gson = GeneralUtils.getGson();
            Document doc = Document.parse(gson.toJson(starredMessage));
            starboard.insertOne(doc);
            logInfo("Added starred message " + starredMessage.getSnowflakeID() + " to database!");
        }*/
        updateObjInDB(starredMessage);
    }

    public static StarredMessage findStarredMessageByID(String messageID) {
        MongoCollection<Document> starboard = Bot.database.getCollection("starboard");
        Document doc = starboard.find(eq("snowflakeID", messageID)).first();

        return (GsonUtils.getGson()).fromJson(doc.toJson(), StarredMessage.class);
    }

    public static StarredMessage addStarToStarredMessageByID(String messageID) {
        StarredMessage starredMessage = findStarredMessageByID(messageID);
        starredMessage.addStar();
        updateObjInDB(starredMessage);
        return starredMessage;
    }

    public static void removeStarFromStarredMessageByID(String messageID) {
        StarredMessage starredMessage = findStarredMessageByID(messageID);
        starredMessage.removeStar();

        updateObjInDB(starredMessage);
    }


    public static void updateStarredMessageByDBObject(StarredMessage starredMeessage) {
        updateObjInDB(starredMeessage);
    }

    public static boolean isStarredMessageInDB(String starredMessageID) {
        MongoCollection<Document> starboard = Bot.database.getCollection("starboard");
        Document doc = starboard.find(eq("snowflakeID", starredMessageID)).first();
        return doc != null;
    }

    public static void removeStarredMessageByID(String messageID) {
        MongoCollection<Document> starboard = Bot.database.getCollection("starboard");
        starboard.findOneAndDelete(eq("snowflakeID", messageID));
    }

    public static List<StarredMessage> getAllStarredMessagesByGuildID(String guildID) {
        MongoCollection<Document> starboard = Bot.database.getCollection("starboard");
        List<StarredMessage> starredMessageList = new ArrayList<>();
        for (Document document : starboard.find(eq("guildID", guildID))) {
            starredMessageList.add(GsonUtils.getGson().fromJson(document.toJson(), StarredMessage.class));
        }
        return starredMessageList;
    }

}
