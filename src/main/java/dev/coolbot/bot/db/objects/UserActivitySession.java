package dev.coolbot.bot.db.objects;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Tracks user activity sessions with start and end timestamps in collection "user_activity_sessions".
 * This provides a complete log of when users start and stop specific activities over a 7-day period.
 */
public class UserActivitySession extends DBObject {

    // Identity
    private String userId;
    private String guildId;

    // Activity session details
    private String activityName; // Name of the activity (e.g., "Spotify", "Playing Minecraft")
    private String activityType; // PLAYING, STREAMING, LISTENING, WATCHING, CUSTOM_STATUS
    private String details; // Activity details (e.g., song name for Spotify)
    private String state; // Activity state (e.g., artist name for Spotify)
    private String largeImageText; // Large image text (e.g., album name)
    private String smallImageText; // Small image text
    private String largeImageUrl; // Large image URL
    private String smallImageUrl; // Small image URL
    private String applicationId; // Application ID for rich presence

    // Session timing
    private String startTime; // ISO-8601 UTC when activity started
    private String endTime; // ISO-8601 UTC when activity ended (null if still active)
    private long durationSeconds; // Calculated duration in seconds

    // Metadata
    private String channelId; // Channel where the activity was detected (if applicable)
    private boolean isActive; // Whether the session is currently active

    public UserActivitySession(String snowflakeID) {
        super(snowflakeID);
        this.userId = snowflakeID.split(":")[0];
        this.guildId = snowflakeID.contains(":") ? snowflakeID.split(":")[1] : "unknown";
        this.startTime = Instant.now().toString();
        this.isActive = true;
    }

    public UserActivitySession(String userId, String guildId, String activityName, String activityType) {
        super(userId + ":" + guildId + ":" + activityName + ":" + System.currentTimeMillis());
        this.userId = userId;
        this.guildId = guildId;
        this.activityName = activityName;
        this.activityType = activityType;
        this.startTime = Instant.now().toString();
        this.isActive = true;
    }

    // Getters and setters
    public String getUserId() { return userId; }
    public String getGuildId() { return guildId; }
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
    public String getChannelId() { return channelId; }
    public boolean isActive() { return isActive; }

    public UserActivitySession setActivityName(String activityName) {
        this.activityName = activityName;
        return this;
    }

    public UserActivitySession setActivityType(String activityType) {
        this.activityType = activityType;
        return this;
    }

    public UserActivitySession setDetails(String details) {
        this.details = details;
        return this;
    }

    public UserActivitySession setState(String state) {
        this.state = state;
        return this;
    }

    public UserActivitySession setLargeImageText(String largeImageText) {
        this.largeImageText = largeImageText;
        return this;
    }

    public UserActivitySession setSmallImageText(String smallImageText) {
        this.smallImageText = smallImageText;
        return this;
    }

    public UserActivitySession setLargeImageUrl(String largeImageUrl) {
        this.largeImageUrl = largeImageUrl;
        return this;
    }

    public UserActivitySession setSmallImageUrl(String smallImageUrl) {
        this.smallImageUrl = smallImageUrl;
        return this;
    }

    public UserActivitySession setApplicationId(String applicationId) {
        this.applicationId = applicationId;
        return this;
    }

    public UserActivitySession setStartTime(String startTime) {
        this.startTime = startTime;
        return this;
    }

    public UserActivitySession setEndTime(String endTime) {
        this.endTime = endTime;
        this.isActive = false;
        if (this.startTime != null && endTime != null) {
            try {
                Instant start = Instant.parse(this.startTime);
                Instant end = Instant.parse(endTime);
                this.durationSeconds = end.getEpochSecond() - start.getEpochSecond();
            } catch (Exception e) {
                this.durationSeconds = 0;
            }
        }
        return this;
    }

    public UserActivitySession setChannelId(String channelId) {
        this.channelId = channelId;
        return this;
    }

    public UserActivitySession setActive(boolean active) {
        this.isActive = active;
        if (!active && this.endTime == null) {
            this.endTime = Instant.now().toString();
            setEndTime(this.endTime); // This will calculate duration
        }
        return this;
    }

    // Helper method to create session from Discord Activity
    public static UserActivitySession fromActivity(String userId, String guildId, 
                                                  net.dv8tion.jda.api.entities.Activity activity) {
        UserActivitySession session = new UserActivitySession(userId, guildId, activity.getName(), activity.getType().name());
        
        if (activity instanceof net.dv8tion.jda.api.entities.RichPresence) {
            net.dv8tion.jda.api.entities.RichPresence presence = (net.dv8tion.jda.api.entities.RichPresence) activity;
            session.setDetails(presence.getDetails())
                   .setState(presence.getState());
            
            if (presence.getLargeImage() != null) {
                session.setLargeImageText(presence.getLargeImage().getText())
                       .setLargeImageUrl(presence.getLargeImage().getUrl());
            }
            
            if (presence.getSmallImage() != null) {
                session.setSmallImageText(presence.getSmallImage().getText())
                       .setSmallImageUrl(presence.getSmallImage().getUrl());
            }
            
            session.setApplicationId(presence.getApplicationId());
        }
        
        return session;
    }

    // Helper method to end a session
    public UserActivitySession endSession() {
        return setActive(false);
    }

    // Helper method to check if session is older than 7 days
    public boolean isOlderThan7Days() {
        try {
            Instant start = Instant.parse(this.startTime);
            return start.isBefore(Instant.now().minusSeconds(7 * 24 * 60 * 60));
        } catch (Exception e) {
            return false;
        }
    }
}






































