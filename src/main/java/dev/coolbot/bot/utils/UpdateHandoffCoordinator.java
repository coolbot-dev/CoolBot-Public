package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single place zero-downtime handoff settles after the old JVM releases (TCP or log-tail fallback).
 * Idempotent - only the first invocation runs post-handoff work.
 */
public final class UpdateHandoffCoordinator {

    private static final AtomicBoolean applied = new AtomicBoolean(false);
    /**
     * Never use {@link Bot#scheduler} for post-handoff API startup: that pool is shared with long-running
     * {@code execute} work; a full pool can delay {@code schedule} tasks for many seconds and look like “API never starts”.
     */
    private static final ScheduledExecutorService API_HANDOFF_SCHEDULER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "CoolBot-API-Handoff");
        t.setDaemon(true);
        return t;
    });

    private UpdateHandoffCoordinator() {}

    public static boolean handoffAlreadyApplied() {
        return applied.get();
    }

    /**
     * @param reason telemetry only (tcp_shutdown_complete vs log watcher)
     * @param serverSocket ref from ReadySignalServer (may be null)
     */
    public static void tryApplyOldProcessReleased(String reason, ServerSocket serverSocket) {
        if (!applied.compareAndSet(false, true)) {
            return;
        }
        Log.info("Update handoff applied (" + reason + ") - proceeding with readiness + API startup");
        UpdateHandoffLogWatcher.cancelWatching();

        ReadySignalServer.applyHandoffStateFlags();

        // Cache / history bookkeeping (same as TCP path formerly in ReadySignalServer)
        Bot.scheduler.execute(() -> {
            try {
                Thread.sleep(500);
                if (Bot.mongoClient == null || Bot.database == null) {
                    Log.error("MongoDB client or database is null - cannot run post-handoff DB tasks");
                    return;
                }
                try {
                    Bot.database.runCommand(new org.bson.Document("ping", 1));
                    Log.debug("MongoDB connection verified - post-handoff");
                } catch (IllegalStateException e) {
                    Log.error("MongoDB connection is not open - skipping post-handoff history touch: " + e.getMessage());
                    return;
                } catch (Exception e) {
                    Log.error("MongoDB connection check failed - skipping post-handoff history touch: " + e.getMessage());
                    return;
                }

                Log.info("Old process shutdown acknowledged - caches loaded on demand");
                try {
                    var latestUpdate = Bot.database.getCollection("update_history")
                            .find()
                            .sort(new org.bson.Document("startedAt", -1))
                            .limit(1)
                            .first();
                    if (latestUpdate != null) {
                        latestUpdate.put("cacheReloadTimeMs", 0L);
                        Bot.database.getCollection("update_history")
                                .replaceOne(new org.bson.Document("updateId", latestUpdate.getString("updateId")), latestUpdate);
                    }
                } catch (Exception e) {
                    Log.debug("Could not update cache reload time in history: " + e.getMessage());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                Log.error("Post-handoff work interrupted");
            } catch (Exception e) {
                Log.error("Error in post-handoff DB tasks: " + e.getMessage());
                Log.logStackTrace(e);
            }
        });

        Bot.setReadyWithInitializationComplete(true);
        Log.info("Bot is now ready - old process release observed (" + reason + ")");

        if (Bot.config.isPublicOnInternet && !Bot.apiManagerInitialized) {
            Log.info("Handoff: scheduling public APIManager on dedicated thread in 1s (reason=" + reason + ") - "
                    + "isPublicOnInternet=true apiManagerInitialized=false");
            API_HANDOFF_SCHEDULER.schedule(
                    HandoffScheduledTasks.guard("api-after-handoff", () -> startApiManagerAfterHandoffWithRetries(reason, 1)),
                    1,
                    TimeUnit.SECONDS);
        } else if (Bot.apiManagerInitialized) {
            Log.info("API Manager already initialized, skipping");
        } else {
            Log.info("Handoff: skipping APIManager - isPublicOnInternet=false (check GUI / config.json - public bot must be enabled for Spark after update)");
        }

        Bot.scheduler.schedule(() -> {
            try {
                if (serverSocket != null && !serverSocket.isClosed()) {
                    serverSocket.close();
                    Log.info("Ready signal server closed after handoff (" + reason + ")");
                }
            } catch (IOException e) {
                Log.error("Error closing ready signal server: " + e.getMessage());
            }
        }, 500, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    /**
     * Spark may fail to bind if the old process still holds the port for a few hundred ms; retry a few times.
     */
    private static void startApiManagerAfterHandoffWithRetries(String reason, int attempt) {
        if (!Bot.config.isPublicOnInternet) {
            Log.warn("APIManager handoff attempt " + attempt + " skipped - isPublicOnInternet=false");
            return;
        }
        if (Bot.apiManagerInitialized) {
            Log.debug("APIManager handoff attempt " + attempt + " skipped - already initialized");
            return;
        }
        try {
            Log.info("Initializing API Manager after handoff (" + reason + ", attempt " + attempt + ")");
            new dev.coolbot.bot.api.APIManager();
            Bot.apiManagerInitialized = true;
            Log.info("API Manager initialized successfully (" + reason + ")");
        } catch (Throwable t) {
            Log.error("Failed to initialize API Manager (" + reason + ") attempt " + attempt + ": " + t.getClass().getSimpleName() + ": " + t.getMessage());
            Log.logStackTrace(t);
            if (attempt < 5) {
                int nextAttempt = attempt + 1;
                long delaySec = 4L * attempt;
                Log.info("APIManager handoff retry " + nextAttempt + " scheduled in " + delaySec + "s");
                API_HANDOFF_SCHEDULER.schedule(
                        HandoffScheduledTasks.guard("api-after-handoff-retry-" + nextAttempt,
                                () -> startApiManagerAfterHandoffWithRetries(reason, nextAttempt)),
                        delaySec,
                        TimeUnit.SECONDS);
            }
        }
    }
}
