package dev.coolbot.bot.utils;

import dev.coolbot.bot.db.objects.UpdateHistory;

/**
 * Tracks metrics during update process.
 * Provides timing and status information for telemetry.
 */
public class UpdateMetrics {
    private final UpdateHistory history;
    private final long startTime;
    private long jdaConnectionStartTime;
    private long cacheFlushStartTime;
    private long cacheReloadStartTime;
    
    public UpdateMetrics(String fromVersion, String toVersion) {
        this.history = new UpdateHistory(fromVersion, toVersion);
        this.startTime = System.currentTimeMillis();
        this.history.updateSelf(); // Save initial record
    }
    
    /**
     * Records the start of JDA connection.
     */
    public void recordJdaConnectionStart() {
        this.jdaConnectionStartTime = System.currentTimeMillis();
    }
    
    /**
     * Records the completion of JDA connection.
     */
    public void recordJdaConnectionComplete() {
        if (jdaConnectionStartTime > 0) {
            long duration = System.currentTimeMillis() - jdaConnectionStartTime;
            history.setJdaConnectionTimeMs(duration);
            history.updateSelf();
            Log.debug("JDA connection took " + duration + "ms");
        }
    }
    
    /**
     * Records the start of cache flush.
     */
    public void recordCacheFlushStart() {
        this.cacheFlushStartTime = System.currentTimeMillis();
    }
    
    /**
     * Records the completion of cache flush.
     */
    public void recordCacheFlushComplete() {
        if (cacheFlushStartTime > 0) {
            long duration = System.currentTimeMillis() - cacheFlushStartTime;
            history.setCacheFlushTimeMs(duration);
            history.updateSelf();
            Log.debug("Cache flush took " + duration + "ms");
        }
    }
    
    /**
     * Records the start of cache reload.
     */
    public void recordCacheReloadStart() {
        this.cacheReloadStartTime = System.currentTimeMillis();
    }
    
    /**
     * Records the completion of cache reload.
     */
    public void recordCacheReloadComplete() {
        if (cacheReloadStartTime > 0) {
            long duration = System.currentTimeMillis() - cacheReloadStartTime;
            history.setCacheReloadTimeMs(duration);
            history.updateSelf();
            Log.debug("Cache reload took " + duration + "ms");
        }
    }
    
    /**
     * Records a health check attempt.
     */
    public void recordHealthCheckAttempt(boolean passed) {
        history.setHealthCheckAttempts(history.getHealthCheckAttempts() + 1);
        if (passed) {
            history.setHealthCheckPassed(true);
        }
        history.updateSelf();
    }
    
    /**
     * Marks the update as successful.
     */
    public void markSuccess() {
        history.markSuccess();
        history.updateSelf();
        
        // Log metrics summary
        Log.info("Update completed successfully:");
        Log.info("  Duration: " + history.getDurationMs() + "ms");
        Log.info("  JDA connection: " + history.getJdaConnectionTimeMs() + "ms");
        Log.info("  Cache flush: " + history.getCacheFlushTimeMs() + "ms");
        Log.info("  Cache reload: " + history.getCacheReloadTimeMs() + "ms");
        Log.info("  Health checks: " + history.getHealthCheckAttempts() + " attempts, passed: " + history.isHealthCheckPassed());
    }
    
    /**
     * Marks the update as failed.
     */
    public void markFailed(String failureStage, String failureReason, String errorMessage) {
        history.markFailed(failureStage, failureReason, errorMessage);
        history.updateSelf();
        
        Log.error("Update failed:");
        Log.error("  Stage: " + failureStage);
        Log.error("  Reason: " + failureReason);
        Log.error("  Duration: " + history.getDurationMs() + "ms");
        if (errorMessage != null) {
            Log.error("  Error: " + errorMessage);
        }
    }
    
    /**
     * Marks the update as aborted.
     */
    public void markAborted(String reason) {
        history.markAborted(reason);
        history.updateSelf();
        
        Log.warn("Update aborted: " + reason);
        Log.warn("  Duration: " + history.getDurationMs() + "ms");
    }
    
    /**
     * Marks the update as rolled back.
     */
    public void markRolledBack(String reason) {
        history.setRolledBack(true);
        history.setRollbackReason(reason);
        history.setStatus("ROLLED_BACK");
        history.setCompletedAt(java.time.Instant.now().toString());
        history.updateSelf();
        
        Log.warn("Update rolled back: " + reason);
        Log.warn("  Duration: " + history.getDurationMs() + "ms");
    }
    
    /**
     * Gets the update history record.
     */
    public UpdateHistory getHistory() {
        return history;
    }
    
    /**
     * Gets the total elapsed time since update started.
     */
    public long getElapsedTimeMs() {
        return System.currentTimeMillis() - startTime;
    }
}

