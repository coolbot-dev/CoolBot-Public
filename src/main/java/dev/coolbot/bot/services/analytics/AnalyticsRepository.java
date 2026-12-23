package dev.coolbot.bot.services.analytics;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.UpdateOneModel;
import com.mongodb.client.model.UpdateOptions;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.AnalyticsConfig;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.time.LocalDate;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Updates.*;

/**
 * Repository for atomic partial updates to analytics collections.
 */
public class AnalyticsRepository {

    private static MongoCollection<Document> userColl() {
        return Bot.database.getCollection("user_analytics");
    }

    private static MongoCollection<Document> guildColl() {
        return Bot.database.getCollection("guild_analytics");
    }

    private static MongoCollection<Document> cfgColl() {
        return Bot.database.getCollection("analytics_config");
    }

    public static Document findUser(String snowflakeID) {
        return userColl().find(eq("snowflakeID", snowflakeID)).first();
    }

    public static Document findGuild(String guildId) {
        return guildColl().find(eq("snowflakeID", guildId)).first();
    }

    /**
     * Returns only {@code eventsRecent} for each user analytics document of the guild, filtered server-side
     * (uses the {guildId, lastUpdated} index) so other guilds' documents and unused fields are never read.
     */
    public static com.mongodb.client.FindIterable<Document> findUserEventsByGuild(String guildId) {
        return userColl().find(eq("guildId", guildId))
                .projection(com.mongodb.client.model.Projections.include("eventsRecent"));
    }

    public static Document findConfig(String guildId) {
        return cfgColl().find(eq("snowflakeID", guildId)).first();
    }

