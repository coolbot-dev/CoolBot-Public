package dev.coolbot.bot.services.analytics;

import dev.coolbot.bot.Bot;
import com.mongodb.client.FindIterable;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.GuildAnalytics;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.LinkedHashMap;
import java.util.stream.Collectors;

/**
 * Aggregates guild-level analytics from user documents.
 */
public class GuildAnalyticsService {


    public void aggregateGuild(String guildId) {
        try {
            // Get GuildManager for this guild
            if (Bot.guildManagers == null) {
                Log.error("Bot.guildManagers is null for guild aggregation " + guildId);
                return;
            }
            
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                Log.error("GuildManager not found for guild " + guildId);
                return;
            }
            
            // Get cached user analytics
            Set<String> userKeys = guildManager.getUserAnalyticsKeys();
            
            Map<String, Map<String, Long>> daily = new HashMap<>();
            Map<String, Map<String, Long>> hourly = new HashMap<>();
            int members = 0;
            int active = 0;
            double scoreSum = 0.0;
            double consistencySum = 0.0;
            double messagesPerDaySum = 0.0;
            double voiceMinutesPerDaySum = 0.0;
            int usersWithMetrics = 0;
            
            // Calculate hour histogram average
            int[] hourHistogramSum = new int[24];
            int usersWithHistogram = 0;

            for (String key : userKeys) {
                UserAnalytics ua = guildManager.getUserAnalytics(key.split(":")[0]);
                if (ua == null) continue;
                
                members++;
                double score = ua.getEngagementScore();
                if (score > 0) {
                    active++;
                    scoreSum += score;
                }
                
                // Collect additional metrics for averaging
                double consistency = ua.getConsistencyPercent();
                double messagesPerDay = ua.getAvgMessagesPerDay();
                double voiceMinutesPerDay = ua.getAvgVoiceMinutesPerDay();
                
                consistencySum += consistency;
                messagesPerDaySum += messagesPerDay;
                voiceMinutesPerDaySum += voiceMinutesPerDay;
                usersWithMetrics++;
                
                // Merge buckets
                mergeBucketsFromUserAnalytics(ua.getDailyBuckets(), daily);
                mergeBucketsFromUserAnalytics(ua.getHourlyBuckets(), hourly);
                
                // Aggregate hour histogram
                int[] histogram = ua.getHourHistogram();
                if (histogram != null && histogram.length == 24) {
                    for (int i = 0; i < 24; i++) {
                        hourHistogramSum[i] += histogram[i];
                    }
                    usersWithHistogram++;
                }
            }

            double avg = (members > 0) ? (scoreSum / Math.max(members, 1)) : 0.0;
            double consistencyAvg = (usersWithMetrics > 0) ? (consistencySum / usersWithMetrics) : 0.0;
            double messagesPerDayAvg = (usersWithMetrics > 0) ? (messagesPerDaySum / usersWithMetrics) : 0.0;
            double voiceMinutesPerDayAvg = (usersWithMetrics > 0) ? (voiceMinutesPerDaySum / usersWithMetrics) : 0.0;
            
            // Calculate average hour histogram
            java.util.Map<Integer, Integer> hourHistogramAvg = new java.util.HashMap<>();
            for (int i = 0; i < 24; i++) {
                int avgValue = (usersWithHistogram > 0) ? (hourHistogramSum[i] / usersWithHistogram) : 0;
                hourHistogramAvg.put(i, avgValue);
            }
            
            // Get config for retention windows
            dev.coolbot.bot.services.analytics.AnalyticsConfigService configService = new dev.coolbot.bot.services.analytics.AnalyticsConfigService();
            dev.coolbot.bot.db.objects.AnalyticsConfig cfg = configService.get(guildId);
            int retentionWindowDays = cfg != null ? cfg.getRetentionWindowDays() : 30;
            int activitySessionRetentionDays = cfg != null ? cfg.getActivitySessionRetentionDays() : 7;
            
            // Aggregate activity sessions to find top 5 activities
            List<GuildAnalytics.ActivitySummary> topActivities = aggregateTopActivitiesFromCache(guildId, activitySessionRetentionDays);
            
            // Calculate churn metrics from join/leave events
            long joins30d = 0;
            long leaves30d = 0;
            double churnRate = 0.0;
            try {
                GuildAnalytics guildAnalytics = guildManager.getGuildAnalytics();
                if (guildAnalytics != null) {
                    Instant retentionWindowAgo = Instant.now().minus(retentionWindowDays, ChronoUnit.DAYS);
                    
                    // Filter and count join events from retention window
                    // NOTE: We NEVER delete join/leave events - they are needed for lifecycle calculations
                    List<GuildAnalytics.MemberEvent> joinEvents = guildAnalytics.getJoinEvents();
                    if (joinEvents != null) {
                        joins30d = joinEvents.stream()
                            .filter(event -> {
                                try {
                                    Instant eventTime = Instant.parse(event.getTimestamp());
                                    return !eventTime.isBefore(retentionWindowAgo);
                                } catch (Exception e) {
                                    return false; // Skip invalid timestamps
                                }
                            })
                            .count();
                        // Join events are NEVER deleted - they are permanent historical records
                    }
                    
                    // Filter and count leave events from retention window
                    // NOTE: We NEVER delete join/leave events - they are needed for lifecycle calculations
                    List<GuildAnalytics.MemberEvent> leaveEvents = guildAnalytics.getLeaveEvents();
                    if (leaveEvents != null) {
                        leaves30d = leaveEvents.stream()
                            .filter(event -> {
                                try {
                                    Instant eventTime = Instant.parse(event.getTimestamp());
                                    return !eventTime.isBefore(retentionWindowAgo);
                                } catch (Exception e) {
                                    return false; // Skip invalid timestamps
                                }
                            })
                            .count();
                        // Leave events are NEVER deleted - they are permanent historical records
                    }
                    
                    // Calculate churn rate: leaves / joins * 100
                    // Churn rate is the percentage of people who joined that then left
                    if (joins30d > 0) {
                        churnRate = (leaves30d * 100.0) / joins30d;
                    }
                }
            } catch (Exception e) {
                Log.error("Failed to calculate churn metrics for guild " + guildId + ": " + e.getMessage(), e);
            }
            
            // Calculate advanced metrics
            List<GuildAnalytics.ChannelStats> topChannels = calculateChannelMetrics(guildId);
            List<GuildAnalytics.ChannelHealthTrend> channelHealthTrends = calculateChannelHealthTrends(guildId);
            GuildAnalytics.ResponseTimeMetrics responseTimes = calculateResponseTimes(guildId);
            GuildAnalytics.ContentDiversityMetrics contentDiversity = calculateContentDiversity(guildId);
            GuildAnalytics.ActivityVolatilityMetrics activityVolatility = calculateActivityVolatility(guildId);
            List<GuildAnalytics.PeakActivityWindow> peakActivityWindows = calculatePeakActivityWindows(guildId);
            Map<String, GuildAnalytics.RoleStats> roleStats = calculateRoleBasedActivity(guildId);
            Map<String, GuildAnalytics.LifecycleStageStats> lifecycleStages = calculateLifecycleStages(guildId);
            
            // Get retention config for history
            int guildMetricsHistoryDays = cfg != null ? cfg.getGuildMetricsHistoryDays() : 90;
            int channelMetricsHistoryDays = cfg != null ? cfg.getChannelMetricsHistoryDays() : 90;
            int roleMetricsHistoryDays = cfg != null ? cfg.getRoleMetricsHistoryDays() : 90;
            
            // Update cached GuildAnalytics instead of calling AnalyticsRepository
            updateCachedGuildAnalytics(guildId, Instant.now().toString(), daily, hourly, members, active, avg, 
                    consistencyAvg, messagesPerDayAvg, voiceMinutesPerDayAvg, hourHistogramAvg, topActivities,
                    joins30d, leaves30d, churnRate, topChannels, channelHealthTrends,
                    responseTimes, contentDiversity, activityVolatility, peakActivityWindows, roleStats,
                    lifecycleStages, guildMetricsHistoryDays, channelMetricsHistoryDays, roleMetricsHistoryDays);
        } catch (Exception e) {
            Log.error("Guild aggregation failed for " + guildId + ": " + e.getMessage(), e);
        }
    }

    private void mergeBuckets(Document src, Map<String, Map<String, Long>> dst) {
        for (String key : src.keySet()) {
            Document counts = src.get(key, Document.class);
            if (counts == null) continue;
            Map<String, Long> target = dst.computeIfAbsent(key, k -> new HashMap<>());
            for (String metric : counts.keySet()) {
                long val = getLong(counts, metric);
                target.put(metric, target.getOrDefault(metric, 0L) + val);
            }
        }
    }
    
    private void mergeBucketsFromUserAnalytics(Map<String, UserAnalytics.BucketCounts> src, Map<String, Map<String, Long>> dst) {
        for (Map.Entry<String, UserAnalytics.BucketCounts> entry : src.entrySet()) {
            String key = entry.getKey();
            UserAnalytics.BucketCounts counts = entry.getValue();
            if (counts == null) continue;
            Map<String, Long> target = dst.computeIfAbsent(key, k -> new HashMap<>());
            target.put("basic", target.getOrDefault("basic", 0L) + counts.getBasic());
            target.put("msg", target.getOrDefault("msg", 0L) + counts.getMsg());
            target.put("rich", target.getOrDefault("rich", 0L) + counts.getRich());
            target.put("reactions", target.getOrDefault("reactions", 0L) + counts.getReactions());
            target.put("voiceSeconds", target.getOrDefault("voiceSeconds", 0L) + counts.getVoiceSeconds());
            target.put("rosterVoiceSeconds", target.getOrDefault("rosterVoiceSeconds", 0L) + counts.getRosterVoiceSeconds());
            target.put("voiceDeafMutedSeconds", target.getOrDefault("voiceDeafMutedSeconds", 0L) + counts.getVoiceDeafMutedSeconds());
            target.put("voiceAloneSeconds", target.getOrDefault("voiceAloneSeconds", 0L) + counts.getVoiceAloneSeconds());
            target.put("rosterVoiceDeafMutedSeconds", target.getOrDefault("rosterVoiceDeafMutedSeconds", 0L) + counts.getRosterVoiceDeafMutedSeconds());
            target.put("rosterVoiceAloneSeconds", target.getOrDefault("rosterVoiceAloneSeconds", 0L) + counts.getRosterVoiceAloneSeconds());
        }
    }

    private long getLong(Document d, String key) {
        Number n = (Number) d.get(key);
        return n == null ? 0L : n.longValue();
    }

    /**
     * Aggregates activity sessions from all users in the guild to find the top 5 activities.
     * Only considers sessions from the configured retention window.
     */
    private List<GuildAnalytics.ActivitySummary> aggregateTopActivities(String guildId, int activitySessionRetentionDays) {
        try {
            FindIterable<Document> users = DBUtils.getAllObjectByColl("user_analytics");
            Map<String, ActivityStats> activityStats = new HashMap<>();
            Instant retentionAgo = Instant.now().minus(activitySessionRetentionDays, ChronoUnit.DAYS);
            
            for (Document userDoc : users) {
                if (!guildId.equals(userDoc.getString("guildId"))) continue;
                
                List<Document> sessions = userDoc.getList("activitySessionsRecent", Document.class);
                if (sessions == null) continue;
                
                Set<String> userActivities = new HashSet<>(); // Track unique activities per user
                
                for (Document session : sessions) {
                    String activityName = session.getString("activityName");
                    String activityType = session.getString("activityType");
                    String startTime = session.getString("startTime");
                    Long durationSeconds = session.getLong("durationSeconds");
                    
                    // Skip Spotify listening activities
                    if ("Spotify".equalsIgnoreCase(activityName) && "LISTENING".equals(activityType)) {
                        continue;
                    }
                    
                    if (activityName == null || activityType == null || startTime == null) continue;
                    
                    // Check if session is within retention window
                    try {
                        Instant sessionStart = Instant.parse(startTime);
                        if (sessionStart.isBefore(retentionAgo)) continue;
                    } catch (Exception e) {
                        continue; // Skip invalid timestamps
                    }
                    
                    String activityKey = activityName + ":" + activityType;
                    ActivityStats stats = activityStats.computeIfAbsent(activityKey, 
                        k -> new ActivityStats(activityName, activityType));
                    
                    stats.sessionCount++;
                    if (durationSeconds != null) {
                        stats.totalDurationSeconds += durationSeconds;
                    }
                    userActivities.add(activityKey);
                }
                
                // Count unique users for each activity this user participated in
                for (String activityKey : userActivities) {
                    activityStats.get(activityKey).uniqueUsers++;
                }
            }
            
            // Convert to ActivitySummary and sort by total duration, then by session count
            List<GuildAnalytics.ActivitySummary> summaries = activityStats.values().stream()
                .map(stats -> new GuildAnalytics.ActivitySummary(
                    stats.activityName,
                    stats.activityType,
                    stats.sessionCount,
                    stats.totalDurationSeconds,
                    stats.uniqueUsers
                ))
                .sorted((a, b) -> {
                    // Primary sort: total duration (descending)
                    int durationCompare = Long.compare(b.getTotalDurationSeconds(), a.getTotalDurationSeconds());
                    if (durationCompare != 0) return durationCompare;
                    
                    // Secondary sort: session count (descending)
                    return Integer.compare(b.getSessionCount(), a.getSessionCount());
                })
                .limit(5) // Top 5 activities
                .collect(Collectors.toList());
            
            return summaries;
            
        } catch (Exception e) {
            Log.error("Failed to aggregate top activities for guild " + guildId + ": " + e.getMessage(), e);
            return new ArrayList<>();
        }
    }
    
    /**
     * Helper class to track activity statistics during aggregation
     */
    private static class ActivityStats {
        String activityName;
        String activityType;
        int sessionCount = 0;
        long totalDurationSeconds = 0;
        int uniqueUsers = 0;
        
        ActivityStats(String activityName, String activityType) {
            this.activityName = activityName;
            this.activityType = activityType;
        }
    }
    
    /**
     * Aggregates activity sessions from cache to find the top 5 activities.
     */
    private List<GuildAnalytics.ActivitySummary> aggregateTopActivitiesFromCache(String guildId, int activitySessionRetentionDays) {
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return new ArrayList<>();
            }
            
            Map<String, ActivityStats> activityStats = new HashMap<>();
            Instant retentionAgo = Instant.now().minus(activitySessionRetentionDays, ChronoUnit.DAYS);
            
            // Get cached user analytics
            Set<String> userKeys = guildManager.getUserAnalyticsKeys();
            
            for (String key : userKeys) {
                UserAnalytics ua = guildManager.getUserAnalytics(key.split(":")[0]);
                if (ua == null) continue;
                
                List<UserAnalytics.ActivitySessionEntry> sessions = ua.getActivitySessionsRecent();
                if (sessions == null) continue;
                
                Set<String> userActivities = new HashSet<>();
                
                for (UserAnalytics.ActivitySessionEntry session : sessions) {
                    String activityName = session.getActivityName();
                    String activityType = session.getActivityType();
                    String startTime = session.getStartTime();
                    
                    // Skip Spotify listening activities
                    if ("Spotify".equalsIgnoreCase(activityName) && "LISTENING".equals(activityType)) {
                        continue;
                    }
                    
                    if (activityName == null || activityType == null || startTime == null) continue;
                    
                    // Check if session is within retention window
                    try {
                        Instant sessionStart = Instant.parse(startTime);
                        if (sessionStart.isBefore(retentionAgo)) continue;
                    } catch (Exception e) {
                        continue;
                    }
                    
                    String activityKey = activityName + ":" + activityType;
                    ActivityStats stats = activityStats.computeIfAbsent(activityKey, 
                        k -> new ActivityStats(activityName, activityType));
                    
                    stats.sessionCount++;
                    stats.totalDurationSeconds += session.getDurationSeconds();
                    userActivities.add(activityKey);
                }
                
                // Count unique users for each activity
                for (String activityKey : userActivities) {
                    activityStats.get(activityKey).uniqueUsers++;
                }
            }
            
            // Convert to ActivitySummary and sort
            return activityStats.values().stream()
                .map(stats -> new GuildAnalytics.ActivitySummary(
                    stats.activityName,
                    stats.activityType,
                    stats.sessionCount,
                    stats.totalDurationSeconds,
                    stats.uniqueUsers
                ))
                .sorted((a, b) -> {
                    int durationCompare = Long.compare(b.getTotalDurationSeconds(), a.getTotalDurationSeconds());
                    if (durationCompare != 0) return durationCompare;
                    return Integer.compare(b.getSessionCount(), a.getSessionCount());
                })
                .limit(5)
                .collect(Collectors.toList());
                
        } catch (Exception e) {
            Log.error("Failed to aggregate top activities from cache for guild " + guildId + ": " + e.getMessage(), e);
            return new ArrayList<>();
        }
    }
    
    /**
     * Calculates channel metrics from user events.
     * Aggregates by channelId and identifies top channels.
     */
    private List<GuildAnalytics.ChannelStats> calculateChannelMetrics(String guildId) {
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return new ArrayList<>();
            }
            
            Map<String, ChannelAggregation> channelData = new HashMap<>();
            Set<String> userKeys = guildManager.getUserAnalyticsKeys();
            Instant now = Instant.now();
            Instant sevenDaysAgo = now.minus(7, ChronoUnit.DAYS);
            
            // Aggregate events by channel
            for (String key : userKeys) {
                UserAnalytics ua = guildManager.getUserAnalytics(key.split(":")[0]);
                if (ua == null) continue;
                
                List<UserAnalytics.EventEntry> events = ua.getEventsRecent();
                if (events == null) continue;
                
                for (UserAnalytics.EventEntry event : events) {
                    // Skip voice events
                    if ("VoiceJoin".equals(event.getType()) || "VoiceLeave".equals(event.getType())) {
                        continue;
                    }
                    
                    String channelId = event.getChannelId();
                    if (channelId == null) continue;
                    
                    try {
                        Instant eventTime = Instant.parse(event.getTimestamp());
                        if (eventTime.isBefore(sevenDaysAgo)) continue;
                    } catch (Exception e) {
                        continue;
                    }
                    
                    ChannelAggregation agg = channelData.computeIfAbsent(channelId, 
                        k -> new ChannelAggregation(channelId));
                    
                    // Count messages
                    if ("BasicMessage".equals(event.getType()) || "Message".equals(event.getType()) || 
                        "RichMessage".equals(event.getType())) {
                        agg.messageCount++;
                        agg.participants.add(key.split(":")[0]);
                    }
                    
                    // Count reactions
                    if ("ReactionAdd".equals(event.getType())) {
                        agg.reactionCount++;
                    }
                    
                    // Track last activity
                    try {
                        Instant eventTime = Instant.parse(event.getTimestamp());
                        if (agg.lastActivity == null || eventTime.isAfter(agg.lastActivity)) {
                            agg.lastActivity = eventTime;
                        }
                    } catch (Exception e) {
                        // Ignore
                    }
                }
            }
            
            // Get channel names from Discord
            net.dv8tion.jda.api.entities.Guild guild = guildManager.guild;
            List<GuildAnalytics.ChannelStats> channelStats = new ArrayList<>();
            
            for (ChannelAggregation agg : channelData.values()) {
                String channelName = "Unknown";
                try {
                    net.dv8tion.jda.api.entities.channel.middleman.GuildChannel channel = 
                        guild.getGuildChannelById(agg.channelId);
                    if (channel != null) {
                        channelName = channel.getName();
                    }
                } catch (Exception e) {
                    // Use default
                }
                
                String lastActivityDate = agg.lastActivity != null ? 
                    agg.lastActivity.toString().substring(0, 10) : null;
                
                channelStats.add(new GuildAnalytics.ChannelStats(
                    agg.channelId,
                    channelName,
                    agg.messageCount,
                    agg.reactionCount,
                    agg.participants.size(),
                    lastActivityDate
                ));
            }
            
            // Sort by total activity (messages + reactions) and return top 10
            return channelStats.stream()
                .sorted((a, b) -> Long.compare(
                    b.getMessageCount() + b.getReactionCount(),
                    a.getMessageCount() + a.getReactionCount()
                ))
                .limit(10)
                .collect(Collectors.toList());
                
        } catch (Exception e) {
            Log.error("Failed to calculate channel metrics for guild " + guildId + ": " + e.getMessage(), e);
            return new ArrayList<>();
        }
    }
    
    private static class ChannelAggregation {
        String channelId;
        long messageCount = 0;
        long reactionCount = 0;
        Set<String> participants = new HashSet<>();
        Instant lastActivity = null;
        
        ChannelAggregation(String channelId) {
            this.channelId = channelId;
        }
    }
    
    /**
     * Calculates channel health trends by comparing current 7d vs previous 7d.
     * Fixed to query database directly for all user analytics to get maximum data coverage.
     * Note: eventsRecent only contains last 48 hours, so previous 7 days may be incomplete.
     */
    private List<GuildAnalytics.ChannelHealthTrend> calculateChannelHealthTrends(String guildId) {
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return new ArrayList<>();
            }
            
            Map<String, ChannelPeriodData> channelData = new HashMap<>();
            Instant now = Instant.now();
            Instant sevenDaysAgo = now.minus(7, ChronoUnit.DAYS);
            Instant fourteenDaysAgo = now.minus(14, ChronoUnit.DAYS);
            Instant twoDaysAgo = now.minus(2, ChronoUnit.DAYS); // eventsRecent retention is ~48 hours
            
            // Query database directly for all user analytics in this guild to get maximum coverage
            // This ensures we get all users, not just those in cache
            com.mongodb.client.FindIterable<org.bson.Document> userDocs = 
                AnalyticsRepository.findUserEventsByGuild(guildId);
            
            int usersProcessed = 0;
            for (org.bson.Document doc : userDocs) {
                try {
                    usersProcessed++;
                    
                    // Parse eventsRecent from document
                    List<org.bson.Document> eventsDoc = doc.getList("eventsRecent", org.bson.Document.class);
                    if (eventsDoc == null || eventsDoc.isEmpty()) {
                        continue;
                    }
                    
                    // Convert to EventEntry objects
                    for (org.bson.Document eventDoc : eventsDoc) {
                        String type = eventDoc.getString("type");
                        if (type == null || "VoiceJoin".equals(type) || "VoiceLeave".equals(type)) {
                            continue;
                        }
                        
                        String channelId = eventDoc.getString("channelId");
                        if (channelId == null) continue;
                        
                        String timestamp = eventDoc.getString("timestamp");
                        if (timestamp == null) continue;
                        
                        try {
                            Instant eventTime = Instant.parse(timestamp);
                            // Only process events within the 48-hour window (eventsRecent retention)
                            // Events older than 48 hours won't be in eventsRecent
                            if (eventTime.isBefore(twoDaysAgo)) continue;
                            
                            ChannelPeriodData data = channelData.computeIfAbsent(channelId, 
                                k -> new ChannelPeriodData(channelId));
                            
                            long activity = 1; // All event types count as activity
                            
                            // Categorize into current (last 7 days) vs previous (7-14 days ago)
                            // Note: Due to 48-hour retention, previous period will often be 0
                            if (eventTime.isAfter(sevenDaysAgo)) {
                                data.currentActivity += activity;
                            } else if (eventTime.isAfter(fourteenDaysAgo)) {
                                // This is the previous period, but we likely won't have data here
                                // due to 48-hour retention limit
                                data.previousActivity += activity;
                            }
                        } catch (Exception e) {
                            // Skip invalid timestamps
                            continue;
                        }
                    }
                } catch (Exception e) {
                    // Skip invalid documents
                    continue;
                }
            }
            
            // Calculate trends
            List<GuildAnalytics.ChannelHealthTrend> trends = new ArrayList<>();
            for (ChannelPeriodData data : channelData.values()) {
                String trend = "STABLE";
                double velocityPercent = 0.0;
                
                if (data.previousActivity > 0) {
                    double change = ((double)(data.currentActivity - data.previousActivity) / data.previousActivity) * 100.0;
                    velocityPercent = change;
                    if (change > 10.0) {
                        trend = "INCREASING";
                    } else if (change < -10.0) {
                        trend = "DECREASING";
                    }
                } else if (data.currentActivity > 0) {
                    // If previous is 0 but current has activity, mark as increasing
                    // This is expected due to 48-hour retention limit
                    trend = "INCREASING";
                    velocityPercent = 100.0;
                }
                
                trends.add(new GuildAnalytics.ChannelHealthTrend(
                    data.channelId,
                    trend,
                    velocityPercent,
                    data.currentActivity,
                    data.previousActivity
                ));
            }
            
            return trends;
            
        } catch (Exception e) {
            Log.error("Failed to calculate channel health trends for guild " + guildId + ": " + e.getMessage(), e);
            return new ArrayList<>();
        }
    }
    
    private static class ChannelPeriodData {
        String channelId;
        long currentActivity = 0;
        long previousActivity = 0;
        
        ChannelPeriodData(String channelId) {
            this.channelId = channelId;
        }
    }
    
    /**
     * Calculates response times between consecutive messages.
     */
    private GuildAnalytics.ResponseTimeMetrics calculateResponseTimes(String guildId) {
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return new GuildAnalytics.ResponseTimeMetrics();
            }
            
            Map<String, List<Instant>> channelMessageTimes = new HashMap<>();
            Set<String> userKeys = guildManager.getUserAnalyticsKeys();
            Instant now = Instant.now();
            Instant thirtyDaysAgo = now.minus(30, ChronoUnit.DAYS);
            
            // Collect message timestamps per channel
            for (String key : userKeys) {
                UserAnalytics ua = guildManager.getUserAnalytics(key.split(":")[0]);
                if (ua == null) continue;
                
                List<UserAnalytics.EventEntry> events = ua.getEventsRecent();
                if (events == null) continue;
                
                for (UserAnalytics.EventEntry event : events) {
                    String type = event.getType();
                    if (!"BasicMessage".equals(type) && !"Message".equals(type) && !"RichMessage".equals(type)) {
                        continue;
                    }
                    
                    String channelId = event.getChannelId();
                    if (channelId == null) continue;
                    
                    try {
                        Instant eventTime = Instant.parse(event.getTimestamp());
                        if (eventTime.isBefore(thirtyDaysAgo)) continue;
                        
                        channelMessageTimes.computeIfAbsent(channelId, k -> new ArrayList<>()).add(eventTime);
                    } catch (Exception e) {
                        continue;
                    }
                }
            }
            
            // Calculate average response time per channel
            Map<String, Double> channelResponseTimes = new HashMap<>();
            List<Double> allResponseTimes = new ArrayList<>();
            
            for (Map.Entry<String, List<Instant>> entry : channelMessageTimes.entrySet()) {
                List<Instant> times = entry.getValue();
                if (times.size() < 2) continue;
                
                times.sort(Instant::compareTo);
                List<Double> responseTimes = new ArrayList<>();
                
                for (int i = 1; i < times.size(); i++) {
                    double seconds = java.time.Duration.between(times.get(i - 1), times.get(i)).getSeconds();
                    if (seconds > 0 && seconds < 86400) { // Ignore gaps > 24 hours
                        responseTimes.add(seconds);
                    }
                }
                
                if (!responseTimes.isEmpty()) {
                    double avg = responseTimes.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
                    channelResponseTimes.put(entry.getKey(), avg);
                    allResponseTimes.addAll(responseTimes);
                }
            }
            
            // Calculate guild-wide average
            double guildAvg = allResponseTimes.isEmpty() ? 0.0 :
                allResponseTimes.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
            
            GuildAnalytics.ResponseTimeMetrics metrics = new GuildAnalytics.ResponseTimeMetrics();
            metrics.setChannelResponseTimes(channelResponseTimes);
            metrics.setGuildAvgResponseTime(guildAvg);
            
            return metrics;
            
        } catch (Exception e) {
            Log.error("Failed to calculate response times for guild " + guildId + ": " + e.getMessage(), e);
            return new GuildAnalytics.ResponseTimeMetrics();
        }
    }
    
    /**
     * Calculates content diversity metrics.
     */
    private GuildAnalytics.ContentDiversityMetrics calculateContentDiversity(String guildId) {
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return new GuildAnalytics.ContentDiversityMetrics();
            }
            
            long totalMessages = 0;
            long basicMessages = 0;
            long msgMessages = 0;
            long richMessages = 0;
            long messagesWithLinks = 0;
            long messagesWithMedia = 0;
            long messagesWithEmojis = 0;
            long totalReactions = 0;
            long totalEmojiCount = 0;
            Map<String, Integer> emojiCounts = new HashMap<>();
            
            Set<String> userKeys = guildManager.getUserAnalyticsKeys();
            Instant now = Instant.now();
            Instant thirtyDaysAgo = now.minus(30, ChronoUnit.DAYS);
            
            for (String key : userKeys) {
                UserAnalytics ua = guildManager.getUserAnalytics(key.split(":")[0]);
                if (ua == null) continue;
                
                List<UserAnalytics.EventEntry> events = ua.getEventsRecent();
                if (events == null) continue;
                
                for (UserAnalytics.EventEntry event : events) {
                    String type = event.getType();
                    
                    // Count reactions separately
                    if ("ReactionAdd".equals(type)) {
                        try {
                            Instant eventTime = Instant.parse(event.getTimestamp());
                            if (eventTime.isBefore(thirtyDaysAgo)) continue;
                        } catch (Exception e) {
                            continue;
                        }
                        totalReactions++;
                        continue;
                    }
                    
                    if (!"BasicMessage".equals(type) && !"Message".equals(type) && !"RichMessage".equals(type)) {
                        continue;
                    }
                    
                    try {
                        Instant eventTime = Instant.parse(event.getTimestamp());
                        if (eventTime.isBefore(thirtyDaysAgo)) continue;
                    } catch (Exception e) {
                        continue;
                    }
                    
                    totalMessages++;
                    
                    // Count message types
                    if ("BasicMessage".equals(type)) {
                        basicMessages++;
                    } else if ("Message".equals(type)) {
                        msgMessages++;
                    } else if ("RichMessage".equals(type)) {
                        richMessages++;
                    }
                    
                    // Check for links/media if available
                    if (event.getHasLinks() != null && event.getHasLinks()) {
                        messagesWithLinks++;
                    }
                    if (event.getHasMedia() != null && event.getHasMedia()) {
                        messagesWithMedia++;
                    }
                    
                    // Count emojis if available
                    if (event.getEmojis() != null && !event.getEmojis().isEmpty()) {
                        messagesWithEmojis++;
                        totalEmojiCount += event.getEmojis().size();
                        for (String emoji : event.getEmojis()) {
                            emojiCounts.put(emoji, emojiCounts.getOrDefault(emoji, 0) + 1);
                        }
                    }
                }
            }
            
            GuildAnalytics.ContentDiversityMetrics metrics = new GuildAnalytics.ContentDiversityMetrics();
            
            if (totalMessages > 0) {
                metrics.setRichMessageRate((double) richMessages / totalMessages);
                metrics.setBasicMessageRate((double) basicMessages / totalMessages);
                metrics.setMessageRate((double) msgMessages / totalMessages);
                
                if (messagesWithLinks > 0) {
                    metrics.setLinkSharingRate((double) messagesWithLinks / totalMessages);
                }
                if (messagesWithMedia > 0) {
                    metrics.setMediaSharingRate((double) messagesWithMedia / totalMessages);
                }
                if (messagesWithEmojis > 0) {
                    metrics.setEmojiUsageRate((double) messagesWithEmojis / totalMessages);
                }
                if (totalEmojiCount > 0) {
                    metrics.setAvgEmojisPerMessage((double) totalEmojiCount / totalMessages);
                }
                if (totalReactions > 0) {
                    metrics.setReactionRate((double) totalReactions / totalMessages);
                }
            }
            
            // Get top 20 emojis
            Map<String, Integer> topEmojis = emojiCounts.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .limit(20)
                .collect(Collectors.toMap(
                    Map.Entry::getKey,
                    Map.Entry::getValue,
                    (a, b) -> a,
                    LinkedHashMap::new
                ));
            metrics.setTopEmojis(topEmojis);
            
            return metrics;
            
        } catch (Exception e) {
            Log.error("Failed to calculate content diversity for guild " + guildId + ": " + e.getMessage(), e);
            return new GuildAnalytics.ContentDiversityMetrics();
        }
    }
    
    /**
     * Calculates activity volatility from daily buckets.
     */
    private GuildAnalytics.ActivityVolatilityMetrics calculateActivityVolatility(String guildId) {
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return new GuildAnalytics.ActivityVolatilityMetrics();
            }
            
            GuildAnalytics guildAnalytics = guildManager.getGuildAnalytics();
            if (guildAnalytics == null) {
                return new GuildAnalytics.ActivityVolatilityMetrics();
            }
            
            Map<String, GuildAnalytics.BucketCounts> dailyBuckets = guildAnalytics.getDailyBuckets();
            if (dailyBuckets == null || dailyBuckets.isEmpty()) {
                return new GuildAnalytics.ActivityVolatilityMetrics();
            }
            
            // Extract daily totals from last 30 days
            List<Long> dailyTotals = new ArrayList<>();
            Instant now = Instant.now();
            Instant thirtyDaysAgo = now.minus(30, ChronoUnit.DAYS);
            
            for (Map.Entry<String, GuildAnalytics.BucketCounts> entry : dailyBuckets.entrySet()) {
                try {
                    String dateStr = entry.getKey();
                    Instant date = java.time.LocalDate.parse(dateStr).atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
                    if (date.isBefore(thirtyDaysAgo)) continue;
                    
                    GuildAnalytics.BucketCounts bucket = entry.getValue();
                    long total = bucket.getBasic() + bucket.getMsg() + bucket.getRich() + bucket.getReactions();
                    dailyTotals.add(total);
                } catch (Exception e) {
                    continue;
                }
            }
            
            if (dailyTotals.size() < 2) {
                return new GuildAnalytics.ActivityVolatilityMetrics(0.0, 100.0);
            }
            
            // Calculate mean and standard deviation
            double mean = dailyTotals.stream().mapToLong(Long::longValue).average().orElse(0.0);
            if (mean == 0.0) {
                return new GuildAnalytics.ActivityVolatilityMetrics(0.0, 100.0);
            }
            
            double variance = dailyTotals.stream()
                .mapToDouble(total -> Math.pow(total - mean, 2))
                .average()
                .orElse(0.0);
            double stdDev = Math.sqrt(variance);
            
            // Volatility = coefficient of variation * 100
            double volatility = (stdDev / mean) * 100.0;
            
            // Stability score = 100 - min(volatility, 100)
            double stabilityScore = 100.0 - Math.min(volatility, 100.0);
            
            return new GuildAnalytics.ActivityVolatilityMetrics(volatility, stabilityScore);
            
        } catch (Exception e) {
            Log.error("Failed to calculate activity volatility for guild " + guildId + ": " + e.getMessage(), e);
            return new GuildAnalytics.ActivityVolatilityMetrics();
        }
    }
    
    /**
     * Calculates peak activity windows from hourly buckets.
     */
    private List<GuildAnalytics.PeakActivityWindow> calculatePeakActivityWindows(String guildId) {
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return new ArrayList<>();
            }
            
            GuildAnalytics guildAnalytics = guildManager.getGuildAnalytics();
            if (guildAnalytics == null) {
                return new ArrayList<>();
            }
            
            Map<String, GuildAnalytics.BucketCounts> hourlyBuckets = guildAnalytics.getHourlyBuckets();
            if (hourlyBuckets == null || hourlyBuckets.isEmpty()) {
                return new ArrayList<>();
            }
            
            // Aggregate into 4-hour windows only (non-overlapping: 0-4, 4-8, 8-12, 12-16, 16-20, 20-24)
            // Initialize all 6 possible windows with 0 activity
            Map<String, Long> windowActivity = new HashMap<>();
            for (int start = 0; start < 24; start += 4) {
                int end = start + 4;
                String windowKey = "4h:" + start + "-" + end;
                windowActivity.put(windowKey, 0L);
            }
            
            for (Map.Entry<String, GuildAnalytics.BucketCounts> entry : hourlyBuckets.entrySet()) {
                try {
                    String hourKey = entry.getKey();
                    // Parse hour from format like "2025-09-10T12Z"
                    int hour = Integer.parseInt(hourKey.substring(hourKey.indexOf('T') + 1, hourKey.indexOf('Z')));
                    
                    GuildAnalytics.BucketCounts bucket = entry.getValue();
                    long activity = bucket.getBasic() + bucket.getMsg() + bucket.getRich() + bucket.getReactions();
                    
                    // Only 4-hour windows (non-overlapping)
                    int window4Start = (hour / 4) * 4;
                    int window4End = window4Start + 4;
                    String window4Key = "4h:" + window4Start + "-" + window4End;
                    windowActivity.put(window4Key, windowActivity.getOrDefault(window4Key, 0L) + activity);
                } catch (Exception e) {
                    continue;
                }
            }
            
            // Return all windows sorted by activity (descending)
            return windowActivity.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                .map(entry -> {
                    String[] parts = entry.getKey().split(":");
                    String[] hours = parts[1].split("-");
                    int startHour = Integer.parseInt(hours[0]);
                    int endHour = Integer.parseInt(hours[1]);
                    String label = String.format("%02d:00-%02d:00", startHour, endHour);
                    return new GuildAnalytics.PeakActivityWindow(startHour, endHour, entry.getValue(), label);
                })
                .collect(Collectors.toList());
                
        } catch (Exception e) {
            Log.error("Failed to calculate peak activity windows for guild " + guildId + ": " + e.getMessage(), e);
            return new ArrayList<>();
        }
    }
    
    /**
     * Calculates role-based activity metrics.
     */
    private Map<String, GuildAnalytics.RoleStats> calculateRoleBasedActivity(String guildId) {
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return new HashMap<>();
            }
            
            net.dv8tion.jda.api.entities.Guild guild = guildManager.guild;
            Map<String, RoleAggregation> roleData = new HashMap<>();
            Map<String, Set<String>> roleMembers = new HashMap<>(); // roleId -> Set of userIds
            
            // Get all roles
            List<net.dv8tion.jda.api.entities.Role> roles = guild.getRoles();
            for (net.dv8tion.jda.api.entities.Role role : roles) {
                roleData.put(role.getId(), new RoleAggregation(role.getId(), role.getName()));
                roleMembers.put(role.getId(), new HashSet<>());
            }
            
            // Get member roles and aggregate activity
            // Track by highest hoisted role only (one role per user)
            Set<String> userKeys = guildManager.getUserAnalyticsKeys();
            Instant now = Instant.now();
            Instant thirtyDaysAgo = now.minus(30, ChronoUnit.DAYS);
            
            for (String key : userKeys) {
                String userId = key.split(":")[0];
                UserAnalytics ua = guildManager.getUserAnalytics(userId);
                if (ua == null) continue;
                
                // Find the user's highest hoisted role (or highest role if no hoisted roles)
                net.dv8tion.jda.api.entities.Role highestHoistedRole = null;
                try {
                    net.dv8tion.jda.api.entities.Member member = guild.getMemberById(userId);
                    if (member != null) {
                        List<net.dv8tion.jda.api.entities.Role> memberRoles = member.getRoles();
                        
                        // First, try to find the highest hoisted role
                        for (net.dv8tion.jda.api.entities.Role role : memberRoles) {
                            if (role.isHoisted()) {
                                highestHoistedRole = role;
                                break; // Roles are sorted by position, so first hoisted is highest
                            }
                        }
                        
                        // If no hoisted role found, use the highest role overall (first in list)
                        if (highestHoistedRole == null && !memberRoles.isEmpty()) {
                            highestHoistedRole = memberRoles.get(0);
                        }
                        
                        // Add user to member count for their highest hoisted role
                        if (highestHoistedRole != null) {
                            String roleId = highestHoistedRole.getId();
                            roleMembers.get(roleId).add(userId);
                        }
                    }
                } catch (Exception e) {
                    // Member not found or error, skip
                    continue;
                }
                
                // If user has no role, skip activity aggregation
                if (highestHoistedRole == null) continue;
                
                // Aggregate activity for this user's highest hoisted role only
                List<UserAnalytics.EventEntry> events = ua.getEventsRecent();
                if (events == null) continue;
                
                String roleId = highestHoistedRole.getId();
                RoleAggregation agg = roleData.get(roleId);
                if (agg == null) continue; // Role not in our data, skip
                
                for (UserAnalytics.EventEntry event : events) {
                    try {
                        Instant eventTime = Instant.parse(event.getTimestamp());
                        if (eventTime.isBefore(thirtyDaysAgo)) continue;
                    } catch (Exception e) {
                        continue;
                    }
                    
                    String type = event.getType();
                    // Count activity only for the highest hoisted role
                    if ("BasicMessage".equals(type) || "Message".equals(type) || "RichMessage".equals(type)) {
                        agg.messageCount++;
                    }
                    if ("ReactionAdd".equals(type)) {
                        agg.reactionCount++;
                    }
                }
            }
            
            // Build RoleStats
            Map<String, GuildAnalytics.RoleStats> roleStats = new HashMap<>();
            for (RoleAggregation agg : roleData.values()) {
                int uniqueMembers = roleMembers.get(agg.roleId).size();
                double engagementRate = uniqueMembers > 0 ? 
                    (double)(agg.messageCount + agg.reactionCount) / uniqueMembers : 0.0;
                
                roleStats.put(agg.roleId, new GuildAnalytics.RoleStats(
                    agg.roleId,
                    agg.roleName,
                    agg.messageCount,
                    agg.reactionCount,
                    uniqueMembers,
                    engagementRate
                ));
            }
            
            return roleStats;
            
        } catch (Exception e) {
            Log.error("Failed to calculate role-based activity for guild " + guildId + ": " + e.getMessage(), e);
            return new HashMap<>();
        }
    }
    
    private static class RoleAggregation {
        String roleId;
        String roleName;
        long messageCount = 0;
        long reactionCount = 0;
        
        RoleAggregation(String roleId, String roleName) {
            this.roleId = roleId;
            this.roleName = roleName;
        }
    }
    
    /**
     * Calculates member lifecycle stage metrics.
     */
    private Map<String, GuildAnalytics.LifecycleStageStats> calculateLifecycleStages(String guildId) {
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return new HashMap<>();
            }
            
            GuildAnalytics guildAnalytics = guildManager.getGuildAnalytics();
            if (guildAnalytics == null) {
                return new HashMap<>();
            }
            
            Map<String, LifecycleStageData> stageData = new HashMap<>();
            stageData.put("NEW", new LifecycleStageData());
            stageData.put("ACTIVE", new LifecycleStageData());
            stageData.put("ESTABLISHED", new LifecycleStageData());
            stageData.put("VETERAN", new LifecycleStageData());
            
            Instant now = Instant.now();
            Set<String> userKeys = guildManager.getUserAnalyticsKeys();
            
            // Get join events to determine member age
            List<GuildAnalytics.MemberEvent> joinEvents = guildAnalytics.getJoinEvents();
            Map<String, Instant> userJoinTimes = new HashMap<>();
            
            if (joinEvents != null) {
                for (GuildAnalytics.MemberEvent event : joinEvents) {
                    try {
                        Instant joinTime = Instant.parse(event.getTimestamp());
                        userJoinTimes.put(event.getUserId(), joinTime);
                    } catch (Exception e) {
                        continue;
                    }
                }
            }
            
            // Get guild for member lookups
            net.dv8tion.jda.api.entities.Guild guild = guildManager.guild;
            
            // Categorize users by lifecycle stage
            for (String key : userKeys) {
                String userId = key.split(":")[0];
                UserAnalytics ua = guildManager.getUserAnalytics(userId);
                if (ua == null) continue;
                
                Instant joinTime = userJoinTimes.get(userId);
                
                // If no join event, try to get from Discord API
                if (joinTime == null) {
                    try {
                        net.dv8tion.jda.api.entities.Member member = guild.getMemberById(userId);
                        if (member != null && member.getTimeJoined() != null) {
                            joinTime = member.getTimeJoined().toInstant();
                            // Backfill the join event for future use
                            backfillJoinEvent(guildId, userId, member.getEffectiveName(), joinTime, guildAnalytics);
                        } else {
                            // If member not found or no join time, assume they're established
                            joinTime = now.minus(60, ChronoUnit.DAYS);
                        }
                    } catch (Exception e) {
                        // If lookup fails, assume they're established
                        joinTime = now.minus(60, ChronoUnit.DAYS);
                    }
                }
                
                long daysSinceJoin = ChronoUnit.DAYS.between(joinTime, now);
                String stage;
                
                if (daysSinceJoin < 7) {
                    stage = "NEW";
                } else if (daysSinceJoin < 30) {
                    stage = "ACTIVE";
                } else if (daysSinceJoin < 90) {
                    stage = "ESTABLISHED";
                } else {
                    stage = "VETERAN";
                }
                
                LifecycleStageData data = stageData.get(stage);
                data.memberCount++;
                data.engagementScores.add(ua.getEngagementScore());
                data.messagesPerDay.add(ua.getAvgMessagesPerDay());
                
                // Check if still active (has engagement score > 0)
                if (ua.getEngagementScore() > 0) {
                    data.activeCount++;
                }
            }
            
            // Build LifecycleStageStats
            Map<String, GuildAnalytics.LifecycleStageStats> lifecycleStages = new HashMap<>();
            for (Map.Entry<String, LifecycleStageData> entry : stageData.entrySet()) {
                LifecycleStageData data = entry.getValue();
                String stage = entry.getKey();
                
                double avgEngagement = data.engagementScores.isEmpty() ? 0.0 :
                    data.engagementScores.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
                double avgMessages = data.messagesPerDay.isEmpty() ? 0.0 :
                    data.messagesPerDay.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
                double retentionRate = data.memberCount > 0 ? 
                    (double) data.activeCount / data.memberCount * 100.0 : 0.0;
                
                lifecycleStages.put(stage, new GuildAnalytics.LifecycleStageStats(
                    stage,
                    data.memberCount,
                    avgEngagement,
                    avgMessages,
                    retentionRate
                ));
            }
            
            return lifecycleStages;
            
        } catch (Exception e) {
            Log.error("Failed to calculate lifecycle stages for guild " + guildId + ": " + e.getMessage(), e);
            return new HashMap<>();
        }
    }
    
    /**
     * Backfills a join event for a user who doesn't have one in the analytics data.
     * This uses Discord's getTimeJoined() to get the actual join date.
     */
    private void backfillJoinEvent(String guildId, String userId, String userName, Instant joinTime, GuildAnalytics guildAnalytics) {
        try {
            java.util.concurrent.locks.Lock lock = dev.coolbot.bot.managers.GuildManager.getAnalyticsLock(guildId);
            lock.lock();
            try {
                java.util.List<GuildAnalytics.MemberEvent> joinEvents = guildAnalytics.getJoinEvents();
                if (joinEvents == null) {
                    joinEvents = new java.util.ArrayList<>();
                    guildAnalytics.setJoinEvents(joinEvents);
                }
                
                // Check if this user already has a join event
                boolean alreadyExists = joinEvents.stream()
                    .anyMatch(event -> event.getUserId().equals(userId));
                
                if (!alreadyExists) {
                    joinEvents.add(new GuildAnalytics.MemberEvent(userId, userName, joinTime.toString()));
                    dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
                    if (guildManager != null) {
                        guildManager.markGuildDirty();
                    }
                }
            } finally {
                lock.unlock();
            }
        } catch (Exception e) {
            Log.warn("Failed to backfill join event for user " + userId + " in guild " + guildId + ": " + e.getMessage());
        }
    }
    
    private static class LifecycleStageData {
        int memberCount = 0;
        int activeCount = 0;
        List<Double> engagementScores = new ArrayList<>();
        List<Double> messagesPerDay = new ArrayList<>();
    }
    
    /**
     * Appends a metric history entry if one doesn't exist for today.
     */
    private void appendMetricHistory(String guildId, String historyField, Map<String, Object> metrics, int retentionDays) {
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) return;
            
            GuildAnalytics guildAnalytics = guildManager.getGuildAnalytics();
            if (guildAnalytics == null) return;
            
            String today = java.time.LocalDate.now().toString(); // yyyy-MM-dd
            
            // Get the appropriate history list based on field name
            List<GuildAnalytics.MetricHistoryEntry> history = null;
            if ("responseTimeHistory".equals(historyField)) {
                history = guildAnalytics.getResponseTimeHistory();
            } else if ("contentDiversityHistory".equals(historyField)) {
                history = guildAnalytics.getContentDiversityHistory();
            } else if ("activityVolatilityHistory".equals(historyField)) {
                history = guildAnalytics.getActivityVolatilityHistory();
            } else if ("peakActivityHistory".equals(historyField)) {
                history = guildAnalytics.getPeakActivityHistory();
            } else if ("roleStatsHistory".equals(historyField)) {
                history = guildAnalytics.getRoleStatsHistory();
            } else if ("lifecycleHistory".equals(historyField)) {
                history = guildAnalytics.getLifecycleHistory();
            }
            
            if (history == null) return;
            
            // Check if entry for today already exists
            boolean todayExists = history.stream()
                .anyMatch(entry -> today.equals(entry.getDate()));
            
            if (!todayExists) {
                // Add new entry
                GuildAnalytics.MetricHistoryEntry entry = new GuildAnalytics.MetricHistoryEntry(today, metrics);
                history.add(entry);
                
                // Trim history to retention days
                if (history.size() > retentionDays) {
                    history.sort((a, b) -> a.getDate().compareTo(b.getDate()));
                    while (history.size() > retentionDays) {
                        history.remove(0);
                    }
                }
            }
            
        } catch (Exception e) {
            Log.error("Failed to append metric history for " + historyField + " in guild " + guildId + ": " + e.getMessage(), e);
        }
    }
    
    /**
     * Updates cached GuildAnalytics instead of calling AnalyticsRepository.
     */
    private void updateCachedGuildAnalytics(String guildId, String nowIso, Map<String, Map<String, Long>> daily, 
            Map<String, Map<String, Long>> hourly, int memberCountEvaluated, int activeMembers30d, 
            double engagementScoreAvg, double consistencyPercentAvg, double avgMessagesPerDay, 
            double avgVoiceMinutesPerDay, Map<Integer, Integer> hourHistogramAvg, 
            List<GuildAnalytics.ActivitySummary> topActivities, long totalJoins30d, long totalLeaves30d, double churnRate30d,
            List<GuildAnalytics.ChannelStats> topChannels, List<GuildAnalytics.ChannelHealthTrend> channelHealthTrends,
            GuildAnalytics.ResponseTimeMetrics responseTimes,
            GuildAnalytics.ContentDiversityMetrics contentDiversity, GuildAnalytics.ActivityVolatilityMetrics activityVolatility,
            List<GuildAnalytics.PeakActivityWindow> peakActivityWindows, Map<String, GuildAnalytics.RoleStats> roleStats,
            Map<String, GuildAnalytics.LifecycleStageStats> lifecycleStages, int guildMetricsHistoryDays,
            int channelMetricsHistoryDays, int roleMetricsHistoryDays) {
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                Log.error("GuildManager not found for guild " + guildId);
                return;
            }
            
            GuildAnalytics guildAnalytics = guildManager.getGuildAnalytics();
            if (guildAnalytics == null) {
                // Create new guild analytics if missing
                guildAnalytics = new GuildAnalytics(guildId);
                guildManager.setGuildAnalytics(guildAnalytics);
            }
            
            // Acquire lock for this guild
            java.util.concurrent.locks.Lock lock = dev.coolbot.bot.managers.GuildManager.getAnalyticsLock(guildId);
            lock.lock();
            try {
                // Update basic fields
                guildAnalytics.setLastAggregatedAt(nowIso);
                guildAnalytics.setMemberCountEvaluated(memberCountEvaluated);
                guildAnalytics.setActiveMembers30d(activeMembers30d);
                guildAnalytics.setEngagementScoreAvg(engagementScoreAvg);
                guildAnalytics.setConsistencyPercentAvg(consistencyPercentAvg);
                guildAnalytics.setAvgMessagesPerDay(avgMessagesPerDay);
                guildAnalytics.setAvgVoiceMinutesPerDay(avgVoiceMinutesPerDay);
                guildAnalytics.setHourHistogramAvg(hourHistogramAvg);
                guildAnalytics.setTopActivities(topActivities);
                guildAnalytics.setTotalJoins30d(totalJoins30d);
                guildAnalytics.setTotalLeaves30d(totalLeaves30d);
                guildAnalytics.setChurnRate30d(churnRate30d);
                
                // Update advanced metrics
                guildAnalytics.setTopChannels(topChannels);
                guildAnalytics.setChannelHealthTrends(channelHealthTrends);
                guildAnalytics.setResponseTimes(responseTimes);
                guildAnalytics.setContentDiversity(contentDiversity);
                guildAnalytics.setActivityVolatility(activityVolatility);
                guildAnalytics.setPeakActivityWindows(peakActivityWindows);
                guildAnalytics.setRoleStats(roleStats);
                guildAnalytics.setLifecycleStages(lifecycleStages);
                
                // Append history entries (only once per day)
                String today = java.time.LocalDate.now().toString();
                
                // Response time history
                Map<String, Object> responseMetrics = new HashMap<>();
                responseMetrics.put("guildAvgResponseTime", responseTimes.getGuildAvgResponseTime());
                responseMetrics.put("channelCount", responseTimes.getChannelResponseTimes().size());
                appendMetricHistory(guildId, "responseTimeHistory", responseMetrics, guildMetricsHistoryDays);
                
                // Content diversity history
                Map<String, Object> contentMetrics = new HashMap<>();
                contentMetrics.put("richMessageRate", contentDiversity.getRichMessageRate());
                contentMetrics.put("basicMessageRate", contentDiversity.getBasicMessageRate());
                contentMetrics.put("messageRate", contentDiversity.getMessageRate());
                contentMetrics.put("linkSharingRate", contentDiversity.getLinkSharingRate());
                contentMetrics.put("mediaSharingRate", contentDiversity.getMediaSharingRate());
                contentMetrics.put("emojiUsageRate", contentDiversity.getEmojiUsageRate());
                contentMetrics.put("avgEmojisPerMessage", contentDiversity.getAvgEmojisPerMessage());
                contentMetrics.put("reactionRate", contentDiversity.getReactionRate());
                appendMetricHistory(guildId, "contentDiversityHistory", contentMetrics, guildMetricsHistoryDays);
                
                // Activity volatility history
                Map<String, Object> volatilityMetrics = new HashMap<>();
                volatilityMetrics.put("volatility", activityVolatility.getVolatility());
                volatilityMetrics.put("stabilityScore", activityVolatility.getStabilityScore());
                appendMetricHistory(guildId, "activityVolatilityHistory", volatilityMetrics, guildMetricsHistoryDays);
                
                // Peak activity history
                Map<String, Object> peakMetrics = new HashMap<>();
                peakMetrics.put("topWindowActivity", peakActivityWindows.isEmpty() ? 0L : peakActivityWindows.get(0).getTotalActivity());
                peakMetrics.put("windowCount", peakActivityWindows.size());
                appendMetricHistory(guildId, "peakActivityHistory", peakMetrics, guildMetricsHistoryDays);
                
                // Role stats history
                Map<String, Object> roleMetrics = new HashMap<>();
                roleMetrics.put("roleCount", roleStats.size());
                long totalRoleActivity = roleStats.values().stream()
                    .mapToLong(r -> r.getMessageCount() + r.getReactionCount())
                    .sum();
                roleMetrics.put("totalRoleActivity", totalRoleActivity);
                appendMetricHistory(guildId, "roleStatsHistory", roleMetrics, roleMetricsHistoryDays);
                
                // Lifecycle history
                Map<String, Object> lifecycleMetrics = new HashMap<>();
                for (Map.Entry<String, GuildAnalytics.LifecycleStageStats> entry : lifecycleStages.entrySet()) {
                    lifecycleMetrics.put(entry.getKey() + "_memberCount", entry.getValue().getMemberCount());
                    lifecycleMetrics.put(entry.getKey() + "_retentionRate", entry.getValue().getRetentionRate());
                }
                appendMetricHistory(guildId, "lifecycleHistory", lifecycleMetrics, guildMetricsHistoryDays);
                
                // Update daily buckets
                Map<String, GuildAnalytics.BucketCounts> dailyBuckets = guildAnalytics.getDailyBuckets();
                for (Map.Entry<String, Map<String, Long>> entry : daily.entrySet()) {
                    String dayKey = entry.getKey();
                    Map<String, Long> counts = entry.getValue();
                    GuildAnalytics.BucketCounts bucketCounts = dailyBuckets.computeIfAbsent(dayKey, 
                        k -> new GuildAnalytics.BucketCounts());
                    bucketCounts.setBasic(counts.getOrDefault("basic", 0L));
                    bucketCounts.setMsg(counts.getOrDefault("msg", 0L));
                    bucketCounts.setRich(counts.getOrDefault("rich", 0L));
                    bucketCounts.setReactions(counts.getOrDefault("reactions", 0L));
                    bucketCounts.setVoiceSeconds(counts.getOrDefault("voiceSeconds", 0L));
                    bucketCounts.setRosterVoiceSeconds(counts.getOrDefault("rosterVoiceSeconds", 0L));
                    bucketCounts.setVoiceDeafMutedSeconds(counts.getOrDefault("voiceDeafMutedSeconds", 0L));
                    bucketCounts.setVoiceAloneSeconds(counts.getOrDefault("voiceAloneSeconds", 0L));
                    bucketCounts.setRosterVoiceDeafMutedSeconds(counts.getOrDefault("rosterVoiceDeafMutedSeconds", 0L));
                    bucketCounts.setRosterVoiceAloneSeconds(counts.getOrDefault("rosterVoiceAloneSeconds", 0L));
                }
                
                // Update hourly buckets
                Map<String, GuildAnalytics.BucketCounts> hourlyBuckets = guildAnalytics.getHourlyBuckets();
                for (Map.Entry<String, Map<String, Long>> entry : hourly.entrySet()) {
                    String hourKey = entry.getKey();
                    Map<String, Long> counts = entry.getValue();
                    GuildAnalytics.BucketCounts bucketCounts = hourlyBuckets.computeIfAbsent(hourKey, 
                        k -> new GuildAnalytics.BucketCounts());
                    bucketCounts.setBasic(counts.getOrDefault("basic", 0L));
                    bucketCounts.setMsg(counts.getOrDefault("msg", 0L));
                    bucketCounts.setRich(counts.getOrDefault("rich", 0L));
                    bucketCounts.setReactions(counts.getOrDefault("reactions", 0L));
                    bucketCounts.setVoiceSeconds(counts.getOrDefault("voiceSeconds", 0L));
                    bucketCounts.setRosterVoiceSeconds(counts.getOrDefault("rosterVoiceSeconds", 0L));
                    bucketCounts.setVoiceDeafMutedSeconds(counts.getOrDefault("voiceDeafMutedSeconds", 0L));
                    bucketCounts.setVoiceAloneSeconds(counts.getOrDefault("voiceAloneSeconds", 0L));
                    bucketCounts.setRosterVoiceDeafMutedSeconds(counts.getOrDefault("rosterVoiceDeafMutedSeconds", 0L));
                    bucketCounts.setRosterVoiceAloneSeconds(counts.getOrDefault("rosterVoiceAloneSeconds", 0L));
                }
                
                // Mark as dirty for flush scheduler
                guildManager.markGuildDirty();
                
            } finally {
                lock.unlock();
            }
            
        } catch (Exception e) {
            Log.error("Failed to update cached GuildAnalytics for " + guildId + ": " + e.getMessage(), e);
        }
    }
}



