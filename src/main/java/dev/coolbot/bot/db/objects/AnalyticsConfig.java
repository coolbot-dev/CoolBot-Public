package dev.coolbot.bot.db.objects;

/**
 * Per-guild analytics configuration stored in collection "analytics_config".
 * Extends DBObject and is keyed by snowflakeID = guildId.
 */
public class AnalyticsConfig extends DBObject {

    private String guildId;
    private String updatedAt; // ISO-8601 UTC

    // Weights for calculating total points
    private double weightBasicMessage = 0.2;
    private double weightMessage = 1.0;
    private double weightRichMessage = 2.0;
    private double weightReactionAdd = 0.3;
    private double weightVoicePerMinute = 0.25;
    private double rosterVoiceMinute = 0.75;
    private double weightVoiceDeafMutedPerMinute = 0.0;
    private double weightVoiceAlonePerMinute = 0.0;
    private double rosterVoiceDeafMutedPerMinute = 0.0;
    private double rosterVoiceAlonePerMinute = 0.0;

    // Retention window settings
    private int retentionRawEventHours = 48;  // How long to keep raw events (for activity sessions)
    private int retentionWindowDays = 30;      // How many days to include in analytics calculations (for engagement score)
    private int hourlyResolutionDays = 60;     // Days to keep hourly buckets before aggregating to daily
    private int dailyResolutionDays = 365;     // Total days to keep daily buckets (full retention window)
    private int activitySessionRetentionDays = 7;  // Days to keep activity sessions
    private int scoreHistoryDays = 30;         // Days of score history to maintain
    
    // Advanced guild metrics history retention
    private int guildMetricsHistoryDays = 90;  // Retention for all new guild metrics history
    private int channelMetricsHistoryDays = 90; // Retention for channel metrics
    private int roleMetricsHistoryDays = 90;   // Retention for role metrics

    // Roster attendance settings
    private double rosterAttendanceBonusPoints = 50.0;      // Flat bonus for attending a roster
    private double rosterAttendanceThresholdPercent = 33.33; // Minimum % of roster duration to qualify for bonus

    /** JSON blob for Pro custom dashboard layout (widgets, positions). */
    private String customDashboardLayoutJson;
    /** When true, post periodic analytics summaries to {@link #scheduledAnalyticsReportChannelId}. */
    private boolean scheduledAnalyticsReportEnabled;
    private String scheduledAnalyticsReportChannelId;
    /** Days between scheduled posts (e.g. 7 = weekly, 30 = monthly). */
    private int scheduledAnalyticsReportIntervalDays = 7;
    /** Epoch millis when the last scheduled report was posted. */
    private long lastScheduledAnalyticsReportAt;

    public AnalyticsConfig(String guildId) {
        super(guildId);
        this.guildId = guildId;
        this.updatedAt = java.time.Instant.now().toString();
        // Validate retention settings
        validateRetentionSettings();
    }
    
    /**
     * Validates retention settings to ensure they are in valid ranges.
     * Enforces: hourlyResolutionDays <= dailyResolutionDays <= 365
     */
    private void validateRetentionSettings() {
        if (hourlyResolutionDays < 1) hourlyResolutionDays = 60;
        if (dailyResolutionDays < 1) dailyResolutionDays = 365;
        if (hourlyResolutionDays > dailyResolutionDays) {
            hourlyResolutionDays = dailyResolutionDays;
        }
        if (dailyResolutionDays > 365) {
            dailyResolutionDays = 365;
        }
        if (activitySessionRetentionDays < 1) activitySessionRetentionDays = 7;
        if (scoreHistoryDays < 1) scoreHistoryDays = 30;
        if (guildMetricsHistoryDays < 1) guildMetricsHistoryDays = 90;
        if (channelMetricsHistoryDays < 1) channelMetricsHistoryDays = 90;
        if (roleMetricsHistoryDays < 1) roleMetricsHistoryDays = 90;
    }
    
    /**
     * Public method to validate and fix defaults for configs loaded from database.
     * This is critical for old configs that may have missing fields (defaulting to 0).
     * Must be called after deserialization from MongoDB.
     */
    public void validateAndFixDefaults() {
        validateRetentionSettings();
    }