    /**
     * Upserts a user analytics delta in one atomic update. All parameters are optional except identifiers and nowIso.
     */
    public static void upsertUserDelta(
            String snowflakeID,
            String userId,
            String guildId,
            String nowIso,
            Map<String, BucketDelta> dailyIncs,
            Map<String, BucketDelta> hourlyIncs,
            List<Document> newEvents,
            String eventsCutoffIso,
            int eventsSliceCap,
            int[] newHourHistogram, // full array to set or null to skip
            Integer mostActiveHour,
            Double avgMessagesPerDay,
            Double avgVoiceMinutesPerDay,
            Double consistencyPercent,
            Double engagementScore,
            VoiceSessionUpdate voiceSessionUpdate,
            List<Document> activitySessions,
            Double rosterBonusPoints
    ) {
        List<Bson> ops = new ArrayList<>();

        // Ensure identity fields exist
        ops.add(setOnInsert("snowflakeID", snowflakeID));
        if (userId != null) ops.add(setOnInsert("userId", userId));
        if (guildId != null) ops.add(setOnInsert("guildId", guildId));

        // Day increments
        if (dailyIncs != null && !dailyIncs.isEmpty()) {
            for (Map.Entry<String, BucketDelta> en : dailyIncs.entrySet()) {
                String base = "dailyBuckets." + en.getKey() + ".";
                BucketDelta d = en.getValue();

                // For empty buckets (all zeros), use setOnInsert to only create if missing
                // For non-zero values, use inc to add to existing values
                if (d.basic == 0 && d.msg == 0 && d.rich == 0 && d.reactions == 0 && isVoiceDeltaEmpty(d)) {
                    // Empty bucket - only create structure if it doesn't exist (don't overwrite existing data)
                    ops.add(setOnInsert(base + "basic", 0L));
                    ops.add(setOnInsert(base + "msg", 0L));
                    ops.add(setOnInsert(base + "rich", 0L));
                    ops.add(setOnInsert(base + "reactions", 0L));
                    ops.add(setOnInsert(base + "voiceSeconds", 0L));
                    ops.add(setOnInsert(base + "rosterVoiceSeconds", 0L));
                    ops.add(setOnInsert(base + "voiceDeafMutedSeconds", 0L));
                    ops.add(setOnInsert(base + "voiceAloneSeconds", 0L));
                    ops.add(setOnInsert(base + "rosterVoiceDeafMutedSeconds", 0L));
                    ops.add(setOnInsert(base + "rosterVoiceAloneSeconds", 0L));
                } else {
                    // Non-zero values - add to existing values
                    if (d.basic > 0) ops.add(inc(base + "basic", d.basic));
                    if (d.msg > 0) ops.add(inc(base + "msg", d.msg));
                    if (d.rich > 0) ops.add(inc(base + "rich", d.rich));
                    if (d.reactions > 0) ops.add(inc(base + "reactions", d.reactions));
                    if (d.voiceSeconds > 0) ops.add(inc(base + "voiceSeconds", d.voiceSeconds));
                    if (d.rosterVoiceSeconds > 0) ops.add(inc(base + "rosterVoiceSeconds", d.rosterVoiceSeconds));
                    if (d.voiceDeafMutedSeconds > 0) ops.add(inc(base + "voiceDeafMutedSeconds", d.voiceDeafMutedSeconds));
                    if (d.voiceAloneSeconds > 0) ops.add(inc(base + "voiceAloneSeconds", d.voiceAloneSeconds));
                    if (d.rosterVoiceDeafMutedSeconds > 0) ops.add(inc(base + "rosterVoiceDeafMutedSeconds", d.rosterVoiceDeafMutedSeconds));
                    if (d.rosterVoiceAloneSeconds > 0) ops.add(inc(base + "rosterVoiceAloneSeconds", d.rosterVoiceAloneSeconds));
                }
            }
        }

        // Hour increments
        if (hourlyIncs != null && !hourlyIncs.isEmpty()) {
            for (Map.Entry<String, BucketDelta> en : hourlyIncs.entrySet()) {
                String base = "hourlyBuckets." + en.getKey() + ".";
                BucketDelta d = en.getValue();

                // For empty buckets (all zeros), use setOnInsert to only create if missing
                // For non-zero values, use inc to add to existing values
                if (d.basic == 0 && d.msg == 0 && d.rich == 0 && d.reactions == 0 && isVoiceDeltaEmpty(d)) {
                    // Empty bucket - only create structure if it doesn't exist (don't overwrite existing data)
                    ops.add(setOnInsert(base + "basic", 0L));
                    ops.add(setOnInsert(base + "msg", 0L));
                    ops.add(setOnInsert(base + "rich", 0L));
                    ops.add(setOnInsert(base + "reactions", 0L));
                    ops.add(setOnInsert(base + "voiceSeconds", 0L));
                    ops.add(setOnInsert(base + "rosterVoiceSeconds", 0L));
                    ops.add(setOnInsert(base + "voiceDeafMutedSeconds", 0L));
                    ops.add(setOnInsert(base + "voiceAloneSeconds", 0L));
                    ops.add(setOnInsert(base + "rosterVoiceDeafMutedSeconds", 0L));
                    ops.add(setOnInsert(base + "rosterVoiceAloneSeconds", 0L));
                } else {
                    // Non-zero values - add to existing values
                    if (d.basic > 0) ops.add(inc(base + "basic", d.basic));
                    if (d.msg > 0) ops.add(inc(base + "msg", d.msg));
                    if (d.rich > 0) ops.add(inc(base + "rich", d.rich));
                    if (d.reactions > 0) ops.add(inc(base + "reactions", d.reactions));
                    if (d.voiceSeconds > 0) ops.add(inc(base + "voiceSeconds", d.voiceSeconds));
                    if (d.rosterVoiceSeconds > 0) ops.add(inc(base + "rosterVoiceSeconds", d.rosterVoiceSeconds));
                    if (d.voiceDeafMutedSeconds > 0) ops.add(inc(base + "voiceDeafMutedSeconds", d.voiceDeafMutedSeconds));
                    if (d.voiceAloneSeconds > 0) ops.add(inc(base + "voiceAloneSeconds", d.voiceAloneSeconds));
                    if (d.rosterVoiceDeafMutedSeconds > 0) ops.add(inc(base + "rosterVoiceDeafMutedSeconds", d.rosterVoiceDeafMutedSeconds));
                    if (d.rosterVoiceAloneSeconds > 0) ops.add(inc(base + "rosterVoiceAloneSeconds", d.rosterVoiceAloneSeconds));
                }
            }
        }

        // Events push and purge - do these in separate operations to avoid conflicts
        if (newEvents != null && !newEvents.isEmpty()) {
            ops.add(pushEach("eventsRecent", newEvents, new com.mongodb.client.model.PushOptions().slice(-eventsSliceCap)));
        }
        // Note: We'll handle event purging in a separate update to avoid conflicts

        // Derived fields
        if (newHourHistogram != null) {
            // Convert int[] to List<Integer> for MongoDB compatibility
            List<Integer> histogramList = new ArrayList<>();
            for (int value : newHourHistogram) {
                histogramList.add(value);
            }
            ops.add(set("hourHistogram", histogramList));
        }
        if (mostActiveHour != null) {
            ops.add(set("mostActiveHour", mostActiveHour));
        }
        if (avgMessagesPerDay != null) {
            ops.add(set("avgMessagesPerDay", avgMessagesPerDay));
        }
        if (avgVoiceMinutesPerDay != null) {
            ops.add(set("avgVoiceMinutesPerDay", avgVoiceMinutesPerDay));
        }
        if (consistencyPercent != null) {
            ops.add(set("consistencyPercent", consistencyPercent));
        }
        if (engagementScore != null) {
            ops.add(set("engagementScore", engagementScore));
        }
        if (rosterBonusPoints != null) {
            ops.add(set("rosterBonusPoints", rosterBonusPoints));
        }

        // Voice session state
        if (voiceSessionUpdate != null) {
            if (voiceSessionUpdate.clear) {
                ops.add(set("currentVoiceSession", null));
            } else {
                Document vs = new Document("channelId", voiceSessionUpdate.channelId)
                        .append("startedAt", voiceSessionUpdate.startedAtIso);
                ops.add(set("currentVoiceSession", vs));
            }
        }

        // Activity sessions
        if (activitySessions != null && !activitySessions.isEmpty()) {
            ops.add(pushEach("activitySessionsRecent", activitySessions));
        }

        ops.add(set("lastUpdated", nowIso));

        Bson update = combine(ops);
        try {
            userColl().updateOne(eq("snowflakeID", snowflakeID), update, new UpdateOptions().upsert(true));

            // Handle event purging in a separate operation to avoid conflicts
            if (eventsCutoffIso != null) {
                userColl().updateOne(
                        eq("snowflakeID", snowflakeID),
                        pull("eventsRecent", new Document("timestamp", new Document("$lt", eventsCutoffIso)))
                );
            }

            // Handle activity session purging using configured retention
            if (activitySessions != null && !activitySessions.isEmpty()) {
                // Get config for activity session retention
                dev.coolbot.bot.services.analytics.AnalyticsConfigService configService = new dev.coolbot.bot.services.analytics.AnalyticsConfigService();
                dev.coolbot.bot.db.objects.AnalyticsConfig cfg = configService.get(guildId);
                int retentionDays = cfg != null ? cfg.getActivitySessionRetentionDays() : 7;
                String activitySessionsCutoff = Instant.parse(nowIso).minus(retentionDays, ChronoUnit.DAYS).toString();
                userColl().updateOne(
                        eq("snowflakeID", snowflakeID),
                        pull("activitySessionsRecent", new Document("startTime", new Document("$lt", activitySessionsCutoff)))
                );
            }
        } catch (Exception e) {
            Log.error("Failed to upsert user analytics for " + snowflakeID + ": " + e.getMessage(), e);
        }
    }

