package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.Poll;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.gt;
import static com.mongodb.client.model.Filters.lte;

public class PollUtils {

    private static final String COLLECTION = "polls";

    public static Optional<Poll> findPollByID(String pollId) {
        Document doc = DBUtils.getDBObjectByCollAndID(COLLECTION, pollId);
        if (doc == null) return Optional.empty();
        return Optional.of(GsonUtils.getGson().fromJson(doc.toJson(), Poll.class));
    }

    public static List<Poll> getPollsByGuild(String guildId) {
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION);
        Bson filter = eq("guildID", guildId);
        FindIterable<Document> docs = collection.find(filter);
        List<Poll> result = new ArrayList<>();
        for (Document doc : docs) {
            result.add(GsonUtils.getGson().fromJson(doc.toJson(), Poll.class));
        }
        return result;
    }

    public static List<Poll> getPollsByGuildAndState(String guildId, Poll.State state) {
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION);
        Bson filter = Filters.and(eq("guildID", guildId), eq("state", state.name()));
        FindIterable<Document> docs = collection.find(filter);
        List<Poll> result = new ArrayList<>();
        for (Document doc : docs) {
            result.add(GsonUtils.getGson().fromJson(doc.toJson(), Poll.class));
        }
        return result;
    }

    /**
     * Get polls that are ready to close (endTime reached, state == INSTANCE).
     */
    public static List<Poll> getPollsReadyToClose(long nowSeconds) {
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION);
        Bson filter = Filters.and(
                eq("state", Poll.State.INSTANCE.name()),
                gt("endTime", 0),
                lte("endTime", nowSeconds)
        );
        FindIterable<Document> docs = collection.find(filter);
        List<Poll> result = new ArrayList<>();
        for (Document doc : docs) {
            result.add(GsonUtils.getGson().fromJson(doc.toJson(), Poll.class));
        }
        return result;
    }
}
