package dev.coolbot.bot.db.objects;

public class StarredMessage extends DBObject {

    private final String channelID;
    private final String authorID;
    private final String messageContent;
    private final String guildID;
    private final String starboardMessageID;
    private int stars;


    public StarredMessage(String messageID, String channelID, String authorID, String messageContent, String guildID, String starboardMessageID) {
        super(messageID);
        this.channelID = channelID;
        this.authorID = authorID;
        this.messageContent = messageContent;
        this.guildID = guildID;
        this.starboardMessageID = starboardMessageID;
        this.stars = 1;
    }

    public StarredMessage(String messageID, String channelID, String authorID, String messageContent, String guildID, String starboardMessageID, int stars) {
        super(messageID);
        this.channelID = channelID;
        this.authorID = authorID;
        this.messageContent = messageContent;
        this.guildID = guildID;
        this.starboardMessageID = starboardMessageID;
        this.stars = stars;
    }

    public int getStars() {
        return stars;
    }

    public void addStar() {
        this.stars++;
    }

    public void removeStar() {
        this.stars--;
    }

    public String getMessageContent() {
        return messageContent;
    }

    public String getAuthorID() {
        return authorID;
    }

    public String getChannelID() {
        return channelID;
    }

    public String getSnowflakeID() {
        return snowflakeID;
    }

    public String getGuildID() {
        return guildID;
    }

    public String toString() {
        return "ID:" + snowflakeID + ":AuthorID:" + authorID + ":Content:" + messageContent;
    }

    public String getStarboardMessageID() {
        return starboardMessageID;
    }

    public String getURI() {
        return "https://discord.com/channels/" + this.getGuildID() + "/" + this.getChannelID() + "/" + this.getSnowflakeID();
    }
}
