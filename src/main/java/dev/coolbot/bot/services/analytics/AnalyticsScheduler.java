package dev.coolbot.bot.services.analytics;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.RosterUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.db.objects.VCTimelineChannel;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.utils.Log;

import dev.coolbot.bot.db.objects.AnalyticsConfig;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;

/**
 * Schedules periodic guild aggregation and nightly compaction tasks.
 */
public class AnalyticsScheduler {

    private final GuildAnalyticsService guildService;

    public AnalyticsScheduler(GuildAnalyticsService guildService) {
        this.guildService = guildService;
    }

    public void schedule() {
        // Ensure indexes once at startup
        AnalyticsRepository.ensureIndexes();
        // Every 5 minutes: aggregate for each guild
        Bot.scheduler.scheduleAtFixedRate(() -> {
            try {
                Bot.jda.getGuilds().forEach(g -> guildService.aggregateGuild(g.getId()));
            } catch (Exception e) {
                Log.error("Analytics aggregate tick failed: " + e.getMessage(), e);
            }
        }, 10, 120, TimeUnit.SECONDS);

        // Bucket maintenance with score calculation and event aging - run every 60 minutes with 1 minute initial offset
        Bot.scheduler.scheduleAtFixedRate(() -> {
            try {
                java.time.ZonedDateTime now = java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC);
                
                // Iterate cached users and maintain buckets, calculate scores, and age out old events
                int usersProcessed = 0;
                int bucketsRemoved = 0;
                int bucketsCreated = 0;
                int scoresCalculated = 0;
                int eventsAged = 0;
                int guildBucketsRemoved = 0;
                
                // Get config service for per-guild configs
                dev.coolbot.bot.services.analytics.AnalyticsConfigService configService = new dev.coolbot.bot.services.analytics.AnalyticsConfigService();
                
                // Iterate through all guilds and their cached user analytics
                for (GuildManager guildManager : Bot.guildManagers.values()) {
                    String guildId = guildManager.guild.getId();
                    dev.coolbot.bot.db.objects.AnalyticsConfig cfg = configService.get(guildId);
                    
                    // Fetch and cache all archived rosters for this guild
                    Map<String, Roster> cachedRosters = new HashMap<>();
                    boolean rosterFetchSuccessful = false;
                    try {
                        // Fetch all archived rosters in batches (pageSize 200, keep fetching until we get fewer results)
                        int page = 1;
                        int pageSize = 200;
                        boolean morePages = true;
                        int consecutiveEmptyPages = 0;
                        while (morePages && consecutiveEmptyPages < 3) {
                            java.util.List<Roster> rosters = RosterUtils.findArchiveRostersByGuild(guildId, page, pageSize);
                            if (rosters.isEmpty()) {
                                consecutiveEmptyPages++;
                                if (consecutiveEmptyPages >= 3) {
                                    morePages = false;
                                    break;
                                }
                            } else {
                                consecutiveEmptyPages = 0;
                            }
                            for (Roster roster : rosters) {
                                if (roster != null && roster.getSnowflakeID() != null) {
                                    cachedRosters.put(roster.getSnowflakeID(), roster);
                                }
                            }
                            if (rosters.size() < pageSize) {
                                morePages = false;
                            } else {
                                page++;
                            }
                        }
                        rosterFetchSuccessful = true;
                    } catch (Exception e) {
                        Log.error("Failed to fetch archived rosters for guild " + guildId + ": " + e.getMessage(), e);
                        // rosterFetchSuccessful remains false - skip cleanup to prevent data loss
                    }
                    // Get retention settings
                    int dailyResolutionDays = cfg != null ? cfg.getDailyResolutionDays() : 365;
                    int hourlyResolutionDays = cfg != null ? cfg.getHourlyResolutionDays() : 60;
                    String cutoffDayStr = now.minusDays(dailyResolutionDays).toLocalDate().toString(); // Format: yyyy-MM-dd
                    String cutoffHourStr = now.minusDays(hourlyResolutionDays).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH'Z'"));
                    
                    for (String key : guildManager.getUserAnalyticsKeys()) {
                        String[] parts = key.split(":");
                        String userId = parts[0];
                        
                        try {
                            UserAnalytics ua = guildManager.getUserAnalytics(userId);
                            if (ua == null) continue;
                            
                            // Acquire lock for this user
                            Lock lock = GuildManager.getAnalyticsLock(key);
                            lock.lock();
                            try {
                                // CRITICAL: Aggregate hourly to daily FIRST (before cleanup)
                                // This preserves data by converting hourly buckets to daily before deletion
                                try {
                                    int aggregated = aggregateHourlyToDaily(ua, cfg, now);
                                    if (aggregated > 0) {
                                        guildManager.markUserDirty(userId);
                                    }
                                } catch (Exception e) {
                                    Log.warn("Failed to aggregate hourly to daily for user " + userId + " in guild " + guildId + ": " + e.getMessage());
                                }
                                
                                java.util.List<String> delDays = new java.util.ArrayList<>();
                                java.util.List<String> delHours = new java.util.ArrayList<>();
                                
                                // Process daily buckets - remove old ones (after aggregation)
                                java.util.Map<String, UserAnalytics.BucketCounts> daily = ua.getDailyBuckets();
                                if (daily != null) {
                                    for (String k : daily.keySet()) {
                                        if (k.compareTo(cutoffDayStr) < 0) {
                                            delDays.add(k);
                                            bucketsRemoved++;
                                        }
                                    }
                                    // Remove old daily buckets
                                    for (String k : delDays) {
                                        daily.remove(k);
                                    }
                                }
                                
                                // Process hourly buckets - remove old ones (after aggregation)
                                // Only delete hourly buckets older than hourlyResolutionDays (they've been aggregated)
                                java.util.Map<String, UserAnalytics.BucketCounts> hourly = ua.getHourlyBuckets();
                                if (hourly != null) {
                                    for (String k : hourly.keySet()) {
                                        if (k.compareTo(cutoffHourStr) < 0) {
                                            delHours.add(k);
                                            bucketsRemoved++;
                                        }
                                    }
                                    // Remove old hourly buckets
                                    for (String k : delHours) {
                                        hourly.remove(k);
                                    }
                                }
                                
                                // Mark as dirty if we removed buckets
                                if (!delDays.isEmpty() || !delHours.isEmpty()) {
                                    guildManager.markUserDirty(userId);
                                }
                                
                                // SPARSE BUCKETS: No longer creating empty buckets here
                                // Buckets are created on-demand when events occur
                                
                                // Calculate engagement score
                                try {
                                    boolean scoreUpdated = calculateAndUpdateEngagementScoreFromCache(ua, guildId, now);
                                    if (scoreUpdated) {
                                        scoresCalculated++;
                                        guildManager.markUserDirty(userId);
                                    }
                                } catch (Exception e) {
                                    Log.warn("Failed to calculate score for user " + userId + " in guild " + guildId + ": " + e.getMessage());
                                }
                                
                                // Age out old events (older than 48 hours)
                                try {
                                    int aged = ageOutOldEventsFromCache(ua);
                                    if (aged > 0) {
                                        eventsAged += aged;
                                        guildManager.markUserDirty(userId);
                                    }
                                } catch (Exception e) {
                                    Log.warn("Failed to age out events for user " + userId + " in guild " + guildId + ": " + e.getMessage());
                                }
                                
                                // Append score snapshot to history
                                double score = ua.getEngagementScore();
                                if (score > 0) {
                                    appendScoreHistoryToCache(ua, now.toLocalDate().toString(), score, guildId);
                                    guildManager.markUserDirty(userId);
                                }
                                
                                // Clean up stale roster references (rosters that no longer exist in archive)
                                // ONLY if roster fetch was successful to prevent data loss
                                if (rosterFetchSuccessful) {
                                    try {
                                        boolean staleRemoved = cleanupStaleRosterReferences(ua, cachedRosters);
                                        if (staleRemoved) {
                                            guildManager.markUserDirty(userId);
                                        }
                                    } catch (Exception e) {
                                        Log.warn("Failed to cleanup stale roster references for user " + userId + " in guild " + guildId + ": " + e.getMessage());
                                    }
                                } else {
                                    // Skip cleanup if fetch failed - safer to keep stale data than risk data loss
                                    Log.debug("Skipping roster cleanup for user " + userId + " due to failed roster fetch");
                                }
                                
                                // Calculate roster bonus points (only within analytics retention window)
                                try {
                                    LocalDate retentionCutoff = now.toLocalDate().minusDays(cfg != null ? cfg.getRetentionWindowDays() : 30);
                                    boolean rosterBonusUpdated = calculateAndUpdateRosterBonusPoints(ua, guildId, cachedRosters, retentionCutoff);
                                    if (rosterBonusUpdated) {
                                        guildManager.markUserDirty(userId);
                                    }
                                } catch (Exception e) {
                                    Log.warn("Failed to calculate roster bonus points for user " + userId + " in guild " + guildId + ": " + e.getMessage());
                                }
                                
                                usersProcessed++;
                                
                            } finally {
                                lock.unlock();
                            }
                        } catch (Exception e) {
                            Log.warn("Error processing user " + userId + " in guild " + guildId + ": " + e.getMessage());
                        }
                    }
                    
                    // Process guild analytics buckets - remove old ones from cache
                    try {
                        dev.coolbot.bot.db.objects.GuildAnalytics ga = guildManager.getGuildAnalytics();
                        if (ga != null) {
                            // Acquire lock for this guild
                            Lock guildLock = GuildManager.getAnalyticsLock(guildId);
                            guildLock.lock();
                            try {
                                java.util.List<String> delGuildDays = new java.util.ArrayList<>();
                                java.util.List<String> delGuildHours = new java.util.ArrayList<>();
                                
                                // Process daily buckets - remove old ones
                                java.util.Map<String, dev.coolbot.bot.db.objects.GuildAnalytics.BucketCounts> guildDaily = ga.getDailyBuckets();
                                if (guildDaily != null) {
                                    for (String k : guildDaily.keySet()) {
                                        if (k.compareTo(cutoffDayStr) < 0) {
                                            delGuildDays.add(k);
                                            guildBucketsRemoved++;
                                        }
                                    }
                                    // Remove old daily buckets
                                    for (String k : delGuildDays) {
                                        guildDaily.remove(k);
                                    }
                                }
                                
                                // Process hourly buckets - remove old ones
                                java.util.Map<String, dev.coolbot.bot.db.objects.GuildAnalytics.BucketCounts> guildHourly = ga.getHourlyBuckets();
                                if (guildHourly != null) {
                                    for (String k : guildHourly.keySet()) {
                                        if (k.compareTo(cutoffHourStr) < 0) {
                                            delGuildHours.add(k);
                                            guildBucketsRemoved++;
                                        }
                                    }
                                    // Remove old hourly buckets
                                    for (String k : delGuildHours) {
                                        guildHourly.remove(k);
                                    }
                                }
                                
                                // Mark as dirty if we removed buckets
                                if (!delGuildDays.isEmpty() || !delGuildHours.isEmpty()) {
                                    guildManager.markGuildDirty();
                                }
                            } finally {
                                guildLock.unlock();
                            }
                        }
                    } catch (Exception e) {
                        Log.warn("Error processing guild analytics buckets for guild " + guildId + ": " + e.getMessage());
                    }
                }
                
                // Create analytics profiles for guild members who don't have them yet
                int profilesCreated = 0;
                for (net.dv8tion.jda.api.entities.Guild guild : Bot.jda.getGuilds()) {
                    try {
                        dev.coolbot.bot.db.objects.AnalyticsConfig guildCfg = configService.get(guild.getId());
                        int guildProfilesCreated = createMissingProfilesForGuildFromCache(guild, now, guildCfg);
                        profilesCreated += guildProfilesCreated;
                    } catch (Exception e) {
                        Log.warn("Failed to create profiles for guild " + guild.getName() + ": " + e.getMessage());
                    }
                }
                
                dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.bucket_maintenance", java.util.Map.of());
                Log.info("Analytics maintenance completed: processed " + usersProcessed + " users, removed " + bucketsRemoved + " old user buckets, removed " + guildBucketsRemoved + " old guild buckets, created " + bucketsCreated + " missing buckets, calculated " + scoresCalculated + " scores, aged " + eventsAged + " events, created " + profilesCreated + " new profiles");
            } catch (Exception e) {
                Log.error("Analytics maintenance failed: " + e.getMessage(), e);
            }
        }, 1, 60, TimeUnit.MINUTES);

