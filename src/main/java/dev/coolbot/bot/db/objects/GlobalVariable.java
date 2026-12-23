package dev.coolbot.bot.db.objects;

import java.util.UUID;

/**
 * Represents a global variable that can be accessed across all workflows in a guild.
 * Global variables persist across workflow executions.
 */
public class GlobalVariable extends DBObject {
    private String variableId;
    private String guildId;
    private String name;
    private Object value; // Can be any type (String, Number, Boolean, etc.)
    private String createdBy; // User ID
    private long createdAt;
    private long updatedAt;
    
    public GlobalVariable() {
        super(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.variableId = UUID.randomUUID().toString();
        this.createdAt = System.currentTimeMillis();
        this.updatedAt = this.createdAt;
    }
    
    public GlobalVariable(String guildId, String name, Object value, String createdBy) {
        super(guildId + ":" + UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.variableId = UUID.randomUUID().toString();
        this.guildId = guildId;
        this.name = name;
        this.value = value;
        this.createdBy = createdBy;
        this.createdAt = System.currentTimeMillis();
        this.updatedAt = this.createdAt;
    }
    
    // Getters and Setters
    public String getVariableId() { return variableId; }
    public void setVariableId(String variableId) { 
        this.variableId = variableId;
        if (this.guildId != null && this.variableId != null) {
            this.snowflakeID = this.guildId + ":" + this.variableId;
        }
    }
    
    public String getGuildId() { return guildId; }
    public void setGuildId(String guildId) { 
        this.guildId = guildId;
        if (this.variableId != null && this.guildId != null) {
            this.snowflakeID = this.guildId + ":" + this.variableId;
        }
    }
    
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    
    public Object getValue() { return value; }
    public void setValue(Object value) { 
        this.value = value;
        updateTimestamp();
    }
    
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    
    /**
     * Updates the timestamp for this variable.
     */
    public void updateTimestamp() {
        this.updatedAt = System.currentTimeMillis();
        setLastUpdated(this.updatedAt);
    }
}


