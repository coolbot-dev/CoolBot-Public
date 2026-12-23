package dev.coolbot.bot.db.dbutils;

import com.google.gson.Gson;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.DMSpam;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.utils.Log.logInfo;

public class DMSpamUtils {

    public static void addDmSpamToDB(DMSpam dmSpam) {
        if (!isDMSpamInDB(dmSpam.getGUID())) {
            MongoCollection<Document> dmspam = Bot.database.getCollection("dmspam");
            Gson gson = GsonUtils.getGson();
            Document doc = Document.parse(gson.toJson(dmSpam));
            dmspam.insertOne(doc);
            logInfo("Added DMSpam " + dmSpam.getGUID() + " to database!");
        }
    }

    public static DMSpam findDMSpamByGUID(String GUID) {
        MongoCollection<Document> dmspam = Bot.database.getCollection("dmspam");
        Document doc = dmspam.find(eq("GUID", GUID)).first();

        DMSpam dmSpam = (GsonUtils.getGson()).fromJson(doc.toJson(), DMSpam.class);
        logInfo("Retrieved DMSpam " + GUID + " from database!");
        return dmSpam;
    }

    public static boolean isDMSpamInDB(String GUID) {
        MongoCollection<Document> dmspam = Bot.database.getCollection("dmspam");
        Document doc = dmspam.find(eq("GUID", GUID)).first();
        return doc != null;
    }

    public static void removeDMSpamFromDBByGUID(String GUID) {
        MongoCollection<Document> dmspam = Bot.database.getCollection("dmspam");
        dmspam.findOneAndDelete(eq("GUID", GUID));
        logInfo("Removed DMSpam " + GUID + " from database!");
    }

}
