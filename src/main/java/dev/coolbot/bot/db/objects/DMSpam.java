package dev.coolbot.bot.db.objects;

public class DMSpam {

    String discordID;
    String message;
    int total;
    String GUID;

    public DMSpam(String discordID, String message, int total, String GUID) {
        this.discordID = discordID;
        this.message = message;
        this.total = total;
        this.GUID = GUID;
    }

    public String getDiscordID() {
        return discordID;
    }

    public String getMessage() {
        return message;
    }

    public int getTotal() {
        return total;
    }

    public String getGUID() {
        return GUID;
    }

}
