package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.RosterVoteSlot;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * CRUD for roster_vote_slots. Slots are keyed by snowflakeID.
 */
public final class RosterVoteSlotUtils {

    private static final String COLLECTION = "roster_vote_slots";

    public static List<RosterVoteSlot> findByGuildAndDateRange(String guildId, long fromMs, long toMs) {
        if (guildId == null || guildId.isBlank()) {
            return new ArrayList<>();
        }
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Bson filter = Filters.and(
            Filters.eq("guildId", guildId),
            Filters.gte("scheduledAtMs", fromMs),
            Filters.lte("scheduledAtMs", toMs)
        );
        List<RosterVoteSlot> out = new ArrayList<>();
        for (Document doc : coll.find(filter).sort(new Document("scheduledAtMs", 1))) {
            out.add(GsonUtils.getGson().fromJson(doc.toJson(), RosterVoteSlot.class));
        }
        return out;
    }

    /**
     * Open slots whose voting period should have ended (vote close time passed), or whose scheduled event
     * start has passed (catches stuck {@code open} rows, bad timestamps, or legacy null vote-close values).
     */
    public static List<RosterVoteSlot> findOpenSlotsReadyToFinalize(long nowMs) {
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Bson voteClosed = Filters.and(
            Filters.ne("voteClosesAtMs", null),
            Filters.lte("voteClosesAtMs", nowMs)
        );
        Bson eventStarted = Filters.and(
            Filters.ne("scheduledAtMs", null),
            Filters.lte("scheduledAtMs", nowMs)
        );
        Bson filter = Filters.and(
            Filters.eq("status", RosterVoteSlot.STATUS_OPEN),
            Filters.or(voteClosed, eventStarted)
        );

        List<RosterVoteSlot> out = new ArrayList<>();
        for (Document doc : coll.find(filter).sort(new Document("voteClosesAtMs", 1))) {
            out.add(GsonUtils.getGson().fromJson(doc.toJson(), RosterVoteSlot.class));
        }
        return out;
    }

    /** @deprecated prefer {@link #findOpenSlotsReadyToFinalize(long)} */
    @Deprecated
    public static List<RosterVoteSlot> findOverdueOpenSlots(long nowMs) {
        return findOpenSlotsReadyToFinalize(nowMs);
    }

    /**
     * Closed/posted slots with {@code scheduledAtMs} strictly before {@code cutoffMs}.
     * Used to purge ballot documents after events have started.
     */
    public static List<RosterVoteSlot> findFinalizedSlotsScheduledBefore(long cutoffMs, int limit) {
        if (limit <= 0) {
            return new ArrayList<>();
        }

        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Bson filter = Filters.and(
            Filters.in("status", Arrays.asList(RosterVoteSlot.STATUS_CLOSED, RosterVoteSlot.STATUS_POSTED)),
            Filters.ne("scheduledAtMs", null),
            Filters.lt("scheduledAtMs", cutoffMs)
        );

        List<RosterVoteSlot> out = new ArrayList<>();
        for (Document doc : coll.find(filter).sort(new Document("scheduledAtMs", 1)).limit(limit)) {
            out.add(GsonUtils.getGson().fromJson(doc.toJson(), RosterVoteSlot.class));
        }
        return out;
    }

    /**
     * Posted slots that still reference a roster id (for orphan detection).
     */
    public static List<RosterVoteSlot> findPostedSlotsWithPostedRosterId(int limit) {
        if (limit <= 0) {
            return new ArrayList<>();
        }

        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Bson filter = Filters.and(
            Filters.eq("status", RosterVoteSlot.STATUS_POSTED),
            Filters.ne("postedRosterId", null),
            Filters.ne("postedRosterId", "")
        );

        List<RosterVoteSlot> out = new ArrayList<>();
        for (Document doc : coll.find(filter).limit(limit)) {
            out.add(GsonUtils.getGson().fromJson(doc.toJson(), RosterVoteSlot.class));
        }
        return out;
    }

    public static List<RosterVoteSlot> findUpcomingOpenSlots(String guildId, long nowMs, int limit) {
        if (guildId == null || guildId.isBlank()) {
            return new ArrayList<>();
        }

        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Bson filter = Filters.and(
            Filters.eq("guildId", guildId),
            Filters.eq("status", RosterVoteSlot.STATUS_OPEN),
            Filters.gte("scheduledAtMs", nowMs)
        );

        List<RosterVoteSlot> out = new ArrayList<>();
        for (Document doc : coll.find(filter).sort(new Document("scheduledAtMs", 1)).limit(Math.max(1, limit))) {
            out.add(GsonUtils.getGson().fromJson(doc.toJson(), RosterVoteSlot.class));
        }
        return out;
    }

    public static java.util.Optional<RosterVoteSlot> findById(String slotId) {
        if (slotId == null || slotId.isBlank()) {
            return java.util.Optional.empty();
        }
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Document doc = coll.find(Filters.eq("snowflakeID", slotId)).first();
        if (doc == null) return java.util.Optional.empty();
        return java.util.Optional.of(GsonUtils.getGson().fromJson(doc.toJson(), RosterVoteSlot.class));
    }

    public static RosterVoteSlot insert(RosterVoteSlot slot) {
        if (slot == null) return null;
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Document doc = Document.parse(GsonUtils.getGson().toJson(slot));
        coll.insertOne(doc);
        return slot;
    }

    public static void update(RosterVoteSlot slot) {
        if (slot == null || slot.getSnowflakeID() == null) return;
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Document doc = Document.parse(GsonUtils.getGson().toJson(slot));
        coll.replaceOne(Filters.eq("snowflakeID", slot.getSnowflakeID()), doc);
    }

    public static boolean delete(String slotId) {
        if (slotId == null || slotId.isBlank()) return false;
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        return coll.deleteOne(Filters.eq("snowflakeID", slotId)).getDeletedCount() > 0;
    }
}
