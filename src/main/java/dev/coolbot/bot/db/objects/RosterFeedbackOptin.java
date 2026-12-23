package dev.coolbot.bot.db.objects;

public class RosterFeedbackOptin extends DBObject {
    
    private boolean optedIn;

    public RosterFeedbackOptin(String userId, String guildId) {
        super(userId + ":" + guildId);
        this.optedIn = true; // Default to opted-in
    }

    public boolean isOptedIn() {
        return optedIn;
    }

    public void setOptedIn(boolean optedIn) {
        this.optedIn = optedIn;
    }
}

