package dev.coolbot.bot.db.objects;

import java.util.UUID;

/**
 * Represents a version snapshot of a workflow.
 * Keeps last 5 versions per workflow for rollback capability.
 */
public class WorkflowVersion extends DBObject {
    private String versionId;
    private Workflow workflowData; // Snapshot of the workflow at this version
    private long createdAt;
    private String createdBy; // User ID
    
    public WorkflowVersion() {
        super(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.versionId = UUID.randomUUID().toString();
        this.createdAt = System.currentTimeMillis();
    }
    
    public WorkflowVersion(String snowflakeID, int version, Workflow workflowData, String createdBy) {
        super(snowflakeID + ":" + version);
        this.versionId = UUID.randomUUID().toString();
        // Store composite format in both parent and child snowflakeID fields
        this.snowflakeID = snowflakeID + ":" + version;
        this.version = version;
        this.workflowData = workflowData;
        this.createdBy = createdBy;
        this.createdAt = System.currentTimeMillis();
    }
    
    // Getters and Setters
    public String getVersionId() { return versionId; }
    public void setVersionId(String versionId) { this.versionId = versionId; }
    
    /**
     * Gets the workflow snowflakeID (without version suffix).
     */
    public String getWorkflowSnowflakeID() {
        if (snowflakeID != null && snowflakeID.contains(":")) {
            return snowflakeID.substring(0, snowflakeID.indexOf(":"));
        }
        return snowflakeID;
    }
    
    /**
     * Gets the full snowflakeID (with version suffix) - this is what's stored in DB.
     */
    public String getSnowflakeID() { 
        return snowflakeID; 
    }
    
    public WorkflowVersion setSnowflakeID(String snowflakeID) {
        this.snowflakeID = snowflakeID;
        // Also update parent's snowflakeID to match
        super.setSnowflakeID(snowflakeID);
        return this;
    }
    
    public int getVersion() { return version; }
    public void setVersion(int version) { 
        this.version = version;
        // Update both parent and child snowflakeID to composite format
        String workflowId = getWorkflowSnowflakeID();
        if (workflowId != null && this.version > 0) {
            String compositeId = workflowId + ":" + this.version;
            this.snowflakeID = compositeId;
            super.setSnowflakeID(compositeId);
        }
    }
    
    public Workflow getWorkflowData() { return workflowData; }
    public void setWorkflowData(Workflow workflowData) { this.workflowData = workflowData; }
    
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
}

