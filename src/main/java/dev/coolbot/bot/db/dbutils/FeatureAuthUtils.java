package dev.coolbot.bot.db.dbutils;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.AuthToken;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.utils.Log.logInfo;

public class FeatureAuthUtils {

    public static void updateFeatureAuth(AuthToken authToken) {
        if (!isFeatureAuthInDB(authToken.getId())) {
            MongoCollection<Document> featureAuthColl = Bot.database.getCollection("featureauth");
            Gson gson = GsonUtils.getGson();
            Document doc = Document.parse(gson.toJson(authToken));
            featureAuthColl.insertOne(doc);
            logInfo("Added FeatureAuth " + authToken.getId() + " to database!");
        } else {
            MongoCollection<Document> collection = Bot.database.getCollection("featureauth");
            Gson gson = new GsonBuilder().enableComplexMapKeySerialization().serializeNulls().setPrettyPrinting().create();
            collection.findOneAndReplace(eq("id", authToken.getId()), Document.parse(gson.toJson(authToken)));
            logInfo("Updated FeatureAuth " + authToken.getId() + " in database!");
        }
    }

    public static AuthToken findFeatureAuth(String id) {
        MongoCollection<Document> featureAuthColl = Bot.database.getCollection("featureauth");
        Document doc = featureAuthColl.find(eq("id", id)).first();

        if (doc != null) {
            AuthToken authToken = (GsonUtils.getGson()).fromJson(doc.toJson(), AuthToken.class);
            logInfo("Retrieved FeatureAuth " + authToken.getId() + " from database!");
            return authToken;
        } else {
            return AuthToken.invalid();
        }
    }

    public static AuthToken findFeatureAuthCensored(String id) {
        MongoCollection<Document> featureAuthColl = Bot.database.getCollection("featureauth");
        for (Document doc : featureAuthColl.find()) {
            AuthToken authToken = GsonUtils.getGson().fromJson(doc.toJson(), AuthToken.class);
            if (GeneralUtils.censorString(authToken.getId()).equals(id)) {
                logInfo("Retrieved FeatureAuth " + authToken.getId() + " from database by censored ID!");
                return authToken;
            }
        }
        return AuthToken.invalid();
    }

    public static boolean isFeatureAuthInDB(String id) {
        MongoCollection<Document> featureAuth = Bot.database.getCollection("featureauth");
        Document doc = featureAuth.find(eq("id", id)).first();
        return doc != null;
    }


}
