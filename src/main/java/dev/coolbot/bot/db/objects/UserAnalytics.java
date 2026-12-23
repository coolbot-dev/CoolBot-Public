package dev.coolbot.bot.db.objects;

import java.util.*;

/**
 * Per-user (per-guild) analytics profile stored in collection "user_analytics".
 * All timestamps are ISO-8601 UTC strings. This object extends DBObject for
 * compatibility with existing DB tooling, but analytics updates will typically
 * use partial Mongo updates via a repository layer.
 */
public class UserAnalytics extends DBObject {

    // Identity
    private String userId;
    private String guildId;

    // Metadata - shadows DBObject's long lastUpdated for backward compatibility
    private String lastUpdated; // ISO-8601 UTC

    // Recent raw events (last 48h)
    private List<EventEntry> eventsRecent;

    // Recent activity sessions (last 7 days)
    private List<ActivitySessionEntry> activitySessionsRecent;

    // Aggregated buckets (keys as ISO strings)
    private Map<String, BucketCounts> hourlyBuckets; // key example: 2025-09-10T12Z
    private Map<String, BucketCounts> dailyBuckets;  // key example: 2025-09-10

    // Message activity histogram and most active hour
    private int[] hourHistogram; // length 24
    private int mostActiveHour;

    // Derived metrics (30d window)
    private double avgMessagesPerDay;
    private double avgVoiceMinutesPerDay;
    private double consistencyPercent; // 0..100
    private double engagementScore;    // Total weighted points

    // Score history (last 30 days)
    private List<ScoreEntry> scoreHistory30d;

    // Current voice session if in VC
    private VoiceSession currentVoiceSession;

    // Roster tracking
    private List<RosterSessionEntry> attendedRosters;  // Rosters participated in (voice join/leave)
    private List<RosterSignupEntry> signedUpRosters;   // Rosters signed up for
    private double rosterBonusPoints;  // Bonus points from roster attendance

    public UserAnalytics(String snowflakeID) {
        super(snowflakeID);
        this.userId = snowflakeID.split(":")[0];
        this.guildId = snowflakeID.contains(":") ? snowflakeID.split(":")[1] : "unknown";
        this.lastUpdated = null;
        this.eventsRecent = new ArrayList<>();
        this.activitySessionsRecent = new ArrayList<>();
        this.hourlyBuckets = new HashMap<>();
        this.dailyBuckets = new HashMap<>();
        this.hourHistogram = new int[24];
        this.mostActiveHour = 0;
        this.avgMessagesPerDay = 0.0;
        this.avgVoiceMinutesPerDay = 0.0;
        this.consistencyPercent = 0.0;
        this.engagementScore = 0.0;
        this.scoreHistory30d = new ArrayList<>();
        this.currentVoiceSession = null;
        this.attendedRosters = new ArrayList<>();
        this.signedUpRosters = new ArrayList<>();
        this.rosterBonusPoints = 0.0;
    }

    // Nested shapes
    public static class EventEntry {
        private String type;       // BasicMessage | Message | RichMessage | ReactionAdd | VoiceJoin | VoiceLeave
        private String channelId;  // channel snowflake
        private String timestamp;  // ISO-8601 UTC
        private Boolean hasLinks;  // Optional: if message contains links
        private Boolean hasMedia;  // Optional: if message has attachments/images
        private List<String> emojis; // Optional: list of emoji IDs/names used (if tracking)

        public EventEntry() {}

        public EventEntry(String type, String channelId, String timestamp) {
            this.type = type;
            this.channelId = channelId;
            this.timestamp = timestamp;
            this.hasLinks = null;
            this.hasMedia = null;
            this.emojis = null;
        }

        public EventEntry(String type, String channelId, String timestamp, Boolean hasLinks, Boolean hasMedia, List<String> emojis) {
            this.type = type;
            this.channelId = channelId;
            this.timestamp = timestamp;
            this.hasLinks = hasLinks;
            this.hasMedia = hasMedia;
            this.emojis = emojis;
        }

        public String getType() {
            return type;
        }

        public String getChannelId() {
            return channelId;
        }

        public String getTimestamp() {
            return timestamp;
        }

        public Boolean getHasLinks() {
            return hasLinks;
        }

        public Boolean getHasMedia() {
            return hasMedia;
        }

        public List<String> getEmojis() {
            return emojis;
        }

        public void setType(String type) {
            this.type = type;
        }

        public void setChannelId(String channelId) {
            this.channelId = channelId;
        }

        public void setTimestamp(String timestamp) {
            this.timestamp = timestamp;
        }

        public void setHasLinks(Boolean hasLinks) {
            this.hasLinks = hasLinks;
        }

        public void setHasMedia(Boolean hasMedia) {
            this.hasMedia = hasMedia;
        }

        public void setEmojis(List<String> emojis) {
            this.emojis = emojis;
        }
    }

