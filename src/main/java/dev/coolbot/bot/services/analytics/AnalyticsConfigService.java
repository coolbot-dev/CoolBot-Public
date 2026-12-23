package dev.coolbot.bot.services.analytics;

import dev.coolbot.bot.db.objects.AnalyticsConfig;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory cache for per-guild analytics configuration with on-demand refresh.
 */
public class AnalyticsConfigService {
    // Static: callers create short-lived instances (new AnalyticsConfigService()), which defeated a per-instance cache
    // and sent ~1 analytics_config query/second to Mongo.
    private static final Map<String, AnalyticsConfig> cache = new ConcurrentHashMap<>();

    public AnalyticsConfig get(String guildId) {
        return cache.computeIfAbsent(guildId, this::loadOrDefault);
    }

    public void refresh(String guildId) {
        cache.put(guildId, loadOrDefault(guildId));
    }
    
    /**
     * Updates the cache directly with the provided config object.
     * Use this when you've modified a config object and want to ensure the cache is updated.
     */
    public void updateCache(String guildId, AnalyticsConfig config) {
        cache.put(guildId, config);
    }

    private AnalyticsConfig loadOrDefault(String guildId) {
        try {
            Document doc = AnalyticsRepository.findConfig(guildId);
            if (doc == null) {
                AnalyticsConfig cfg = new AnalyticsConfig(guildId);
                cfg.updateSelf();
                return cfg;
            } else {
                AnalyticsConfig cfg = GsonUtils.getGson().fromJson(doc.toJson(), AnalyticsConfig.class);
                // CRITICAL: Validate and fix defaults for old configs loaded from database
                // Old configs may have missing fields that default to 0, which would delete all data
                
                // Check if new fields are missing from the document or set to 0 (pre-existing configs)
                boolean needsSave = !doc.containsKey("guildMetricsHistoryDays") || 
                                   !doc.containsKey("channelMetricsHistoryDays") || 
                                   !doc.containsKey("roleMetricsHistoryDays") ||
                                   (doc.getInteger("guildMetricsHistoryDays", 0) == 0) ||
                                   (doc.getInteger("channelMetricsHistoryDays", 0) == 0) ||
                                   (doc.getInteger("roleMetricsHistoryDays", 0) == 0);
                
                cfg.validateAndFixDefaults();
                
                // If new fields were missing or set to 0, save the config back to persist the default values
                // This ensures pre-existing configs get initialized with defaults
                if (needsSave) {
                    cfg.setUpdatedAt(java.time.Instant.now().toString());
                    cfg.updateSelf();
                }
                
                return cfg;
            }
        } catch (Exception e) {
            Log.error("Failed to load analytics config for guild " + guildId + ": " + e.getMessage(), e);
            return new AnalyticsConfig(guildId);
        }
    }
}


