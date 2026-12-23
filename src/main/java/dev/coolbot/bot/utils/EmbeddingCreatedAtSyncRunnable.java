package dev.coolbot.bot.utils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import org.bson.Document;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.in;

/**
 * One-time sync runnable: set guild_message_embeddings.createdAt to the same value as
 * guildmessages.timeCreated for each embedding document (matched by messageId = snowflakeID).
 * Trigger from owner dashboard (ScheduledTaskRegistry). Safe to run multiple times.
 */
public class EmbeddingCreatedAtSyncRunnable implements Runnable {

    private static final int BATCH_SIZE = 500;

    @Override
    public void run() {
        MongoCollection<Document> embeddingsColl = Bot.database.getCollection("guild_message_embeddings");
        MongoCollection<Document> messagesColl = Bot.database.getCollection("guildmessages");
        long updated = 0;
        List<Document> batch = new ArrayList<>();
        for (Document emb : embeddingsColl.find()) {
            batch.add(emb);
            if (batch.size() >= BATCH_SIZE) {
                updated += updateBatchCreatedAt(embeddingsColl, messagesColl, batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            updated += updateBatchCreatedAt(embeddingsColl, messagesColl, batch);
        }
        Log.info("Embedding createdAt sync: updated " + updated + " documents");
    }

    private static long updateBatchCreatedAt(MongoCollection<Document> embeddingsColl,
                                             MongoCollection<Document> messagesColl,
                                             List<Document> batch) {
        List<String> messageIds = new ArrayList<>();
        for (Document d : batch) {
            Object mid = d.get("messageId");
            if (mid != null) messageIds.add(mid.toString());
        }
        if (messageIds.isEmpty()) return 0;
        Map<String, Long> messageIdToTimeCreated = new HashMap<>();
        for (Document msg : messagesColl.find(in("snowflakeID", messageIds)).projection(new Document("snowflakeID", 1).append("timeCreated", 1))) {
            String sid = msg.getString("snowflakeID");
            if (sid == null) continue;
            Object raw = msg.get("timeCreated");
            long ts = raw instanceof Number ? ((Number) raw).longValue() : raw instanceof Date ? ((Date) raw).getTime() : -1;
            if (ts > 0) messageIdToTimeCreated.put(sid, ts);
        }
        long count = 0;
        for (Document d : batch) {
            Object mid = d.get("messageId");
            if (mid == null) continue;
            Long ts = messageIdToTimeCreated.get(mid.toString());
            if (ts == null) continue;
            if (embeddingsColl.updateOne(eq("messageId", mid), new Document("$set", new Document("createdAt", ts))).getModifiedCount() > 0) {
                count++;
            }
        }
        return count;
    }
}
