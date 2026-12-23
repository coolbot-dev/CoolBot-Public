package dev.coolbot.bot.db.dbutils;

import dev.coolbot.bot.db.objects.CustomComponentsV2;
import dev.coolbot.bot.db.objects.CustomEmbed;
import dev.coolbot.bot.db.objects.DBObject;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.GuildBrandingProfile;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.Federation;
import dev.coolbot.bot.db.objects.GuildLifecycleMember;
import dev.coolbot.bot.db.objects.RosterTimelineEntry;
import dev.coolbot.bot.db.objects.RsiCompareConfig;
import dev.coolbot.bot.db.objects.RsiLink;
import dev.coolbot.bot.db.objects.VoiceTimelineTag;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory cache for DBObject collections keyed by snowflakeID.
 * Used as a read-through/write-through cache; register collections and wire
 * get/put/remove from DBUtils.getObjInDB, updateObjInDB, and delete paths.
 * Also supports guild-scoped list caches (e.g. rsi_links by guildId).
 */
public final class DBObjectCache {

    private static final Map<String, ConcurrentHashMap<String, DBObject>> caches = new ConcurrentHashMap<>();
    private static final Map<String, Class<? extends DBObject>> registeredTypes = new ConcurrentHashMap<>();

    /** Guild-scoped list cache: guildId -> List&lt;RsiLink&gt;. Write-through: put when loading getByGuild, invalidate when create/verify/save. */
    private static final ConcurrentHashMap<String, List<RsiLink>> rsiLinksByGuild = new ConcurrentHashMap<>();

    static {
        register("guilds", GuildConfig.class);
        register("roster", Roster.class);
        register("embeds", CustomEmbed.class);
        register("componentsv2", CustomComponentsV2.class);
        register("rsi_compare_config", RsiCompareConfig.class);
        register("guild_lifecycle_members", GuildLifecycleMember.class);
        register("voice_timeline_tags", VoiceTimelineTag.class);
        register("federations", Federation.class);
        register("roster_timeline_entries", RosterTimelineEntry.class);
    }

    private DBObjectCache() {}

    // --- Guild-scoped list cache (rsi_links) ---

    public static Optional<List<RsiLink>> getRsiLinksByGuild(String guildId) {
        List<RsiLink> list = rsiLinksByGuild.get(guildId);
        return list != null ? Optional.of(list) : Optional.empty();
    }

    public static void putRsiLinksByGuild(String guildId, List<RsiLink> list) {
        if (guildId != null && list != null) {
            rsiLinksByGuild.put(guildId, list);
        }
    }

    /** Invalidate so next getByGuild loads from DB (call on create/verify/save). */
    public static void invalidateRsiLinksByGuild(String guildId) {
        if (guildId != null) {
            rsiLinksByGuild.remove(guildId);
        }
    }

    /**
     * Registers a collection for caching. Creates the cache map and stores the type for deserialization.
     */
    public static void register(String collName, Class<? extends DBObject> type) {
        registeredTypes.put(collName, type);
        caches.computeIfAbsent(collName, k -> new ConcurrentHashMap<>());
    }

    /**
     * Gets a cached object by collection and snowflake ID. Returns empty if not cached or collection not registered.
     */
    @SuppressWarnings("unchecked")
    public static <T extends DBObject> Optional<T> get(String collName, String snowflakeID, Class<T> type) {
        ConcurrentHashMap<String, DBObject> cache = caches.get(collName);
        if (cache == null) {
            return Optional.empty();
        }
        DBObject obj = cache.get(snowflakeID);
        if (obj == null) {
            return Optional.empty();
        }
        return Optional.of((T) obj);
    }

    /**
     * Puts an object into the cache by its snowflake ID. No-op if collection is not registered.
     */
    public static void put(String collName, DBObject obj) {
        if (obj == null) {
            return;
        }
        ConcurrentHashMap<String, DBObject> cache = caches.get(collName);
        if (cache != null) {
            cache.put(obj.getSnowflakeID(), obj);
        }
    }

    /**
     * Removes a cached entry. No-op if collection is not registered.
     */
    public static void remove(String collName, String snowflakeID) {
        ConcurrentHashMap<String, DBObject> cache = caches.get(collName);
        if (cache != null) {
            cache.remove(snowflakeID);
        }
    }

    /**
     * Returns whether the collection participates in the cache.
     */
    public static boolean isCached(String collName) {
        return caches.containsKey(collName);
    }

    /**
     * Returns the registered type for a collection, or null if not registered.
     */
    public static Class<? extends DBObject> getRegisteredType(String collName) {
        return registeredTypes.get(collName);
    }
}
