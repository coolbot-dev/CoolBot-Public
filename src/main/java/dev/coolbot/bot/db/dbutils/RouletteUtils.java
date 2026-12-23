package dev.coolbot.bot.db.dbutils;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.games.RouletteGame;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.utils.Log.logInfo;

public class RouletteUtils {

    public static void addRouletteToDB(RouletteGame game) {
        if (!isRouletteInDB(game.gameID)) {
            MongoCollection<Document> games = Bot.database.getCollection("games");
            Gson gson = GsonUtils.getGson();
            Document doc = Document.parse(gson.toJson(game));
            games.insertOne(doc);
            logInfo("Added RouletteGame " + game.gameID + " to database!");
        } else {
            MongoCollection<Document> collection = Bot.database.getCollection("games");
            Gson gson = new GsonBuilder().enableComplexMapKeySerialization().serializeNulls().setPrettyPrinting().create();
            collection.findOneAndReplace(eq("gameID", game.gameID), Document.parse(gson.toJson(game)));
            logInfo("Updated RouletteGame " + game.gameID + " in database!");
        }
    }

    public static RouletteGame findRouletteByID(String gameID) {
        MongoCollection<Document> games = Bot.database.getCollection("games");
        Document doc = games.find(eq("gameID", gameID)).first();
        if (doc == null) {
            return null;
        }
        return GsonUtils.getGson().fromJson(doc.toJson(), RouletteGame.class);
    }

    public static boolean isRouletteInDB(String gameID) {
        MongoCollection<Document> games = Bot.database.getCollection("games");
        Document doc = games.find(eq("gameID", gameID)).first();
        return doc != null;
    }

    public static void removeRouletteFromDB(String gameID) {
        MongoCollection<Document> games = Bot.database.getCollection("games");
        games.findOneAndDelete(eq("gameID", gameID));
        logInfo("Removed RouletteGame " + gameID + " from database!");
    }
}



