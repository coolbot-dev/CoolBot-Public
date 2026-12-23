package dev.coolbot.bot.db.objects;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Tracks individual user activity changes (presence, status, activities) in collection "user_activity_changes".
 * This provides a detailed history of when users change their Discord activities, status, or presence.
 */
public class UserActivityChange extends DBObject {

    // Identity
    private String userId;
    private String guildId;

    // Activity change details
    private String changeType; // PRESENCE_CHANGE, ACTIVITY_ADD, ACTIVITY_REMOVE, STATUS_CHANGE
    private String activityName; // Name of the activity (e.g., "Spotify", "Playing Minecraft")
    private String activityType; // PLAYING, STREAMING, LISTENING, WATCHING, CUSTOM_STATUS
    private String oldValue; // Previous value (for status changes)
    private String newValue; // New value (for status changes)
    private String details; // Activity details (e.g., song name for Spotify)
    private String state; // Activity state (e.g., artist name for Spotify)
    private String largeImageText; // Large image text (e.g., album name)
    private String smallImageText; // Small image text
    private String largeImageUrl; // Large image URL
    private String smallImageUrl; // Small image URL
    private String applicationId; // Application ID for rich presence

    // Metadata
    private String timestamp; // ISO-8601 UTC
    private String channelId; // Channel where the change was detected (if applicable)

    public UserActivityChange(String snowflakeID) {
        super(snowflakeID);
        this.userId = snowflakeID.split(":")[0];
        this.guildId = snowflakeID.contains(":") ? snowflakeID.split(":")[1] : "unknown";
        this.timestamp = Instant.now().toString();
    }

    public UserActivityChange(String userId, String guildId) {
        super(userId + ":" + guildId + ":" + System.currentTimeMillis());
        this.userId = userId;
        this.guildId = guildId;
        this.timestamp = Instant.now().toString();
    }

    // Getters and setters
    public String getUserId() { return userId; }
    public String getGuildId() { return guildId; }
    public String getChangeType() { return changeType; }
    public String getActivityName() { return activityName; }
    public String getActivityType() { return activityType; }
    public String getOldValue() { return oldValue; }
    public String getNewValue() { return newValue; }
    public String getDetails() { return details; }
    public String getState() { return state; }
    public String getLargeImageText() { return largeImageText; }
    public String getSmallImageText() { return smallImageText; }
    public String getLargeImageUrl() { return largeImageUrl; }
    public String getSmallImageUrl() { return smallImageUrl; }
    public String getApplicationId() { return applicationId; }
    public String getTimestamp() { return timestamp; }
    public String getChannelId() { return channelId; }

    public UserActivityChange setChangeType(String changeType) {
        this.changeType = changeType;
        return this;
    }

    public UserActivityChange setActivityName(String activityName) {
        this.activityName = activityName;
        return this;
    }

    public UserActivityChange setActivityType(String activityType) {
        this.activityType = activityType;
        return this;
    }

    public UserActivityChange setOldValue(String oldValue) {
        this.oldValue = oldValue;
        return this;
    }

    public UserActivityChange setNewValue(String newValue) {
        this.newValue = newValue;
        return this;
    }

    public UserActivityChange setDetails(String details) {
        this.details = details;
        return this;
    }

    public UserActivityChange setState(String state) {
        this.state = state;
        return this;
    }

    public UserActivityChange setLargeImageText(String largeImageText) {
        this.largeImageText = largeImageText;
        return this;
    }

    public UserActivityChange setSmallImageText(String smallImageText) {
        this.smallImageText = smallImageText;
        return this;
    }

    public UserActivityChange setLargeImageUrl(String largeImageUrl) {
        this.largeImageUrl = largeImageUrl;
        return this;
    }

    public UserActivityChange setSmallImageUrl(String smallImageUrl) {
        this.smallImageUrl = smallImageUrl;
        return this;
    }

    public UserActivityChange setApplicationId(String applicationId) {
        this.applicationId = applicationId;
        return this;
    }

    public UserActivityChange setChannelId(String channelId) {
        this.channelId = channelId;
        return this;
    }

    public UserActivityChange setTimestamp(String timestamp) {
        this.timestamp = timestamp;
        return this;
    }

    // Helper method to create activity change from Discord Activity
    public static UserActivityChange fromActivity(String userId, String guildId, String changeType, 
                                                 net.dv8tion.jda.api.entities.Activity activity) {
        UserActivityChange change = new UserActivityChange(userId, guildId);
        change.setChangeType(changeType);
        
        if (activity != null) {
            change.setActivityName(activity.getName());
            change.setActivityType(activity.getType().name());
            
            if (activity instanceof net.dv8tion.jda.api.entities.RichPresence) {
                net.dv8tion.jda.api.entities.RichPresence presence = (net.dv8tion.jda.api.entities.RichPresence) activity;
                change.setDetails(presence.getDetails());
                change.setState(presence.getState());
                
                if (presence.getLargeImage() != null) {
                    change.setLargeImageText(presence.getLargeImage().getText());
                    change.setLargeImageUrl(presence.getLargeImage().getUrl());
                }
                
                if (presence.getSmallImage() != null) {
                    change.setSmallImageText(presence.getSmallImage().getText());
                    change.setSmallImageUrl(presence.getSmallImage().getUrl());
                }
                
                change.setApplicationId(presence.getApplicationId());
            }
        }
        
        return change;
    }

    // Helper method to create status change
    public static UserActivityChange fromStatusChange(String userId, String guildId, 
                                                     net.dv8tion.jda.api.OnlineStatus oldStatus, 
                                                     net.dv8tion.jda.api.OnlineStatus newStatus) {
        UserActivityChange change = new UserActivityChange(userId, guildId);
        change.setChangeType("STATUS_CHANGE");
        change.setOldValue(oldStatus != null ? oldStatus.name() : "UNKNOWN");
        change.setNewValue(newStatus != null ? newStatus.name() : "UNKNOWN");
        return change;
    }
}
