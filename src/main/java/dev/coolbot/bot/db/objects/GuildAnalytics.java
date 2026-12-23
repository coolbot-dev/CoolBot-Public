package dev.coolbot.bot.db.objects;

import java.util.HashMap;
import java.util.Map;

/**
 * Per-guild analytics rollup stored in collection "guild_analytics".
 * Keeps daily and hourly buckets and summary stats. Extends DBObject.
 */
public class GuildAnalytics extends DBObject {

    private String guildId;
    private String lastAggregatedAt; // ISO-8601 UTC

    private int memberCountEvaluated;
    private int activeMembers30d;

    // Buckets: keys are ISO strings (day: yyyy-MM-dd, hour: yyyy-MM-dd'T'HH'Z')
    private Map<String, BucketCounts> dailyBuckets;
    private Map<String, BucketCounts> hourlyBuckets;

    private double engagementScoreAvg; // Average total weighted points
    private double consistencyPercentAvg; // 0..100
    private double avgMessagesPerDay; // Average messages per day across all users
    private double avgVoiceMinutesPerDay; // Average voice minutes per day across all users
    
    // Hour histogram: Map of hour (0-23) to average activity count
    private java.util.Map<Integer, Integer> hourHistogramAvg; // Average activity per hour over last 30 days
    
    // Top activities (last 7 days)
    private java.util.List<ActivitySummary> topActivities;
    
    // Member churn tracking: lists of join/leave events with timestamps
    private java.util.List<MemberEvent> joinEvents; // List of member join events with timestamps
    private java.util.List<MemberEvent> leaveEvents; // List of member leave events with timestamps
    /** Latest join attribution per user (invite + inviter). Retained after the member leaves. */
    private Map<String, MemberEvent> memberJoinAttributionByUserId;
    
    // Member churn metrics (last 30 days) - calculated during aggregation
    private long totalJoins30d; // Total member joins in last 30 days
    private long totalLeaves30d; // Total member leaves in last 30 days
    private double churnRate30d; // Churn rate: leaves / (joins + current members) * 100, or 0 if no activity
    
    // Advanced guild metrics
    private java.util.List<ChannelStats> topChannels; // Top 10 channels by activity
    private java.util.List<ChannelHealthTrend> channelHealthTrends; // Health trends for all channels
    private InteractionDiversityMetrics interactionDiversity; // Current metrics
    private java.util.List<MetricHistoryEntry> interactionDiversityHistory; // Daily snapshots
    private ResponseTimeMetrics responseTimes; // Current metrics
    private java.util.List<MetricHistoryEntry> responseTimeHistory; // Daily snapshots
    private ContentDiversityMetrics contentDiversity; // Current metrics
    private java.util.List<MetricHistoryEntry> contentDiversityHistory; // Daily snapshots
    private ActivityVolatilityMetrics activityVolatility; // Current metrics
    private java.util.List<MetricHistoryEntry> activityVolatilityHistory; // Daily snapshots
    private java.util.List<PeakActivityWindow> peakActivityWindows; // Current top 5 windows
    private java.util.List<MetricHistoryEntry> peakActivityHistory; // Daily snapshots
    private Map<String, RoleStats> roleStats; // roleId -> stats
    private java.util.List<MetricHistoryEntry> roleStatsHistory; // Daily snapshots
    private Map<String, LifecycleStageStats> lifecycleStages; // stage -> stats
    private java.util.List<MetricHistoryEntry> lifecycleHistory; // Daily snapshots

