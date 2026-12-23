package dev.coolbot.bot.services.rsi;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBObjectCache;
import dev.coolbot.bot.db.objects.RsiCompareConfig;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import static com.mongodb.client.model.Filters.eq;

/**
 * Per-guild RSI Compare config. Uses the shared write-through cache in DBObjectCache (same as guilds and roster).
 */
public class RsiCompareConfigService {

    private static final String CACHE_COLL = "rsi_compare_config";

    public RsiCompareConfig get(String guildId) {
        var cached = DBObjectCache.get(CACHE_COLL, guildId, RsiCompareConfig.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        RsiCompareConfig config = loadOrDefault(guildId);
        DBObjectCache.put(CACHE_COLL, config);
        return config;
    }

    public void refresh(String guildId) {
        RsiCompareConfig config = loadOrDefault(guildId);
        DBObjectCache.put(CACHE_COLL, config);
    }

    public void updateCache(String guildId, RsiCompareConfig config) {
        DBObjectCache.put(CACHE_COLL, config);
    }

    private RsiCompareConfig loadOrDefault(String guildId) {
        try {
            Document doc = Bot.database.getCollection(CACHE_COLL).find(eq("snowflakeID", guildId)).first();
            if (doc == null) {
                RsiCompareConfig cfg = new RsiCompareConfig(guildId);
                cfg.updateSelf();
                return cfg;
            }
            return GsonUtils.getGson().fromJson(doc.toJson(), RsiCompareConfig.class);
        } catch (Exception e) {
            Log.error("Failed to load RSI Compare config for guild " + guildId + ": " + e.getMessage(), e);
            return new RsiCompareConfig(guildId);
        }
    }
}
