package dev.coolbot.bot.services;

import dev.coolbot.bot.managers.MetricsManager;
import dev.coolbot.bot.utils.Log;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Service for periodic cleanup of old metrics data
 */
public class MetricsCleanupService {

    private static final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "MetricsCleanupService");
        t.setDaemon(true);
        return t;
    });

    private static final long DEFAULT_RETENTION_HOURS = 720; // 30 days (30 * 24 = 720 hours)
    private static volatile boolean isRunning = false;

    static {
        // Schedule cleanup to run every 6 hours
        scheduler.scheduleAtFixedRate(MetricsCleanupService::performCleanup, 1, 6, TimeUnit.HOURS);
        Log.info("MetricsCleanupService scheduled to run every 6 hours");
    }

    /**
     * Perform metrics cleanup
     */
    public static void performCleanup() {
        if (isRunning) {
            Log.debug("Metrics cleanup already running, skipping...");
            return;
        }

        isRunning = true;
        long startTime = System.currentTimeMillis();

        try {
            Log.info("Starting metrics cleanup...");

            // Default retention: 7 days (168 hours) - use EVENT_RETENTION_DAYS from MetricsEventUtils
            long retentionDays = dev.coolbot.bot.db.dbutils.MetricsEventUtils.EVENT_RETENTION_DAYS;
            long retentionHours = Long.parseLong(System.getProperty("metrics.retention.hours",
                String.valueOf(retentionDays * 24)));
            long maxAgeMs = retentionHours * 60 * 60 * 1000;

            // Cleanup metrics counters, timers, and gauges
            MetricsManager.cleanupOldMetrics(maxAgeMs);

            long duration = System.currentTimeMillis() - startTime;
            Log.info(String.format("Metrics cleanup completed in %d ms (retention: %d hours)", duration, retentionHours));

        } catch (Exception e) {
            Log.error("Error during metrics cleanup: " + e.getMessage());
            Log.logStackTrace(e);
        } finally {
            isRunning = false;
        }
    }

    /**
     * Manually trigger cleanup with custom retention period
     */
    public static void performCleanup(long retentionHours) {
        if (isRunning) {
            Log.warn("Cleanup already running, cannot start manual cleanup");
            return;
        }

        isRunning = true;
        long startTime = System.currentTimeMillis();

        try {
            Log.info("Starting manual metrics cleanup (retention: " + retentionHours + " hours)...");

            long maxAgeMs = retentionHours * 60 * 60 * 1000;
            
            // Cleanup metrics counters, timers, and gauges
            MetricsManager.cleanupOldMetrics(maxAgeMs);

            long duration = System.currentTimeMillis() - startTime;
            Log.info(String.format("Manual metrics cleanup completed in %d ms", duration));

        } catch (Exception e) {
            Log.error("Error during manual metrics cleanup: " + e.getMessage());
            Log.logStackTrace(e);
        } finally {
            isRunning = false;
        }
    }

    /**
     * Get cleanup service status
     */
    public static String getStatus() {
        return String.format("MetricsCleanupService [running=%s, next_run=%s]",
            isRunning ? "yes" : "no",
            "every 6 hours");
    }

    /**
     * Shutdown the cleanup service
     */
    public static void shutdown() {
        try {
            scheduler.shutdown();
            if (!scheduler.awaitTermination(30, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
            Log.info("MetricsCleanupService shutdown completed");
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Force immediate cleanup (useful for testing)
     */
    public static void forceCleanup() {
        Log.info("Forcing immediate metrics cleanup...");
        performCleanup(DEFAULT_RETENTION_HOURS);
    }
}

