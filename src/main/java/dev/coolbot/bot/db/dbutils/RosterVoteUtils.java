package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.RosterVote;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Read/upsert for roster_votes collection. One document per (guildId, slotId, userId).
 */
public final class RosterVoteUtils {

    private static final String COLLECTION = "roster_votes";

    public static List<RosterVote> findByGuild(String guildId) {
        if (guildId == null || guildId.isBlank()) {
            return new ArrayList<>();
        }

        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        List<RosterVote> out = new ArrayList<>();
        for (Document doc : coll.find(Filters.eq("guildId", guildId))) {
            out.add(GsonUtils.getGson().fromJson(doc.toJson(), RosterVote.class));
        }
        return out;
    }

    public static RosterVote upsertVote(String guildId, String userId, String templateId, String timeslotId) {
        if (guildId == null || guildId.isBlank() || userId == null || userId.isBlank()) {
            return null;
        }

        String compositeId = guildId + "_" + userId;
        long now = System.currentTimeMillis();
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Document existing = coll.find(Filters.eq("snowflakeID", compositeId)).first();
        RosterVote vote;
        if (existing != null) {
            vote = GsonUtils.getGson().fromJson(existing.toJson(), RosterVote.class);
        } else {
            vote = new RosterVote(guildId, userId);
            vote.setSnowflakeID(compositeId);
        }
        vote.setTemplateId(templateId);
        vote.setTimeslotId(timeslotId);
        vote.setUpdatedAt(now);
        Document doc = Document.parse(GsonUtils.getGson().toJson(vote));
        if (existing == null) {
            coll.insertOne(doc);
        } else {
            coll.replaceOne(Filters.eq("snowflakeID", compositeId), doc);
        }
        return vote;
    }

    /** Slot-based vote: one per (guildId, slotId, userId). */
    public static RosterVote upsertVoteBySlot(String guildId, String userId, String slotId, String templateId) {
        if (guildId == null || guildId.isBlank() || userId == null || userId.isBlank() || slotId == null || slotId.isBlank()) {
            return null;
        }
        String compositeId = RosterVote.slotVoteId(guildId, slotId, userId);
        long now = System.currentTimeMillis();
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Document existing = coll.find(Filters.eq("snowflakeID", compositeId)).first();
        RosterVote vote;
        if (existing != null) {
            vote = GsonUtils.getGson().fromJson(existing.toJson(), RosterVote.class);
        } else {
            vote = new RosterVote(guildId, userId);
            vote.setSlotId(slotId);
            vote.setSnowflakeID(compositeId);
        }
        vote.setTemplateId(templateId);
        vote.setUpdatedAt(now);
        Document doc = Document.parse(GsonUtils.getGson().toJson(vote));
        if (existing == null) {
            coll.insertOne(doc);
        } else {
            coll.replaceOne(Filters.eq("snowflakeID", compositeId), doc);
        }
        return vote;
    }

    public static List<RosterVote> findBySlotId(String slotId) {
        if (slotId == null || slotId.isBlank()) {
            return new ArrayList<>();
        }
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        List<RosterVote> out = new ArrayList<>();
        for (Document doc : coll.find(Filters.eq("slotId", slotId)).sort(new Document("updatedAt", 1))) {
            out.add(GsonUtils.getGson().fromJson(doc.toJson(), RosterVote.class));
        }
        return out;
    }

    public static Optional<RosterVote> findBySlotIdAndUserId(String slotId, String userId) {
        if (slotId == null || slotId.isBlank() || userId == null || userId.isBlank()) {
            return Optional.empty();
        }

        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Document doc = coll.find(Filters.and(Filters.eq("slotId", slotId), Filters.eq("userId", userId))).first();
        if (doc == null) {
            return Optional.empty();
        }

        return Optional.of(GsonUtils.getGson().fromJson(doc.toJson(), RosterVote.class));
    }

    public static void deleteBySlotId(String slotId) {
        if (slotId == null || slotId.isBlank()) {
            return;
        }

        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        coll.deleteMany(Filters.eq("slotId", slotId));
    }

    /** Deletes slot-scoped ballot rows only (snowflake IDs contain {@code _slot_<slotId>_}). */
    public static int deleteBallotsForSlot(String slotId) {
        if (slotId == null || slotId.isBlank()) {
            return 0;
        }

        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        return (int) coll.deleteMany(Filters.eq("slotId", slotId)).getDeletedCount();
    }
}
