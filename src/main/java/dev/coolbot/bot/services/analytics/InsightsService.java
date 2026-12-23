package dev.coolbot.bot.services.analytics;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.GuildAnalytics;
import dev.coolbot.bot.db.objects.InsightsReport;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import com.mongodb.client.MongoCollection;
import org.bson.Document;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Service for generating actionable insights and recommendations from analytics data.
 */
public class InsightsService {

    /**
     * Generates comprehensive insights for a guild.
     */
    public Map<String, Object> generateInsights(String guildId) {
        Map<String, Object> insights = new HashMap<>();
        
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return insights;
            }
            
            GuildAnalytics guildAnalytics = guildManager.getGuildAnalytics();
            if (guildAnalytics == null) {
                return insights;
            }
            
            // Generate different types of insights
            insights.put("recommendations", generateRecommendations(guildId, guildAnalytics, guildManager));
            insights.put("anomalies", detectAnomalies(guildId, guildAnalytics, guildManager));
            insights.put("weekOverWeek", calculateWeekOverWeek(guildId, guildAnalytics));
            insights.put("memberHealth", calculateMemberHealth(guildId, guildManager));
            insights.put("rosterInsights", generateRosterInsights(guildId, guildManager));
            
            return insights;
            
        } catch (Exception e) {
            Log.error("Failed to generate insights for guild " + guildId + ": " + e.getMessage(), e);
            return insights;
        }
    }

    /**
     * Generates actionable recommendations.
     */
    private List<Map<String, Object>> generateRecommendations(String guildId, GuildAnalytics guildAnalytics, 
                                                              dev.coolbot.bot.managers.GuildManager guildManager) {
        List<Map<String, Object>> recommendations = new ArrayList<>();
        
        try {
            // Channel optimization recommendations
            if (guildAnalytics.getTopChannels() != null && guildAnalytics.getTopChannels().size() > 0) {
                // Find channels with very low engagement
                for (GuildAnalytics.ChannelStats channel : guildAnalytics.getTopChannels()) {
                    long totalActivity = channel.getMessageCount() + channel.getReactionCount();
                    if (totalActivity < 10 && channel.getUniqueParticipants() < 3) {
                        Map<String, Object> rec = new HashMap<>();
                        rec.put("type", "CHANNEL_OPTIMIZATION");
                        rec.put("priority", "MEDIUM");
                        rec.put("title", "Low Engagement Channel");
                        rec.put("message", String.format("Channel #%s has very low activity (%d messages, %d reactions, %d participants). Consider merging with a similar channel or repurposing.", 
                            channel.getChannelName(), channel.getMessageCount(), channel.getReactionCount(), channel.getUniqueParticipants()));
                        rec.put("channelId", channel.getChannelId());
                        recommendations.add(rec);
                    }
                }
            }
            
            // Peak time recommendations
            if (guildAnalytics.getPeakActivityWindows() != null && !guildAnalytics.getPeakActivityWindows().isEmpty()) {
                GuildAnalytics.PeakActivityWindow peakWindow = guildAnalytics.getPeakActivityWindows().get(0);
                Map<String, Object> rec = new HashMap<>();
                rec.put("type", "TIMING");
                rec.put("priority", "LOW");
                rec.put("title", "Peak Activity Window");
                rec.put("message", String.format("Your server is most active during %s. Consider scheduling rosters and events during this time for maximum participation.", 
                    peakWindow.getWindowLabel()));
                recommendations.add(rec);
            }
            
            // Role engagement insights
            if (guildAnalytics.getRoleStats() != null && !guildAnalytics.getRoleStats().isEmpty()) {
                for (GuildAnalytics.RoleStats role : guildAnalytics.getRoleStats().values()) {
                    if (role.getEngagementRate() > 50.0 && role.getUniqueMembers() > 5) {
                        Map<String, Object> rec = new HashMap<>();
                        rec.put("type", "ROLE_ENGAGEMENT");
                        rec.put("priority", "LOW");
                        rec.put("title", "High Engagement Role");
                        rec.put("message", String.format("Members with role %s show high engagement (%.1f activity per member). Consider promoting this role or using it as a template for other roles.", 
                            role.getRoleName(), role.getEngagementRate()));
                        rec.put("roleId", role.getRoleId());
                        recommendations.add(rec);
                    }
                }
            }
            
            // Churn rate alerts
            if (guildAnalytics.getChurnRate30d() > 20.0) {
                Map<String, Object> rec = new HashMap<>();
                rec.put("type", "CHURN_ALERT");
                rec.put("priority", "HIGH");
                rec.put("title", "High Churn Rate");
                rec.put("message", String.format("Your server has a high churn rate of %.1f%% (leaves vs joins). Consider reviewing your onboarding process or member engagement strategies.", 
                    guildAnalytics.getChurnRate30d()));
                recommendations.add(rec);
            }
            
        } catch (Exception e) {
            Log.error("Failed to generate recommendations: " + e.getMessage(), e);
        }
        
        return recommendations;
    }

    /**
     * Detects anomalies in activity patterns.
     */
    private List<Map<String, Object>> detectAnomalies(String guildId, GuildAnalytics guildAnalytics, 
                                                      dev.coolbot.bot.managers.GuildManager guildManager) {
        List<Map<String, Object>> anomalies = new ArrayList<>();
        
        try {
            // Analyze daily buckets for activity spikes/drops
            if (guildAnalytics.getDailyBuckets() != null && guildAnalytics.getDailyBuckets().size() >= 7) {
                List<Long> dailyTotals = new ArrayList<>();
                List<String> dates = new ArrayList<>();
                
                // Get last 14 days of data
                for (int i = 13; i >= 0; i--) {
                    LocalDate date = LocalDate.now(ZoneOffset.UTC).minusDays(i);
                    String dateStr = date.toString();
                    dates.add(dateStr);
                    
                    GuildAnalytics.BucketCounts bucket = guildAnalytics.getDailyBuckets().get(dateStr);
                    if (bucket != null) {
                        long total = bucket.getBasic() + bucket.getMsg() + bucket.getRich() + bucket.getReactions();
                        dailyTotals.add(total);
                    } else {
                        dailyTotals.add(0L);
                    }
                }
                
                // Calculate mean and standard deviation
                double mean = dailyTotals.stream().mapToLong(Long::longValue).average().orElse(0.0);
                double variance = dailyTotals.stream()
                    .mapToLong(Long::longValue)
                    .mapToDouble(x -> Math.pow(x - mean, 2))
                    .average()
                    .orElse(0.0);
                double stdDev = Math.sqrt(variance);
                
                // Detect anomalies (more than 2 standard deviations from mean)
                for (int i = 0; i < dailyTotals.size(); i++) {
                    long value = dailyTotals.get(i);
                    if (stdDev > 0 && Math.abs(value - mean) > 2 * stdDev) {
                        Map<String, Object> anomaly = new HashMap<>();
                        anomaly.put("type", value > mean ? "ACTIVITY_SPIKE" : "ACTIVITY_DROP");
                        anomaly.put("date", dates.get(i));
                        anomaly.put("value", value);
                        anomaly.put("expected", (long) mean);
                        anomaly.put("severity", Math.abs(value - mean) > 3 * stdDev ? "HIGH" : "MEDIUM");
                        anomaly.put("message", String.format("Unusual activity on %s: %d interactions (expected ~%.0f)", 
                            dates.get(i), value, mean));
                        anomalies.add(anomaly);
                    }
                }
            }
            
            // Join/leave anomalies (potential raids)
            if (guildAnalytics.getJoinEvents() != null && guildAnalytics.getLeaveEvents() != null) {
                Map<String, Integer> joinsByHour = new HashMap<>();
                
                Instant now = Instant.now();
                Instant last24Hours = now.minus(24, ChronoUnit.HOURS);
                
                for (GuildAnalytics.MemberEvent event : guildAnalytics.getJoinEvents()) {
                    try {
                        Instant eventTime = Instant.parse(event.getTimestamp());
                        if (eventTime.isAfter(last24Hours)) {
                            String hourKey = eventTime.truncatedTo(ChronoUnit.HOURS).toString();
                            joinsByHour.put(hourKey, joinsByHour.getOrDefault(hourKey, 0) + 1);
                        }
                    } catch (Exception e) {
                        continue;
                    }
                }
                
                // Detect join spikes (potential raid)
                for (Map.Entry<String, Integer> entry : joinsByHour.entrySet()) {
                    if (entry.getValue() > 10) { // More than 10 joins in an hour
                        Map<String, Object> anomaly = new HashMap<>();
                        anomaly.put("type", "JOIN_SPIKE");
                        anomaly.put("timestamp", entry.getKey());
                        anomaly.put("count", entry.getValue());
                        anomaly.put("severity", entry.getValue() > 20 ? "HIGH" : "MEDIUM");
                        anomaly.put("message", String.format("Unusual join activity: %d members joined in one hour (potential raid)", 
                            entry.getValue()));
                        anomalies.add(anomaly);
                    }
                }
            }
            
        } catch (Exception e) {
            Log.error("Failed to detect anomalies: " + e.getMessage(), e);
        }
        
        return anomalies;
    }

    /**
     * Calculates week-over-week comparisons.
     */
    private Map<String, Object> calculateWeekOverWeek(String guildId, GuildAnalytics guildAnalytics) {
        Map<String, Object> comparison = new HashMap<>();
        
        try {
            if (guildAnalytics.getDailyBuckets() == null || guildAnalytics.getDailyBuckets().isEmpty()) {
                return comparison;
            }
            
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            
            // Current week (last 7 days)
            long currentWeekMessages = 0;
            long currentWeekReactions = 0;
            long currentWeekVoiceMinutes = 0;
            
            // Previous week (days 8-14)
            long previousWeekMessages = 0;
            long previousWeekReactions = 0;
            long previousWeekVoiceMinutes = 0;
            
            for (int i = 0; i < 14; i++) {
                LocalDate date = today.minusDays(i);
                String dateStr = date.toString();
                GuildAnalytics.BucketCounts bucket = guildAnalytics.getDailyBuckets().get(dateStr);
                
                if (bucket != null) {
                    long messages = bucket.getBasic() + bucket.getMsg() + bucket.getRich();
                    long reactions = bucket.getReactions();
                    long voiceMinutes = bucket.getTotalStandardVoiceSeconds() / 60;
                    
                    if (i < 7) {
                        // Current week
                        currentWeekMessages += messages;
                        currentWeekReactions += reactions;
                        currentWeekVoiceMinutes += voiceMinutes;
                    } else {
                        // Previous week
                        previousWeekMessages += messages;
                        previousWeekReactions += reactions;
                        previousWeekVoiceMinutes += voiceMinutes;
                    }
                }
            }
            
            // Calculate changes
            Map<String, Object> messages = new HashMap<>();
            messages.put("current", currentWeekMessages);
            messages.put("previous", previousWeekMessages);
            messages.put("change", previousWeekMessages > 0 ? 
                ((double)(currentWeekMessages - previousWeekMessages) / previousWeekMessages) * 100.0 : 0.0);
            messages.put("trend", currentWeekMessages > previousWeekMessages ? "INCREASING" : 
                currentWeekMessages < previousWeekMessages ? "DECREASING" : "STABLE");
            
            Map<String, Object> reactions = new HashMap<>();
            reactions.put("current", currentWeekReactions);
            reactions.put("previous", previousWeekReactions);
            reactions.put("change", previousWeekReactions > 0 ? 
                ((double)(currentWeekReactions - previousWeekReactions) / previousWeekReactions) * 100.0 : 0.0);
            reactions.put("trend", currentWeekReactions > previousWeekReactions ? "INCREASING" : 
                currentWeekReactions < previousWeekReactions ? "DECREASING" : "STABLE");
            
            Map<String, Object> voice = new HashMap<>();
            voice.put("current", currentWeekVoiceMinutes);
            voice.put("previous", previousWeekVoiceMinutes);
            voice.put("change", previousWeekVoiceMinutes > 0 ? 
                ((double)(currentWeekVoiceMinutes - previousWeekVoiceMinutes) / previousWeekVoiceMinutes) * 100.0 : 0.0);
            voice.put("trend", currentWeekVoiceMinutes > previousWeekVoiceMinutes ? "INCREASING" : 
                currentWeekVoiceMinutes < previousWeekVoiceMinutes ? "DECREASING" : "STABLE");
            
            comparison.put("messages", messages);
            comparison.put("reactions", reactions);
            comparison.put("voice", voice);
            
            // Overall trend
            double totalCurrent = currentWeekMessages + currentWeekReactions + currentWeekVoiceMinutes;
            double totalPrevious = previousWeekMessages + previousWeekReactions + previousWeekVoiceMinutes;
            comparison.put("overallTrend", totalCurrent > totalPrevious ? "INCREASING" : 
                totalCurrent < totalPrevious ? "DECREASING" : "STABLE");
            comparison.put("overallChange", totalPrevious > 0 ? 
                ((totalCurrent - totalPrevious) / totalPrevious) * 100.0 : 0.0);
            
        } catch (Exception e) {
            Log.error("Failed to calculate week-over-week comparison: " + e.getMessage(), e);
        }
        
        return comparison;
    }

    /**
     * Calculates member health scores, focusing on declining engagement.
     */
    private Map<String, Object> calculateMemberHealth(String guildId, dev.coolbot.bot.managers.GuildManager guildManager) {
        Map<String, Object> health = new HashMap<>();
        
        try {
            Set<String> userKeys = guildManager.getUserAnalyticsKeys();
            List<Map<String, Object>> atRiskMembers = new ArrayList<>();
            List<Map<String, Object>> healthyMembers = new ArrayList<>();
            
            Instant now = Instant.now();
            Instant sevenDaysAgo = now.minus(7, ChronoUnit.DAYS);
            Instant fourteenDaysAgo = now.minus(14, ChronoUnit.DAYS);
            
            for (String key : userKeys) {
                UserAnalytics ua = guildManager.getUserAnalytics(key.split(":")[0]);
                if (ua == null) continue;
                
                String userId = ua.getUserId();
                double engagementScore = ua.getEngagementScore();
                double avgMessagesPerDay = ua.getAvgMessagesPerDay();
                
                // Count activity in last 7 days vs previous 7 days (7-14 days ago)
                int recentActivityCount = 0;
                int previousActivityCount = 0;
                
                if (ua.getEventsRecent() != null) {
                    for (UserAnalytics.EventEntry event : ua.getEventsRecent()) {
                        try {
                            Instant eventTime = Instant.parse(event.getTimestamp());
                            if (eventTime.isAfter(fourteenDaysAgo)) {
                                if (eventTime.isAfter(sevenDaysAgo)) {
                                    recentActivityCount++;
                                } else {
                                    previousActivityCount++;
                                }
                            }
                        } catch (Exception e) {
                            continue;
                        }
                    }
                }
                
                // Also check daily buckets for activity comparison
                if (ua.getDailyBuckets() != null) {
                    LocalDate today = LocalDate.now(ZoneOffset.UTC);
                    for (int i = 0; i < 14; i++) {
                        LocalDate date = today.minusDays(i);
                        String dateStr = date.toString();
                        UserAnalytics.BucketCounts bucket = ua.getDailyBuckets().get(dateStr);
                        if (bucket != null) {
                            long activity = bucket.getBasic() + bucket.getMsg() + bucket.getRich() + bucket.getReactions();
                            if (i < 7) {
                                recentActivityCount += activity;
                            } else if (i < 14) {
                                previousActivityCount += activity;
                            }
                        }
                    }
                }
                
                Map<String, Object> memberInfo = new HashMap<>();
                memberInfo.put("userId", userId);
                memberInfo.put("engagementScore", engagementScore);
                memberInfo.put("avgMessagesPerDay", avgMessagesPerDay);
                memberInfo.put("recentActivityCount", recentActivityCount);
                memberInfo.put("previousActivityCount", previousActivityCount);
                
                // Calculate decline percentage
                double declinePercent = 0.0;
                if (previousActivityCount > 0) {
                    declinePercent = ((double)(previousActivityCount - recentActivityCount) / previousActivityCount) * 100.0;
                } else if (recentActivityCount == 0 && previousActivityCount == 0) {
                    // No activity in either period - not declining, just inactive
                    declinePercent = 0.0;
                }
                
                memberInfo.put("declinePercent", declinePercent);
                
                // At risk if:
                // 1. Had previous activity (was engaged) AND
                // 2. Recent activity declined significantly (>50% drop) OR
                // 3. Recent activity is zero but previous was > 0 (complete drop-off)
                boolean isDeclining = false;
                if (previousActivityCount > 0) {
                    if (declinePercent > 50.0 || (recentActivityCount == 0 && previousActivityCount > 5)) {
                        isDeclining = true;
                    }
                }
                
                if (isDeclining) {
                    memberInfo.put("riskLevel", declinePercent > 75.0 ? "HIGH" : "MEDIUM");
                    atRiskMembers.add(memberInfo);
                } else if (engagementScore > 50.0 && recentActivityCount > 0) {
                    memberInfo.put("riskLevel", "LOW");
                    healthyMembers.add(memberInfo);
                }
            }
            
            // Sort at-risk members by decline percentage (highest first)
            atRiskMembers.sort((a, b) -> {
                Double declineA = (Double) a.get("declinePercent");
                Double declineB = (Double) b.get("declinePercent");
                return Double.compare(declineB != null ? declineB : 0.0, declineA != null ? declineA : 0.0);
            });
            
            health.put("atRiskCount", atRiskMembers.size());
            health.put("healthyCount", healthyMembers.size());
            health.put("atRiskMembers", atRiskMembers.subList(0, Math.min(10, atRiskMembers.size())));
            health.put("totalMembers", userKeys.size());
            
        } catch (Exception e) {
            Log.error("Failed to calculate member health: " + e.getMessage(), e);
        }
        
        return health;
    }

    /**
     * Generates roster-related insights.
     */
    private Map<String, Object> generateRosterInsights(String guildId, dev.coolbot.bot.managers.GuildManager guildManager) {
        Map<String, Object> insights = new HashMap<>();
        
        try {
            Set<String> userKeys = guildManager.getUserAnalyticsKeys();
            int membersWithRosters = 0;
            int totalRosterSignups = 0;
            int totalRosterAttendances = 0;
            
            for (String key : userKeys) {
                UserAnalytics ua = guildManager.getUserAnalytics(key.split(":")[0]);
                if (ua == null) continue;
                
                if (ua.getSignedUpRosters() != null && !ua.getSignedUpRosters().isEmpty()) {
                    membersWithRosters++;
                    totalRosterSignups += ua.getSignedUpRosters().size();
                }
                
                if (ua.getAttendedRosters() != null && !ua.getAttendedRosters().isEmpty()) {
                    totalRosterAttendances += ua.getAttendedRosters().size();
                }
            }
            
            insights.put("membersWithRosters", membersWithRosters);
            insights.put("totalSignups", totalRosterSignups);
            insights.put("totalAttendances", totalRosterAttendances);
            insights.put("attendanceRate", totalRosterSignups > 0 ? 
                ((double) totalRosterAttendances / totalRosterSignups) * 100.0 : 0.0);
            
        } catch (Exception e) {
            Log.error("Failed to generate roster insights: " + e.getMessage(), e);
        }
        
        return insights;
    }

    /**
     * Generates and stores a weekly insights report.
     */
    public InsightsReport generateWeeklyReport(String guildId) {
        try {
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            LocalDate weekStart = today.minusDays(7);
            LocalDate weekEnd = today.minusDays(1);
            
            InsightsReport report = new InsightsReport(
                guildId,
                "WEEKLY",
                weekStart.toString(),
                weekEnd.toString()
            );
            
            // Generate insights for the period
            Map<String, Object> insights = generateInsights(guildId);
            report.setInsightsData(insights);
            
            // Store in database
            storeReport(report);
            
            return report;
            
        } catch (Exception e) {
            Log.error("Failed to generate weekly report for guild " + guildId + ": " + e.getMessage(), e);
            return null;
        }
    }

    /**
     * Generates and stores a monthly insights report.
     */
    public InsightsReport generateMonthlyReport(String guildId) {
        try {
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            LocalDate monthStart = today.minusMonths(1).withDayOfMonth(1);
            LocalDate monthEnd = today.minusMonths(1).withDayOfMonth(
                today.minusMonths(1).lengthOfMonth()
            );
            
            InsightsReport report = new InsightsReport(
                guildId,
                "MONTHLY",
                monthStart.toString(),
                monthEnd.toString()
            );
            
            // Generate insights for the period
            Map<String, Object> insights = generateInsights(guildId);
            report.setInsightsData(insights);
            
            // Store in database
            storeReport(report);
            
            return report;
            
        } catch (Exception e) {
            Log.error("Failed to generate monthly report for guild " + guildId + ": " + e.getMessage(), e);
            return null;
        }
    }

    /**
     * Stores an insights report in the database.
     */
    private void storeReport(InsightsReport report) {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("insights_reports");
            Document doc = Document.parse(GsonUtils.toJson(report));
            doc.put("lastUpdated", System.currentTimeMillis());
            
            // Upsert based on snowflakeID
            Document existing = collection.find(com.mongodb.client.model.Filters.eq("snowflakeID", report.getSnowflakeID())).first();
            if (existing == null) {
                collection.insertOne(doc);
            } else {
                collection.findOneAndReplace(com.mongodb.client.model.Filters.eq("snowflakeID", report.getSnowflakeID()), doc);
            }
            
        } catch (Exception e) {
            Log.error("Failed to store insights report: " + e.getMessage(), e);
        }
    }

    /**
     * Retrieves all reports for a guild, optionally filtered by type.
     */
    public List<InsightsReport> getReports(String guildId, String reportType) {
        List<InsightsReport> reports = new ArrayList<>();
        
        try {
            com.mongodb.client.FindIterable<org.bson.Document> docs = 
                DBUtils.getAllObjectByColl("insights_reports");
            
            for (org.bson.Document doc : docs) {
                String docGuildId = doc.getString("guildId");
                if (docGuildId == null || !docGuildId.equals(guildId)) {
                    continue;
                }
                
                if (reportType != null) {
                    String docType = doc.getString("reportType");
                    if (docType == null || !docType.equals(reportType)) {
                        continue;
                    }
                }
                
                InsightsReport report = new InsightsReport();
                report.setSnowflakeID(doc.getString("snowflakeID"));
                report.setGuildId(docGuildId);
                report.setReportType(doc.getString("reportType"));
                report.setPeriodStart(doc.getString("periodStart"));
                report.setPeriodEnd(doc.getString("periodEnd"));
                report.setGeneratedAt(doc.getString("generatedAt"));
                report.setStatus(doc.getString("status"));
                
                @SuppressWarnings("unchecked")
                Map<String, Object> insightsData = doc.get("insightsData", Map.class);
                report.setInsightsData(insightsData != null ? insightsData : new HashMap<>());
                
                reports.add(report);
            }
            
            // Sort by generatedAt descending (most recent first)
            reports.sort((a, b) -> {
                if (a.getGeneratedAt() == null) return 1;
                if (b.getGeneratedAt() == null) return -1;
                return b.getGeneratedAt().compareTo(a.getGeneratedAt());
            });
            
        } catch (Exception e) {
            Log.error("Failed to retrieve reports for guild " + guildId + ": " + e.getMessage(), e);
        }
        
        return reports;
    }
}
