package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.List;

import static com.mongodb.client.model.Accumulators.avg;
import static com.mongodb.client.model.Accumulators.sum;
import static com.mongodb.client.model.Aggregates.group;
import static com.mongodb.client.model.Aggregates.match;
import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;

/**
 * Guild KB article ratings. Collection: guild_kb_ratings.
 * Documents: guildId, articleId (string hex), userId, rating (1-5), updatedAt.
 * One rating per user per article (upsert by guildId + articleId + userId).
 */
public class GuildKbRatingUtils {

    private static final String COLLECTION = "guild_kb_ratings";

    private static MongoCollection<Document> getCollection() {
        return Bot.database.getCollection(COLLECTION);
    }

    /** Upsert a user's rating for an article. rating must be 1-5. */
    public static void upsertRating(String guildId, String articleIdHex, String userId, int rating) {
        if (guildId == null || articleIdHex == null || userId == null) return;
        int clamped = Math.max(1, Math.min(5, rating));
        long now = System.currentTimeMillis();
        Bson filter = and(
                eq("guildId", guildId),
                eq("articleId", articleIdHex),
                eq("userId", userId)
        );
        Document update = new Document("$set", new Document()
                .append("guildId", guildId)
                .append("articleId", articleIdHex)
                .append("userId", userId)
                .append("rating", clamped)
                .append("updatedAt", now));
        getCollection().updateOne(filter, update, new com.mongodb.client.model.UpdateOptions().upsert(true));
    }

    /** Get average rating and count for an article. Returns [average, count] or [0, 0]. */
    public static double[] getAverageRating(String guildId, String articleIdHex) {
        if (guildId == null || articleIdHex == null) return new double[]{0, 0};
        Bson match = and(eq("guildId", guildId), eq("articleId", articleIdHex));
        List<Bson> pipeline = new ArrayList<>();
        pipeline.add(match(match));
        pipeline.add(group(null, avg("avg", "$rating"), sum("count", 1)));
        var result = getCollection().aggregate(pipeline).first();
        if (result == null) return new double[]{0, 0};
        double avg = result.getDouble("avg");
        int count = result.getInteger("count", 0);
        if (Double.isNaN(avg)) avg = 0;
        return new double[]{avg, count};
    }

    /** Get a user's rating for an article, or null if none. */
    public static Integer getUserRating(String guildId, String articleIdHex, String userId) {
        if (guildId == null || articleIdHex == null || userId == null) return null;
        Document d = getCollection().find(and(
                eq("guildId", guildId),
                eq("articleId", articleIdHex),
                eq("userId", userId)
        )).first();
        if (d == null) return null;
        Object r = d.get("rating");
        if (r instanceof Number) return ((Number) r).intValue();
        return null;
    }
}
