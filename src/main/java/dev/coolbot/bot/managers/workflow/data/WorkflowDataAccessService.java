package dev.coolbot.bot.managers.workflow.data;

import dev.coolbot.bot.db.objects.GuildAnalytics;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.managers.GuildManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static dev.coolbot.bot.db.dbutils.GuildsUtils.findGuildByID;

/**
 * Service for accessing CoolBot data within workflow templates.
 * Provides access to analytics, config, roster, economy, and other data.
 */
public class WorkflowDataAccessService {
    
    /**
     * Builds analytics context for Liquid templates.
     */
    public Map<String, Object> buildAnalyticsContext(String guildId, String userId, GuildManager guildManager) {
        Map<String, Object> analytics = new HashMap<>();
        
        try {
            Map<String, Object> userAnalytics = new HashMap<>();
            
            // Get user analytics from GuildManager if available
            if (guildManager != null && userId != null) {
                UserAnalytics ua = guildManager.getUserAnalytics(userId);
                if (ua != null) {
                    userAnalytics.put("engagement_score", ua.getEngagementScore());
                    userAnalytics.put("avg_messages_per_day", ua.getAvgMessagesPerDay());
                    userAnalytics.put("avg_voice_minutes_per_day", ua.getAvgVoiceMinutesPerDay());
                    userAnalytics.put("most_active_hour", ua.getMostActiveHour());
                    userAnalytics.put("roster_bonus_points", ua.getRosterBonusPoints());
                    // Add roster lists (for size access)
                    if (ua.getAttendedRosters() != null) {
                        Map<String, Object> attendedRosters = new HashMap<>();
                        attendedRosters.put("size", ua.getAttendedRosters().size());
                        userAnalytics.put("attended_rosters", attendedRosters);
                    }
                    if (ua.getSignedUpRosters() != null) {
                        Map<String, Object> signedUpRosters = new HashMap<>();
                        signedUpRosters.put("size", ua.getSignedUpRosters().size());
                        userAnalytics.put("signed_up_rosters", signedUpRosters);
                    }
                }
            }
            analytics.put("user", userAnalytics);
            
            Map<String, Object> guildSummary = new HashMap<>();
            
            // Get guild analytics from GuildManager if available
            if (guildManager != null) {
                GuildAnalytics ga = guildManager.getGuildAnalytics();
                if (ga != null) {
                    guildSummary.put("active_members_30d", ga.getActiveMembers30d());
                    guildSummary.put("engagement_score_avg", ga.getEngagementScoreAvg());
                    guildSummary.put("avg_messages_per_day", ga.getAvgMessagesPerDay());
                    guildSummary.put("avg_voice_minutes_per_day", ga.getAvgVoiceMinutesPerDay());
                    guildSummary.put("churn_rate_30d", ga.getChurnRate30d());
                    guildSummary.put("total_joins_30d", ga.getTotalJoins30d());
                    guildSummary.put("total_leaves_30d", ga.getTotalLeaves30d());
                }
            }
            analytics.put("guild", guildSummary);
        } catch (Exception e) {
            // Log error but don't fail template rendering
            analytics.put("error", "Failed to load analytics: " + e.getMessage());
        }
        
        return analytics;
    }
    
    /**
     * Builds server config context for Liquid templates.
     */
    public Map<String, Object> buildServerConfigContext(String guildId) {
        Map<String, Object> serverConfig = new HashMap<>();
        
        try {
            GuildConfig config = findGuildByID(guildId);
            if (config != null) {
                // Add commonly accessed config fields
                serverConfig.put("prefix", config.getPrefix());
                // Add more fields as needed based on GuildConfig structure
            }
        } catch (Exception e) {
            serverConfig.put("error", "Failed to load server config: " + e.getMessage());
        }
        
        return serverConfig;
    }
    