    public GuildAnalytics(String guildId) {
        super(guildId);
        this.guildId = guildId;
        this.lastAggregatedAt = null;
        this.memberCountEvaluated = 0;
        this.activeMembers30d = 0;
        this.dailyBuckets = new HashMap<>();
        this.hourlyBuckets = new HashMap<>();
        this.engagementScoreAvg = 0.0;
        this.hourHistogramAvg = new java.util.HashMap<>();
        this.topActivities = new java.util.ArrayList<>();
        this.joinEvents = new java.util.ArrayList<>();
        this.leaveEvents = new java.util.ArrayList<>();
        this.memberJoinAttributionByUserId = new HashMap<>();
        this.totalJoins30d = 0L;
        this.totalLeaves30d = 0L;
        this.churnRate30d = 0.0;
        // Initialize with 24 zeros for each hour (0-23)
        for (int i = 0; i < 24; i++) {
            this.hourHistogramAvg.put(i, 0);
        }
        // Initialize advanced metrics
        this.topChannels = new java.util.ArrayList<>();
        this.channelHealthTrends = new java.util.ArrayList<>();
        this.interactionDiversity = new InteractionDiversityMetrics();
        this.interactionDiversityHistory = new java.util.ArrayList<>();
        this.responseTimes = new ResponseTimeMetrics();
        this.responseTimeHistory = new java.util.ArrayList<>();
        this.contentDiversity = new ContentDiversityMetrics();
        this.contentDiversityHistory = new java.util.ArrayList<>();
        this.activityVolatility = new ActivityVolatilityMetrics();
        this.activityVolatilityHistory = new java.util.ArrayList<>();
        this.peakActivityWindows = new java.util.ArrayList<>();
        this.peakActivityHistory = new java.util.ArrayList<>();
        this.roleStats = new HashMap<>();
        this.roleStatsHistory = new java.util.ArrayList<>();
        this.lifecycleStages = new HashMap<>();
        this.lifecycleHistory = new java.util.ArrayList<>();
    }

    public static class BucketCounts {
        private long basic;
        private long msg;
        private long rich;
        private long reactions;
        private long voiceSeconds;
        private long rosterVoiceSeconds;
        private long voiceDeafMutedSeconds;
        private long voiceAloneSeconds;
        private long rosterVoiceDeafMutedSeconds;
        private long rosterVoiceAloneSeconds;

        public BucketCounts() {}

        public long getBasic() { return basic; }
        public long getMsg() { return msg; }
        public long getRich() { return rich; }
        public long getReactions() { return reactions; }
        public long getVoiceSeconds() { return voiceSeconds; }
        public long getRosterVoiceSeconds() { return rosterVoiceSeconds; }
        public long getVoiceDeafMutedSeconds() { return voiceDeafMutedSeconds; }
        public long getVoiceAloneSeconds() { return voiceAloneSeconds; }
        public long getRosterVoiceDeafMutedSeconds() { return rosterVoiceDeafMutedSeconds; }
        public long getRosterVoiceAloneSeconds() { return rosterVoiceAloneSeconds; }

        public long getTotalStandardVoiceSeconds() {
            return voiceSeconds + voiceDeafMutedSeconds + voiceAloneSeconds;
        }

        public long getTotalRosterVoiceSeconds() {
            return rosterVoiceSeconds + rosterVoiceDeafMutedSeconds + rosterVoiceAloneSeconds;
        }
        
        public void setBasic(long basic) { this.basic = basic; }
        public void setMsg(long msg) { this.msg = msg; }
        public void setRich(long rich) { this.rich = rich; }
        public void setReactions(long reactions) { this.reactions = reactions; }
        public void setVoiceSeconds(long voiceSeconds) { this.voiceSeconds = voiceSeconds; }
        public void setRosterVoiceSeconds(long rosterVoiceSeconds) { this.rosterVoiceSeconds = rosterVoiceSeconds; }
        public void setVoiceDeafMutedSeconds(long voiceDeafMutedSeconds) { this.voiceDeafMutedSeconds = voiceDeafMutedSeconds; }
        public void setVoiceAloneSeconds(long voiceAloneSeconds) { this.voiceAloneSeconds = voiceAloneSeconds; }
        public void setRosterVoiceDeafMutedSeconds(long rosterVoiceDeafMutedSeconds) { this.rosterVoiceDeafMutedSeconds = rosterVoiceDeafMutedSeconds; }
        public void setRosterVoiceAloneSeconds(long rosterVoiceAloneSeconds) { this.rosterVoiceAloneSeconds = rosterVoiceAloneSeconds; }
    }