    public static void bulkUpsertUsers(List<UpdateOneModel<Document>> updates) {
        if (updates == null || updates.isEmpty()) return;
        try {
            userColl().bulkWrite(new ArrayList<>(updates), new com.mongodb.client.model.BulkWriteOptions().ordered(false));
        } catch (Exception e) {
            Log.error("Bulk upsert failed: " + e.getMessage(), e);
        }
    }

    public static void upsertGuildAggregation(
            String guildId,
            String nowIso,
            Map<String, Map<String, Long>> daily,
            Map<String, Map<String, Long>> hourly,
            int memberCountEvaluated,
            int activeMembers30d,
            double engagementScoreAvg,
            double consistencyPercentAvg,
            double avgMessagesPerDay,
            double avgVoiceMinutesPerDay,
            Map<Integer, Integer> hourHistogramAvg,
            List<dev.coolbot.bot.db.objects.GuildAnalytics.ActivitySummary> topActivities
    ) {
        List<Bson> ops = new ArrayList<>();
        ops.add(setOnInsert("snowflakeID", guildId));
        ops.add(setOnInsert("guildId", guildId));
        ops.add(set("lastAggregatedAt", nowIso));
        ops.add(set("memberCountEvaluated", memberCountEvaluated));
        ops.add(set("activeMembers30d", activeMembers30d));
        ops.add(set("engagementScoreAvg", engagementScoreAvg));
        ops.add(set("consistencyPercentAvg", consistencyPercentAvg));
        ops.add(set("avgMessagesPerDay", avgMessagesPerDay));
        ops.add(set("avgVoiceMinutesPerDay", avgVoiceMinutesPerDay));

        if (daily != null) {
            for (Map.Entry<String, Map<String, Long>> e : daily.entrySet()) {
                String key = e.getKey();
                Map<String, Long> v = e.getValue();
                for (Map.Entry<String, Long> f : v.entrySet()) {
                    ops.add(set("dailyBuckets." + key + "." + f.getKey(), f.getValue()));
                }
            }
        }
        if (hourly != null) {
            for (Map.Entry<String, Map<String, Long>> e : hourly.entrySet()) {
                String key = e.getKey();
                Map<String, Long> v = e.getValue();
                for (Map.Entry<String, Long> f : v.entrySet()) {
                    ops.add(set("hourlyBuckets." + key + "." + f.getKey(), f.getValue()));
                }
            }
        }

        // Set hour histogram average
        if (hourHistogramAvg != null) {
            for (Map.Entry<Integer, Integer> entry : hourHistogramAvg.entrySet()) {
                ops.add(set("hourHistogramAvg." + entry.getKey(), entry.getValue()));
            }
        }

        // Set top activities
        if (topActivities != null && !topActivities.isEmpty()) {
            List<Document> topActivitiesDocs = new ArrayList<>();
            for (dev.coolbot.bot.db.objects.GuildAnalytics.ActivitySummary activity : topActivities) {
                Document activityDoc = new Document()
                        .append("activityName", activity.getActivityName())
                        .append("activityType", activity.getActivityType())
                        .append("sessionCount", activity.getSessionCount())
                        .append("totalDurationSeconds", activity.getTotalDurationSeconds())
                        .append("uniqueUsers", activity.getUniqueUsers())
                        .append("avgSessionDuration", activity.getAvgSessionDuration());
                topActivitiesDocs.add(activityDoc);
            }
            ops.add(set("topActivities", topActivitiesDocs));
        }

        try {
            guildColl().updateOne(eq("snowflakeID", guildId), combine(ops), new UpdateOptions().upsert(true));
        } catch (Exception e) {
            Log.error("Failed to upsert guild analytics for " + guildId + ": " + e.getMessage(), e);
        }
    }

    // Maintenance helpers
    public static void unsetOldBuckets(String snowflakeID, java.util.List<String> dailyFields, java.util.List<String> hourlyFields) {
        java.util.List<Bson> ops = new java.util.ArrayList<>();
        if (dailyFields != null) {
            for (String f : dailyFields) {
                ops.add(unset("dailyBuckets." + f));
            }
        }
        if (hourlyFields != null) {
            for (String f : hourlyFields) {
                ops.add(unset("hourlyBuckets." + f));
            }
        }
        if (ops.isEmpty()) return;
        try {
            userColl().updateOne(eq("snowflakeID", snowflakeID), combine(ops));
        } catch (Exception e) {
            Log.error("Failed to unset old buckets for " + snowflakeID + ": " + e.getMessage(), e);
        }
    }

