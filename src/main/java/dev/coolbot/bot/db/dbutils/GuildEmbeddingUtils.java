package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Sorts;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.mongodb.client.model.UpdateOptions;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.gte;
import static com.mongodb.client.model.Filters.or;

/**
 * Vector store for guild message embeddings. Collection: guild_message_embeddings.
 * Documents: guildId, channelId, messageId, content, embedding (array of doubles), createdAt.
 * Optional parentChannelId: when the message was sent in a thread (e.g. forum post), the parent channel ID (forum ID) for filtering by forum.
 * Uses qwen/qwen3-embedding-8b (4096 dimensions). Requires a vector search index on "embedding"
 * (name "guild_embedding_vector", dimensions 4096, cosine). See docs/VECTOR_INDEX_SETUP.md for index creation.
 */
public class GuildEmbeddingUtils {

    /** Embedding dimensions for qwen3-embedding-8b. Index must match. */
    public static final int EMBEDDING_DIMENSIONS = 4096;

    private static final String COLLECTION = "guild_message_embeddings";
    /** Vector search index name - must exist (create via Atlas CLI / Atlas; see docs/VECTOR_INDEX_SETUP.md). */
    private static final String VECTOR_INDEX_NAME = "guild_embedding_vector";
    private static final int DEFAULT_NUM_CANDIDATES = 50;

    private static MongoCollection<Document> getCollection() {
        return Bot.database.getCollection(COLLECTION);
    }

    /**
     * Insert an embedding document only if this message is not already indexed.
     * Never overwrites or re-vectorizes: once a message is indexed, it is never updated.
     * Uses messageId as unique key (Discord snowflakes are globally unique).
     * Uses current time for createdAt (for real-time indexing when message timestamp is not available).
     */
    public static void upsert(String guildId, String channelId, String messageId, String content, double[] embedding) {
        upsert(guildId, channelId, null, messageId, content, embedding, System.currentTimeMillis());
    }

    /**
     * Insert an embedding document only if this message is not already indexed, with explicit createdAt (e.g. message timestamp for backfill).
     * Never overwrites or re-vectorizes: once a message is indexed, it is never updated.
     */
    public static void upsert(String guildId, String channelId, String messageId, String content, double[] embedding, long createdAtMs) {
        upsert(guildId, channelId, null, messageId, content, embedding, createdAtMs);
    }

    /**
     * Insert an embedding document only if this message is not already indexed.
     * When the message was sent in a thread (e.g. forum post), pass the parent channel ID as parentChannelId so search can filter by forum.
     */
    public static void upsert(String guildId, String channelId, String parentChannelId, String messageId, String content, double[] embedding, long createdAtMs) {
        if (guildId == null || messageId == null || embedding == null || embedding.length == 0) {
            return;
        }
        List<Double> embeddingList = new ArrayList<>(embedding.length);
        for (double v : embedding) {
            embeddingList.add(v);
        }
        Document doc = new Document("messageId", messageId)
                .append("guildId", guildId)
                .append("channelId", channelId != null ? channelId : "")
                .append("content", content != null ? content : "")
                .append("embedding", embeddingList)
                .append("createdAt", createdAtMs);
        if (parentChannelId != null && !parentChannelId.isEmpty()) {
            doc.append("parentChannelId", parentChannelId);
        }

        getCollection().updateOne(eq("messageId", messageId), new Document("$setOnInsert", doc), new UpdateOptions().upsert(true));
    }

    /**
     * Returns true if the channel (or its parent when the message is in a thread) is in the allowed list.
     * When channelIds is null or empty, returns true (all channels allowed). Used for embedding_channels and rag_channels.
     */
    public static boolean isChannelOrParentInList(String channelId, String parentChannelId, List<String> channelIds) {
        if (channelIds == null || channelIds.isEmpty()) {
            return true;
        }
        if (channelId != null && channelIds.contains(channelId)) {
            return true;
        }
        return parentChannelId != null && channelIds.contains(parentChannelId);
    }