    public static class ActivitySummary {
        private String activityName;
        private String activityType;
        private int sessionCount; // Number of sessions
        private long totalDurationSeconds; // Total time spent
        private int uniqueUsers; // Number of unique users who did this activity
        private double avgSessionDuration; // Average session duration in seconds

        public ActivitySummary() {}

        public ActivitySummary(String activityName, String activityType, int sessionCount, 
                              long totalDurationSeconds, int uniqueUsers) {
            this.activityName = activityName;
            this.activityType = activityType;
            this.sessionCount = sessionCount;
            this.totalDurationSeconds = totalDurationSeconds;
            this.uniqueUsers = uniqueUsers;
            this.avgSessionDuration = sessionCount > 0 ? (double) totalDurationSeconds / sessionCount : 0.0;
        }

        public String getActivityName() { return activityName; }
        public String getActivityType() { return activityType; }
        public int getSessionCount() { return sessionCount; }
        public long getTotalDurationSeconds() { return totalDurationSeconds; }
        public int getUniqueUsers() { return uniqueUsers; }
        public double getAvgSessionDuration() { return avgSessionDuration; }

        public void setActivityName(String activityName) { this.activityName = activityName; }
        public void setActivityType(String activityType) { this.activityType = activityType; }
        public void setSessionCount(int sessionCount) { this.sessionCount = sessionCount; }
        public void setTotalDurationSeconds(long totalDurationSeconds) { this.totalDurationSeconds = totalDurationSeconds; }
        public void setUniqueUsers(int uniqueUsers) { this.uniqueUsers = uniqueUsers; }
        public void setAvgSessionDuration(double avgSessionDuration) { this.avgSessionDuration = avgSessionDuration; }
    }

    public static class MemberEvent {
        private String userId;
        private String userName; // Username at time of event (for display after user leaves)
        private String timestamp; // ISO-8601 UTC timestamp
        private String inviteCode;
        private String inviteChannelId;
        private String inviteChannelName;
        private String inviterId;
        private String inviterName;

        public MemberEvent() {}

        public MemberEvent(String userId, String userName, String timestamp) {
            this.userId = userId;
            this.userName = userName;
            this.timestamp = timestamp;
        }

        public static MemberEvent forJoin(
                String userId,
                String userName,
                String timestamp,
                String inviteCode,
                String inviteChannelId,
                String inviteChannelName,
                String inviterId,
                String inviterName
        ) {
            MemberEvent event = new MemberEvent(userId, userName, timestamp);
            event.setInviteCode(inviteCode);
            event.setInviteChannelId(inviteChannelId);
            event.setInviteChannelName(inviteChannelName);
            event.setInviterId(inviterId);
            event.setInviterName(inviterName);
            return event;
        }

        public String getUserId() { return userId; }
        public String getUserName() { return userName; }
        public String getTimestamp() { return timestamp; }
        public String getInviteCode() { return inviteCode; }
        public String getInviteChannelId() { return inviteChannelId; }
        public String getInviteChannelName() { return inviteChannelName; }
        public String getInviterId() { return inviterId; }
        public String getInviterName() { return inviterName; }

        public void setUserId(String userId) { this.userId = userId; }
        public void setUserName(String userName) { this.userName = userName; }
        public void setTimestamp(String timestamp) { this.timestamp = timestamp; }
        public void setInviteCode(String inviteCode) { this.inviteCode = inviteCode; }
        public void setInviteChannelId(String inviteChannelId) { this.inviteChannelId = inviteChannelId; }
        public void setInviteChannelName(String inviteChannelName) { this.inviteChannelName = inviteChannelName; }
        public void setInviterId(String inviterId) { this.inviterId = inviterId; }
        public void setInviterName(String inviterName) { this.inviterName = inviterName; }
    }

    // Channel analytics
    public static class ChannelStats {
        private String channelId;
        private String channelName; // Snapshot at aggregation time
        private long messageCount;
        private long reactionCount;
        private int uniqueParticipants;
        private String lastActivityDate; // ISO-8601 date

        public ChannelStats() {}

