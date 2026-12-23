package dev.coolbot.bot.db.objects;

import java.util.UUID;

/**
 * Represents an API key that users can create for programmatic access to the API.
 * API keys are scoped to a guild and can have specific permissions.
 */
public class ApiKey extends DBObject {
    private String keyId;
    private String guildId;
    private String userId; // User who created the key
    private String name; // User-friendly name for the key
    private String keyHash; // Hashed version of the API key (for storage)
    private String keyPrefix; // First 8 characters of the key (for display)
    private long createdAt;
    private long lastUsedAt; // Last time the key was used
    private boolean isActive;
    private String[] allowedEndpoints; // Optional: restrict to specific endpoints (null = all allowed)
    
    public ApiKey() {
        super(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.keyId = UUID.randomUUID().toString();
        this.createdAt = System.currentTimeMillis();
        this.lastUsedAt = 0;
        this.isActive = true;
        this.allowedEndpoints = null; // null means all endpoints allowed
    }
    
    public ApiKey(String guildId, String userId, String name, String keyHash, String keyPrefix) {
        super(guildId + ":" + UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.keyId = UUID.randomUUID().toString();
        this.guildId = guildId;
        this.userId = userId;
        this.name = name;
        this.keyHash = keyHash;
        this.keyPrefix = keyPrefix;
        this.createdAt = System.currentTimeMillis();
        this.lastUsedAt = 0;
        this.isActive = true;
        this.allowedEndpoints = null;
    }
    
    // Getters and Setters
    public String getKeyId() { return keyId; }
    public void setKeyId(String keyId) { 
        this.keyId = keyId;
        if (this.guildId != null && this.keyId != null) {
            this.snowflakeID = this.guildId + ":" + this.keyId;
        }
    }
    
    public String getGuildId() { return guildId; }
    public void setGuildId(String guildId) { 
        this.guildId = guildId;
        if (this.keyId != null && this.guildId != null) {
            this.snowflakeID = this.guildId + ":" + this.keyId;
        }
    }
    
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    
    public String getKeyHash() { return keyHash; }
    public void setKeyHash(String keyHash) { this.keyHash = keyHash; }
    
    public String getKeyPrefix() { return keyPrefix; }
    public void setKeyPrefix(String keyPrefix) { this.keyPrefix = keyPrefix; }
    
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    
    public long getLastUsedAt() { return lastUsedAt; }
    public void setLastUsedAt(long lastUsedAt) { this.lastUsedAt = lastUsedAt; }
    
    public boolean isActive() { return isActive; }
    public void setActive(boolean active) { this.isActive = active; }
    
    public String[] getAllowedEndpoints() { return allowedEndpoints; }
    public void setAllowedEndpoints(String[] allowedEndpoints) { this.allowedEndpoints = allowedEndpoints; }
    
    /**
     * Updates the last used timestamp.
     */
    public void updateLastUsed() {
        this.lastUsedAt = System.currentTimeMillis();
        setLastUpdated(this.lastUsedAt);
    }
}