    /**
     * Removes old buckets from guild analytics documents.
     * Similar to unsetOldBuckets but for guild analytics collection.
     */
    public static void unsetOldGuildBuckets(String guildId, java.util.List<String> dailyFields, java.util.List<String> hourlyFields) {
        java.util.List<Bson> ops = new java.util.ArrayList<>();
        if (dailyFields != null) {
            for (String f : dailyFields) {
                ops.add(unset("dailyBuckets." + f));
            }
        }
        if (hourlyFields != null) {
            for (String f : hourlyFields) {
                ops.add(unset("hourlyBuckets." + f));
            }
        }
        if (ops.isEmpty()) return;
        try {
            guildColl().updateOne(eq("snowflakeID", guildId), combine(ops));
        } catch (Exception e) {
            Log.error("Failed to unset old guild buckets for " + guildId + ": " + e.getMessage(), e);
        }
    }

    public static void appendScoreHistory(String snowflakeID, String dateIso, double score, String guildId) {
        try {
            // Get config for score history retention
            dev.coolbot.bot.services.analytics.AnalyticsConfigService configService = new dev.coolbot.bot.services.analytics.AnalyticsConfigService();
            dev.coolbot.bot.db.objects.AnalyticsConfig cfg = configService.get(guildId);
            int scoreHistoryDays = cfg != null ? cfg.getScoreHistoryDays() : 30;
            
            Document entry = new Document("date", dateIso).append("score", score);
            userColl().updateOne(eq("snowflakeID", snowflakeID), pushEach("scoreHistory30d", java.util.List.of(entry), new com.mongodb.client.model.PushOptions().slice(-scoreHistoryDays)));
        } catch (Exception e) {
            Log.error("Failed to append score history for " + snowflakeID + ": " + e.getMessage(), e);
        }
    }

    public static void purgeOldEvents(String snowflakeID, String cutoffIso) {
        try {
            userColl().updateOne(eq("snowflakeID", snowflakeID), pull("eventsRecent", new Document("timestamp", new Document("$lt", cutoffIso))));
        } catch (Exception e) {
            Log.error("Failed to purge old events for " + snowflakeID + ": " + e.getMessage(), e);
        }
    }

    public static void purgeOldActivitySessions(String snowflakeID, String cutoffIso) {
        try {
            // Check if the field exists and is an array before trying to use $pull
            org.bson.Document user = userColl().find(eq("snowflakeID", snowflakeID)).first();
            if (user != null) {
                Object activitySessionsField = user.get("activitySessionsRecent");
                // Only use $pull if the field is an array (List)
                if (activitySessionsField instanceof java.util.List) {
                    userColl().updateOne(eq("snowflakeID", snowflakeID), pull("activitySessionsRecent", new Document("startTime", new Document("$lt", cutoffIso))));
                } else if (activitySessionsField != null) {
                    // Field exists but is not an array - reset it to an empty array
                    Log.debug("activitySessionsRecent field exists but is not an array for " + snowflakeID + ", resetting to empty array");
                    userColl().updateOne(eq("snowflakeID", snowflakeID), set("activitySessionsRecent", new java.util.ArrayList<>()));
                }
                // If field is null or missing, nothing to clean up
            }
        } catch (Exception e) {
            Log.error("Failed to purge old activity sessions for " + snowflakeID + ": " + e.getMessage(), e);
        }
    }

