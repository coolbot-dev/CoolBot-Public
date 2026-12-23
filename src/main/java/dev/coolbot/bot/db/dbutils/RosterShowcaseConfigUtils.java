package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.RosterShowcaseConfig;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.Optional;

/**
 * Read/upsert for roster_showcase_config collection. Keyed by guildId (snowflakeID).
 */
public final class RosterShowcaseConfigUtils {

    private static final String COLLECTION = "roster_showcase_config";

    public static Optional<RosterShowcaseConfig> findByGuildId(String guildId) {
        if (guildId == null || guildId.isBlank()) {
            return Optional.empty();
        }
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Document doc = coll.find(Filters.eq("snowflakeID", guildId)).first();
        if (doc == null) {
            return Optional.empty();
        }
        RosterShowcaseConfig config = GsonUtils.getGson().fromJson(doc.toJson(), RosterShowcaseConfig.class);
        return Optional.of(config);
    }

    /**
     * Upsert config by guildId. Truncates rosters to max 10.
     */
    public static boolean upsert(RosterShowcaseConfig config) {
        if (config == null || config.getGuildId() == null || config.getGuildId().isBlank()) {
            return false;
        }
        config.setGuildId(config.getGuildId());
        config.setSnowflakeID(config.getGuildId());
        if (config.getRosters().size() > 10) {
            config.setRosters(config.getRosters().subList(0, 10));
        }
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Document doc = Document.parse(GsonUtils.getGson().toJson(config));
        if (coll.find(Filters.eq("snowflakeID", config.getGuildId())).first() == null) {
            coll.insertOne(doc);
        } else {
            coll.replaceOne(Filters.eq("snowflakeID", config.getGuildId()), doc);
        }
        return true;
    }
}
