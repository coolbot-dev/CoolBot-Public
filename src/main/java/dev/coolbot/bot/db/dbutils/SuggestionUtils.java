package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.Suggestion;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.db.dbutils.DBUtils.updateObjInDB;

public class SuggestionUtils {


    public static void addSuggestionToDB(Suggestion suggestion) {
        updateObjInDB(suggestion);
    }

    public static Suggestion findSuggestionByID(String messageID) {
        MongoCollection<Document> guilds = Bot.database.getCollection("suggestions");
        Document doc = guilds.find(eq("snowflakeID", messageID)).first();
        if (doc == null) {
            return new Suggestion("invalid", "invalid", "invalid");
        }
        return (GsonUtils.getGson()).fromJson(doc.toJson(), Suggestion.class);
    }
}


