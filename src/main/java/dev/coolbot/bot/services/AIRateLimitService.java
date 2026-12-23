package dev.coolbot.bot.services;

import dev.coolbot.bot.db.dbutils.GuildAIConfigUtils;
import dev.coolbot.bot.db.objects.GuildAIConfig;
import dev.coolbot.bot.utils.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class AIRateLimitService {
    private final Map<String, RateLimitCache> rateLimitCache = new ConcurrentHashMap<>();
    private final AICreditService creditService;
    
    public AIRateLimitService() {
        this.creditService = new AICreditService();
    }
    
    public RateLimitResult checkRateLimit(String guildID, String userID, String commandType) {
        return checkRateLimit(guildID, userID, commandType, GuildOpenRouterCredentials.isConfigured(guildID));
    }

    public RateLimitResult checkRateLimit(String guildID, String userID, String commandType, boolean guildOwned) {
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildID);

        if (!guildOwned && creditService.getCreditBalance(guildID).getTotalAvailable() <= 0) {
            Log.info("Credit check failed for guild " + guildID + " - insufficient credits");
            return RateLimitResult.INSUFFICIENT_CREDITS;
        }
        
        if (!config.rateLimit.enabled) {
            return RateLimitResult.ALLOWED;
        }
        
        long now = System.currentTimeMillis();
        
        // Get request timestamps from database and check limits
        List<Long> recentRequests = getRecentRequestsFromDatabase(guildID, userID, now);
        
        // Get request weight for this command type
        int requestWeight = "image".equals(commandType) ? 5 : 1;
        
        // Check minute limit (last 60 seconds) - count weighted requests
        long minuteAgo = now - 60000;
        long minuteRequests = recentRequests.stream().filter(time -> time > minuteAgo).count();
        if (minuteRequests + requestWeight > config.rateLimit.requestsPerMinute) {
            return RateLimitResult.MINUTE_EXCEEDED;
        }
        
        // Check hour limit (last 3600 seconds) - count weighted requests
        long hourAgo = now - 3600000;
        long hourRequests = recentRequests.stream().filter(time -> time > hourAgo).count();
        if (hourRequests + requestWeight > config.rateLimit.requestsPerHour) {
            return RateLimitResult.HOUR_EXCEEDED;
        }
        
        // Check day limit (last 86400 seconds) - count weighted requests
        long dayAgo = now - 86400000;
        long dayRequests = recentRequests.stream().filter(time -> time > dayAgo).count();
        if (dayRequests + requestWeight > config.rateLimit.requestsPerDay) {
            return RateLimitResult.DAY_EXCEEDED;
        }
        
        // Record usage with timestamp
        recordUsageWithTimestamp(guildID, userID, commandType, now);
        return RateLimitResult.ALLOWED;
    }
    
    private void resetUsageStatsIfNeeded(GuildAIConfig config) {
        long now = System.currentTimeMillis();
        long lastReset = config.usageStats.lastReset;
        
        // Reset minute counter if more than 1 minute has passed
        if (now - lastReset >= 60000) {
            config.usageStats.requestsThisMinute = 0;
        }
        
        // Reset hour counter if more than 1 hour has passed
        if (now - lastReset >= 3600000) {
            config.usageStats.requestsThisHour = 0;
        }
        
        // Reset day counter if more than 1 day has passed
        if (now - lastReset >= 86400000) {
            config.usageStats.requestsToday = 0;
        }
        
        // Update last reset time if any counters were reset
        if (now - lastReset >= 60000) {
            config.usageStats.lastReset = now;
            GuildAIConfigUtils.updateGuildAIConfig(config);
        }
    }
    
    private boolean checkTimeWindow(List<Long> requests, long now, int limit, long windowMs) {
        // Remove old requests outside the window
        requests.removeIf(time -> now - time > windowMs);
        
        // Check if under limit
        return requests.size() < limit;
    }
    
    private void recordUsage(String guildID, String userID, String commandType, RateLimitCache cache, long now) {
        // Add current timestamp to all windows
        cache.minuteRequests.add(now);
        cache.hourRequests.add(now);
        cache.dayRequests.add(now);
        
        // Update database usage stats
        updateUsageStats(guildID, userID, commandType);
    }
    
    public void recordUsage(String guildID, String userID, String modelName, String commandType) {
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildID);
        
        // For image requests, count as 5 requests
        int requestWeight = "image".equals(commandType) ? 5 : 1;
        
        // Always update usage stats for analytics
        config.usageStats.requestsThisMinute += requestWeight;
        config.usageStats.requestsThisHour += requestWeight;
        config.usageStats.requestsToday += requestWeight;
        
        // Update model usage
        config.usageStats.modelUsage.merge(modelName, requestWeight, Integer::sum);
        
        // Record timestamps for sliding window rate limiting
        long now = System.currentTimeMillis();
        for (int i = 0; i < requestWeight; i++) {
            recordUsageWithTimestamp(guildID, userID, commandType, now + i);
        }
        
        GuildAIConfigUtils.updateGuildAIConfig(config);
    }
    
    private void updateUsageStats(String guildID, String userID, String commandType) {
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildID);
        config.usageStats.requestsThisMinute++;
        config.usageStats.requestsThisHour++;
        config.usageStats.requestsToday++;
        
        // Update model usage
        config.usageStats.modelUsage.merge(commandType, 1, Integer::sum);
        
        GuildAIConfigUtils.updateGuildAIConfig(config);
    }
    
    // In-memory cache for rate limiting
    private static class RateLimitCache {
        List<Long> minuteRequests = new ArrayList<>();
        List<Long> hourRequests = new ArrayList<>();
        List<Long> dayRequests = new ArrayList<>();
    }
    
    // Cleanup old cache entries (called by scheduler)
    public void cleanup() {
        long now = System.currentTimeMillis();
        rateLimitCache.entrySet().removeIf(entry -> {
            RateLimitCache cache = entry.getValue();
            // Remove if all windows are empty
            return cache.minuteRequests.isEmpty() && 
                   cache.hourRequests.isEmpty() && 
                   cache.dayRequests.isEmpty();
        });
    }
    
    // Get recent request timestamps from database
    private List<Long> getRecentRequestsFromDatabase(String guildID, String userID, long now) {
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildID);
        
        // Clean up old timestamps (older than 1 day) to keep the list manageable
        long dayAgo = now - 86400000;
        config.usageStats.requestTimestamps.removeIf(timestamp -> timestamp < dayAgo);
        
        return config.usageStats.requestTimestamps;
    }
    
    // Record usage with timestamp
    private void recordUsageWithTimestamp(String guildID, String userID, String commandType, long timestamp) {
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildID);
        
        // Add timestamp to the list
        config.usageStats.requestTimestamps.add(timestamp);
        
        // Update legacy counters for backward compatibility
        config.usageStats.requestsThisMinute++;
        config.usageStats.requestsThisHour++;
        config.usageStats.requestsToday++;
        
        // Update model usage
        config.usageStats.modelUsage.merge(commandType, 1, Integer::sum);
        
        GuildAIConfigUtils.updateGuildAIConfig(config);
    }
    
    public enum RateLimitResult {
        ALLOWED,
        MINUTE_EXCEEDED,
        HOUR_EXCEEDED,
        DAY_EXCEEDED,
        INSUFFICIENT_CREDITS
    }
}
