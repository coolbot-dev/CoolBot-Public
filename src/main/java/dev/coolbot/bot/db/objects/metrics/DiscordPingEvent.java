package dev.coolbot.bot.db.objects.metrics;

import dev.coolbot.bot.db.objects.DBObject;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Individual Discord gateway ping event for detailed latency tracking.
 * Stored frequently (every 30-60 seconds) for high-resolution latency graphs.
 */
public class DiscordPingEvent extends DBObject {
    
    private long timestamp;
    private int shardId;
    private long gatewayPingMs;  // Gateway ping
    private long websocketPingMs;  // WebSocket ping (separate from gateway)
    private Long restPingMs;  // REST API ping (nullable, may not be available)
    private String shardStatus;
    private int guildCount;
    private int usersCached;
    
    // For detecting Discord issues vs bot issues
    private boolean isHighLatency;      // > 200ms
    private boolean isVeryHighLatency;  // > 500ms
    private boolean isCriticalLatency;  // > 1000ms
    
    public DiscordPingEvent() {
        super(UUID.randomUUID().toString());
        this.timestamp = System.currentTimeMillis();
    }
    
    public DiscordPingEvent(int shardId, long gatewayPingMs, long websocketPingMs, String status) {
        super(UUID.randomUUID().toString());
        this.timestamp = System.currentTimeMillis();
        this.shardId = shardId;
        this.gatewayPingMs = gatewayPingMs;
        this.websocketPingMs = websocketPingMs;
        this.shardStatus = status;
        
        // Set latency flags based on gateway ping
        this.isHighLatency = gatewayPingMs > 200;
        this.isVeryHighLatency = gatewayPingMs > 500;
        this.isCriticalLatency = gatewayPingMs > 1000;
    }
    
    // Builder-style setters
    public DiscordPingEvent setTimestamp(long timestamp) {
        this.timestamp = timestamp;
        return this;
    }
    
    public DiscordPingEvent setShardId(int shardId) {
        this.shardId = shardId;
        return this;
    }
    
    public DiscordPingEvent setGatewayPingMs(long gatewayPingMs) {
        this.gatewayPingMs = gatewayPingMs;
        this.isHighLatency = gatewayPingMs > 200;
        this.isVeryHighLatency = gatewayPingMs > 500;
        this.isCriticalLatency = gatewayPingMs > 1000;
        return this;
    }
    
    public DiscordPingEvent setWebsocketPingMs(long websocketPingMs) {
        this.websocketPingMs = websocketPingMs;
        return this;
    }
    
    public DiscordPingEvent setShardStatus(String shardStatus) {
        this.shardStatus = shardStatus;
        return this;
    }
    
    public DiscordPingEvent setGuildCount(int guildCount) {
        this.guildCount = guildCount;
        return this;
    }
    
    public DiscordPingEvent setUsersCached(int usersCached) {
        this.usersCached = usersCached;
        return this;
    }
    
    public DiscordPingEvent setRestPingMs(Long restPingMs) {
        this.restPingMs = restPingMs;
        return this;
    }
    
    // Getters
    public long getTimestamp() { return timestamp; }
    public int getShardId() { return shardId; }
    public long getGatewayPingMs() { return gatewayPingMs; }
    public long getWebsocketPingMs() { return websocketPingMs; }
    @Deprecated
    public long getPingMs() { return gatewayPingMs; }  // Backward compatibility
    public String getShardStatus() { return shardStatus; }
    public int getGuildCount() { return guildCount; }
    public int getUsersCached() { return usersCached; }
    public Long getRestPingMs() { return restPingMs; }
    public boolean isHighLatency() { return isHighLatency; }
    public boolean isVeryHighLatency() { return isVeryHighLatency; }
    public boolean isCriticalLatency() { return isCriticalLatency; }
    
    /**
     * Get latency category for grouping (based on gateway ping)
     */
    public String getLatencyCategory() {
        if (gatewayPingMs <= 50) return "excellent";
        if (gatewayPingMs <= 100) return "good";
        if (gatewayPingMs <= 200) return "normal";
        if (gatewayPingMs <= 500) return "high";
        if (gatewayPingMs <= 1000) return "very_high";
        return "critical";
    }
    
    /**
     * Convert to map for API response
     */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new HashMap<>();
        map.put("timestamp", timestamp);
        map.put("shardId", shardId);
        map.put("gatewayPingMs", gatewayPingMs);
        map.put("websocketPingMs", websocketPingMs);
        map.put("restPingMs", restPingMs);
        map.put("pingMs", gatewayPingMs);  // Backward compatibility
        map.put("status", shardStatus);
        map.put("guildCount", guildCount);
        map.put("usersCached", usersCached);
        map.put("latencyCategory", getLatencyCategory());
        map.put("isHighLatency", isHighLatency);
        map.put("isVeryHighLatency", isVeryHighLatency);
        map.put("isCriticalLatency", isCriticalLatency);
        return map;
    }
}
