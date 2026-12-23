package dev.coolbot.bot.api.v2.dto;

import dev.coolbot.bot.db.objects.UserAnalytics;

/**
 * Lightweight DTO for user analytics summaries in V2 API.
 * Used for paginated lists and search results.
 */
public class UserAnalyticsSummaryDTO {
    private String userId;
    private String guildId;
    private String snowflakeID;
    private double engagementScore;
    private double avgMessagesPerDay;
    private double avgVoiceMinutesPerDay;
    private double consistencyPercent;
    private double rosterBonusPoints;
    private String lastUpdated;
    
    public UserAnalyticsSummaryDTO(UserAnalytics ua) {
        this.userId = ua.getUserId();
        this.guildId = ua.getGuildId();
        this.snowflakeID = ua.getSnowflakeID();
        this.engagementScore = ua.getEngagementScore();
        this.avgMessagesPerDay = ua.getAvgMessagesPerDay();
        this.avgVoiceMinutesPerDay = ua.getAvgVoiceMinutesPerDay();
        this.consistencyPercent = ua.getConsistencyPercent();
        this.rosterBonusPoints = ua.getRosterBonusPoints();
        this.lastUpdated = ua.getLastUpdatedIso();
    }
    
    // Getters
    public String getUserId() { return userId; }
    public String getGuildId() { return guildId; }
    public String getSnowflakeID() { return snowflakeID; }
    public double getEngagementScore() { return engagementScore; }
    public double getAvgMessagesPerDay() { return avgMessagesPerDay; }
    public double getAvgVoiceMinutesPerDay() { return avgVoiceMinutesPerDay; }
    public double getConsistencyPercent() { return consistencyPercent; }
    public double getRosterBonusPoints() { return rosterBonusPoints; }
    public String getLastUpdated() { return lastUpdated; }
}













