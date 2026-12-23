package dev.coolbot.bot.services.analytics;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.utils.Log;

import java.util.*;

/**
 * Service for calculating member compatibility scores based on interaction patterns
 * and roster attendance data.
 */
public class MemberCompatibilityService {

    /**
     * Calculates compatibility scores between all user pairs in a guild.
     * Returns a map of userId -> Map<userId, score> where score is 0.0 to 1.0.
     */
    public Map<String, Map<String, Double>> calculateCompatibilityMatrix(String guildId) {
        Map<String, Map<String, Double>> compatibilityMatrix = new HashMap<>();
        
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return compatibilityMatrix;
            }
            
            Set<String> userKeys = guildManager.getUserAnalyticsKeys();
            List<String> userIds = new ArrayList<>();
            for (String key : userKeys) {
                userIds.add(key.split(":")[0]);
            }
            
            // Calculate compatibility for each pair
            for (int i = 0; i < userIds.size(); i++) {
                String userId1 = userIds.get(i);
                Map<String, Double> user1Compatibility = new HashMap<>();
                
                for (int j = i + 1; j < userIds.size(); j++) {
                    String userId2 = userIds.get(j);
                    
                    double score = calculateCompatibilityScore(guildId, userId1, userId2, guildManager);
                    
                    // Store bidirectional (symmetric)
                    user1Compatibility.put(userId2, score);
                    
                    // Also store in reverse direction
                    compatibilityMatrix.computeIfAbsent(userId2, k -> new HashMap<>())
                        .put(userId1, score);
                }
                
                if (!user1Compatibility.isEmpty()) {
                    compatibilityMatrix.put(userId1, user1Compatibility);
                }
            }
            
        } catch (Exception e) {
            Log.error("Failed to calculate compatibility matrix for guild " + guildId + ": " + e.getMessage(), e);
        }
        
        return compatibilityMatrix;
    }

    /**
     * Calculates compatibility score between two users (0.0 to 1.0).
     * Higher score means more compatible.
     */
    private double calculateCompatibilityScore(String guildId, String userId1, String userId2, 
                                               dev.coolbot.bot.managers.GuildManager guildManager) {
        double score = 0.0;
        double totalWeight = 0.0;
        
        try {
            UserAnalytics ua1 = guildManager.getUserAnalytics(userId1);
            UserAnalytics ua2 = guildManager.getUserAnalytics(userId2);
            
            if (ua1 == null || ua2 == null) {
                return 0.0;
            }
            
            // 1. Roster co-attendance (highest weight - most reliable signal)
            double rosterScore = calculateRosterCoAttendance(ua1, ua2);
            score += rosterScore * 0.5; // 50% weight
            totalWeight += 0.5;
            
            // 2. Channel co-occurrence (medium weight)
            double channelScore = calculateChannelCoOccurrence(ua1, ua2);
            score += channelScore * 0.3; // 30% weight
            totalWeight += 0.3;
            
            // 3. Time overlap (active during same hours)
            double timeScore = calculateTimeOverlap(ua1, ua2);
            score += timeScore * 0.2; // 20% weight
            totalWeight += 0.2;
            
            // Normalize by total weight
            if (totalWeight > 0) {
                score = score / totalWeight;
            }
            
        } catch (Exception e) {
            Log.error("Failed to calculate compatibility score between " + userId1 + " and " + userId2 + ": " + e.getMessage(), e);
        }
        
        return Math.min(1.0, Math.max(0.0, score)); // Clamp to 0.0-1.0
    }

    /**
     * Calculates roster co-attendance score (0.0 to 1.0).
     * Based on how often users attend the same rosters.
     */
    private double calculateRosterCoAttendance(UserAnalytics ua1, UserAnalytics ua2) {
        try {
            List<UserAnalytics.RosterSessionEntry> rosters1 = ua1.getAttendedRosters();
            List<UserAnalytics.RosterSessionEntry> rosters2 = ua2.getAttendedRosters();
            
            if (rosters1 == null || rosters1.isEmpty() || rosters2 == null || rosters2.isEmpty()) {
                return 0.0;
            }
            
            // Count how many rosters they attended together
            Set<String> rosters1Ids = new HashSet<>();
            for (UserAnalytics.RosterSessionEntry entry : rosters1) {
                if (entry.getRosterId() != null) {
                    rosters1Ids.add(entry.getRosterId());
                }
            }
            
            int coAttendedCount = 0;
            for (UserAnalytics.RosterSessionEntry entry : rosters2) {
                if (entry.getRosterId() != null && rosters1Ids.contains(entry.getRosterId())) {
                    coAttendedCount++;
                }
            }
            
            // Score based on co-attendance frequency
            // If they attended many rosters together, high score
            // Normalize by the minimum of their total rosters
            int minRosters = Math.min(rosters1.size(), rosters2.size());
            if (minRosters == 0) {
                return 0.0;
            }
            
            // Score increases with co-attendance, but caps at 1.0
            double rawScore = (double) coAttendedCount / minRosters;
            // Apply a scaling factor - attending 3+ rosters together is very compatible
            return Math.min(1.0, rawScore * 2.0);
            
        } catch (Exception e) {
            Log.error("Failed to calculate roster co-attendance: " + e.getMessage(), e);
            return 0.0;
        }
    }

    /**
     * Calculates channel co-occurrence score (0.0 to 1.0).
     * Based on how often users are active in the same channels.
     */
    private double calculateChannelCoOccurrence(UserAnalytics ua1, UserAnalytics ua2) {
        try {
            List<UserAnalytics.EventEntry> events1 = ua1.getEventsRecent();
            List<UserAnalytics.EventEntry> events2 = ua2.getEventsRecent();
            
            if (events1 == null || events1.isEmpty() || events2 == null || events2.isEmpty()) {
                return 0.0;
            }
            
            // Count channels each user is active in
            Map<String, Integer> channels1 = new HashMap<>();
            Map<String, Integer> channels2 = new HashMap<>();
            
            for (UserAnalytics.EventEntry event : events1) {
                String channelId = event.getChannelId();
                if (channelId != null && !"VoiceJoin".equals(event.getType()) && !"VoiceLeave".equals(event.getType())) {
                    channels1.put(channelId, channels1.getOrDefault(channelId, 0) + 1);
                }
            }
            
            for (UserAnalytics.EventEntry event : events2) {
                String channelId = event.getChannelId();
                if (channelId != null && !"VoiceJoin".equals(event.getType()) && !"VoiceLeave".equals(event.getType())) {
                    channels2.put(channelId, channels2.getOrDefault(channelId, 0) + 1);
                }
            }
            
            // Find common channels
            Set<String> commonChannels = new HashSet<>(channels1.keySet());
            commonChannels.retainAll(channels2.keySet());
            
            if (commonChannels.isEmpty()) {
                return 0.0;
            }
            
            // Calculate Jaccard similarity (intersection / union)
            Set<String> allChannels = new HashSet<>(channels1.keySet());
            allChannels.addAll(channels2.keySet());
            
            double jaccard = (double) commonChannels.size() / allChannels.size();
            
            // Also consider activity frequency in common channels
            int totalCommonActivity = 0;
            for (String channelId : commonChannels) {
                totalCommonActivity += channels1.get(channelId) + channels2.get(channelId);
            }
            
            // Normalize by total activity
            int totalActivity1 = channels1.values().stream().mapToInt(Integer::intValue).sum();
            int totalActivity2 = channels2.values().stream().mapToInt(Integer::intValue).sum();
            int totalActivity = totalActivity1 + totalActivity2;
            
            double activityRatio = totalActivity > 0 ? (double) totalCommonActivity / totalActivity : 0.0;
            
            // Combine Jaccard similarity with activity ratio
            return (jaccard * 0.6 + activityRatio * 0.4);
            
        } catch (Exception e) {
            Log.error("Failed to calculate channel co-occurrence: " + e.getMessage(), e);
            return 0.0;
        }
    }

    /**
     * Calculates time overlap score (0.0 to 1.0).
     * Based on how similar their active hours are.
     */
    private double calculateTimeOverlap(UserAnalytics ua1, UserAnalytics ua2) {
        try {
            int[] histogram1 = ua1.getHourHistogram();
            int[] histogram2 = ua2.getHourHistogram();
            
            if (histogram1 == null || histogram1.length != 24 || 
                histogram2 == null || histogram2.length != 24) {
                return 0.0;
            }
            
            // Calculate cosine similarity between hour histograms
            double dotProduct = 0.0;
            double norm1 = 0.0;
            double norm2 = 0.0;
            
            for (int i = 0; i < 24; i++) {
                dotProduct += histogram1[i] * histogram2[i];
                norm1 += histogram1[i] * histogram1[i];
                norm2 += histogram2[i] * histogram2[i];
            }
            
            if (norm1 == 0.0 || norm2 == 0.0) {
                return 0.0;
            }
            
            double cosineSimilarity = dotProduct / (Math.sqrt(norm1) * Math.sqrt(norm2));
            
            return Math.max(0.0, cosineSimilarity);
            
        } catch (Exception e) {
            Log.error("Failed to calculate time overlap: " + e.getMessage(), e);
            return 0.0;
        }
    }

    /**
     * Gets top compatible members for a given user.
     */
    public List<Map<String, Object>> getTopCompatibleMembers(String guildId, String userId, int limit) {
        List<Map<String, Object>> compatible = new ArrayList<>();
        
        try {
            Map<String, Map<String, Double>> matrix = calculateCompatibilityMatrix(guildId);
            Map<String, Double> userCompatibility = matrix.get(userId);
            
            if (userCompatibility == null || userCompatibility.isEmpty()) {
                return compatible;
            }
            
            // Sort by score descending
            List<Map.Entry<String, Double>> sorted = new ArrayList<>(userCompatibility.entrySet());
            sorted.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
            
            // Take top N
            for (int i = 0; i < Math.min(limit, sorted.size()); i++) {
                Map.Entry<String, Double> entry = sorted.get(i);
                Map<String, Object> member = new HashMap<>();
                member.put("userId", entry.getKey());
                member.put("score", entry.getValue());
                compatible.add(member);
            }
            
        } catch (Exception e) {
            Log.error("Failed to get top compatible members for " + userId + ": " + e.getMessage(), e);
        }
        
        return compatible;
    }

    /**
     * Gets compatibility score between two specific users.
     */
    public double getCompatibilityScore(String guildId, String userId1, String userId2) {
        try {
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return 0.0;
            }
            
            return calculateCompatibilityScore(guildId, userId1, userId2, guildManager);
            
        } catch (Exception e) {
            Log.error("Failed to get compatibility score: " + e.getMessage(), e);
            return 0.0;
        }
    }
}
