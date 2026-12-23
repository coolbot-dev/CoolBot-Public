package dev.coolbot.bot.db.objects;

public class MemberConfig extends DBObject {

    private long totalTimeInVC;
    private long lastJoinedVC;
    private long lastLeftVC;

    public MemberConfig(String snowflakeID) {
        super(snowflakeID);
    }


    public long getLastLeftVC() {
        return lastLeftVC;
    }

    public void setLastLeftVC(long lastLeftVC) {
        this.lastLeftVC = lastLeftVC;
    }

    public long getLastJoinedVC() {
        return lastJoinedVC;
    }

    public void setLastJoinedVC(long lastJoinedVC) {
        this.lastJoinedVC = lastJoinedVC;
    }

    public long getTotalTimeInVC() {
        return totalTimeInVC;
    }

    public void setTotalTimeInVC(long totalTimeInVC) {
        this.totalTimeInVC = totalTimeInVC;
    }
}
