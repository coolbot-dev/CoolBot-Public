package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.Federation;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.elemMatch;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.in;
import static com.mongodb.client.model.Filters.nin;
import static com.mongodb.client.model.Filters.or;

public final class FederationUtils {

    public static final String COLLECTION = "federations";

    private FederationUtils() {
    }

    public static Optional<Federation> findById(String id) {
        return DBUtils.getObjInDB(COLLECTION, id, Federation.class);
    }

    public static Optional<Federation> findByInviteToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Document doc = coll.find(eq("inviteToken", token)).first();
        if (doc == null) {
            return Optional.empty();
        }
        return Optional.of(GsonUtils.getGson().fromJson(doc.toJson(), Federation.class));
    }

    public static void save(Federation federation) {
        dev.coolbot.bot.services.coordination.FederationVoiceService.INSTANCE.federationChanged(federation);
        federation.syncLinkedRosterIdsFromMap();
        DBUtils.updateObjInDB(federation, true);
    }

    public static List<Federation> findInvolvingGuild(String guildId) {
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Bson filter = or(
            eq("hostGuildId", guildId),
            elemMatch("memberGuilds", eq("guildId", guildId))
        );
        FindIterable<Document> it = coll.find(filter);
        List<Federation> out = new ArrayList<>();
        for (Document doc : it) {
            out.add(GsonUtils.getGson().fromJson(doc.toJson(), Federation.class));
        }
        return out;
    }

    /** Active federations with a bridge window that may still be open (for registry rebuild). */
    public static List<Federation> findActiveBridging() {
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        long now = System.currentTimeMillis();
        Bson filter = and(
            eq("status", "active"),
            new Document("bridgeEndsAt", new Document("$gt", now))
        );
        List<Federation> out = new ArrayList<>();
        for (Document doc : coll.find(filter)) {
            out.add(GsonUtils.getGson().fromJson(doc.toJson(), Federation.class));
        }
        return out;
    }

    /**
     * Federations that reference this roster id in {@link Federation#getLinkedRosters()} values
     * and are not completed/cancelled.
     */
    public static List<Federation> findByLinkedRosterId(String rosterId) {
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        List<Federation> out = new ArrayList<>();
        Bson loose = nin("status", List.of("completed", "cancelled"));
        Bson indexed = and(loose, in("linkedRosterIds", rosterId));
        for (Document doc : coll.find(indexed)) {
            Federation f = GsonUtils.getGson().fromJson(doc.toJson(), Federation.class);
            if (f.getLinkedRosters().containsValue(rosterId)) {
                out.add(f);
            }
        }
        if (!out.isEmpty()) {
            return out;
        }
        for (Document doc : coll.find(loose)) {
            Federation f = GsonUtils.getGson().fromJson(doc.toJson(), Federation.class);
            if (f.getLinkedRosters().containsValue(rosterId)) {
                out.add(f);
            }
        }
        return out;
    }

    public static List<Federation> findByHostGuildNonTerminal(String hostGuildId) {
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Bson filter = and(eq("hostGuildId", hostGuildId), nin("status", List.of("completed", "cancelled")));
        List<Federation> out = new ArrayList<>();
        for (Document doc : coll.find(filter)) {
            out.add(GsonUtils.getGson().fromJson(doc.toJson(), Federation.class));
        }
        return out;
    }

    public static List<Federation> findVersusActiveForGuildRoster(String guildId, String rosterId) {
        List<Federation> out = new ArrayList<>();
        for (Federation f : findInvolvingGuild(guildId)) {
            if (!"versus".equalsIgnoreCase(f.getMode())) {
                continue;
            }
            if (!"active".equals(f.getStatus()) && !"read_only".equals(f.getStatus())) {
                continue;
            }
            if (rosterId.equals(f.getLinkedRosters().get(guildId))) {
                out.add(f);
            }
        }
        return out;
    }
}
