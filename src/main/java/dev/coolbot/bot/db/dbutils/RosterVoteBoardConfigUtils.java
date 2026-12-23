package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.RosterVoteBoardConfig;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.Optional;

public final class RosterVoteBoardConfigUtils {

    private static final String COLLECTION = "roster_vote_board_config";

    private RosterVoteBoardConfigUtils() {}

    public static Optional<RosterVoteBoardConfig> findByGuildId(String guildId) {
        if (guildId == null || guildId.isBlank()) {
            return Optional.empty();
        }

        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        Document doc = coll.find(Filters.eq("snowflakeID", guildId)).first();
        if (doc == null) {
            return Optional.empty();
        }

        return Optional.of(GsonUtils.getGson().fromJson(doc.toJson(), RosterVoteBoardConfig.class));
    }

    public static void upsert(RosterVoteBoardConfig config) {
        if (config == null || config.getGuildId() == null || config.getGuildId().isBlank()) {
            return;
        }

        config.setGuildId(config.getGuildId());
        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        coll.replaceOne(
            Filters.eq("snowflakeID", config.getGuildId()),
            Document.parse(GsonUtils.getGson().toJson(config)),
            new ReplaceOptions().upsert(true)
        );
    }

    public static void deleteByGuildId(String guildId) {
        if (guildId == null || guildId.isBlank()) {
            return;
        }

        MongoCollection<Document> coll = Bot.database.getCollection(COLLECTION);
        coll.deleteOne(Filters.eq("snowflakeID", guildId));
    }
}