        public ChannelStats(String channelId, String channelName, long messageCount, long reactionCount, 
                           int uniqueParticipants, String lastActivityDate) {
            this.channelId = channelId;
            this.channelName = channelName;
            this.messageCount = messageCount;
            this.reactionCount = reactionCount;
            this.uniqueParticipants = uniqueParticipants;
            this.lastActivityDate = lastActivityDate;
        }

        public String getChannelId() { return channelId; }
        public String getChannelName() { return channelName; }
        public long getMessageCount() { return messageCount; }
        public long getReactionCount() { return reactionCount; }
        public int getUniqueParticipants() { return uniqueParticipants; }
        public String getLastActivityDate() { return lastActivityDate; }

        public void setChannelId(String channelId) { this.channelId = channelId; }
        public void setChannelName(String channelName) { this.channelName = channelName; }
        public void setMessageCount(long messageCount) { this.messageCount = messageCount; }
        public void setReactionCount(long reactionCount) { this.reactionCount = reactionCount; }
        public void setUniqueParticipants(int uniqueParticipants) { this.uniqueParticipants = uniqueParticipants; }
        public void setLastActivityDate(String lastActivityDate) { this.lastActivityDate = lastActivityDate; }
    }

    public static class ChannelHealthTrend {
        private String channelId;
        private String trend; // INCREASING, DECREASING, STABLE
        private double velocityPercent; // % change from previous period
        private long currentActivity;
        private long previousActivity;

        public ChannelHealthTrend() {}

        public ChannelHealthTrend(String channelId, String trend, double velocityPercent, 
                                 long currentActivity, long previousActivity) {
            this.channelId = channelId;
            this.trend = trend;
            this.velocityPercent = velocityPercent;
            this.currentActivity = currentActivity;
            this.previousActivity = previousActivity;
        }

        public String getChannelId() { return channelId; }
        public String getTrend() { return trend; }
        public double getVelocityPercent() { return velocityPercent; }
        public long getCurrentActivity() { return currentActivity; }
        public long getPreviousActivity() { return previousActivity; }

        public void setChannelId(String channelId) { this.channelId = channelId; }
        public void setTrend(String trend) { this.trend = trend; }
        public void setVelocityPercent(double velocityPercent) { this.velocityPercent = velocityPercent; }
        public void setCurrentActivity(long currentActivity) { this.currentActivity = currentActivity; }
        public void setPreviousActivity(long previousActivity) { this.previousActivity = previousActivity; }
    }

    // Interaction diversity
    public static class MentionedUser {
        private String userId;
        private String userName;
        private long mentionCount;

        public MentionedUser() {}

        public MentionedUser(String userId, String userName, long mentionCount) {
            this.userId = userId;
            this.userName = userName;
            this.mentionCount = mentionCount;
        }

        public String getUserId() { return userId; }
        public String getUserName() { return userName; }
        public long getMentionCount() { return mentionCount; }

        public void setUserId(String userId) { this.userId = userId; }
        public void setUserName(String userName) { this.userName = userName; }
        public void setMentionCount(long mentionCount) { this.mentionCount = mentionCount; }
    }

    public static class InteractionDiversityMetrics {
        private double networkDensity; // 0-1, actual edges / possible edges
        private double avgUniqueInteractionsPerUser;
        private java.util.List<MentionedUser> topMentionedUsers; // Top 10

        public InteractionDiversityMetrics() {
            this.topMentionedUsers = new java.util.ArrayList<>();
        }

        public double getNetworkDensity() { return networkDensity; }
        public double getAvgUniqueInteractionsPerUser() { return avgUniqueInteractionsPerUser; }
        public java.util.List<MentionedUser> getTopMentionedUsers() { return topMentionedUsers; }

        public void setNetworkDensity(double networkDensity) { this.networkDensity = networkDensity; }
        public void setAvgUniqueInteractionsPerUser(double avgUniqueInteractionsPerUser) { 
            this.avgUniqueInteractionsPerUser = avgUniqueInteractionsPerUser; 
        }
        public void setTopMentionedUsers(java.util.List<MentionedUser> topMentionedUsers) { 
            this.topMentionedUsers = topMentionedUsers; 
        }
    }