    /**
     * Filters configured channel IDs to only the ones the member can view.
     * Prevents leaking context from channels the request author cannot access.
     */
    public static List<String> filterChannelIdsByViewPermission(Guild guild, Member member, List<String> channelIds) {
        if (guild == null || member == null || channelIds == null || channelIds.isEmpty()) {
            return List.of();
        }
        Set<String> allowed = new HashSet<>();
        for (String channelId : channelIds) {
            GuildChannel guildChannel = guild.getGuildChannelById(channelId);
            if (guildChannel != null && member.hasPermission(guildChannel, Permission.VIEW_CHANNEL)) {
                allowed.add(channelId);
            }
        }
        return new ArrayList<>(allowed);
    }

    /** Builds filter for guildId and optional channel list; when channelIds present, matches docs where channelId or parentChannelId is in list. */
    private static Bson buildChannelFilter(String guildId, List<String> channelIds) {
        Bson filter = eq("guildId", guildId);
        if (channelIds != null && !channelIds.isEmpty()) {
            filter = and(filter, or(
                    new Document("channelId", new Document("$in", channelIds)),
                    new Document("parentChannelId", new Document("$in", channelIds))
            ));
        }
        return filter;
    }

    /**
     * Vector similarity search. Returns content strings of the top-k documents for the guild (and optionally filtered by channelIds).
     * Requires the vector search index to exist.
     */
    public static List<String> vectorSearch(String guildId, double[] queryEmbedding, List<String> channelIds, int limit) {
        if (guildId == null || queryEmbedding == null || queryEmbedding.length == 0 || limit <= 0) {
            return List.of();
        }
        List<Double> queryList = new ArrayList<>(queryEmbedding.length);
        for (double v : queryEmbedding) {
            queryList.add(v);
        }

        Document inner = new Document()
                .append("index", VECTOR_INDEX_NAME)
                .append("path", "embedding")
                .append("queryVector", queryList)
                .append("numCandidates", Math.max(limit * 2, DEFAULT_NUM_CANDIDATES))
                .append("limit", limit);
        inner.append("filter", buildChannelFilter(guildId, channelIds));

        Document vectorSearchStage = new Document("$vectorSearch", inner);

        List<Bson> pipeline = new ArrayList<>();
        pipeline.add(vectorSearchStage);
        pipeline.add(new Document("$project", new Document("content", 1).append("_id", 0)));

        List<String> results = new ArrayList<>();
        try {
            for (Document d : getCollection().aggregate(pipeline)) {
                if (d.containsKey("content")) {
                    Object c = d.get("content");
                    if (c != null) {
                        results.add(c.toString());
                    }
                }
            }
        } catch (Exception e) {
            Log.error("GuildEmbeddingUtils: vector search failed (index may not exist): " + e.getMessage());
            return List.of();
        }
        return results;
    }

    /**
     * Vector similarity search returning content, messageId, and similarity score for each hit.
     * Use for clustering (e.g. count how many messages are similar to a given one).
     * Score is from $meta "vectorSearchScore" (Atlas vector search).
     */
    public static List<Document> vectorSearchWithScores(String guildId, double[] queryEmbedding, List<String> channelIds, int limit) {
        if (guildId == null || queryEmbedding == null || queryEmbedding.length == 0 || limit <= 0) {
            return List.of();
        }
        List<Double> queryList = new ArrayList<>(queryEmbedding.length);
        for (double v : queryEmbedding) {
            queryList.add(v);
        }
        Document inner = new Document()
                .append("index", VECTOR_INDEX_NAME)
                .append("path", "embedding")
                .append("queryVector", queryList)
                .append("numCandidates", Math.max(limit * 2, DEFAULT_NUM_CANDIDATES))
                .append("limit", limit);
        inner.append("filter", buildChannelFilter(guildId, channelIds));
        List<Bson> pipeline = new ArrayList<>();
        pipeline.add(new Document("$vectorSearch", inner));
        pipeline.add(new Document("$project", new Document("content", 1).append("messageId", 1).append("_id", 0)
                .append("score", new Document("$meta", "vectorSearchScore"))));
        List<Document> results = new ArrayList<>();
        try {
            for (Document d : getCollection().aggregate(pipeline)) {
                results.add(d);
            }
        } catch (Exception e) {
            Log.error("GuildEmbeddingUtils: vectorSearchWithScores failed: " + e.getMessage());
            return List.of();
        }
        return results;
    }

