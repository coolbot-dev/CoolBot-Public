package dev.coolbot.bot.db.objects;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

public class GuildActivity extends DBObject{

    public static final String BOOTSTRAP_EVENT = "ActivityProfileCreation";

    private String lastActive;
    private String lastEvent;
    private List<String> roleIDs;
    private boolean isActive;
    private boolean hasRecordedActivity;
    int inactiveCount = 0;



    public GuildActivity(String snowflakeID){
        super(snowflakeID);
        this.roleIDs = new ArrayList<>();
        this.lastActive = ZonedDateTime.now().minusDays(7).toString();
        this.lastEvent = BOOTSTRAP_EVENT;
        this.isActive = true;
        this.hasRecordedActivity = false;
        this.inactiveCount = 0;

    }

    public int getInactiveCount() {
        return inactiveCount;
    }

    public boolean isActive() {
        return isActive;
    }

    public GuildActivity setActive(boolean active) {
        isActive = active;
        if(!active){
            inactiveCount ++;
        }
        return this;
    }

    public String getLastEvent() {
        return lastEvent;
    }

    public boolean hasRecordedActivity() {
        if (hasRecordedActivity) {
            return true;
        }
        return lastEvent != null && !lastEvent.isBlank() && !BOOTSTRAP_EVENT.equalsIgnoreCase(lastEvent);
    }

    public GuildActivity setHasRecordedActivity(boolean hasRecordedActivity) {
        this.hasRecordedActivity = hasRecordedActivity;
        return this;
    }

    public ZonedDateTime getLastActive() {
        return ZonedDateTime.parse(lastActive);
    }

    public GuildActivity setRoleIDs(List<String> roleIDs) {
        this.roleIDs = roleIDs;
        return this;
    }

    public List<String> getRoleIDs() {
        return roleIDs;
    }

    public GuildActivity setLastActive(ZonedDateTime lastActive, String lastEvent) {
        this.lastActive = lastActive.toString();
        this.lastEvent = lastEvent;
        return this;
    }

    public GuildActivity recordActivity(ZonedDateTime lastActive, String lastEvent) {
        this.lastActive = lastActive.toString();
        this.lastEvent = lastEvent;
        this.hasRecordedActivity = true;
        this.isActive = true;
        return this;
    }
}
