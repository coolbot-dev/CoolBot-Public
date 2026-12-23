package dev.coolbot.bot.db.objects;

public class RosterNotificationOptin extends DBObject {
    
    private boolean optedIn;

    public RosterNotificationOptin(String userId, String guildId) {
        super(userId + ":" + guildId);
        this.optedIn = false;
    }

    public boolean isOptedIn() {
        return optedIn;
    }

    public void setOptedIn(boolean optedIn) {
        this.optedIn = optedIn;
    }
}