        // Activity sessions cleanup - run every 12 hours to clean up old activity sessions
        Bot.scheduler.scheduleAtFixedRate(() -> {
            try {
                AnalyticsRepository.cleanupOldActivitySessions();
                dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.activity_sessions_cleanup", java.util.Map.of());
            } catch (Exception e) {
                Log.error("Analytics activity sessions cleanup failed: " + e.getMessage(), e);
            }
        }, 2, 12, TimeUnit.HOURS);

        // Guild buckets cleanup - run every 2 hours to clean up old guild analytics buckets
        // NOTE: Primary cleanup is now handled in the main maintenance task above (cache-based).
        // This database cleanup serves as a backup for guilds that aren't currently cached.
        Bot.scheduler.scheduleAtFixedRate(() -> {
            try {
                Log.info("Starting scheduled guild buckets cleanup");
                AnalyticsRepository.cleanupOldGuildBuckets();
                dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.guild_buckets_cleanup", java.util.Map.of());
                Log.info("Completed scheduled guild buckets cleanup");
            } catch (Exception e) {
                Log.error("Analytics guild buckets cleanup failed: " + e.getMessage(), e);
                // Track failure metrics
                try {
                    dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.guild_buckets_cleanup_failed", java.util.Map.of());
                } catch (Exception ignored) {}
            }
        }, 5, 120, TimeUnit.MINUTES);
        