    // Response times
    public static class ResponseTimeMetrics {
        private Map<String, Double> channelResponseTimes; // channelId -> avg seconds
        private double guildAvgResponseTime; // Overall average

        public ResponseTimeMetrics() {
            this.channelResponseTimes = new HashMap<>();
        }

        public Map<String, Double> getChannelResponseTimes() { return channelResponseTimes; }
        public double getGuildAvgResponseTime() { return guildAvgResponseTime; }

        public void setChannelResponseTimes(Map<String, Double> channelResponseTimes) { 
            this.channelResponseTimes = channelResponseTimes; 
        }
        public void setGuildAvgResponseTime(double guildAvgResponseTime) { 
            this.guildAvgResponseTime = guildAvgResponseTime; 
        }
    }

    // Content diversity
    public static class ContentDiversityMetrics {
        private double richMessageRate; // Rich messages / total messages
        private double basicMessageRate; // Basic messages / total messages
        private double messageRate; // Regular messages / total messages
        private double linkSharingRate; // Messages with links / total (if available)
        private double mediaSharingRate; // Messages with attachments / total (if available)
        private double emojiUsageRate; // Messages with emojis / total messages
        private double avgEmojisPerMessage; // Average number of emojis per message
        private double reactionRate; // Reactions / total messages
        private Map<String, Integer> topEmojis; // Top 20 emojis (if available)

        public ContentDiversityMetrics() {
            this.topEmojis = new HashMap<>();
        }

        public double getRichMessageRate() { return richMessageRate; }
        public double getBasicMessageRate() { return basicMessageRate; }
        public double getMessageRate() { return messageRate; }
        public double getLinkSharingRate() { return linkSharingRate; }
        public double getMediaSharingRate() { return mediaSharingRate; }
        public double getEmojiUsageRate() { return emojiUsageRate; }
        public double getAvgEmojisPerMessage() { return avgEmojisPerMessage; }
        public double getReactionRate() { return reactionRate; }
        public Map<String, Integer> getTopEmojis() { return topEmojis; }

        public void setRichMessageRate(double richMessageRate) { this.richMessageRate = richMessageRate; }
        public void setBasicMessageRate(double basicMessageRate) { this.basicMessageRate = basicMessageRate; }
        public void setMessageRate(double messageRate) { this.messageRate = messageRate; }
        public void setLinkSharingRate(double linkSharingRate) { this.linkSharingRate = linkSharingRate; }
        public void setMediaSharingRate(double mediaSharingRate) { this.mediaSharingRate = mediaSharingRate; }
        public void setEmojiUsageRate(double emojiUsageRate) { this.emojiUsageRate = emojiUsageRate; }
        public void setAvgEmojisPerMessage(double avgEmojisPerMessage) { this.avgEmojisPerMessage = avgEmojisPerMessage; }
        public void setReactionRate(double reactionRate) { this.reactionRate = reactionRate; }
        public void setTopEmojis(Map<String, Integer> topEmojis) { this.topEmojis = topEmojis; }
    }

    // Activity volatility
    public static class ActivityVolatilityMetrics {
        private double volatility; // Coefficient of variation (stdDev/mean * 100)
        private double stabilityScore; // Inverse, 0-100 (higher = more stable)

        public ActivityVolatilityMetrics() {}

        public ActivityVolatilityMetrics(double volatility, double stabilityScore) {
            this.volatility = volatility;
            this.stabilityScore = stabilityScore;
        }

        public double getVolatility() { return volatility; }
        public double getStabilityScore() { return stabilityScore; }

        public void setVolatility(double volatility) { this.volatility = volatility; }
        public void setStabilityScore(double stabilityScore) { this.stabilityScore = stabilityScore; }
    }

    // Peak activity windows
    public static class PeakActivityWindow {
        private int startHour; // 0-23
        private int endHour; // 0-23
        private long totalActivity;
        private String windowLabel; // e.g., "14:00-16:00"

        public PeakActivityWindow() {}