    public static class ActivitySessionEntry {
        private String activityName; // Name of the activity
        private String activityType; // PLAYING, STREAMING, LISTENING, WATCHING, CUSTOM_STATUS
        private String details; // Activity details
        private String state; // Activity state
        private String largeImageText; // Large image text
        private String smallImageText; // Small image text
        private String largeImageUrl; // Large image URL
        private String smallImageUrl; // Small image URL
        private String applicationId; // Application ID
        private String startTime; // ISO-8601 UTC when activity started
        private String endTime; // ISO-8601 UTC when activity ended (null if still active)
        private long durationSeconds; // Duration in seconds
        private boolean isActive; // Whether the session is currently active

        public ActivitySessionEntry() {}

        public ActivitySessionEntry(String activityName, String activityType, String details, String state,
                                   String largeImageText, String smallImageText, String largeImageUrl, String smallImageUrl,
                                   String applicationId, String startTime, String endTime, long durationSeconds, boolean isActive) {
            this.activityName = activityName;
            this.activityType = activityType;
            this.details = details;
            this.state = state;
            this.largeImageText = largeImageText;
            this.smallImageText = smallImageText;
            this.largeImageUrl = largeImageUrl;
            this.smallImageUrl = smallImageUrl;
            this.applicationId = applicationId;
            this.startTime = startTime;
            this.endTime = endTime;
            this.durationSeconds = durationSeconds;
            this.isActive = isActive;
        }

        public String getActivityName() { return activityName; }
        public String getActivityType() { return activityType; }
        public String getDetails() { return details; }
        public String getState() { return state; }
        public String getLargeImageText() { return largeImageText; }
        public String getSmallImageText() { return smallImageText; }
        public String getLargeImageUrl() { return largeImageUrl; }
        public String getSmallImageUrl() { return smallImageUrl; }
        public String getApplicationId() { return applicationId; }
        public String getStartTime() { return startTime; }
        public String getEndTime() { return endTime; }
        public long getDurationSeconds() { return durationSeconds; }
        public boolean isActive() { return isActive; }
    }

    public static class BucketCounts {
        private long basic;
        private long msg;
        private long rich;
        private long reactions;
        /** Active standard voice (not deaf/muted, not alone). */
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

        /** Total seconds in non-roster voice (legacy-compatible: sum of active + deaf + alone). */
        public long getTotalStandardVoiceSeconds() {
            return voiceSeconds + voiceDeafMutedSeconds + voiceAloneSeconds;
        }

        /** Total seconds in roster voice channels. */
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

    public static class ScoreEntry {
        private String date; // yyyy-MM-dd UTC
        private double score; // 0..100

        public ScoreEntry() {}

        public ScoreEntry(String date, double score) {
            this.date = date;
            this.score = score;
        }

        public String getDate() {
            return date;
        }

        public double getScore() {
            return score;
        }
    }

    public static class VoiceSession {
        private String channelId;
        private String startedAt; // ISO-8601 UTC
        private String rosterId; // If non-null, this is a roster voice session

        public VoiceSession() {}

        public VoiceSession(String channelId, String startedAt) {
            this.channelId = channelId;
            this.startedAt = startedAt;
            this.rosterId = null;
        }

        public VoiceSession(String channelId, String startedAt, String rosterId) {
            this.channelId = channelId;
            this.startedAt = startedAt;
            this.rosterId = rosterId;
        }

        public String getChannelId() {
            return channelId;
        }

        public String getStartedAt() {
            return startedAt;
        }

        public String getRosterId() {
            return rosterId;
        }

        public void setRosterId(String rosterId) {
            this.rosterId = rosterId;
        }
    }

    public static class RosterSessionEntry {
        private String rosterId;
        private String rosterStartTime; // ISO-8601
        private String rosterEndTime;   // ISO-8601
        private String userJoinTime;    // ISO-8601
        private String userLeaveTime;   // ISO-8601 (null if still in roster)
        private long durationSeconds;

        public RosterSessionEntry() {}

        public RosterSessionEntry(String rosterId, String rosterStartTime, String rosterEndTime,
                                 String userJoinTime, String userLeaveTime, long durationSeconds) {
            this.rosterId = rosterId;
            this.rosterStartTime = rosterStartTime;
            this.rosterEndTime = rosterEndTime;
            this.userJoinTime = userJoinTime;
            this.userLeaveTime = userLeaveTime;
            this.durationSeconds = durationSeconds;
        }

        public String getRosterId() { return rosterId; }
        public String getRosterStartTime() { return rosterStartTime; }
        public String getRosterEndTime() { return rosterEndTime; }
        public String getUserJoinTime() { return userJoinTime; }
        public String getUserLeaveTime() { return userLeaveTime; }
        public long getDurationSeconds() { return durationSeconds; }

        public void setRosterId(String rosterId) { this.rosterId = rosterId; }
        public void setRosterStartTime(String rosterStartTime) { this.rosterStartTime = rosterStartTime; }
        public void setRosterEndTime(String rosterEndTime) { this.rosterEndTime = rosterEndTime; }
        public void setUserJoinTime(String userJoinTime) { this.userJoinTime = userJoinTime; }
        public void setUserLeaveTime(String userLeaveTime) { this.userLeaveTime = userLeaveTime; }
        public void setDurationSeconds(long durationSeconds) { this.durationSeconds = durationSeconds; }
    }

