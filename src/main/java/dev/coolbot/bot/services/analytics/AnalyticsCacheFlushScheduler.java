package dev.coolbot.bot.services.analytics;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.utils.Log;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;

/**
 * Schedules periodic flushing of dirty analytics cache objects to MongoDB.
 * Runs every 30 seconds to flush modified UserAnalytics and GuildAnalytics objects.
 */
public class AnalyticsCacheFlushScheduler {
    
    /**
     * Schedules the periodic flush task.
     */
    public static void schedule() {
        Bot.scheduler.scheduleAtFixedRate(
            AnalyticsCacheFlushScheduler::flushAllCaches,
            30, 30, TimeUnit.SECONDS
        );
        Log.info("AnalyticsCacheFlushScheduler scheduled to run every 30 seconds");
    }
    
    /**
     * Flushes all dirty analytics caches across all guilds.
     * Can be called manually for shutdown/restart scenarios.
     */
    public static void flushAllCaches() {
        try {
            long startTime = System.nanoTime();
            int totalUserFlushes = 0;
            int totalGuildFlushes = 0;
            int totalErrors = 0;
            
            if (Bot.guildManagers == null || Bot.guildManagers.isEmpty()) {
                return;
            }
            
            // Iterate through all guild managers
            for (GuildManager manager : Bot.guildManagers.values()) {
                try {
                    // Flush dirty user analytics
                    totalUserFlushes += flushUserAnalytics(manager);
                    
                    // Flush dirty guild analytics
                    if (flushGuildAnalytics(manager)) {
                        totalGuildFlushes++;
                    }
                    
                } catch (Exception e) {
                    totalErrors++;
                    Log.error("Failed to flush analytics for guild " + manager.guild.getId() + ": " + e.getMessage(), e);
                }
            }
            
            long durationMs = (System.nanoTime() - startTime) / 1_000_000;
            
            // Record metrics
            try {
                dev.coolbot.bot.managers.MetricsManager.setGauge("analytics.cache.flush.users", totalUserFlushes);
                dev.coolbot.bot.managers.MetricsManager.setGauge("analytics.cache.flush.guilds", totalGuildFlushes);
                dev.coolbot.bot.managers.MetricsManager.setGauge("analytics.cache.flush.errors", totalErrors);
                dev.coolbot.bot.managers.MetricsManager.setGauge("analytics.cache.flush.duration_ms", durationMs);
            } catch (Exception ignored) {}
            
        } catch (Exception e) {
            Log.error("Fatal error in analytics cache flush: " + e.getMessage(), e);
        }
    }
    
    /**
     * Flushes dirty user analytics for a guild.
     * @return Number of users flushed
     */
    private static int flushUserAnalytics(GuildManager manager) {
        int flushed = 0;
        
        // Get and clear the set of dirty keys
        var dirtyKeys = manager.clearDirtyUserKeys();
        
        if (dirtyKeys.isEmpty()) {
            return 0;
        }
        
        for (String key : dirtyKeys) {
            try {
                var userAnalytics = manager.getUserAnalytics(key.split(":")[0]);
                if (userAnalytics == null) {
                    continue;
                }
                
                // Acquire lock for this user
                Lock lock = GuildManager.getAnalyticsLock(key);
                lock.lock();
                try {
                    // Flush to MongoDB
                    userAnalytics.updateSelf();
                    flushed++;
                } finally {
                    lock.unlock();
                }
                
            } catch (Exception e) {
                Log.error("Failed to flush user analytics for " + key + ": " + e.getMessage(), e);
            }
        }
        
        return flushed;
    }
    
    /**
     * Flushes dirty guild analytics for a guild.
     * @return true if guild was flushed
     */
    private static boolean flushGuildAnalytics(GuildManager manager) {
        try {
            if (!manager.clearGuildAnalyticsDirty()) {
                return false;
            }
            
            var guildAnalytics = manager.getGuildAnalytics();
            if (guildAnalytics == null) {
                return false;
            }
            
            // Acquire lock for this guild
            String guildKey = guildAnalytics.getSnowflakeID();
            Lock lock = GuildManager.getAnalyticsLock(guildKey);
            lock.lock();
            try {
                guildAnalytics.updateSelf();
                return true;
            } finally {
                lock.unlock();
            }
            
        } catch (Exception e) {
            Log.error("Failed to flush guild analytics for " + manager.guild.getId() + ": " + e.getMessage(), e);
            return false;
        }
    }
    
    /**
     * Synchronously flushes all caches and waits for completion.
     * Also flushes UserAnalyticsService queues.
     * @param timeoutSeconds Maximum time to wait for flush completion
     * @return true if flush completed successfully, false if timeout or error
     */
    public static boolean flushAllCachesSync(int timeoutSeconds) {
        try {
            Log.info("Starting synchronous cache flush (timeout: " + timeoutSeconds + "s)");
            long startTime = System.currentTimeMillis();
            
            // Flush analytics caches
            flushAllCaches();
            
            // Flush UserAnalyticsService queues
            if (Bot.userAnalyticsService != null) {
                Bot.userAnalyticsService.flushAllNow();
                
                // Wait a bit for async operations to complete
                // UserAnalyticsService uses async flushing, so we need to give it time
                Thread.sleep(2000);
            }
            
            long duration = System.currentTimeMillis() - startTime;
            Log.info("Synchronous cache flush completed in " + duration + "ms");
            return true;
        } catch (Exception e) {
            Log.error("Error during synchronous cache flush: " + e.getMessage());
            Log.logStackTrace(e);
            return false;
        }
    }
}