    public static void cleanupOldActivitySessions() {
        try {
            // Use default retention (7 days) for cleanup - per-guild config would require iterating all guilds
            // This is a fallback cleanup, primary cleanup happens in cache with per-guild config
            String cutoffIso = Instant.now().minus(7, ChronoUnit.DAYS).toString();

            // Get all user analytics documents
            com.mongodb.client.FindIterable<org.bson.Document> users = userColl().find();
            int usersProcessed = 0;
            int sessionsRemoved = 0;

            for (org.bson.Document user : users) {
                String snowflakeID = user.getString("snowflakeID");
                if (snowflakeID != null) {
                    try {
                        // Count sessions before cleanup - activitySessionsRecent is stored as a List
                        java.util.List<?> activitySessions = user.getList("activitySessionsRecent", org.bson.Document.class);
                        int beforeCount = activitySessions != null ? activitySessions.size() : 0;

                        // Purge old sessions
                        purgeOldActivitySessions(snowflakeID, cutoffIso);

                        // Count sessions after cleanup
                        org.bson.Document updatedUser = userColl().find(eq("snowflakeID", snowflakeID)).first();
                        if (updatedUser != null) {
                            java.util.List<?> updatedActivitySessions = updatedUser.getList("activitySessionsRecent", org.bson.Document.class);
                            int afterCount = updatedActivitySessions != null ? updatedActivitySessions.size() : 0;
                            sessionsRemoved += (beforeCount - afterCount);
                        }

                        usersProcessed++;
                    } catch (Exception e) {
                        // Skip users with malformed data and continue processing
                        Log.error("Error processing activity sessions for " + snowflakeID + ": " + e.getMessage(), e);
                    }
                }
            }

            Log.info("Activity sessions cleanup completed: processed " + usersProcessed + " users, removed " + sessionsRemoved + " old sessions");

            // Track cleanup metrics
            try {
                dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.cleanup.activity_sessions",
                        java.util.Map.of("users_processed", String.valueOf(usersProcessed), "sessions_removed", String.valueOf(sessionsRemoved)));
            } catch (Exception ignored) {
            }
        } catch (Exception e) {
            Log.error("Error during activity sessions cleanup: " + e.getMessage(), e);
        }
    }

    /**
     * Cleans up old buckets from guild analytics documents.
     * Removes daily and hourly buckets older than 30 days.
     * 
     * SAFETY: This method is designed to be safe for production:
     * - Only removes buckets older than 30 days (same as user cleanup)
     * - Uses unset operations that won't break document structure
     * - Includes comprehensive error handling
     * - Logs all operations for monitoring
     * - Guild aggregation will recreate buckets as needed
     */
    public static void cleanupOldGuildBuckets() {
        try {
            java.time.ZonedDateTime now = java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC);
            // Use default retention (365 days) for cleanup - per-guild config would require iterating all guilds
            // This is a fallback cleanup, primary cleanup happens in cache with per-guild config
            int defaultRetentionDays = 365;
            String cutoffDayStr = now.minusDays(defaultRetentionDays).toLocalDate().toString(); // Format: yyyy-MM-dd
            String cutoffHourStr = now.minusDays(defaultRetentionDays).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH'Z'"));
            
            Log.info("Starting guild buckets cleanup - cutoff day: " + cutoffDayStr + ", cutoff hour: " + cutoffHourStr);
            
            // Get all guild analytics documents
            com.mongodb.client.FindIterable<org.bson.Document> guilds = guildColl().find();
            int guildsProcessed = 0;
            int bucketsRemoved = 0;
            int errorsEncountered = 0;
            
            for (org.bson.Document guild : guilds) {
                String guildId = guild.getString("snowflakeID");
                if (guildId == null) {
                    Log.warn("Guild document missing snowflakeID, skipping");
                    continue;
                }
                
                try {
                    java.util.List<String> delDays = new java.util.ArrayList<>();
                    java.util.List<String> delHours = new java.util.ArrayList<>();
                    
                    // Process daily buckets - remove old ones
                    org.bson.Document daily = guild.get("dailyBuckets", org.bson.Document.class);
                    if (daily != null) {
                        for (String k : daily.keySet()) {
                            if (k.compareTo(cutoffDayStr) < 0) {
                                delDays.add(k);
                                bucketsRemoved++;
                            }
                        }
                    }
                    
                    // Process hourly buckets - remove old ones
                    org.bson.Document hourly = guild.get("hourlyBuckets", org.bson.Document.class);
                    if (hourly != null) {
                        for (String k : hourly.keySet()) {
                            // keys like yyyy-MM-ddTHHZ, compare lexicographically against cutoffHour
                            if (k.compareTo(cutoffHourStr) < 0) {
                                delHours.add(k);
                                bucketsRemoved++;
                            }
                        }
                    }
                    
                    // Remove old buckets (only if there are any to remove)
                    if (!delDays.isEmpty() || !delHours.isEmpty()) {
                        Log.debug("Removing " + delDays.size() + " daily buckets and " + delHours.size() + " hourly buckets for guild " + guildId);
                        unsetOldGuildBuckets(guildId, delDays, delHours);
                    }
                    
                    guildsProcessed++;
                } catch (Exception e) {
                    Log.error("Error processing guild " + guildId + " during cleanup: " + e.getMessage(), e);
                    errorsEncountered++;
                    // Continue with next guild instead of failing entire cleanup
                }
            }
            
            Log.info("Guild buckets cleanup completed: processed " + guildsProcessed + " guilds, removed " + bucketsRemoved + " old buckets, errors: " + errorsEncountered);
            
            // Track cleanup metrics
            try {
                dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.cleanup.guild_buckets", 
                    java.util.Map.of(
                        "guilds_processed", String.valueOf(guildsProcessed), 
                        "buckets_removed", String.valueOf(bucketsRemoved),
                        "errors_encountered", String.valueOf(errorsEncountered)
                    ));
            } catch (Exception ignored) {
                Log.warn("Failed to track guild buckets cleanup metrics");
            }
        } catch (Exception e) {
            Log.error("Critical error during guild buckets cleanup: " + e.getMessage(), e);
            // Don't rethrow - this is a background task and shouldn't crash the bot
        }
    }

    /**
     * Creates missing buckets only, using setOnInsert to never overwrite existing data.
     * This is safe to run on existing documents as it will only create missing buckets.
     */
    public static void createMissingBucketsOnly(String snowflakeID, String userId, String guildId,
                                                String nowIso, Map<String, BucketDelta> dayIncs,
                                                Map<String, BucketDelta> hourIncs) {
        try {
            // Get existing document
            Document existingDoc = findUser(snowflakeID);

            // Get existing buckets or create empty ones
            Document existingDailyBuckets = (existingDoc != null && existingDoc.get("dailyBuckets") != null) ?
                    existingDoc.get("dailyBuckets", Document.class) : new Document();
            Document existingHourlyBuckets = (existingDoc != null && existingDoc.get("hourlyBuckets") != null) ?
                    existingDoc.get("hourlyBuckets", Document.class) : new Document();

            // Create new bucket structures
            Document newDailyBuckets = new Document(existingDailyBuckets);
            Document newHourlyBuckets = new Document(existingHourlyBuckets);

            // Add missing daily buckets
            if (dayIncs != null && !dayIncs.isEmpty()) {
                for (String dayKey : dayIncs.keySet()) {
                    if (!newDailyBuckets.containsKey(dayKey)) {
                        newDailyBuckets.append(dayKey, new Document()
                                .append("basic", 0L)
                                .append("msg", 0L)
                                .append("rich", 0L)
                                .append("reactions", 0L)
                                .append("voiceSeconds", 0L)
                                .append("rosterVoiceSeconds", 0L)
                                .append("voiceDeafMutedSeconds", 0L)
                                .append("voiceAloneSeconds", 0L)
                                .append("rosterVoiceDeafMutedSeconds", 0L)
                                .append("rosterVoiceAloneSeconds", 0L)
                        );
                    }
                }
            }

            // Add missing hourly buckets
            if (hourIncs != null && !hourIncs.isEmpty()) {
                for (String hourKey : hourIncs.keySet()) {
                    if (!newHourlyBuckets.containsKey(hourKey)) {
                        newHourlyBuckets.append(hourKey, new Document()
                                .append("basic", 0L)
                                .append("msg", 0L)
                                .append("rich", 0L)
                                .append("reactions", 0L)
                                .append("voiceSeconds", 0L)
                                .append("rosterVoiceSeconds", 0L)
                                .append("voiceDeafMutedSeconds", 0L)
                                .append("voiceAloneSeconds", 0L)
                                .append("rosterVoiceDeafMutedSeconds", 0L)
                                .append("rosterVoiceAloneSeconds", 0L)
                        );
                    }
                }
            }

            // Update document with complete bucket structures
            Document filter = new Document("snowflakeID", snowflakeID);
            Document update = new Document("$set", new Document()
                    .append("dailyBuckets", newDailyBuckets)
                    .append("hourlyBuckets", newHourlyBuckets)
                    .append("lastUpdated", nowIso)
            );

            // If document doesn't exist, create it with all fields
            if (existingDoc == null) {
                update.append("userId", userId)
                        .append("guildId", guildId)
                        .append("eventsRecent", new ArrayList<>())
                        .append("activitySessionsRecent", new ArrayList<>())
                        .append("hourHistogram", new ArrayList<>(java.util.Collections.nCopies(24, 0)))
                        .append("mostActiveHour", 0)
                        .append("avgMessagesPerDay", 0.0)
                        .append("avgVoiceMinutesPerDay", 0.0)
                        .append("consistencyPercent", 0.0)
                        .append("engagementScore", 0.0)
                        .append("scoreHistory30d", new ArrayList<>());
            }

            userColl().updateOne(filter, update, new UpdateOptions().upsert(true));

            int dailyAdded = dayIncs != null ? dayIncs.size() : 0;
            int hourlyAdded = hourIncs != null ? hourIncs.size() : 0;
            Log.debug("Created missing buckets for user " + userId + " in guild " + guildId +
                    " (daily: " + dailyAdded + ", hourly: " + hourlyAdded + ")");

        } catch (Exception e) {
            Log.error("Failed to create missing buckets for user " + userId + " in guild " + guildId + ": " + e.getMessage(), e);
            throw e;
        }
    }

    /**
     * Updates the eventsRecent array for a user, removing old events.
     */
    public static void updateUserEvents(String snowflakeID, List<Document> filteredEvents, String nowIso) {
        try {
            userColl().updateOne(
                    eq("snowflakeID", snowflakeID),
                    com.mongodb.client.model.Updates.combine(
                            set("eventsRecent", filteredEvents),
                            set("lastUpdated", nowIso)
                    )
            );
        } catch (Exception e) {
            Log.error("Failed to update events for user " + snowflakeID + ": " + e.getMessage(), e);
            throw e;
        }
    }

    /**
     * Helper method to safely get a double value from a Document, handling both Long and Double types.
     */
    private static long getBucketLong(Document doc, String key) {
        Number n = doc.get(key, Number.class);
        return n == null ? 0L : n.longValue();
    }

    private static UserAnalytics.BucketCounts bucketCountsFromDocument(Document d) {
        if (d == null) {
            return null;
        }
        UserAnalytics.BucketCounts c = new UserAnalytics.BucketCounts();
        c.setVoiceSeconds(getBucketLong(d, "voiceSeconds"));
        c.setRosterVoiceSeconds(getBucketLong(d, "rosterVoiceSeconds"));
        c.setVoiceDeafMutedSeconds(getBucketLong(d, "voiceDeafMutedSeconds"));
        c.setVoiceAloneSeconds(getBucketLong(d, "voiceAloneSeconds"));
        c.setRosterVoiceDeafMutedSeconds(getBucketLong(d, "rosterVoiceDeafMutedSeconds"));
        c.setRosterVoiceAloneSeconds(getBucketLong(d, "rosterVoiceAloneSeconds"));
        return c;
    }

    private static double getDoubleValue(Document doc, String key) {
        Object value = doc.get(key);
        if (value == null) {
            return 0.0;
        }
        if (value instanceof Double) {
            return (Double) value;
        }
        if (value instanceof Long) {
            return ((Long) value).doubleValue();
        }
        if (value instanceof Integer) {
            return ((Integer) value).doubleValue();
        }
        if (value instanceof Number) {
            return ((Number) value).doubleValue();
        }
        return 0.0;
    }

    /**
     * Calculates and updates the engagement score for a user based on their activity data.
     */
    public static void calculateEngagementScore(String snowflakeID, Instant now) {
        try {
            Document userDoc = findUser(snowflakeID);
            if (userDoc == null) {
                return; // No document to calculate score for
            }

            // Extract guildId from snowflakeID (format: userId:guildId)
            String guildId = snowflakeID.contains(":") ? snowflakeID.split(":", 2)[1] : null;
            if (guildId == null) {
                return; // Invalid snowflakeID format
            }

            // Get analytics configuration for this guild
            AnalyticsConfigService configService = new AnalyticsConfigService();
            AnalyticsConfig cfg = configService.get(guildId);
            int retentionWindowDays = cfg != null ? cfg.getRetentionWindowDays() : 30;
            
            // Get daily buckets for the configured retention window
            Document dailyBuckets = userDoc.get("dailyBuckets", Document.class);
            if (dailyBuckets == null || dailyBuckets.isEmpty()) {
                return; // No data to calculate score from
            }

            // Calculate basic engagement metrics
            double totalBasic = 0.0;
            double totalMessages = 0.0;
            double totalRich = 0.0;
            double totalReactions = 0.0;
            AnalyticsCalculator.VoiceScoreTotals voiceTotals = new AnalyticsCalculator.VoiceScoreTotals();
            double totalConnectedVoiceSeconds = 0.0;

            LocalDate cutoffDate = ZonedDateTime.ofInstant(now, ZoneOffset.UTC).toLocalDate().minusDays(retentionWindowDays);
            LocalDate today = ZonedDateTime.ofInstant(now, ZoneOffset.UTC).toLocalDate();

            for (LocalDate date = cutoffDate; !date.isAfter(today); date = date.plusDays(1)) {
                String dayKey = date.toString();
                Document dayBucket = dailyBuckets.get(dayKey, Document.class);

                if (dayBucket != null) {
                    totalBasic += getDoubleValue(dayBucket, "basic");
                    totalMessages += getDoubleValue(dayBucket, "msg");
                    totalRich += getDoubleValue(dayBucket, "rich");
                    totalReactions += getDoubleValue(dayBucket, "reactions");
                }
            }

            Document hourlyBuckets = userDoc.get("hourlyBuckets", Document.class);
            if (hourlyBuckets != null && !hourlyBuckets.isEmpty()) {
                for (String hourKey : hourlyBuckets.keySet()) {
                    try {
                        java.time.ZonedDateTime h = java.time.ZonedDateTime.parse(hourKey.replace("Z", ":00Z"));
                        if (h.toLocalDate().isBefore(cutoffDate)) {
                            continue;
                        }
                        Document hb = hourlyBuckets.get(hourKey, Document.class);
                        UserAnalytics.BucketCounts bc = bucketCountsFromDocument(hb);
                        if (bc == null) {
                            continue;
                        }
                        AnalyticsCalculator.accumulateVoiceTotalsForScore(bc, voiceTotals);
                        totalConnectedVoiceSeconds += bc.getTotalStandardVoiceSeconds() + bc.getTotalRosterVoiceSeconds();
                    } catch (Exception ignored) {
                        // skip malformed hour keys
                    }
                }
            } else {
                for (LocalDate date = cutoffDate; !date.isAfter(today); date = date.plusDays(1)) {
                    String dayKey = date.toString();
                    Document dayBucket = dailyBuckets.get(dayKey, Document.class);
                    if (dayBucket != null) {
                        UserAnalytics.BucketCounts bc = bucketCountsFromDocument(dayBucket);
                        AnalyticsCalculator.accumulateVoiceTotalsForScore(bc, voiceTotals);
                        totalConnectedVoiceSeconds += bc.getTotalStandardVoiceSeconds() + bc.getTotalRosterVoiceSeconds();
                    }
                }
            }

            // Calculate derived metrics
            double totalAllMessages = totalBasic + totalMessages + totalRich;
            double avgMessagesPerDay = totalAllMessages / retentionWindowDays;
            double avgVoiceMinutesPerDay = (totalConnectedVoiceSeconds / 60.0) / retentionWindowDays;
            double consistencyPercent = 0.0; // No longer calculating this

            // Calculate total points using the configured weights
            double totalPoints = AnalyticsCalculator.computeEngagementScoreRaw(
                    cfg,
                    (long) totalBasic,
                    (long) totalMessages,
                    (long) totalRich,
                    (long) totalReactions,
                    voiceTotals,
                    consistencyPercent,
                    0.0,
                    null,
                    null
            );
            
            // Add roster bonus points to engagement score
            double rosterBonusPoints = getDoubleValue(userDoc, "rosterBonusPoints");
            if (rosterBonusPoints > 0) {
                totalPoints += rosterBonusPoints;
            }

            // Update the document with calculated metrics
            userColl().updateOne(
                    eq("snowflakeID", snowflakeID),
                    com.mongodb.client.model.Updates.combine(
                            set("avgMessagesPerDay", avgMessagesPerDay),
                            set("avgVoiceMinutesPerDay", avgVoiceMinutesPerDay),
                            set("consistencyPercent", consistencyPercent),
                            set("engagementScore", totalPoints),
                            set("lastUpdated", now.toString())
                    )
            );

        } catch (Exception e) {
            Log.error("Failed to calculate engagement score for " + snowflakeID + ": " + e.getMessage(), e);
            throw e;
        }
    }

    /**
     * Cleans up user analytics objects for users who are no longer members of their guild.
     * This runs periodically to remove stale analytics data.
     */
    public static void cleanupOrphanedUserAnalytics() {
        try {
            Log.info("Starting orphaned user analytics cleanup");
            
            int guildsProcessed = 0;
            int usersDeleted = 0;
            int cacheEntriesRemoved = 0;
            int errorsEncountered = 0;
            
            // Iterate through all guilds
            for (net.dv8tion.jda.api.entities.Guild guild : Bot.jda.getGuilds()) {
                try {
                    String guildId = guild.getId();
                    
                    // Get all current guild member IDs
                    java.util.Set<String> currentMemberIds = new java.util.HashSet<>();
                    for (net.dv8tion.jda.api.entities.Member member : guild.getMembers()) {
                        currentMemberIds.add(member.getId());
                    }
                    
                    // Get all user analytics for this guild from database
                    com.mongodb.client.FindIterable<org.bson.Document> userDocs = userColl()
                        .find(eq("guildId", guildId));
                    
                    // Check each analytics document to see if the user is still a member
                    for (org.bson.Document userDoc : userDocs) {
                        try {
                            String snowflakeID = userDoc.getString("snowflakeID");
                            String userId = userDoc.getString("userId");
                            
                            if (snowflakeID == null || userId == null) {
                                Log.warn("User analytics document missing ID fields, skipping");
                                continue;
                            }
                            
                            // Check if user is still a guild member
                            if (!currentMemberIds.contains(userId)) {
                                // User is no longer a member - delete analytics
                                // Acquire lock before removing from cache to avoid race conditions
                                java.util.concurrent.locks.Lock lock = dev.coolbot.bot.managers.GuildManager.getAnalyticsLock(snowflakeID);
                                lock.lock();
                                try {
                                    // Remove from database
                                    userColl().deleteOne(eq("snowflakeID", snowflakeID));
                                    usersDeleted++;
                                    
                                    // Also remove from cache if it exists
                                    dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
                                    if (guildManager != null) {
                                        guildManager.userAnalyticsCache.remove(snowflakeID);
                                        cacheEntriesRemoved++;
                                    }
                                } finally {
                                    lock.unlock();
                                }
                                
                                Log.debug("Deleted orphaned analytics for user " + userId + " in guild " + guildId);
                            }
                        } catch (Exception e) {
                            errorsEncountered++;
                            Log.warn("Error processing user analytics document: " + e.getMessage());
                        }
                    }
                    
                    guildsProcessed++;
                    
                } catch (Exception e) {
                    errorsEncountered++;
                    Log.warn("Error processing guild " + guild.getName() + ": " + e.getMessage());
                }
            }
            
            // Track metrics
            dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.orphaned_cleanup",
                java.util.Map.of("guilds_processed", String.valueOf(guildsProcessed),
                    "users_deleted", String.valueOf(usersDeleted),
                    "cache_removed", String.valueOf(cacheEntriesRemoved)));
            
            Log.info("Orphaned user analytics cleanup completed: processed " + guildsProcessed +
                    " guilds, deleted " + usersDeleted + " orphaned user analytics, removed " +
                    cacheEntriesRemoved + " cache entries, errors: " + errorsEncountered);
                    
        } catch (Exception e) {
            Log.error("Orphaned user analytics cleanup failed: " + e.getMessage(), e);
            // Track failure metrics
            try {
                dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.orphaned_cleanup_failed", java.util.Map.of());
            } catch (Exception ignored) {}
        }
    }

    public static void ensureIndexes() {
        try {
            // User analytics indexes
            userColl().createIndex(Indexes.ascending("snowflakeID"));
            userColl().createIndex(Indexes.ascending("guildId", "lastUpdated"));
            userColl().createIndex(Indexes.descending("guildId", "engagementScore")); // For top users sorting
            userColl().createIndex(Indexes.descending("engagementScore")); // Single field index for sorting
            userColl().createIndex(Indexes.descending("guildId", "avgMessagesPerDay")); // For messages sorting
            userColl().createIndex(Indexes.descending("guildId", "avgVoiceMinutesPerDay")); // For voice sorting
            userColl().createIndex(Indexes.descending("guildId", "consistencyPercent")); // For consistency sorting

            // Guild analytics indexes
            guildColl().createIndex(Indexes.ascending("snowflakeID"));

            // Message retention cleanup and per-guild/time queries on guildmessages
            Bot.database.getCollection("guildmessages").createIndex(Indexes.ascending("guildID", "timeCreated"));

            Log.info("Analytics indexes created successfully");
        } catch (Exception e) {
            Log.warn("Failed to ensure analytics indexes: " + e.getMessage());
        }
    }

    private static boolean isVoiceDeltaEmpty(BucketDelta d) {
        return d.voiceSeconds == 0 && d.rosterVoiceSeconds == 0
                && d.voiceDeafMutedSeconds == 0 && d.voiceAloneSeconds == 0
                && d.rosterVoiceDeafMutedSeconds == 0 && d.rosterVoiceAloneSeconds == 0;
    }

    public static class BucketDelta {
        public long basic;
        public long msg;
        public long rich;
        public long reactions;
        public long voiceSeconds;
        public long rosterVoiceSeconds;
        public long voiceDeafMutedSeconds;
        public long voiceAloneSeconds;
        public long rosterVoiceDeafMutedSeconds;
        public long rosterVoiceAloneSeconds;
    }

    public static class VoiceSessionUpdate {
        public boolean clear;
        public String channelId;
        public String startedAtIso;

        public static VoiceSessionUpdate clear() {
            VoiceSessionUpdate v = new VoiceSessionUpdate();
            v.clear = true;
            return v;
        }

        public static VoiceSessionUpdate set(String channelId, String startedAtIso) {
            VoiceSessionUpdate v = new VoiceSessionUpdate();
            v.clear = false;
            v.channelId = channelId;
            v.startedAtIso = startedAtIso;
            return v;
        }
    }
}


