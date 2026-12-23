package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildMessage;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.exists;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.gte;
import static com.mongodb.client.model.Filters.ne;
import static dev.coolbot.bot.db.dbutils.DBUtils.updateObjInDB;

public class TicketsUtils {

    public static void addGuildMessageToDB(Ticket ticket) {
        updateObjInDB(ticket, false);
    }

    public static Ticket findTicketByID(String ticketID) {
        MongoCollection<Document> guildmessages = Bot.database.getCollection("tickets");
        Document doc = guildmessages.find(eq("snowflakeID", ticketID)).first();

        if (doc == null) {
            throw new NullPointerException("Object does not exist!");
        }

        return (GsonUtils.getGson()).fromJson(doc.toJson(), Ticket.class);
    }

    public static Optional<Ticket> findTicketByIdOptional(String ticketID) {
        if (ticketID == null || ticketID.isBlank()) {
            return Optional.empty();
        }
        MongoCollection<Document> coll = Bot.database.getCollection("tickets");
        Document doc = coll.find(eq("snowflakeID", ticketID)).first();
        if (doc == null) {
            return Optional.empty();
        }
        return Optional.of(GsonUtils.getGson().fromJson(doc.toJson(), Ticket.class));
    }

    private static final String COLLECTION = "tickets";

    /**
     * Active tickets: have guildId and status != CLOSED. Order by creation (snowflakeID) descending.
     */
    public static List<Ticket> findActiveByGuildId(String guildId) {
        if (guildId == null || guildId.isBlank()) {
            return List.of();
        }
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Bson filter = and(eq("guildId", guildId), ne("status", Ticket.TicketStatus.CLOSED.name()));
        List<Ticket> result = new ArrayList<>();
        for (Document doc : coll.find(filter).sort(new Document("snowflakeID", -1))) {
            result.add(GsonUtils.getGson().fromJson(doc.toJson(), Ticket.class));
        }
        return result;
    }

    /** Active tickets opened by {@code userId} in {@code guildId}, newest first (by snowflake id). */
    public static List<Ticket> findActiveByGuildIdAndInitiator(String guildId, String userId) {
        if (guildId == null || guildId.isBlank() || userId == null || userId.isBlank()) {
            return List.of();
        }
        return findActiveByGuildId(guildId).stream()
                .filter(t -> userId.equals(t.getInitatiorID()))
                .sorted((a, b) -> {
                    String sa = a.getSnowflakeID() != null ? a.getSnowflakeID() : "";
                    String sb = b.getSnowflakeID() != null ? b.getSnowflakeID() : "";
                    return sb.compareTo(sa);
                })
                .collect(Collectors.toList());
    }

    /**
     * Groups {@link #findActiveByGuildId(String)} by requester user id. Each list is sorted newest-first.
     */
    public static Map<String, List<Ticket>> groupActiveTicketsByInitiator(String guildId) {
        Map<String, List<Ticket>> map = new HashMap<>();
        if (guildId == null || guildId.isBlank()) {
            return map;
        }
        for (Ticket t : findActiveByGuildId(guildId)) {
            String init = t.getInitatiorID();
            if (init == null || init.isBlank()) {
                continue;
            }
            map.computeIfAbsent(init, k -> new ArrayList<>()).add(t);
        }
        for (List<Ticket> list : map.values()) {
            list.sort((a, b) -> {
                String sa = a.getSnowflakeID() != null ? a.getSnowflakeID() : "";
                String sb = b.getSnowflakeID() != null ? b.getSnowflakeID() : "";
                return sb.compareTo(sa);
            });
        }
        return map;
    }

    /**
     * Archived tickets: closed with closedAt within the given cutoff (e.g. now - 3 months). Order by closedAt descending.
     */
    public static List<Ticket> findArchivedByGuildId(String guildId, long closedAfterEpochMs) {
        if (guildId == null || guildId.isBlank()) {
            return List.of();
        }
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Bson filter = and(
                eq("guildId", guildId),
                eq("status", Ticket.TicketStatus.CLOSED.name()),
                gte("closedAt", closedAfterEpochMs)
        );
        List<Ticket> result = new ArrayList<>();
        for (Document doc : coll.find(filter).sort(new Document("closedAt", -1))) {
            result.add(GsonUtils.getGson().fromJson(doc.toJson(), Ticket.class));
        }
        return result;
    }

    public static List<Ticket> findByGuildId(String guildId) {
        if (guildId == null || guildId.isBlank()) {
            return List.of();
        }
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        List<Ticket> result = new ArrayList<>();
        for (Document doc : coll.find(eq("guildId", guildId)).sort(new Document("snowflakeID", -1))) {
            result.add(GsonUtils.getGson().fromJson(doc.toJson(), Ticket.class));
        }
        return result;
    }

    public static boolean hasAnyByGuildId(String guildId) {
        if (guildId == null || guildId.isBlank()) {
            return false;
        }
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        return coll.find(eq("guildId", guildId)).limit(1).first() != null;
    }

    public static long countByCategoryId(String categoryId) {
        if (categoryId == null || categoryId.isBlank()) {
            return 0;
        }
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        return coll.countDocuments(and(eq("categoryId", categoryId), exists("categoryId", true)));
    }

    public static boolean hasAnyByCategoryId(String categoryId) {
        return countByCategoryId(categoryId) > 0;
    }
}