        public PeakActivityWindow(int startHour, int endHour, long totalActivity, String windowLabel) {
            this.startHour = startHour;
            this.endHour = endHour;
            this.totalActivity = totalActivity;
            this.windowLabel = windowLabel;
        }

        public int getStartHour() { return startHour; }
        public int getEndHour() { return endHour; }
        public long getTotalActivity() { return totalActivity; }
        public String getWindowLabel() { return windowLabel; }

        public void setStartHour(int startHour) { this.startHour = startHour; }
        public void setEndHour(int endHour) { this.endHour = endHour; }
        public void setTotalActivity(long totalActivity) { this.totalActivity = totalActivity; }
        public void setWindowLabel(String windowLabel) { this.windowLabel = windowLabel; }
    }

    // Role-based activity
    public static class RoleStats {
        private String roleId;
        private String roleName;
        private long messageCount;
        private long reactionCount;
        private int uniqueMembers;
        private double engagementRate; // Activity per member

        public RoleStats() {}

        public RoleStats(String roleId, String roleName, long messageCount, long reactionCount, 
                        int uniqueMembers, double engagementRate) {
            this.roleId = roleId;
            this.roleName = roleName;
            this.messageCount = messageCount;
            this.reactionCount = reactionCount;
            this.uniqueMembers = uniqueMembers;
            this.engagementRate = engagementRate;
        }

        public String getRoleId() { return roleId; }
        public String getRoleName() { return roleName; }
        public long getMessageCount() { return messageCount; }
        public long getReactionCount() { return reactionCount; }
        public int getUniqueMembers() { return uniqueMembers; }
        public double getEngagementRate() { return engagementRate; }

        public void setRoleId(String roleId) { this.roleId = roleId; }
        public void setRoleName(String roleName) { this.roleName = roleName; }
        public void setMessageCount(long messageCount) { this.messageCount = messageCount; }
        public void setReactionCount(long reactionCount) { this.reactionCount = reactionCount; }
        public void setUniqueMembers(int uniqueMembers) { this.uniqueMembers = uniqueMembers; }
        public void setEngagementRate(double engagementRate) { this.engagementRate = engagementRate; }
    }

    // Member lifecycle stages
    public static class LifecycleStageStats {
        private String stage; // NEW, ACTIVE, ESTABLISHED, VETERAN
        private int memberCount;
        private double avgEngagementScore;
        private double avgMessagesPerDay;
        private double retentionRate; // % still active

        public LifecycleStageStats() {}

        public LifecycleStageStats(String stage, int memberCount, double avgEngagementScore, 
                                   double avgMessagesPerDay, double retentionRate) {
            this.stage = stage;
            this.memberCount = memberCount;
            this.avgEngagementScore = avgEngagementScore;
            this.avgMessagesPerDay = avgMessagesPerDay;
            this.retentionRate = retentionRate;
        }

        public String getStage() { return stage; }
        public int getMemberCount() { return memberCount; }
        public double getAvgEngagementScore() { return avgEngagementScore; }
        public double getAvgMessagesPerDay() { return avgMessagesPerDay; }
        public double getRetentionRate() { return retentionRate; }

        public void setStage(String stage) { this.stage = stage; }
        public void setMemberCount(int memberCount) { this.memberCount = memberCount; }
        public void setAvgEngagementScore(double avgEngagementScore) { this.avgEngagementScore = avgEngagementScore; }
        public void setAvgMessagesPerDay(double avgMessagesPerDay) { this.avgMessagesPerDay = avgMessagesPerDay; }
        public void setRetentionRate(double retentionRate) { this.retentionRate = retentionRate; }
    }

    // Generic history entry for all metrics
    public static class MetricHistoryEntry {
        private String date; // yyyy-MM-dd
        private Map<String, Object> metrics; // Flexible structure for different metric types

        public MetricHistoryEntry() {
            this.metrics = new HashMap<>();
        }

        public MetricHistoryEntry(String date, Map<String, Object> metrics) {
            this.date = date;
            this.metrics = metrics;
        }

        public String getDate() { return date; }
        public Map<String, Object> getMetrics() { return metrics; }

