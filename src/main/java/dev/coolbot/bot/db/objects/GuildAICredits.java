package dev.coolbot.bot.db.objects;

/**
 * Credit balance per guild.
 * Stored in collection "guild_ai_credits".
 */
public class GuildAICredits extends DBObject {
    private String guildId;
    private long freeTokensRemaining; // Monthly free allocation remaining
    private long freeTokensAllocated; // Total allocated this month (for tracking)
    private long freeTokensResetDate; // Next reset timestamp (milliseconds)
    private double paidCredits; // Purchased credits in token units
    private long totalTokensUsed; // Lifetime usage
    private long lastUpdated;

    public GuildAICredits() {
        super(null);
    }

    public GuildAICredits(String guildId) {
        super(guildId);
        this.guildId = guildId;
        this.freeTokensRemaining = 0;
        this.freeTokensAllocated = 0;
        this.freeTokensResetDate = 0;
        this.paidCredits = 0.0;
        this.totalTokensUsed = 0;
        this.lastUpdated = System.currentTimeMillis();
    }

    // Getters and setters
    public String getGuildId() { return guildId; }
    public void setGuildId(String guildId) { this.guildId = guildId; }

    public long getFreeTokensRemaining() { return freeTokensRemaining; }
    public void setFreeTokensRemaining(long freeTokensRemaining) { 
        this.freeTokensRemaining = freeTokensRemaining;
        this.lastUpdated = System.currentTimeMillis();
    }

    public long getFreeTokensAllocated() { return freeTokensAllocated; }
    public void setFreeTokensAllocated(long freeTokensAllocated) { 
        this.freeTokensAllocated = freeTokensAllocated;
    }

    public long getFreeTokensResetDate() { return freeTokensResetDate; }
    public void setFreeTokensResetDate(long freeTokensResetDate) { 
        this.freeTokensResetDate = freeTokensResetDate;
    }

    public double getPaidCredits() { return paidCredits; }
    public void setPaidCredits(double paidCredits) { 
        this.paidCredits = paidCredits;
        this.lastUpdated = System.currentTimeMillis();
    }

    public long getTotalTokensUsed() { return totalTokensUsed; }
    public void setTotalTokensUsed(long totalTokensUsed) { 
        this.totalTokensUsed = totalTokensUsed;
    }

    public long getLastUpdated() { return lastUpdated; }
    public void setLastUpdated(long lastUpdated) { this.lastUpdated = lastUpdated; }

    @Override
    public int getCurrentVersion() {
        return 1;
    }
}
