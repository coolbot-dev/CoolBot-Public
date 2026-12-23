package dev.coolbot.bot.db.objects;

import java.util.HashMap;
import java.util.Map;

public class ReactionRole extends DBObject {

    private final String channelSnowflakeID;
    // emoteString, roleID
    private final Map<String, String> rolesInMessage;


    public ReactionRole(String snowflakeID, String channelSnowflakeID, String roleSnowflakeID, String emoteString) {
        super(snowflakeID);
        this.channelSnowflakeID = channelSnowflakeID;
        rolesInMessage = new HashMap<>();
        rolesInMessage.put(emoteString, roleSnowflakeID);

    }


    public String getChannelSnowflakeID() {
        return channelSnowflakeID;
    }

    public void addReactionRole(String emoteString, String roleID) {
        this.rolesInMessage.put(emoteString, roleID);
    }

    public boolean removeReactionRole(String emoteString) {
        this.rolesInMessage.remove(emoteString);

        return this.rolesInMessage.size() == 0;
    }

    public Map<String, String> getRolesInMessage() {
        return rolesInMessage;
    }

    @Override
    public String toString() {
        return "C:" + channelSnowflakeID + "M:" + snowflakeID;
    }
}
