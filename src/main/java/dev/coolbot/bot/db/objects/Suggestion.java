package dev.coolbot.bot.db.objects;

import java.util.HashSet;
import java.util.Set;

public class Suggestion extends DBObject {
    public String channelID;
    public Set<String> votesFor;
    public Set<String> votesAgainst;

    public Suggestion(String snowflakeID, String channelID, String authorID) {
        super(snowflakeID);
        this.channelID = channelID;
        votesFor = new HashSet<>();
        votesFor.add(authorID);
        votesAgainst = new HashSet<>();
    }

}