    public String getGuildId() { return guildId; }
    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }

    public double getWeightBasicMessage() { return weightBasicMessage; }
    public double getWeightMessage() { return weightMessage; }
    public double getWeightRichMessage() { return weightRichMessage; }
    public double getWeightReactionAdd() { return weightReactionAdd; }
    public double getWeightVoicePerMinute() { return weightVoicePerMinute; }
    public double getRosterVoiceMinute() { return rosterVoiceMinute; }
    public double getWeightVoiceDeafMutedPerMinute() { return weightVoiceDeafMutedPerMinute; }
    public double getWeightVoiceAlonePerMinute() { return weightVoiceAlonePerMinute; }
    public double getRosterVoiceDeafMutedPerMinute() { return rosterVoiceDeafMutedPerMinute; }
    public double getRosterVoiceAlonePerMinute() { return rosterVoiceAlonePerMinute; }

    public void setWeightVoiceDeafMutedPerMinute(double weightVoiceDeafMutedPerMinute) {
        this.weightVoiceDeafMutedPerMinute = weightVoiceDeafMutedPerMinute;
    }
    public void setWeightVoiceAlonePerMinute(double weightVoiceAlonePerMinute) {
        this.weightVoiceAlonePerMinute = weightVoiceAlonePerMinute;
    }
    public void setRosterVoiceDeafMutedPerMinute(double rosterVoiceDeafMutedPerMinute) {
        this.rosterVoiceDeafMutedPerMinute = rosterVoiceDeafMutedPerMinute;
    }
    public void setRosterVoiceAlonePerMinute(double rosterVoiceAlonePerMinute) {
        this.rosterVoiceAlonePerMinute = rosterVoiceAlonePerMinute;
    }

    public int getRetentionRawEventHours() { 
        if (retentionRawEventHours < 1) {
            retentionRawEventHours = 48;
            validateRetentionSettings();
        }
        return retentionRawEventHours; 
    }
    public int getRetentionWindowDays() { 
        if (retentionWindowDays < 1) {
            retentionWindowDays = 30;
            validateRetentionSettings();
        }
        return retentionWindowDays; 
    }
    public int getHourlyResolutionDays() { 
        if (hourlyResolutionDays < 1) {
            hourlyResolutionDays = 60;
            validateRetentionSettings();
        }
        return hourlyResolutionDays; 
    }
    public int getDailyResolutionDays() { 
        if (dailyResolutionDays < 1) {
            dailyResolutionDays = 365;
            validateRetentionSettings();
        }
        return dailyResolutionDays; 
    }
    public int getActivitySessionRetentionDays() { 
        if (activitySessionRetentionDays < 1) {
            activitySessionRetentionDays = 7;
            validateRetentionSettings();
        }
        return activitySessionRetentionDays; 
    }
    public int getScoreHistoryDays() { 
        if (scoreHistoryDays < 1) {
            scoreHistoryDays = 30;
            validateRetentionSettings();
        }
        return scoreHistoryDays; 
    }
    
    public int getGuildMetricsHistoryDays() {
        if (guildMetricsHistoryDays < 1) {
            guildMetricsHistoryDays = 90;
            validateRetentionSettings();
        }
        return guildMetricsHistoryDays;
    }
    
    public int getChannelMetricsHistoryDays() {
        if (channelMetricsHistoryDays < 1) {
            channelMetricsHistoryDays = 90;
            validateRetentionSettings();
        }
        return channelMetricsHistoryDays;
    }
    
    public int getRoleMetricsHistoryDays() {
        if (roleMetricsHistoryDays < 1) {
            roleMetricsHistoryDays = 90;
            validateRetentionSettings();
        }
        return roleMetricsHistoryDays;
    }
    
    /**
     * Returns the effective retention days (dailyResolutionDays).
     * This is the total retention window for analytics data.
     */
    public int getEffectiveRetentionDays() { return dailyResolutionDays; }

    // Setters for configuration updates
    public void setRetentionRawEventHours(int retentionRawEventHours) { 
        this.retentionRawEventHours = retentionRawEventHours; 
        validateRetentionSettings();
    }
    public void setRetentionWindowDays(int retentionWindowDays) { 
        this.retentionWindowDays = retentionWindowDays; 
        validateRetentionSettings();
    }
    public void setHourlyResolutionDays(int hourlyResolutionDays) { 
        this.hourlyResolutionDays = hourlyResolutionDays; 
        validateRetentionSettings();
    }
    public void setDailyResolutionDays(int dailyResolutionDays) { 
        this.dailyResolutionDays = dailyResolutionDays; 
        validateRetentionSettings();
    }
    public void setActivitySessionRetentionDays(int activitySessionRetentionDays) { 
        this.activitySessionRetentionDays = activitySessionRetentionDays; 
        validateRetentionSettings();
    }
    public void setScoreHistoryDays(int scoreHistoryDays) { 
        this.scoreHistoryDays = scoreHistoryDays; 
        validateRetentionSettings();
    }
    
    public void setGuildMetricsHistoryDays(int guildMetricsHistoryDays) {
        this.guildMetricsHistoryDays = guildMetricsHistoryDays;
        validateRetentionSettings();
    }
    
    public void setChannelMetricsHistoryDays(int channelMetricsHistoryDays) {
        this.channelMetricsHistoryDays = channelMetricsHistoryDays;
        validateRetentionSettings();
    }
    
    public void setRoleMetricsHistoryDays(int roleMetricsHistoryDays) {
        this.roleMetricsHistoryDays = roleMetricsHistoryDays;
        validateRetentionSettings();
    }

    public double getRosterAttendanceBonusPoints() { return rosterAttendanceBonusPoints; }
    public double getRosterAttendanceThresholdPercent() { return rosterAttendanceThresholdPercent; }

    public void setRosterAttendanceBonusPoints(double rosterAttendanceBonusPoints) {
        this.rosterAttendanceBonusPoints = rosterAttendanceBonusPoints;
    }

    public void setRosterAttendanceThresholdPercent(double rosterAttendanceThresholdPercent) {
        this.rosterAttendanceThresholdPercent = rosterAttendanceThresholdPercent;
    }

    public void setRosterVoiceMinute(double rosterVoiceMinute) {
        this.rosterVoiceMinute = rosterVoiceMinute;
    }

    public String getCustomDashboardLayoutJson() {
        return customDashboardLayoutJson;
    }

    public void setCustomDashboardLayoutJson(String customDashboardLayoutJson) {
        this.customDashboardLayoutJson = customDashboardLayoutJson;
    }

    public boolean isScheduledAnalyticsReportEnabled() {
        return scheduledAnalyticsReportEnabled;
    }

    public void setScheduledAnalyticsReportEnabled(boolean scheduledAnalyticsReportEnabled) {
        this.scheduledAnalyticsReportEnabled = scheduledAnalyticsReportEnabled;
    }

    public String getScheduledAnalyticsReportChannelId() {
        return scheduledAnalyticsReportChannelId;
    }

    public void setScheduledAnalyticsReportChannelId(String scheduledAnalyticsReportChannelId) {
        this.scheduledAnalyticsReportChannelId = scheduledAnalyticsReportChannelId;
    }

    public int getScheduledAnalyticsReportIntervalDays() {
        return scheduledAnalyticsReportIntervalDays < 1 ? 7 : scheduledAnalyticsReportIntervalDays;
    }

    public void setScheduledAnalyticsReportIntervalDays(int scheduledAnalyticsReportIntervalDays) {
        int v = scheduledAnalyticsReportIntervalDays;
        if (v < 1) {
            v = 7;
        }
        if (v > 90) {
            v = 90;
        }
        this.scheduledAnalyticsReportIntervalDays = v;
    }

    public long getLastScheduledAnalyticsReportAt() {
        return lastScheduledAnalyticsReportAt;
    }

    public void setLastScheduledAnalyticsReportAt(long lastScheduledAnalyticsReportAt) {
        this.lastScheduledAnalyticsReportAt = lastScheduledAnalyticsReportAt;
    }
}