        public void setDate(String date) { this.date = date; }
        public void setMetrics(Map<String, Object> metrics) { this.metrics = metrics; }
    }

    public String getGuildId() { return guildId; }
    public String getLastAggregatedAt() { return lastAggregatedAt; }
    public int getMemberCountEvaluated() { return memberCountEvaluated; }
    public int getActiveMembers30d() { return activeMembers30d; }
    public Map<String, BucketCounts> getDailyBuckets() { return dailyBuckets; }
    public Map<String, BucketCounts> getHourlyBuckets() { return hourlyBuckets; }
    public double getEngagementScoreAvg() { return engagementScoreAvg; }
    public double getConsistencyPercentAvg() { return consistencyPercentAvg; }
    public double getAvgMessagesPerDay() { return avgMessagesPerDay; }
    public double getAvgVoiceMinutesPerDay() { return avgVoiceMinutesPerDay; }
    public java.util.Map<Integer, Integer> getHourHistogramAvg() { return hourHistogramAvg; }
    public java.util.List<ActivitySummary> getTopActivities() { return topActivities; }
    public java.util.List<MemberEvent> getJoinEvents() { return joinEvents; }
    public java.util.List<MemberEvent> getLeaveEvents() { return leaveEvents; }
    public Map<String, MemberEvent> getMemberJoinAttributionByUserId() { return memberJoinAttributionByUserId; }
    public long getTotalJoins30d() { return totalJoins30d; }
    public long getTotalLeaves30d() { return totalLeaves30d; }
    public double getChurnRate30d() { return churnRate30d; }
    
    // Setters for modifying cached objects
    public void setGuildId(String guildId) { this.guildId = guildId; }
    public void setLastAggregatedAt(String lastAggregatedAt) { this.lastAggregatedAt = lastAggregatedAt; }
    public void setMemberCountEvaluated(int memberCountEvaluated) { this.memberCountEvaluated = memberCountEvaluated; }
    public void setActiveMembers30d(int activeMembers30d) { this.activeMembers30d = activeMembers30d; }
    public void setDailyBuckets(Map<String, BucketCounts> dailyBuckets) { this.dailyBuckets = dailyBuckets; }
    public void setHourlyBuckets(Map<String, BucketCounts> hourlyBuckets) { this.hourlyBuckets = hourlyBuckets; }
    public void setEngagementScoreAvg(double engagementScoreAvg) { this.engagementScoreAvg = engagementScoreAvg; }
    public void setConsistencyPercentAvg(double consistencyPercentAvg) { this.consistencyPercentAvg = consistencyPercentAvg; }
    public void setAvgMessagesPerDay(double avgMessagesPerDay) { this.avgMessagesPerDay = avgMessagesPerDay; }
    public void setAvgVoiceMinutesPerDay(double avgVoiceMinutesPerDay) { this.avgVoiceMinutesPerDay = avgVoiceMinutesPerDay; }
    public void setHourHistogramAvg(java.util.Map<Integer, Integer> hourHistogramAvg) { this.hourHistogramAvg = hourHistogramAvg; }
    public void setTopActivities(java.util.List<ActivitySummary> topActivities) { this.topActivities = topActivities; }
    public void setJoinEvents(java.util.List<MemberEvent> joinEvents) { this.joinEvents = joinEvents; }
    public void setLeaveEvents(java.util.List<MemberEvent> leaveEvents) { this.leaveEvents = leaveEvents; }
    public void setMemberJoinAttributionByUserId(Map<String, MemberEvent> memberJoinAttributionByUserId) {
        this.memberJoinAttributionByUserId = memberJoinAttributionByUserId;
    }
    public void setTotalJoins30d(long totalJoins30d) { this.totalJoins30d = totalJoins30d; }
    public void setTotalLeaves30d(long totalLeaves30d) { this.totalLeaves30d = totalLeaves30d; }
    public void setChurnRate30d(double churnRate30d) { this.churnRate30d = churnRate30d; }
    
