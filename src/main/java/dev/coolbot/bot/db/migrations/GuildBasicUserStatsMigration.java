package dev.coolbot.bot.db.migrations;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildBasicUserStatsUtils;
import dev.coolbot.bot.db.objects.GuildBasicUserStats;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import java.util.HashSet;
import java.util.Set;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.db.dbutils.DBUtils.getAllObjectByColl;
import static dev.coolbot.bot.db.dbutils.DBUtils.updateObjInDB;

/**
 * Migrates VC stats from UserConfig and message stats from GuildConfig
 * into the guild_basic_user_stats collection (one doc per guild, maps keyed by userId).
 */
public class GuildBasicUserStatsMigration {

    /**
     * Run once at startup. Phase 1: guilds → new collection and strip keys.
     * Phase 2: users → merge VC into guild stats docs and strip keys.
     */
    public static void runMigration() {
        try {
            Log.info("Starting GuildBasicUserStats migration...");

            int guildsMigrated = 0;
            int usersMigrated = 0;

            // Phase 1: from guilds (read from raw Document; GuildConfig no longer has these fields)
            MongoCollection<Document> guildsColl = Bot.database.getCollection("guilds");
            for (Document guildDoc : getAllObjectByColl("guilds")) {
                String guildId = guildDoc.getString("snowflakeID");
                Document messagesSentDoc = guildDoc.get("messagesSent", Document.class);
                Document lastMessageSentDoc = guildDoc.get("lastMessageSent", Document.class);
                if ((messagesSentDoc != null && !messagesSentDoc.isEmpty()) || (lastMessageSentDoc != null && !lastMessageSentDoc.isEmpty())) {
                    GuildBasicUserStats stats = GuildBasicUserStatsUtils.findOrCreate(guildId);
                    if (messagesSentDoc != null) {
                        for (String userId : messagesSentDoc.keySet()) {
                            Object v = messagesSentDoc.get(userId);
                            if (v instanceof Number) stats.getMessagesSent().put(userId, ((Number) v).intValue());
                        }
                    }
                    if (lastMessageSentDoc != null) {
                        for (String userId : lastMessageSentDoc.keySet()) {
                            Object v = lastMessageSentDoc.get(userId);
                            if (v instanceof Number) stats.getLastMessageSent().put(userId, ((Number) v).longValue());
                        }
                    }
                    updateObjInDB(stats, false);
                    guildsColl.updateOne(
                            eq("snowflakeID", guildId),
                            new Document("$unset", new Document("messagesSent", "").append("lastMessageSent", ""))
                    );
                    guildsMigrated++;
                }
            }

            // Phase 2: from users (read from raw Document; UserConfig no longer has these fields)
            MongoCollection<Document> usersColl = Bot.database.getCollection("users");
            for (Document userDoc : getAllObjectByColl("users")) {
                String userId = userDoc.getString("snowflakeID");
                Document timeInVCDoc = userDoc.get("timeInVC", Document.class);
                Document lastJoinedVCDoc = userDoc.get("lastJoinedVC", Document.class);
                Document lastLeftVCDoc = userDoc.get("lastLeftVC", Document.class);
                if ((timeInVCDoc != null && !timeInVCDoc.isEmpty()) || (lastJoinedVCDoc != null && !lastJoinedVCDoc.isEmpty()) || (lastLeftVCDoc != null && !lastLeftVCDoc.isEmpty())) {
                    Set<String> guildIds = new HashSet<>();
                    if (timeInVCDoc != null) guildIds.addAll(timeInVCDoc.keySet());
                    if (lastJoinedVCDoc != null) guildIds.addAll(lastJoinedVCDoc.keySet());
                    if (lastLeftVCDoc != null) guildIds.addAll(lastLeftVCDoc.keySet());
                    for (String guildId : guildIds) {
                        GuildBasicUserStats stats = GuildBasicUserStatsUtils.findOrCreate(guildId);
                        if (timeInVCDoc != null && timeInVCDoc.containsKey(guildId)) {
                            Object v = timeInVCDoc.get(guildId);
                            if (v instanceof Number) stats.getTimeInVC().put(userId, ((Number) v).longValue());
                        }
                        if (lastJoinedVCDoc != null && lastJoinedVCDoc.containsKey(guildId)) {
                            Object v = lastJoinedVCDoc.get(guildId);
                            if (v instanceof Number) stats.getLastJoinedVCMap().put(userId, ((Number) v).longValue());
                        }
                        if (lastLeftVCDoc != null && lastLeftVCDoc.containsKey(guildId)) {
                            Object v = lastLeftVCDoc.get(guildId);
                            if (v instanceof Number) stats.getLastLeftVCMap().put(userId, ((Number) v).longValue());
                        }
                        updateObjInDB(stats, false);
                    }
                    usersColl.updateOne(
                            eq("snowflakeID", userId),
                            new Document("$unset", new Document("timeInVC", "").append("lastJoinedVC", "").append("lastLeftVC", ""))
                    );
                    usersMigrated++;
                }
            }

            Log.info(String.format("GuildBasicUserStats migration completed. Guilds: %d, users: %d", guildsMigrated, usersMigrated));
        } catch (Exception e) {
            Log.error("GuildBasicUserStats migration failed: " + e.getMessage(), e);
            throw new RuntimeException("GuildBasicUserStats migration failed", e);
        }
    }
}
