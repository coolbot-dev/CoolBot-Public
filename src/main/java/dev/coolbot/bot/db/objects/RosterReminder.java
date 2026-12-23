package dev.coolbot.bot.db.objects;

public class RosterReminder extends DBObject {
    
    private String rosterId;
    private String guildId;
    private boolean remind60;
    private boolean remind45;
    private boolean remind30;
    private boolean remind15;
    private boolean remind5;
    
    // Track when each reminder was last sent (timestamp in milliseconds)
    private long lastSent60 = 0;
    private long lastSent45 = 0;
    private long lastSent30 = 0;
    private long lastSent15 = 0;
    private long lastSent5 = 0;

    public RosterReminder(String userId, String rosterId, String guildId) {
        super(userId + ":" + rosterId);
        this.rosterId = rosterId;
        this.guildId = guildId;
        this.remind60 = false;
        this.remind45 = false;
        this.remind30 = false;
        this.remind15 = false;
        this.remind5 = false;
        this.lastSent60 = 0;
        this.lastSent45 = 0;
        this.lastSent30 = 0;
        this.lastSent15 = 0;
        this.lastSent5 = 0;
    }

    public String getRosterId() {
        return rosterId;
    }

    public void setRosterId(String rosterId) {
        this.rosterId = rosterId;
    }

    public String getGuildId() {
        return guildId;
    }

    public void setGuildId(String guildId) {
        this.guildId = guildId;
    }

    public boolean isRemind60() {
        return remind60;
    }

    public void setRemind60(boolean remind60) {
        this.remind60 = remind60;
    }

    public boolean isRemind45() {
        return remind45;
    }

    public void setRemind45(boolean remind45) {
        this.remind45 = remind45;
    }

    public boolean isRemind30() {
        return remind30;
    }

    public void setRemind30(boolean remind30) {
        this.remind30 = remind30;
    }

    public boolean isRemind15() {
        return remind15;
    }

    public void setRemind15(boolean remind15) {
        this.remind15 = remind15;
    }

    public boolean isRemind5() {
        return remind5;
    }

    public void setRemind5(boolean remind5) {
        this.remind5 = remind5;
    }

    public boolean shouldRemind(int minutes) {
        switch (minutes) {
            case 60: return remind60;
            case 45: return remind45;
            case 30: return remind30;
            case 15: return remind15;
            case 5: return remind5;
            default: return false;
        }
    }

    public void setReminder(int minutes, boolean value) {
        switch (minutes) {
            case 60: this.remind60 = value; break;
            case 45: this.remind45 = value; break;
            case 30: this.remind30 = value; break;
            case 15: this.remind15 = value; break;
            case 5: this.remind5 = value; break;
        }
    }
    
    public boolean wasRecentlySent(int minutes, long currentTime) {
        long lastSent = getLastSent(minutes);
        return lastSent > 0 && (currentTime - lastSent) < 300000; // Within last 5 minutes
    }
    
    public void markAsSent(int minutes, long timestamp) {
        switch (minutes) {
            case 60: this.lastSent60 = timestamp; break;
            case 45: this.lastSent45 = timestamp; break;
            case 30: this.lastSent30 = timestamp; break;
            case 15: this.lastSent15 = timestamp; break;
            case 5: this.lastSent5 = timestamp; break;
        }
        updateSelf();
    }
    
    private long getLastSent(int minutes) {
        switch (minutes) {
            case 60: return lastSent60;
            case 45: return lastSent45;
            case 30: return lastSent30;
            case 15: return lastSent15;
            case 5: return lastSent5;
            default: return 0;
        }
    }
}

