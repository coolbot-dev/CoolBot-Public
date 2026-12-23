package dev.coolbot.bot.db.dbutils;

import dev.coolbot.bot.db.objects.GuildBasicUserStats;

import java.util.Date;
import java.util.Optional;

import static dev.coolbot.bot.db.dbutils.DBUtils.getObjInDB;
import static dev.coolbot.bot.db.dbutils.DBUtils.updateObjInDB;

/**
 * Utils for the guild_basic_user_stats collection: one doc per guild, maps keyed by userId.
 */
public final class GuildBasicUserStatsUtils {

    private static final String COLL = "guild_basic_user_stats";

    private GuildBasicUserStatsUtils() {}

    public static GuildBasicUserStats findOrCreate(String guildId) {
        Optional<GuildBasicUserStats> opt = getObjInDB(COLL, guildId, GuildBasicUserStats.class);
        if (opt.isPresent()) {
            return opt.get();
        }
        GuildBasicUserStats stats = new GuildBasicUserStats(guildId);
        updateObjInDB(stats, false);
        return stats;
    }

    public static Optional<GuildBasicUserStats> findByGuildId(String guildId) {
        return getObjInDB(COLL, guildId, GuildBasicUserStats.class);
    }

    // --- VC ---

    public static void setTimeJoinedVCNow(String guildId, String userId) {
        GuildBasicUserStats stats = findOrCreate(guildId);
        stats.setTimeJoinedVC(userId, System.currentTimeMillis());
        updateObjInDB(stats, true);
    }

    public static void setTimeLeftVCNow(String guildId, String userId) {
        GuildBasicUserStats stats = findOrCreate(guildId);
        stats.setTimeLeftVC(userId, System.currentTimeMillis());
        stats.updateTimeInVC(userId);
        updateObjInDB(stats, true);
    }

    public static long getTimeInVC(String guildId, String userId) {
        return getObjInDB(COLL, guildId, GuildBasicUserStats.class)
                .map(s -> s.getTimeInVC(userId))
                .orElse(0L);
    }

    public static long getLastJoinedVC(String guildId, String userId) {
        return getObjInDB(COLL, guildId, GuildBasicUserStats.class)
                .map(s -> s.getLastJoinedVC(userId))
                .orElse(0L);
    }

    public static long getLastLeftVC(String guildId, String userId) {
        return getObjInDB(COLL, guildId, GuildBasicUserStats.class)
                .map(s -> s.getLastLeftVC(userId))
                .orElse(0L);
    }

    // --- Messages ---

    public static void addMessage(String guildId, String userId) {
        GuildBasicUserStats stats = findOrCreate(guildId);
        stats.addMessage(userId);
        stats.setLastMessage(userId, System.currentTimeMillis());
        updateObjInDB(stats, false);
    }

    public static int getMessagesSent(String guildId, String userId) {
        return getObjInDB(COLL, guildId, GuildBasicUserStats.class)
                .map(s -> s.getMessagesSent(userId))
                .orElse(0);
    }

    public static Date getLastMessageFromUserByID(String guildId, String userId) {
        long t = getObjInDB(COLL, guildId, GuildBasicUserStats.class)
                .map(s -> s.getLastMessageSent(userId))
                .orElse(0L);
        return t == 0L ? null : new Date(t);
    }

    public static boolean isUserInGuildByID(String guildId, String userId) {
        return getLastMessageFromUserByID(guildId, userId) != null;
    }
}
