package dev.coolbot.bot.db.objects;

import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

/**
 * Tracks update history for audit trail and metrics.
 * Stored in collection "update_history".
 */
public class UpdateHistory extends DBObject {
    
    private String updateId; // Unique ID for this update attempt
    private String fromVersion; // Version we're updating from
    private String toVersion; // Version we're updating to
    private String status; // "SUCCESS", "FAILED", "ROLLED_BACK", "ABORTED"
    private String startedAt; // ISO-8601 UTC timestamp
    private String completedAt; // ISO-8601 UTC timestamp (null if not completed)
    private long durationMs; // Duration in milliseconds
    
    // Metrics
    private long jdaConnectionTimeMs; // Time for JDA to connect
    private long cacheFlushTimeMs; // Time to flush caches
    private long cacheReloadTimeMs; // Time to reload caches
    private boolean healthCheckPassed; // Whether health checks passed
    private int healthCheckAttempts; // Number of health check attempts
    
    // Failure details
    private String failureReason; // Reason for failure if status is FAILED
    private String failureStage; // Stage where failure occurred (e.g., "PRE_FLIGHT", "READY_CHECK", "CACHE_FLUSH")
    private String errorMessage; // Error message if any
    
    // Rollback info
    private boolean rolledBack; // Whether update was rolled back
    private String rollbackReason; // Reason for rollback
    
    public UpdateHistory(String fromVersion, String toVersion) {
        super(java.util.UUID.randomUUID().toString()); // Call DBObject constructor with updateId
        this.updateId = this.snowflakeID; // Set updateId to match snowflakeID
        this.fromVersion = fromVersion;
        this.toVersion = toVersion;
        this.status = "IN_PROGRESS";
        this.startedAt = java.time.Instant.now().toString();
        this.healthCheckPassed = false;
        this.healthCheckAttempts = 0;
        this.rolledBack = false;
    }
    
    // Getters and setters
    public String getUpdateId() { return updateId; }
    public void setUpdateId(String updateId) { this.updateId = updateId; }
    
    public String getFromVersion() { return fromVersion; }
    public void setFromVersion(String fromVersion) { this.fromVersion = fromVersion; }
    
    public String getToVersion() { return toVersion; }
    public void setToVersion(String toVersion) { this.toVersion = toVersion; }
    
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    
    public String getStartedAt() { return startedAt; }
    public void setStartedAt(String startedAt) { this.startedAt = startedAt; }
    
    public String getCompletedAt() { return completedAt; }
    public void setCompletedAt(String completedAt) { this.completedAt = completedAt; }
    
    public long getDurationMs() { return durationMs; }
    public void setDurationMs(long durationMs) { this.durationMs = durationMs; }
    
    public long getJdaConnectionTimeMs() { return jdaConnectionTimeMs; }
    public void setJdaConnectionTimeMs(long jdaConnectionTimeMs) { this.jdaConnectionTimeMs = jdaConnectionTimeMs; }
    
    public long getCacheFlushTimeMs() { return cacheFlushTimeMs; }
    public void setCacheFlushTimeMs(long cacheFlushTimeMs) { this.cacheFlushTimeMs = cacheFlushTimeMs; }
    
    public long getCacheReloadTimeMs() { return cacheReloadTimeMs; }
    public void setCacheReloadTimeMs(long cacheReloadTimeMs) { this.cacheReloadTimeMs = cacheReloadTimeMs; }
    
    public boolean isHealthCheckPassed() { return healthCheckPassed; }
    public void setHealthCheckPassed(boolean healthCheckPassed) { this.healthCheckPassed = healthCheckPassed; }
    
    public int getHealthCheckAttempts() { return healthCheckAttempts; }
    public void setHealthCheckAttempts(int healthCheckAttempts) { this.healthCheckAttempts = healthCheckAttempts; }
    
    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
    
    public String getFailureStage() { return failureStage; }
    public void setFailureStage(String failureStage) { this.failureStage = failureStage; }
    
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    
    public boolean isRolledBack() { return rolledBack; }
    public void setRolledBack(boolean rolledBack) { this.rolledBack = rolledBack; }
    
    public String getRollbackReason() { return rollbackReason; }
    public void setRollbackReason(String rollbackReason) { this.rollbackReason = rollbackReason; }
    
    /**
     * Marks the update as completed with success status.
     */
    public void markSuccess() {
        this.status = "SUCCESS";
        this.completedAt = java.time.Instant.now().toString();
        if (this.startedAt != null) {
            try {
                long start = java.time.Instant.parse(this.startedAt).toEpochMilli();
                long end = java.time.Instant.parse(this.completedAt).toEpochMilli();
                this.durationMs = end - start;
            } catch (Exception e) {
                // Ignore parsing errors
            }
        }
    }
    
    /**
     * Marks the update as failed with reason and stage.
     */
    public void markFailed(String failureStage, String failureReason, String errorMessage) {
        this.status = "FAILED";
        this.failureStage = failureStage;
        this.failureReason = failureReason;
        this.errorMessage = errorMessage;
        this.completedAt = java.time.Instant.now().toString();
        if (this.startedAt != null) {
            try {
                long start = java.time.Instant.parse(this.startedAt).toEpochMilli();
                long end = java.time.Instant.parse(this.completedAt).toEpochMilli();
                this.durationMs = end - start;
            } catch (Exception e) {
                // Ignore parsing errors
            }
        }
    }
    
    /**
     * Marks the update as aborted.
     */
    public void markAborted(String reason) {
        this.status = "ABORTED";
        this.failureReason = reason;
        this.completedAt = java.time.Instant.now().toString();
        if (this.startedAt != null) {
            try {
                long start = java.time.Instant.parse(this.startedAt).toEpochMilli();
                long end = java.time.Instant.parse(this.completedAt).toEpochMilli();
                this.durationMs = end - start;
            } catch (Exception e) {
                // Ignore parsing errors
            }
        }
    }
    
    @Override
    public String getSnowflakeID() {
        return updateId;
    }
    
    @Override
    public DBObject updateSelf() {
        try {
            Document doc = Document.parse(GsonUtils.getGson().toJson(this));
            dev.coolbot.bot.Bot.database.getCollection("update_history").replaceOne(
                new org.bson.Document("updateId", updateId),
                doc,
                new com.mongodb.client.model.ReplaceOptions().upsert(true)
            );
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.error("Failed to save update history: " + e.getMessage());
        }
        return this;
    }
}