    /**
     * Builds roster context for Liquid templates.
     * Returns a map with roster data including all fields listed in the metadata.
     */
    public Map<String, Object> buildRosterContext(String guildId, String rosterId) {
        Map<String, Object> roster = new HashMap<>();
        
        try {
            if (rosterId != null && !rosterId.isEmpty()) {
                // Try active rosters first
                Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
                
                // If not found, try archived rosters
                if (rosterOpt.isEmpty()) {
                    rosterOpt = DBUtils.findArchiveRosterByID(rosterId);
                }
                
                if (rosterOpt.isPresent()) {
                    Roster rosterData = rosterOpt.get();
                    
                    roster.put("id", rosterData.getSnowflakeID());
                    roster.put("name", rosterData.getName());
                    roster.put("description", rosterData.getDescription());
                    roster.put("channel_id", rosterData.getChannelID());
                    
                    // Add start_time (Unix timestamp) - getStartTime() returns long (primitive)
                    roster.put("start_time", rosterData.getStartTime());
                    
                    // Add location (rendezvous) - note: method name is getRondevous() (typo in original class)
                    String rendezvous = rosterData.getRondevous();
                    if (rendezvous != null && !rendezvous.isEmpty()) {
                        roster.put("location", rendezvous);
                    }
                    
                    // Add additional fields
                    roster.put("draft", rosterData.isDraft());
                    roster.put("template", rosterData.isTemplate());
                    roster.put("archived", rosterData.isArchived());
                    roster.put("started", rosterData.isStarted());
                    roster.put("ended", rosterData.isEnded());
                    roster.put("parent_template_id", rosterData.getParentTemplateId());
                    roster.put("created_at", rosterData.getCreatedAt());
                }
            }
        } catch (Exception e) {
            roster.put("error", "Failed to load roster: " + e.getMessage());
        }
        
        return roster;
    }
    
    /**
     * Builds roster arrays (templates, drafts, linked) for Liquid templates.
     * Returns a map with arrays of roster data.
     */
    public Map<String, List<Map<String, Object>>> buildRosterArrays(String guildId) {
        Map<String, List<Map<String, Object>>> arrays = new HashMap<>();
        List<Map<String, Object>> templates = new ArrayList<>();
        List<Map<String, Object>> drafts = new ArrayList<>();
        List<Map<String, Object>> linked = new ArrayList<>();
        
        try {
            // Get all active rosters for the guild
            List<Roster> allRosters = DBUtils.findRostersByServer(guildId);
            
            for (Roster roster : allRosters) {
                Map<String, Object> rosterData = convertRosterToMap(roster);
                
                if (roster.isTemplate()) {
                    templates.add(rosterData);
                }
                
                if (roster.isDraft()) {
                    drafts.add(rosterData);
                }
                
                // Linked rosters are those with a parentTemplateId
                if (roster.getParentTemplateId() != null && !roster.getParentTemplateId().isEmpty()) {
                    linked.add(rosterData);
                }
            }
            
            arrays.put("templates", templates);
            arrays.put("drafts", drafts);
            arrays.put("linked", linked);
        } catch (Exception e) {
            // On error, return empty arrays
            arrays.put("templates", new ArrayList<>());
            arrays.put("drafts", new ArrayList<>());
            arrays.put("linked", new ArrayList<>());
        }
        
        return arrays;
    }
    
    /**
     * Converts a Roster object to a Map for template access.
     */
    private Map<String, Object> convertRosterToMap(Roster roster) {
        Map<String, Object> map = new HashMap<>();
        
        map.put("id", roster.getSnowflakeID());
        map.put("name", roster.getName());
        map.put("description", roster.getDescription());
        map.put("channel_id", roster.getChannelID());
        map.put("start_time", roster.getStartTime());
        
        String rendezvous = roster.getRondevous();
        if (rendezvous != null && !rendezvous.isEmpty()) {
            map.put("location", rendezvous);
        }
        
        map.put("draft", roster.isDraft());
        map.put("template", roster.isTemplate());
        map.put("archived", roster.isArchived());
        map.put("started", roster.isStarted());
        map.put("ended", roster.isEnded());
        map.put("parent_template_id", roster.getParentTemplateId());
        map.put("created_at", roster.getCreatedAt());
        
        return map;
    }
    
    /**
     * Builds economy context for Liquid templates.
     * Note: Economy data is accessed via EconProfile, not UserStorage.
     */
    public Map<String, Object> buildEconomyContext(String guildId, String userId) {
        Map<String, Object> economy = new HashMap<>();
        
        try {
            // Economy data would be accessed via EconProfileUtils.findEconProfileByID(userId)
            // For now, return basic structure - can be enhanced when needed
            Map<String, Object> userEconomy = new HashMap<>();
            userEconomy.put("user_id", userId);
            economy.put("user", userEconomy);
        } catch (Exception e) {
            economy.put("error", "Failed to load economy data: " + e.getMessage());
        }
        
        return economy;
    }
}

