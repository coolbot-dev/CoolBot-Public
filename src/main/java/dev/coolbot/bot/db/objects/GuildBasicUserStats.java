package dev.coolbot.bot.db.objects;

import java.util.HashMap;
import java.util.Map;

/**
 * Per-guild activity stats: one document per guild (snowflakeID = guildId),
 * with all stats stored as maps keyed by user ID.
 * Used for VC time and message counts without bloating GuildConfig/UserConfig.
 */
public class GuildBasicUserStats extends DBObject {

    private Map<String, Long> timeInVC;
    private Map<String, Long> lastJoinedVC;
    private Map<String, Long> lastLeftVC;
    private Map<String, Integer> messagesSent;
    private Map<String, Long> lastMessageSent;

    public GuildBasicUserStats(String guildId) {
        super(guildId);
        this.timeInVC = new HashMap<>();
        this.lastJoinedVC = new HashMap<>();
        this.lastLeftVC = new HashMap<>();
        this.messagesSent = new HashMap<>();
        this.lastMessageSent = new HashMap<>();
    }

    public String getGuildId() {
        return snowflakeID;
    }

    // --- Message stats ---

    public void addMessage(String userId) {
        if (messagesSent == null) messagesSent = new HashMap<>();
        messagesSent.merge(userId, 1, Integer::sum);
    }

    public void setLastMessage(String userId, long time) {
        if (lastMessageSent == null) lastMessageSent = new HashMap<>();
        lastMessageSent.put(userId, time);
    }

    public int getMessagesSent(String userId) {
        if (messagesSent == null) return 0;
        Integer n = messagesSent.get(userId);
        return n != null ? n : 0;
    }

    public long getLastMessageSent(String userId) {
        if (lastMessageSent == null) return 0L;
        Long t = lastMessageSent.get(userId);
        return t != null ? t : 0L;
    }

    public Map<String, Integer> getMessagesSent() {
        return messagesSent != null ? messagesSent : new HashMap<>();
    }

    public Map<String, Long> getLastMessageSent() {
        return lastMessageSent != null ? lastMessageSent : new HashMap<>();
    }

    // --- VC stats ---

    public void setTimeJoinedVC(String userId, long time) {
        if (timeInVC == null) timeInVC = new HashMap<>();
        if (lastJoinedVC == null) lastJoinedVC = new HashMap<>();
        if (!timeInVC.containsKey(userId)) timeInVC.put(userId, 0L);
        lastJoinedVC.put(userId, time);
    }

    public void setTimeLeftVC(String userId, long time) {
        if (lastLeftVC == null) lastLeftVC = new HashMap<>();
        lastLeftVC.put(userId, time);
    }

    /** Update cumulative time in VC for this user (call after setTimeLeftVC). */
    public void updateTimeInVC(String userId) {
        if (timeInVC == null) timeInVC = new HashMap<>();
        if (lastJoinedVC == null || lastLeftVC == null) return;
        Long joined = lastJoinedVC.get(userId);
        Long left = lastLeftVC.get(userId);
        if (joined != null && left != null) {
            long current = timeInVC.getOrDefault(userId, 0L);
            timeInVC.put(userId, current + (left - joined));
        }
    }

    public long getTimeInVC(String userId) {
        if (timeInVC == null) return 0L;
        Long v = timeInVC.get(userId);
        return v != null ? v : 0L;
    }

    public long getLastJoinedVC(String userId) {
        if (lastJoinedVC == null) return 0L;
        Long v = lastJoinedVC.get(userId);
        return v != null ? v : 0L;
    }

    public long getLastLeftVC(String userId) {
        if (lastLeftVC == null) return 0L;
        Long v = lastLeftVC.get(userId);
        return v != null ? v : 0L;
    }

    public Map<String, Long> getTimeInVC() {
        return timeInVC != null ? timeInVC : new HashMap<>();
    }

    /** For migration: return mutable map of lastJoinedVC by userId. */
    public Map<String, Long> getLastJoinedVCMap() {
        return lastJoinedVC != null ? lastJoinedVC : new HashMap<>();
    }

    /** For migration: return mutable map of lastLeftVC by userId. */
    public Map<String, Long> getLastLeftVCMap() {
        return lastLeftVC != null ? lastLeftVC : new HashMap<>();
    }
}