        // Orphaned user analytics cleanup - run every 6 hours to clean up analytics for users who left guilds
        Bot.scheduler.scheduleAtFixedRate(() -> {
            try {
                Log.info("Starting scheduled orphaned user analytics cleanup");
                AnalyticsRepository.cleanupOrphanedUserAnalytics();
                Log.info("Completed scheduled orphaned user analytics cleanup");
            } catch (Exception e) {
                Log.error("Orphaned user analytics cleanup failed: " + e.getMessage(), e);
                // Track failure metrics
                try {
                    dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.orphaned_cleanup_failed", java.util.Map.of());
                } catch (Exception ignored) {}
            }
        }, 30, 360, TimeUnit.MINUTES);
        
        // NOTE: Bucket creation for new users is now handled by the main maintenance task above
        // which iterates through the cache and ensures buckets exist for all cached users.
    }
    
    // Cache-based helper methods
    
    // SPARSE BUCKETS: Removed ensureUserAnalyticsBucketsFromCache() method
    // Buckets are now created on-demand when events occur, not pre-populated
    
    /**
     * Calculate and update engagement score from cache - returns true if updated.
     */
    private boolean calculateAndUpdateEngagementScoreFromCache(UserAnalytics ua, String guildId, java.time.ZonedDateTime now) {
        try {
            // Get config
            dev.coolbot.bot.services.analytics.AnalyticsConfigService configService = new dev.coolbot.bot.services.analytics.AnalyticsConfigService();
            dev.coolbot.bot.db.objects.AnalyticsConfig cfg = configService.get(guildId);
            
            // Calculate raw totals
            int retentionDays = cfg != null ? cfg.getRetentionWindowDays() : 30;
            java.time.LocalDate cutoffDate = now.toLocalDate().minusDays(retentionDays);
            
            long totalBasic = 0, totalMsg = 0, totalRich = 0, totalReactions = 0;
            AnalyticsCalculator.VoiceScoreTotals voiceTotals = new AnalyticsCalculator.VoiceScoreTotals();
            long totalConnectedVoiceSeconds = 0;
            int daysWithData = 0;
            
            // Process daily buckets
            java.util.Map<String, UserAnalytics.BucketCounts> daily = ua.getDailyBuckets();
            for (Map.Entry<String, UserAnalytics.BucketCounts> entry : daily.entrySet()) {
                String dayKey = entry.getKey();
                try {
                    java.time.LocalDate d = java.time.LocalDate.parse(dayKey);
                    if (d.isBefore(cutoffDate)) continue;
                } catch (Exception ignored) {}
                
                UserAnalytics.BucketCounts counts = entry.getValue();
                if (counts == null) continue;
                
                totalBasic += counts.getBasic();
                totalMsg += counts.getMsg();
                totalRich += counts.getRich();
                totalReactions += counts.getReactions();
                daysWithData++;
            }
            
            // Process hourly buckets for voice
            java.util.Map<String, UserAnalytics.BucketCounts> hourly = ua.getHourlyBuckets();
            for (Map.Entry<String, UserAnalytics.BucketCounts> entry : hourly.entrySet()) {
                String hourKey = entry.getKey();
                try {
                    java.time.ZonedDateTime h = java.time.ZonedDateTime.parse(hourKey.replace("Z", ":00Z"));
                    java.time.LocalDate hDate = h.toLocalDate();
                    if (hDate.isBefore(cutoffDate)) continue;
                    
                    UserAnalytics.BucketCounts counts = entry.getValue();
                    if (counts == null) continue;
                    
                    AnalyticsCalculator.accumulateVoiceTotalsForScore(counts, voiceTotals);
                    totalConnectedVoiceSeconds += counts.getTotalStandardVoiceSeconds() + counts.getTotalRosterVoiceSeconds();
                } catch (Exception ignored) {}
            }
            
            // Calculate derived metrics
            int actualDays = Math.max(daysWithData, 1);
            double avgMessagesPerDay = (totalBasic + totalMsg + totalRich) / (double) actualDays;
            double avgVoiceMinutesPerDay = (totalConnectedVoiceSeconds / 60.0) / (double) actualDays;
            double consistencyPercent = 0.0; // No longer calculating this
            
            // Calculate total points
            double totalPoints = dev.coolbot.bot.services.analytics.AnalyticsCalculator.computeEngagementScoreRaw(
                cfg, totalBasic, totalMsg, totalRich, totalReactions, voiceTotals, consistencyPercent,
                0.0, null, null);
            
            // Add roster bonus points to engagement score
            double rosterBonusPoints = ua.getRosterBonusPoints();
            if (rosterBonusPoints > 0) {
                totalPoints += rosterBonusPoints;
            }
            
            // Update cached object
            ua.setEngagementScore(totalPoints);
            ua.setAvgMessagesPerDay(avgMessagesPerDay);
            ua.setAvgVoiceMinutesPerDay(avgVoiceMinutesPerDay);
            ua.setConsistencyPercent(consistencyPercent);
            
            return true;
        } catch (Exception e) {
            Log.error("Failed to calculate engagement score from cache: " + e.getMessage(), e);
            return false;
        }
    }
    
    /**
     * Ages out old events from cache - returns number aged out.
     */
    private int ageOutOldEventsFromCache(UserAnalytics ua) {
        try {
            java.time.Instant cutoffTime = java.time.Instant.now().minus(48, java.time.temporal.ChronoUnit.HOURS);
            String cutoffIso = cutoffTime.toString();
            
            java.util.List<UserAnalytics.EventEntry> eventsRecent = ua.getEventsRecent();
            if (eventsRecent == null || eventsRecent.isEmpty()) {
                return 0;
            }
            
            int initialSize = eventsRecent.size();
            eventsRecent.removeIf(event -> {
                String eventTime = event.getTimestamp();
                return eventTime != null && eventTime.compareTo(cutoffIso) < 0;
            });
            
            return initialSize - eventsRecent.size();
        } catch (Exception e) {
            Log.error("Failed to age out events from cache: " + e.getMessage(), e);
            return 0;
        }
    }
    
    /**
     * Aggregates hourly buckets to daily buckets when they age past hourlyResolutionDays.
     * Only aggregates buckets older than hourlyResolutionDays but within dailyResolutionDays.
     * Returns number of hourly buckets aggregated.
     */
    private int aggregateHourlyToDaily(UserAnalytics ua, dev.coolbot.bot.db.objects.AnalyticsConfig cfg, java.time.ZonedDateTime now) {
        if (cfg == null) {
            return 0; // No config, skip aggregation
        }
        
        int hourlyResolutionDays = cfg.getHourlyResolutionDays();
        int dailyResolutionDays = cfg.getDailyResolutionDays();
        
        // Skip aggregation if tiering is not enabled (hourlyResolutionDays >= dailyResolutionDays)
        if (hourlyResolutionDays >= dailyResolutionDays) {
            return 0;
        }
        
        java.time.Instant instant = now.toInstant();
        java.time.Instant hourlyCutoff = instant.minus(hourlyResolutionDays, java.time.temporal.ChronoUnit.DAYS);
        java.time.Instant dailyCutoff = instant.minus(dailyResolutionDays, java.time.temporal.ChronoUnit.DAYS);
        
        java.util.Map<String, UserAnalytics.BucketCounts> hourly = ua.getHourlyBuckets();
        java.util.Map<String, UserAnalytics.BucketCounts> daily = ua.getDailyBuckets();
        
        if (hourly == null || hourly.isEmpty()) {
            return 0;
        }
        
        int aggregated = 0;
        java.util.List<String> hourlyKeysToRemove = new java.util.ArrayList<>();
        
        // Iterate through hourly buckets
        for (java.util.Map.Entry<String, UserAnalytics.BucketCounts> entry : hourly.entrySet()) {
            String hourKey = entry.getKey();
            UserAnalytics.BucketCounts hourCounts = entry.getValue();
            
            if (hourCounts == null) continue;
            
            try {
                // Parse hour key (format: "2025-01-15T12Z")
                java.time.ZonedDateTime hourTime = java.time.ZonedDateTime.parse(hourKey.replace("Z", ":00Z"));
                java.time.Instant hourInstant = hourTime.toInstant();
                
                // Only aggregate buckets older than hourlyResolutionDays but within dailyResolutionDays
                if (hourInstant.isBefore(hourlyCutoff) && !hourInstant.isBefore(dailyCutoff)) {
                    // Extract day key from hour key (e.g., "2025-01-15T12Z" -> "2025-01-15")
                    String dayKey = hourTime.toLocalDate().toString();
                    
                    // Get or create daily bucket
                    UserAnalytics.BucketCounts dayCounts = daily.computeIfAbsent(dayKey, 
                        k -> new UserAnalytics.BucketCounts());
                    
                    // Sum hourly bucket values into daily bucket
                    dayCounts.setBasic(dayCounts.getBasic() + hourCounts.getBasic());
                    dayCounts.setMsg(dayCounts.getMsg() + hourCounts.getMsg());
                    dayCounts.setRich(dayCounts.getRich() + hourCounts.getRich());
                    dayCounts.setReactions(dayCounts.getReactions() + hourCounts.getReactions());
                    dayCounts.setVoiceSeconds(dayCounts.getVoiceSeconds() + hourCounts.getVoiceSeconds());
                    dayCounts.setRosterVoiceSeconds(dayCounts.getRosterVoiceSeconds() + hourCounts.getRosterVoiceSeconds());
                    dayCounts.setVoiceDeafMutedSeconds(dayCounts.getVoiceDeafMutedSeconds() + hourCounts.getVoiceDeafMutedSeconds());
                    dayCounts.setVoiceAloneSeconds(dayCounts.getVoiceAloneSeconds() + hourCounts.getVoiceAloneSeconds());
                    dayCounts.setRosterVoiceDeafMutedSeconds(dayCounts.getRosterVoiceDeafMutedSeconds() + hourCounts.getRosterVoiceDeafMutedSeconds());
                    dayCounts.setRosterVoiceAloneSeconds(dayCounts.getRosterVoiceAloneSeconds() + hourCounts.getRosterVoiceAloneSeconds());
                    
                    // Mark hourly bucket for removal
                    hourlyKeysToRemove.add(hourKey);
                    aggregated++;
                }
            } catch (Exception e) {
                // Skip invalid hour keys
                Log.debug("Failed to parse hour key for aggregation: " + hourKey + ": " + e.getMessage());
            }
        }
        
        // Remove aggregated hourly buckets
        for (String hourKey : hourlyKeysToRemove) {
            hourly.remove(hourKey);
        }
        
        return aggregated;
    }
    
    /**
     * Append score history to cache.
     */
    private void appendScoreHistoryToCache(UserAnalytics ua, String date, double score, String guildId) {
        try {
            // Get config for score history retention
            dev.coolbot.bot.services.analytics.AnalyticsConfigService configService = new dev.coolbot.bot.services.analytics.AnalyticsConfigService();
            dev.coolbot.bot.db.objects.AnalyticsConfig cfg = configService.get(guildId);
            int scoreHistoryDays = cfg != null ? cfg.getScoreHistoryDays() : 30;
            
            java.util.List<UserAnalytics.ScoreEntry> history = ua.getScoreHistory30d();
            if (history == null) {
                history = new java.util.ArrayList<>();
                ua.setScoreHistory30d(history);
            }
            history.add(new UserAnalytics.ScoreEntry(date, score));
            
            // Keep only configured number of entries
            if (history.size() > scoreHistoryDays) {
                history.remove(0);
            }
        } catch (Exception e) {
            Log.error("Failed to append score history to cache: " + e.getMessage(), e);
        }
    }
    
    /**
     * Calculate roster total duration from voiceTimelines (earliest join to latest leave across all users).
     * Returns duration in seconds, or 0 if unable to calculate.
     */
    private long calculateRosterDurationFromVoiceTimelines(Roster roster) {
        if (roster == null || roster.getVoiceTimelines() == null || roster.getVoiceTimelines().isEmpty()) {
            return 0;
        }
        
        Instant earliestJoin = null;
        Instant latestLeave = null;
        
        try {
            // Iterate through all voice timelines and their events
            for (VCTimelineChannel timeline : roster.getVoiceTimelines().values()) {
                if (timeline.getEvents() == null) continue;
                
                for (Map.Entry<String, java.util.List<VCTimelineChannel.VCTimelineEvent>> userEvents : timeline.getEvents().entrySet()) {
                    if (userEvents.getValue() == null) continue;
                    
                    for (VCTimelineChannel.VCTimelineEvent event : userEvents.getValue()) {
                        String eventType = event.getType();
                        String eventTimestamp = event.getTimestamp();
                        
                        if (eventTimestamp == null) continue;
                        
                        try {
                            Instant eventTime = ZonedDateTime.parse(eventTimestamp).toInstant();
                            
                            // Track earliest join and latest leave
                            if ("join".equalsIgnoreCase(eventType)) {
                                if (earliestJoin == null || eventTime.isBefore(earliestJoin)) {
                                    earliestJoin = eventTime;
                                }
                            } else if ("leave".equalsIgnoreCase(eventType)) {
                                if (latestLeave == null || eventTime.isAfter(latestLeave)) {
                                    latestLeave = eventTime;
                                }
                            }
                        } catch (Exception e) {
                            // Skip invalid timestamps
                            Log.debug("Failed to parse timestamp in voice timeline: " + eventTimestamp);
                        }
                    }
                }
            }
            
            // Calculate duration if we have both timestamps
            if (earliestJoin != null && latestLeave != null && !latestLeave.isBefore(earliestJoin)) {
                return java.time.Duration.between(earliestJoin, latestLeave).getSeconds();
            }
            
            return 0;
        } catch (Exception e) {
            Log.warn("Failed to calculate roster duration from voiceTimelines for roster " + roster.getSnowflakeID() + ": " + e.getMessage());
            return 0;
        }
    }
    
    /**
     * Clean up stale roster references from attendedRosters list.
     * Removes entries for rosters that no longer exist in the archive.
     * 
     * IMPORTANT: Only call this if roster fetch was successful to prevent data loss.
     * 
     * Returns true if any entries were removed.
     */
    private boolean cleanupStaleRosterReferences(UserAnalytics ua, Map<String, Roster> cachedRosters) {
        try {
            java.util.List<UserAnalytics.RosterSessionEntry> attendedRosters = ua.getAttendedRosters();
            if (attendedRosters == null || attendedRosters.isEmpty()) {
                return false;
            }
            
            // Safety check: Don't remove entries if cache is suspiciously empty
            // (could indicate fetch failure rather than no rosters)
            // Only proceed if cache is not empty, or if it's empty but we have reason to believe it's accurate
            if (cachedRosters.isEmpty() && !attendedRosters.isEmpty()) {
                // Could be legitimate (no archived rosters) or could be fetch failure
                // Log but don't remove - safer to keep data than risk loss
                Log.debug("Skipping cleanup for user " + ua.getSnowflakeID() + " - roster cache is empty but user has attendance records");
                return false;
            }
            
            // Remove entries for rosters that don't exist in cache
            int initialSize = attendedRosters.size();
            attendedRosters.removeIf(session -> {
                String rosterId = session.getRosterId();
                // Only remove if rosterId is non-null and not in cache
                // Keep null rosterIds (invalid entries) - these might be cleaned up elsewhere
                return rosterId != null && !rosterId.isEmpty() && !cachedRosters.containsKey(rosterId);
            });
            
            int removed = initialSize - attendedRosters.size();
            if (removed > 0) {
                Log.info("Removed " + removed + " stale roster references from user " + ua.getSnowflakeID() + " (cache has " + cachedRosters.size() + " rosters)");
                return true;
            }
            
            return false;
        } catch (Exception e) {
            Log.error("Failed to cleanup stale roster references: " + e.getMessage(), e);
            return false;
        }
    }
    
    /**
     * Calculate and update roster bonus points from cache - returns true if updated.
     * Only counts roster sessions within the analytics retention window (on or after retentionCutoff).
     */
    private boolean calculateAndUpdateRosterBonusPoints(UserAnalytics ua, String guildId, Map<String, Roster> cachedRosters, LocalDate retentionCutoff) {
        try {
            dev.coolbot.bot.services.analytics.AnalyticsConfigService configService = new dev.coolbot.bot.services.analytics.AnalyticsConfigService();
            dev.coolbot.bot.db.objects.AnalyticsConfig cfg = configService.get(guildId);
            if (cfg == null) {
                return false;
            }
            double bonusPoints = cfg.getRosterAttendanceBonusPoints();
            double thresholdPercent = cfg.getRosterAttendanceThresholdPercent();
            double totalBonusPoints = 0.0;
            java.util.List<UserAnalytics.RosterSessionEntry> attendedRosters = ua.getAttendedRosters();
            if (attendedRosters != null && !attendedRosters.isEmpty()) {
                for (UserAnalytics.RosterSessionEntry session : attendedRosters) {
                    String rosterId = session.getRosterId();
                    if (rosterId == null) continue;
                    // Only count sessions within the analytics retention window (skip if we can't date the session)
                    // Prefer rosterStartTime; fallback to userJoinTime (rosterStart/End often null)
                    String dateSource = session.getRosterStartTime();
                    if (dateSource == null || dateSource.isEmpty()) {
                        dateSource = session.getUserJoinTime();
                    }
                    if (dateSource == null || dateSource.isEmpty()) continue;
                    try {
                        LocalDate sessionDate = ZonedDateTime.parse(dateSource).toLocalDate();
                        if (sessionDate.isBefore(retentionCutoff)) continue;
                    } catch (Exception e) {
                        continue;
                    }
                    Roster roster = cachedRosters.get(rosterId);
                    if (roster == null) continue;
                    long rosterDurationSeconds = calculateRosterDurationFromVoiceTimelines(roster);
                    if (rosterDurationSeconds <= 0) continue;
                    long userDurationSeconds = session.getDurationSeconds();
                    if (userDurationSeconds <= 0) continue;
                    double attendancePercent = (userDurationSeconds / (double) rosterDurationSeconds) * 100.0;
                    if (attendancePercent >= thresholdPercent) {
                        totalBonusPoints += bonusPoints;
                    }
                }
            }
            double currentValue = ua.getRosterBonusPoints();
            if (Math.abs(currentValue - totalBonusPoints) > 0.001) {
                ua.setRosterBonusPoints(totalBonusPoints);
                return true;
            }
            return false;
        } catch (Exception e) {
            Log.error("Failed to calculate roster bonus points from cache: " + e.getMessage(), e);
            return false;
        }
    }
    
    /**
     * Compute roster bonus points for a user within the analytics retention window only.
     * Used by the leaderboard endpoint so roster bonus respects the configured retention period.
     *
     * @param ua user analytics
     * @param cutoffDate only roster sessions with rosterStartTime on or after this date are counted
     * @param rosterMap map of roster ID to Roster (must contain rosters for in-window sessions)
     * @param cfg analytics config (may be null; returns 0 if null)
     * @return total roster bonus points for sessions within the window
     */
    public static double computeRosterBonusForRetentionWindow(UserAnalytics ua, LocalDate cutoffDate,
            Map<String, Roster> rosterMap, AnalyticsConfig cfg) {
        if (cfg == null || rosterMap == null) {
            return 0.0;
        }
        double bonusPoints = cfg.getRosterAttendanceBonusPoints();
        double thresholdPercent = cfg.getRosterAttendanceThresholdPercent();
        double totalBonusPoints = 0.0;
        List<UserAnalytics.RosterSessionEntry> attendedRosters = ua.getAttendedRosters();
        if (attendedRosters == null || attendedRosters.isEmpty()) {
            return 0.0;
        }
        for (UserAnalytics.RosterSessionEntry session : attendedRosters) {
            String rosterId = session.getRosterId();
            if (rosterId == null) continue;
            // Prefer rosterStartTime; fallback to userJoinTime (rosterStart/End often null)
            String dateSource = session.getRosterStartTime();
            if (dateSource == null || dateSource.isEmpty()) {
                dateSource = session.getUserJoinTime();
            }
            if (dateSource == null || dateSource.isEmpty()) continue;
            try {
                LocalDate sessionDate = ZonedDateTime.parse(dateSource).toLocalDate();
                if (sessionDate.isBefore(cutoffDate)) continue;
            } catch (Exception e) {
                continue;
            }
            Roster roster = rosterMap.get(rosterId);
            if (roster == null) continue;
            long rosterDurationSeconds = calculateRosterDurationFromVoiceTimelinesStatic(roster);
            if (rosterDurationSeconds <= 0) continue;
            long userDurationSeconds = session.getDurationSeconds();
            if (userDurationSeconds <= 0) continue;
            double attendancePercent = (userDurationSeconds / (double) rosterDurationSeconds) * 100.0;
            if (attendancePercent >= thresholdPercent) {
                totalBonusPoints += bonusPoints;
            }
        }
        return totalBonusPoints;
    }
    
    /**
     * Static variant of roster duration calculation for use from static helper.
     */
    private static long calculateRosterDurationFromVoiceTimelinesStatic(Roster roster) {
        if (roster == null || roster.getVoiceTimelines() == null || roster.getVoiceTimelines().isEmpty()) {
            return 0;
        }
        Instant earliestJoin = null;
        Instant latestLeave = null;
        try {
            for (VCTimelineChannel timeline : roster.getVoiceTimelines().values()) {
                if (timeline.getEvents() == null) continue;
                for (Map.Entry<String, java.util.List<VCTimelineChannel.VCTimelineEvent>> userEvents : timeline.getEvents().entrySet()) {
                    if (userEvents.getValue() == null) continue;
                    for (VCTimelineChannel.VCTimelineEvent event : userEvents.getValue()) {
                        String eventType = event.getType();
                        String eventTimestamp = event.getTimestamp();
                        if (eventTimestamp == null) continue;
                        try {
                            Instant eventTime = ZonedDateTime.parse(eventTimestamp).toInstant();
                            if ("join".equalsIgnoreCase(eventType)) {
                                if (earliestJoin == null || eventTime.isBefore(earliestJoin)) {
                                    earliestJoin = eventTime;
                                }
                            } else if ("leave".equalsIgnoreCase(eventType)) {
                                if (latestLeave == null || eventTime.isAfter(latestLeave)) {
                                    latestLeave = eventTime;
                                }
                            }
                        } catch (Exception e) {
                            Log.debug("Failed to parse timestamp in voice timeline: " + eventTimestamp);
                        }
                    }
                }
            }
            if (earliestJoin != null && latestLeave != null && !latestLeave.isBefore(earliestJoin)) {
                return java.time.Duration.between(earliestJoin, latestLeave).getSeconds();
            }
        } catch (Exception e) {
            Log.warn("Failed to calculate roster duration for roster " + roster.getSnowflakeID() + ": " + e.getMessage());
        }
        return 0;
    }
    
    /**
     * Create missing profiles for guild members from cache.
     */
    private int createMissingProfilesForGuildFromCache(net.dv8tion.jda.api.entities.Guild guild, 
            java.time.ZonedDateTime now, dev.coolbot.bot.db.objects.AnalyticsConfig cfg) {
        try {
            GuildManager guildManager = Bot.guildManagers.get(guild.getId());
            if (guildManager == null) {
                return 0;
            }
            
            int profilesCreated = 0;
            java.util.List<net.dv8tion.jda.api.entities.Member> members = guild.getMembers();
            
            for (net.dv8tion.jda.api.entities.Member member : members) {
                String userId = member.getId();
                
                // Check if already exists in cache
                if (guildManager.getUserAnalytics(userId) == null) {
                    // SPARSE BUCKETS: Create new analytics profile without pre-populating empty buckets
                    // Buckets will be created on-demand when the user has activity
                    guildManager.getOrCreateUserAnalytics(userId);
                    profilesCreated++;
                }
            }
            
            if (profilesCreated > 0) {
                Log.debug("Created " + profilesCreated + " new analytics profiles for guild " + guild.getName());
            }
            
            return profilesCreated;
        } catch (Exception e) {
            Log.error("Failed to create missing profiles from cache for guild " + guild.getName() + ": " + e.getMessage(), e);
            return 0;
        }
    }
}