    // Getters for advanced metrics
    public java.util.List<ChannelStats> getTopChannels() { return topChannels; }
    public java.util.List<ChannelHealthTrend> getChannelHealthTrends() { return channelHealthTrends; }
    public InteractionDiversityMetrics getInteractionDiversity() { return interactionDiversity; }
    public java.util.List<MetricHistoryEntry> getInteractionDiversityHistory() { return interactionDiversityHistory; }
    public ResponseTimeMetrics getResponseTimes() { return responseTimes; }
    public java.util.List<MetricHistoryEntry> getResponseTimeHistory() { return responseTimeHistory; }
    public ContentDiversityMetrics getContentDiversity() { return contentDiversity; }
    public java.util.List<MetricHistoryEntry> getContentDiversityHistory() { return contentDiversityHistory; }
    public ActivityVolatilityMetrics getActivityVolatility() { return activityVolatility; }
    public java.util.List<MetricHistoryEntry> getActivityVolatilityHistory() { return activityVolatilityHistory; }
    public java.util.List<PeakActivityWindow> getPeakActivityWindows() { return peakActivityWindows; }
    public java.util.List<MetricHistoryEntry> getPeakActivityHistory() { return peakActivityHistory; }
    public Map<String, RoleStats> getRoleStats() { return roleStats; }
    public java.util.List<MetricHistoryEntry> getRoleStatsHistory() { return roleStatsHistory; }
    public Map<String, LifecycleStageStats> getLifecycleStages() { return lifecycleStages; }
    public java.util.List<MetricHistoryEntry> getLifecycleHistory() { return lifecycleHistory; }
    
    // Setters for advanced metrics
    public void setTopChannels(java.util.List<ChannelStats> topChannels) { this.topChannels = topChannels; }
    public void setChannelHealthTrends(java.util.List<ChannelHealthTrend> channelHealthTrends) { 
        this.channelHealthTrends = channelHealthTrends; 
    }
    public void setInteractionDiversity(InteractionDiversityMetrics interactionDiversity) { 
        this.interactionDiversity = interactionDiversity; 
    }
    public void setInteractionDiversityHistory(java.util.List<MetricHistoryEntry> interactionDiversityHistory) { 
        this.interactionDiversityHistory = interactionDiversityHistory; 
    }
    public void setResponseTimes(ResponseTimeMetrics responseTimes) { this.responseTimes = responseTimes; }
    public void setResponseTimeHistory(java.util.List<MetricHistoryEntry> responseTimeHistory) { 
        this.responseTimeHistory = responseTimeHistory; 
    }
    public void setContentDiversity(ContentDiversityMetrics contentDiversity) { 
        this.contentDiversity = contentDiversity; 
    }
    public void setContentDiversityHistory(java.util.List<MetricHistoryEntry> contentDiversityHistory) { 
        this.contentDiversityHistory = contentDiversityHistory; 
    }
    public void setActivityVolatility(ActivityVolatilityMetrics activityVolatility) { 
        this.activityVolatility = activityVolatility; 
    }
    public void setActivityVolatilityHistory(java.util.List<MetricHistoryEntry> activityVolatilityHistory) { 
        this.activityVolatilityHistory = activityVolatilityHistory; 
    }
    public void setPeakActivityWindows(java.util.List<PeakActivityWindow> peakActivityWindows) { 
        this.peakActivityWindows = peakActivityWindows; 
    }
    public void setPeakActivityHistory(java.util.List<MetricHistoryEntry> peakActivityHistory) { 
        this.peakActivityHistory = peakActivityHistory; 
    }
    public void setRoleStats(Map<String, RoleStats> roleStats) { this.roleStats = roleStats; }
    public void setRoleStatsHistory(java.util.List<MetricHistoryEntry> roleStatsHistory) { 
        this.roleStatsHistory = roleStatsHistory; 
    }
    public void setLifecycleStages(Map<String, LifecycleStageStats> lifecycleStages) { 
        this.lifecycleStages = lifecycleStages; 
    }
    public void setLifecycleHistory(java.util.List<MetricHistoryEntry> lifecycleHistory) { 
        this.lifecycleHistory = lifecycleHistory; 
    }
}



