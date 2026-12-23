package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.RosterVoteConfig;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Read/upsert for roster_vote_config collection. Keyed by guildId (snowflakeID).
 * Max 10 timeslots, 10 template IDs.
 */
public final class RosterVoteConfigUtils {

    private static final String COLLECTION = "roster_vote_config";
    private static final int MAX_TIMESLOTS = 10;
    private static final int MAX_TEMPLATE_IDS = 10;

    public static Optional<RosterVoteConfig> findByGuildId(String guildId) {
        if (guildId == null || guildId.isBlank()) {
            return Optional.empty();
        }
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Document doc = coll.find(Filters.eq("snowflakeID", guildId)).first();
        if (doc == null) {
            return Optional.empty();
        }
        RosterVoteConfig config = GsonUtils.getGson().fromJson(doc.toJson(), RosterVoteConfig.class);
        return Optional.of(config);
    }

    /**
     * Upsert config by guildId. Truncates timeslots and templateIds to max limits.
     */
    public static boolean upsert(RosterVoteConfig config) {
        if (config == null || config.getGuildId() == null || config.getGuildId().isBlank()) {
            return false;
        }
        config.setGuildId(config.getGuildId());
        config.setSnowflakeID(config.getGuildId());
        List<RosterVoteConfig.TimeslotEntry> timeslots = config.getTimeslots();
        if (timeslots.size() > MAX_TIMESLOTS) {
            config.setTimeslots(new ArrayList<>(timeslots.subList(0, MAX_TIMESLOTS)));
        }
        List<String> templateIds = config.getTemplateIds();
        if (templateIds.size() > MAX_TEMPLATE_IDS) {
            config.setTemplateIds(new ArrayList<>(templateIds.subList(0, MAX_TEMPLATE_IDS)));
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