    /**
     * Vector similarity search returning content and createdAt (epoch ms) for each hit.
     * Use when the caller needs message timestamps (e.g. analytics RAG context).
     */
    public static List<Document> vectorSearchWithTimestamps(String guildId, double[] queryEmbedding, List<String> channelIds, int limit) {
        if (guildId == null || queryEmbedding == null || queryEmbedding.length == 0 || limit <= 0) {
            return List.of();
        }
        List<Double> queryList = new ArrayList<>(queryEmbedding.length);
        for (double v : queryEmbedding) {
            queryList.add(v);
        }
        Document inner = new Document()
                .append("index", VECTOR_INDEX_NAME)
                .append("path", "embedding")
                .append("queryVector", queryList)
                .append("numCandidates", Math.max(limit * 2, DEFAULT_NUM_CANDIDATES))
                .append("limit", limit);
        inner.append("filter", buildChannelFilter(guildId, channelIds));
        List<Bson> pipeline = new ArrayList<>();
        pipeline.add(new Document("$vectorSearch", inner));
        pipeline.add(new Document("$project", new Document("content", 1).append("createdAt", 1).append("_id", 0)));
        List<Document> results = new ArrayList<>();
        try {
            for (Document d : getCollection().aggregate(pipeline)) {
                if (d.containsKey("content")) {
                    results.add(d);
                }
            }
        } catch (Exception e) {
            Log.error("GuildEmbeddingUtils: vector search failed (index may not exist): " + e.getMessage());
            return List.of();
        }
        return results;
    }

    /**
     * Check whether a message is already indexed (by messageId).
     */
    public static boolean isIndexed(String messageId) {
        if (messageId == null) {
            return false;
        }
        return getCollection().find(eq("messageId", messageId)).first() != null;
    }

    /**
     * List recent message documents that have embeddings, for a guild (and optionally filtered by channels and time).
     * Used by KB suggestions runnable to compare chat content to existing articles.
     *
     * @param guildId    guild ID
     * @param channelIds optional list of channel IDs to restrict to; null = all channels
     * @param sinceMs    only messages with createdAt >= sinceMs (0 = no time filter)
     * @param limit      max documents to return
     * @return list of documents with messageId, content, embedding (List&lt;Double&gt;), createdAt
     */
    public static List<Document> listRecentWithEmbedding(String guildId, List<String> channelIds, long sinceMs, int limit) {
        if (guildId == null || limit <= 0) {
            return List.of();
        }
        Bson filter = buildChannelFilter(guildId, channelIds);
        if (sinceMs > 0) {
            filter = and(filter, gte("createdAt", sinceMs));
        }
        List<Document> out = new ArrayList<>();
        for (Document d : getCollection().find(filter).sort(Sorts.descending("createdAt")).limit(limit)) {
            if (d.containsKey("embedding") && d.get("embedding") != null) {
                out.add(d);
            }
        }
        return out;
    }

    /**
     * Return messageIds already indexed for a guild (for backfill to skip).
     */
    public static Set<String> getIndexedMessageIdsForGuild(String guildId) {
        Set<String> ids = new HashSet<>();
        if (guildId == null) {
            return ids;
        }
        for (Document d : getCollection().find(eq("guildId", guildId)).projection(new Document("messageId", 1))) {
            Object mid = d.get("messageId");
            if (mid != null) {
                ids.add(mid.toString());
            }
        }
        return ids;
    }

    /**
     * Delete all embeddings for a guild (e.g. when disabling embeddings or clearing channels).
     */
    public static long deleteByGuild(String guildId) {
        if (guildId == null) {
            return 0;
        }
        return getCollection().deleteMany(eq("guildId", guildId)).getDeletedCount();
    }
}
