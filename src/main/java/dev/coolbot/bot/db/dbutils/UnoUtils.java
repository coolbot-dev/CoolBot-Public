package dev.coolbot.bot.db.dbutils;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.games.UnoGame;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.utils.Log.logInfo;

public class UnoUtils {

    public static void addUnoToDB(UnoGame unoGame) {
        if (!isUnoInDB(unoGame.gameID)) {
            MongoCollection<Document> unogame = Bot.database.getCollection("games");
            Gson gson = GsonUtils.getGson();
            Document doc = Document.parse(gson.toJson(unoGame));
            unogame.insertOne(doc);
            logInfo("Added UnoGame " + unoGame.gameID + " to database!");
        } else {
            MongoCollection<Document> collection = Bot.database.getCollection("games");
            Gson gson = new GsonBuilder().enableComplexMapKeySerialization().serializeNulls().setPrettyPrinting().create();
            collection.findOneAndReplace(eq("gameID", unoGame.gameID), Document.parse(gson.toJson(unoGame)));
            logInfo("Updated UnoGame " + unoGame.gameID + " in database!");
        }
    }

    public static UnoGame findUnoByID(String gameID) {
        MongoCollection<Document> unogame = Bot.database.getCollection("games");
        Document doc = unogame.find(eq("gameID", gameID)).first();

        UnoGame unoGame = (GsonUtils.getGson()).fromJson(doc.toJson(), UnoGame.class);
        logInfo("Retrieved UnoGame " + gameID + " from database!");
        return unoGame;
    }

    public static boolean isUnoInDB(String gameID) {
        MongoCollection<Document> unogame = Bot.database.getCollection("games");
        Document doc = unogame.find(eq("gameID", gameID)).first();
        return doc != null;
    }

    public static void removeUnoGFromDBByID(String gameID) {
        MongoCollection<Document> unogame = Bot.database.getCollection("games");
        unogame.findOneAndDelete(eq("gameID", gameID));
        logInfo("Removed UnoGame " + gameID + " from database!");
    }

}