    public static class RosterSignupEntry {
        private String rosterId;
        private String signupTime;     // ISO-8601 timestamp of when user signed up
        private String rosterName;     // Optional: roster name at time of signup
        private String roleName;       // Optional: role name they signed up for
        private String status;         // Optional: signup status (confirmed/tentative)

        public RosterSignupEntry() {}

        public RosterSignupEntry(String rosterId, String signupTime, String rosterName, String roleName) {
            this(rosterId, signupTime, rosterName, roleName, "confirmed");
        }

        public RosterSignupEntry(String rosterId, String signupTime, String rosterName, String roleName, String status) {
            this.rosterId = rosterId;
            this.signupTime = signupTime;
            this.rosterName = rosterName;
            this.roleName = roleName;
            this.status = status;
        }

        public String getRosterId() { return rosterId; }
        public String getSignupTime() { return signupTime; }
        public String getRosterName() { return rosterName; }
        public String getRoleName() { return roleName; }
        public String getStatus() { return status; }

        public void setRosterId(String rosterId) { this.rosterId = rosterId; }
        public void setSignupTime(String signupTime) { this.signupTime = signupTime; }
        public void setRosterName(String rosterName) { this.rosterName = rosterName; }
        public void setRoleName(String roleName) { this.roleName = roleName; }
        public void setStatus(String status) { this.status = status; }
    }

    // Getters
    public String getUserId() { return userId; }
    public String getGuildId() { return guildId; }
    public String getLastUpdatedIso() { return lastUpdated; } // Getter for String field
    public long getLastUpdatedMillis() { try { return java.time.Instant.parse(lastUpdated).toEpochMilli(); } catch (Exception e) { return 0L; } } // Helper to get as millis
    public List<EventEntry> getEventsRecent() { return eventsRecent; }
    public List<ActivitySessionEntry> getActivitySessionsRecent() { return activitySessionsRecent; }
    public Map<String, BucketCounts> getHourlyBuckets() { return hourlyBuckets; }
    public Map<String, BucketCounts> getDailyBuckets() { return dailyBuckets; }
    public int[] getHourHistogram() { return hourHistogram; }
    public int getMostActiveHour() { return mostActiveHour; }
    public double getAvgMessagesPerDay() { return avgMessagesPerDay; }
    public double getAvgVoiceMinutesPerDay() { return avgVoiceMinutesPerDay; }
    public double getConsistencyPercent() { return consistencyPercent; }
    public double getEngagementScore() { return engagementScore; }
    public List<ScoreEntry> getScoreHistory30d() { return scoreHistory30d; }
    public VoiceSession getCurrentVoiceSession() { return currentVoiceSession; }
    public List<RosterSessionEntry> getAttendedRosters() { return attendedRosters; }
    public List<RosterSignupEntry> getSignedUpRosters() { return signedUpRosters; }
    public double getRosterBonusPoints() { return rosterBonusPoints; }
    
    // Setters for modifying cached objects
    public void setLastUpdated(String lastUpdated) { this.lastUpdated = lastUpdated; }
    public void setEventsRecent(List<EventEntry> eventsRecent) { this.eventsRecent = eventsRecent; }
    public void setActivitySessionsRecent(List<ActivitySessionEntry> activitySessionsRecent) { this.activitySessionsRecent = activitySessionsRecent; }
    public void setHourlyBuckets(Map<String, BucketCounts> hourlyBuckets) { this.hourlyBuckets = hourlyBuckets; }
    public void setDailyBuckets(Map<String, BucketCounts> dailyBuckets) { this.dailyBuckets = dailyBuckets; }
    public void setHourHistogram(int[] hourHistogram) { this.hourHistogram = hourHistogram; }
    public void setMostActiveHour(int mostActiveHour) { this.mostActiveHour = mostActiveHour; }
    public void setAvgMessagesPerDay(double avgMessagesPerDay) { this.avgMessagesPerDay = avgMessagesPerDay; }
    public void setAvgVoiceMinutesPerDay(double avgVoiceMinutesPerDay) { this.avgVoiceMinutesPerDay = avgVoiceMinutesPerDay; }
    public void setConsistencyPercent(double consistencyPercent) { this.consistencyPercent = consistencyPercent; }
    public void setEngagementScore(double engagementScore) { this.engagementScore = engagementScore; }
    public void setScoreHistory30d(List<ScoreEntry> scoreHistory30d) { this.scoreHistory30d = scoreHistory30d; }
    public void setCurrentVoiceSession(VoiceSession currentVoiceSession) { this.currentVoiceSession = currentVoiceSession; }
    public void setAttendedRosters(List<RosterSessionEntry> attendedRosters) { this.attendedRosters = attendedRosters; }
    public void setSignedUpRosters(List<RosterSignupEntry> signedUpRosters) { this.signedUpRosters = signedUpRosters; }
    public void setRosterBonusPoints(double rosterBonusPoints) { this.rosterBonusPoints = rosterBonusPoints; }
}


