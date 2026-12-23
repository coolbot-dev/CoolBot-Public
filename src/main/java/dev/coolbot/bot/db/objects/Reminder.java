package dev.coolbot.bot.db.objects;

public class Reminder extends DBObject {

    private final String message;
    private final long time;

    private final String reminderID;

    public Reminder(String message, String discordID, long time) {
        super(discordID);
        this.message = message;
        this.time = time;
        reminderID = discordID + time;
    }

    public String getMessage() {
        return message;
    }

    public String getSnowflakeID() {
        return snowflakeID;
    }

    public long getTime() {
        return time;
    }

    public String toString() {
        return "Message:" + message + "DiscordID:" + snowflakeID + "Time:" + time;
    }

    public String getReminderID() {
        return reminderID;
    }
}
