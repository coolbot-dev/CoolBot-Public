package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.owner.BotUpdateCommand;
import dev.coolbot.bot.S3Config;
import io.minio.DownloadObjectArgs;
import io.minio.ListObjectsArgs;
import io.minio.MinioClient;
import io.minio.errors.*;
import io.minio.messages.Item;

import java.io.IOException;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static dev.coolbot.bot.utils.ConfigUtils.saveConfig;
import static dev.coolbot.bot.utils.GeneralUtils.cleanupGPT;
import static dev.coolbot.bot.utils.Log.logInfo;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class UpdateUtils {
    
    // Hold references to new processes in a static final collection that NEVER gets cleared
    // This prevents the Process finalizer from ever running, which would call destroy()
    // and kill the child process. The collection will only be garbage collected after
    // the JVM exits, at which point it's safe.
    // Using a final collection ensures the Process objects are never eligible for GC.
    private static final java.util.List<Process> newProcessReferences = new java.util.ArrayList<>();
    private static Thread shutdownHook = null;

    /**
     * Downloads the updated JAR file for the specified version from the S3 bucket.
     *
     * @param version the version of the JAR file to download
     * @return true if the JAR file was downloaded successfully, false otherwise
     */
    public static boolean downloadUpdatedJAR(String version) {
        S3Config S3C = Bot.config.getS3Config();
        if (S3C == null || S3C.getS3_KEY() == null || S3C.getS3_KEY().isEmpty() || 
            S3C.getS3_SECRET() == null || S3C.getS3_SECRET().isEmpty()) {
            logInfo("S3 credentials are not configured. Cannot download update JAR.");
            return false;
        }
        
        MinioClient client = MinioClient.builder()
                .endpoint(S3C.getS3_ENDPOINT())
                .region(S3C.getS3_REGION())
                .credentials(S3C.getS3_KEY(), S3C.getS3_SECRET())
                .build();
        try {
            client.downloadObject(DownloadObjectArgs.builder()
                    .bucket(S3C.getS3_BUCKET())
                    .object("/builds/CoolBot" + version + ".jar")
                    .filename("CoolBot" + version + ".jar")
                    .overwrite(true)
                    .build());
        } catch (ErrorResponseException | InvalidResponseException | InvalidKeyException | InternalException |
                 InsufficientDataException | IOException | NoSuchAlgorithmException | ServerException |
                 XmlParserException e) {
            logStackTrace(e);
            return false;
        }
        return true;
    }

    /** Object names in S3 are CoolBot2-2.x.x.jar (e.g. CoolBot2-2.56.3.jar). */
    private static final Pattern BUILD_JAR_PATTERN = Pattern.compile("CoolBot2-(2\\.\\d+\\.\\d+)\\.jar");

    /**
     * Lists builds on S3 and returns the latest version string (e.g. "2.56.3"), or null if none found or S3 not configured.
     */
    public static String getLatestVersionFromS3() {
        S3Config S3C = Bot.config.getS3Config();
        if (S3C == null || S3C.getS3_KEY() == null || S3C.getS3_KEY().isEmpty() ||
            S3C.getS3_SECRET() == null || S3C.getS3_SECRET().isEmpty()) {
            return null;
        }
        MinioClient client = MinioClient.builder()
                .endpoint(S3C.getS3_ENDPOINT())
                .region(S3C.getS3_REGION())
                .credentials(S3C.getS3_KEY(), S3C.getS3_SECRET())
                .build();
        List<String> versions = new ArrayList<>();
        try {
            Iterable<io.minio.Result<Item>> results = client.listObjects(ListObjectsArgs.builder()
                    .bucket(S3C.getS3_BUCKET())
                    .prefix("builds/")
                    .build());
            for (io.minio.Result<Item> result : results) {
                Item item = result.get();
                String name = item.objectName();
                if (name == null) continue;
                int lastSlash = name.lastIndexOf('/');
                String fileName = lastSlash >= 0 ? name.substring(lastSlash + 1) : name;
                Matcher m = BUILD_JAR_PATTERN.matcher(fileName);
                if (m.find()) {
                    versions.add(m.group(1));
                }
            }
        } catch (Exception e) {
            logStackTrace(e);
            return null;
        }
        if (versions.isEmpty()) return null;
        String[] currentParts = null;
        String latest = versions.get(0);
        for (String v : versions) {
            if (currentParts == null) {
                currentParts = latest.split("\\.");
            }
            String[] parts = v.split("\\.");
            if (BotUpdateCommand.compareVersions(parts, currentParts) > 0) {
                latest = v;
                currentParts = parts;
            }
        }
        return latest;
    }

    public static boolean downloadUpdaterJAR() {
        S3Config S3C = Bot.config.getS3Config();
        if (S3C == null || S3C.getS3_KEY() == null || S3C.getS3_KEY().isEmpty() || 
            S3C.getS3_SECRET() == null || S3C.getS3_SECRET().isEmpty()) {
            logInfo("S3 credentials are not configured. Cannot download updater JAR.");
            return false;
        }
        
        MinioClient client = MinioClient.builder()
                .endpoint(S3C.getS3_ENDPOINT())
                .region(S3C.getS3_REGION())
                .credentials(S3C.getS3_KEY(), S3C.getS3_SECRET())
                .build();
        try {
            client.downloadObject(DownloadObjectArgs.builder()
                    .bucket(S3C.getS3_BUCKET())
                    .object("/updater/coolbot-updater-1.0.jar")
                    .filename("CoolBot-Updater.jar")
                    .overwrite(true)
                    .build());
        } catch (ErrorResponseException | InsufficientDataException | InternalException | InvalidKeyException |
                 InvalidResponseException | IOException | NoSuchAlgorithmException | ServerException |
                 XmlParserException e) {
            logStackTrace(e);
            return false;
        }
        return true;
    }

    /**
     * Performs an update for the bot with zero-downtime handoff.
     * Starts new process in parallel, waits for it to be ready, then gracefully shuts down.
     *
     * @param version the version of the bot to update to
     */
    public static void doUpdate(String version) {
        logInfo("Bot restarting for update (zero-downtime mode)!");
        
        // Extract current version from versionString (format: "v-2.46.6")
        String fromVersion = Bot.versionString != null ? Bot.versionString.replace("v-", "") : "unknown";
        String toVersion = version.replace("2-", ""); // Remove "2-" prefix if present
        
        // Initialize metrics tracking
        UpdateMetrics metrics = new UpdateMetrics(fromVersion, toVersion);
        logInfo("Update metrics initialized - Update ID: " + metrics.getHistory().getUpdateId());
        
        // Pre-flight validation (#5)
        logInfo("Performing pre-flight validation...");
        UpdatePreflightValidator.ValidationResult validation = UpdatePreflightValidator.validate(version);
        if (!validation.isValid()) {
            logInfo("Pre-flight validation failed: " + validation.getReason());
            metrics.markAborted("PRE_FLIGHT_VALIDATION_FAILED: " + validation.getReason());
            return;
        }
        logInfo("Pre-flight validation passed");
        
        saveConfig();
        
        // Stop our ReadySignalServer FIRST to free up port 45678 for the new process
        // The new process needs this port to signal when it's ready
        // We must stop it BEFORE starting the new process, otherwise the new process can't bind to the port
        logInfo("Stopping old process ReadySignalServer to free port for new process...");
        ReadySignalServer.stop();
        
        // Record JDA connection start time (will be updated when new process connects)
        metrics.recordJdaConnectionStart();
        
        // Start new process directly from versioned JAR (no updater needed)
        java.io.File workingDir = new java.io.File(System.getProperty("user.dir"));
        
        // Find the versioned JAR (e.g., CoolBot2-2.46.8.jar or CoolBot2.46.8.jar)
        java.io.File versionedJar = new java.io.File(workingDir, "CoolBot" + version + ".jar");
        if (!versionedJar.exists()) {
            // Try alternative naming: CoolBot2-{version}.jar
            versionedJar = new java.io.File(workingDir, "CoolBot2-" + version + ".jar");
        }
        
        // Check if CB_SKIP_UPDATE_DOWNLOAD file exists in running directory (for testing)
        // If file exists, skip download if JAR already exists
        // If file doesn't exist (production), always download to ensure we have the latest
        java.io.File skipDownloadFile = new java.io.File(workingDir, "CB_SKIP_UPDATE_DOWNLOAD");
        logInfo("Checking for CB_SKIP_UPDATE_DOWNLOAD file at: " + skipDownloadFile.getAbsolutePath());
        logInfo("CB_SKIP_UPDATE_DOWNLOAD file exists: " + skipDownloadFile.exists());
        logInfo("Versioned JAR exists: " + versionedJar.exists());
        boolean skipDownload = false;
        if (skipDownloadFile.exists() && versionedJar.exists()) {
            logInfo("CB_SKIP_UPDATE_DOWNLOAD file found and versioned JAR already exists (" + versionedJar.getName() + ") - skipping download (TESTING MODE)");
            skipDownload = true;
        } else if (skipDownloadFile.exists() && !versionedJar.exists()) {
            logInfo("CB_SKIP_UPDATE_DOWNLOAD file found but versioned JAR doesn't exist - will download");
        }
        
        if (!skipDownload) {
            // Download the JAR file (production mode or JAR doesn't exist)
            logInfo("Downloading versioned JAR for update...");
            boolean downloadSuccess = downloadUpdatedJAR(version);
            if (!downloadSuccess) {
                logInfo("Failed to download versioned JAR - aborting update");
                metrics.markAborted("JAR_DOWNLOAD_FAILED");
                return;
            }
            
            // Re-check for the JAR file after download (may have different naming)
            versionedJar = new java.io.File(workingDir, "CoolBot" + version + ".jar");
            if (!versionedJar.exists()) {
                versionedJar = new java.io.File(workingDir, "CoolBot2-" + version + ".jar");
            }
        }
        
        if (!versionedJar.exists()) {
            logInfo("Versioned JAR not found - aborting update");
            logInfo("Looked for: CoolBot" + version + ".jar and CoolBot2-" + version + ".jar");
            metrics.markAborted("VERSIONED_JAR_NOT_FOUND");
            return;
        }
        
        logInfo("Found versioned JAR: " + versionedJar.getName());
        String jarPath = versionedJar.getAbsolutePath();
        
        try {
            // On Windows, use cmd /c start /B to launch a truly detached process
            // This prevents Windows from killing the child process when the parent exits
            // On Unix-like systems, use java normally
            boolean isWindows = System.getProperty("os.name").toLowerCase().contains("windows");
            java.lang.ProcessBuilder processBuilder;
            if (isWindows) {
                // Use cmd /c start /B to launch detached process on Windows
                // /B prevents new window, and start creates a detached process
                // Pass --update arg to indicate this is a zero-downtime update scenario
                String javaExecutable = "javaw"; // Use javaw to avoid console window
                logInfo("Starting new process (Windows detached): " + javaExecutable + " --enable-native-access=ALL-UNNAMED -jar " + versionedJar.getName() + " --update");
                processBuilder = new java.lang.ProcessBuilder("cmd", "/c", "start", "/B", javaExecutable, "--enable-native-access=ALL-UNNAMED", "-jar", jarPath, "--update");
            } else {
                // On Unix-like systems, use java normally
                // Pass --update arg to indicate this is a zero-downtime update scenario
                logInfo("Starting new process: java --enable-native-access=ALL-UNNAMED -jar " + versionedJar.getName() + " --update");
                processBuilder = new java.lang.ProcessBuilder("java", "--enable-native-access=ALL-UNNAMED", "-jar", jarPath, "--update");
            }
            processBuilder.directory(workingDir);
            // Keep early JVM and native diagnostics from both console streams.
            String logDirectory = Bot.config.getDirectory() + Bot.fileSep + "Logs";
            java.io.File logDir = new java.io.File(logDirectory);
            if (!logDir.exists()) {
                logDir.mkdirs();
            }
            java.io.File consoleLog = new java.io.File(logDirectory + Bot.fileSep + "new-process-console-" + System.currentTimeMillis() + ".log");
            processBuilder.redirectErrorStream(true);
            processBuilder.redirectOutput(consoleLog);
            processBuilder.redirectInput(java.lang.ProcessBuilder.Redirect.PIPE);
            logInfo("New process console output will be logged to: " + consoleLog.getAbsolutePath());
            Process newProcess = processBuilder.start();
            
            // Immediately close streams to help detach
            try {
                newProcess.getOutputStream().close();
                newProcess.getInputStream().close();
                newProcess.getErrorStream().close();
            } catch (IOException e) {
                // Ignore
            }
            
            // Give the process a moment to start
            try {
                Thread.sleep(2000); // Wait 2 seconds to see if cmd reports an error
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            
            // On Windows with detached process (cmd /c start /B), the cmd process exits immediately
            // which is normal - cmd's job is just to start Java, then it exits
            // We can't check if Java is running from here, but we'll verify via the socket server
            // The new process will log its own startup in Bot.main() and ReadySignalServer.start()
            if (isWindows) {
                // For Windows detached process, cmd exits immediately after starting Java
                // This is expected behavior - cmd's only job is to launch Java, then it exits
                logInfo("Cmd process used to start Java (will exit immediately - this is normal)");
                logInfo("New process (Java) should be starting - will verify via ReadySignalServer");
            } else {
                // Check if process started successfully (non-Windows)
                boolean isAlive = newProcess.isAlive();
                if (!isAlive) {
                    int exitCode = newProcess.exitValue();
                    logInfo("New process exited immediately with code: " + exitCode);
                    metrics.markFailed("NEW_PROCESS_START", "New process exited immediately", "Exit code: " + exitCode);
                    return;
                }
            }
            
            logInfo("New process started successfully (will verify via socket server)");
            logInfo("Monitor new process logs and stderr log for errors: " + consoleLog.getAbsolutePath());
            
            // Store Process reference in static final collection to prevent finalizer from EVER running
            // The Process finalizer calls destroy() which would kill the child process
            // By adding to a final collection, the Process object will never be eligible for GC
            // until the JVM exits, at which point it's safe
            synchronized (newProcessReferences) {
                newProcessReferences.add(newProcess);
            }
            
            // Register shutdown hook (empty - we never clear the collection)
            // The collection stays alive forever, preventing Process finalization
            if (shutdownHook == null) {
                shutdownHook = new Thread(() -> {
                    // Do nothing - we never clear the collection
                    // The Process objects stay alive until JVM exit
                });
                Runtime.getRuntime().addShutdownHook(shutdownHook);
            }
        } catch (IOException e) {
            logStackTrace(e);
            logInfo("Failed to start new process, aborting update");
            metrics.markFailed("NEW_PROCESS_START", "Failed to start new process", e.getMessage());
            return;
        }
        
        // Wait for new process to become ready (max 60 seconds)
        // ReadySignalServer was already stopped above before starting the new process
        logInfo("Waiting for new process to become ready (max 60 seconds)...");
        logInfo("Checking if new process is listening on ready signal port...");
        boolean newProcessReady = ReadySignalClient.waitForReady(60);
        metrics.recordHealthCheckAttempt(newProcessReady);
        
        if (!newProcessReady) {
            String failureReason = "New process did not become ready within timeout";
            logInfo(failureReason + ". Aborting update and continuing with current process.");
            logInfo("Possible causes:");
            logInfo("  1. New process failed to start (check for errors in new process logs)");
            logInfo("  2. New process started but JDA failed to connect");
            logInfo("  3. New process started but ready signal server failed to start");
            logInfo("  4. Port 45678 is blocked or in use");
            
            // Mark as failed and rollback - old process continues running
            metrics.markFailed("READY_CHECK", failureReason, "Timeout after 60 seconds");
            logInfo("Update rolled back - old process continues running");
            logInfo("Note: New process may still be running but is not ready");
            
            // Restart ReadySignalServer since we're continuing to run
            logInfo("Restarting ReadySignalServer for continued operation...");
            ReadySignalServer.start();
            return;
        }
        
        // Record JDA connection complete
        metrics.recordJdaConnectionComplete();
        
        logInfo("New process is ready! Flushing caches while old process still handles interactions...");
        // Flush all caches to ensure database is up to date before shutdown
        // Do this BEFORE setting isReady=false so old process continues handling interactions during flush
        // New process will lazy-load caches on demand, so no need to reload everything
        logInfo("Flushing all caches to database before shutdown...");
        metrics.recordCacheFlushStart();
        boolean flushSuccess = dev.coolbot.bot.services.analytics.AnalyticsCacheFlushScheduler.flushAllCachesSync(10);
        metrics.recordCacheFlushComplete();
        
        logInfo("Cache flush complete. Disabling interactions in old process...");
        // Set isReady to false so old process stops handling interactions
        // The new process will handle all interactions going forward
        Bot.setReady(false);
        dev.coolbot.bot.services.coordination.CoordinationService.INSTANCE.drain();
        dev.coolbot.bot.utils.audio.PlayerManager.drainForShutdown();
        logInfo("Old process isReady set to false - interactions will be handled by new process");
        
        if (!flushSuccess) {
            logInfo("Cache flush had errors but continuing with shutdown");
            // Don't fail the update for cache flush errors - they're non-critical
        } else {
            logInfo("Cache flush completed successfully");
        }
        
        logInfo("Shutting down gracefully...");
        cleanupGPT();

        // Mark update as successful BEFORE closing MongoDB
        metrics.markSuccess();
        logInfo("Update completed successfully - Update ID: " + metrics.getHistory().getUpdateId());

        try {
            if (Bot.jda != null) {
                Bot.jda.shutdown();
                // Wait for JDA to actually shutdown (max 5 seconds)
                try {
                    if (!Bot.jda.awaitShutdown(java.time.Duration.ofSeconds(5))) {
                        logInfo("JDA shutdown timed out, continuing anyway");
                    } else {
                        logInfo("JDA shutdown completed");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    logInfo("JDA shutdown wait interrupted, continuing anyway");
                }
            }
            
            // Close MongoDB AFTER saving update history
            Bot.closeMongoClients();
        } catch (Exception e) {
            logStackTrace(e);
        }

        logInfo("Stopping embedded API server on old process so the new JVM can bind the HTTP port...");
        SparkHandoff.stopEmbeddedServerQuietly();
        try {
            Thread.sleep(400);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        
        // Send shutdown complete signal to new process
        logInfo("Sending shutdown complete signal to new process...");
        ReadySignalClient.sendShutdownComplete();
        
        // DO NOT clear newProcessReferences - the static final collection ensures
        // Process objects are never eligible for GC, preventing finalization.
        // The collection will only be garbage collected after the JVM exits,
        // at which point it's safe. This is the only way to truly prevent
        // the Process finalizer from running and killing the child process.
        
        // Remove shutdown hook since we're about to exit
        // The collection stays alive forever (until JVM exit)
        if (shutdownHook != null) {
            try {
                Runtime.getRuntime().removeShutdownHook(shutdownHook);
            } catch (IllegalStateException e) {
                // Shutdown already in progress, ignore
            }
            shutdownHook = null;
        }
        
        logInfo("Shutdown complete. Exiting.");
        // Log that we're about to halt (shutdown hooks won't run with halt)
        logInfo("About to call Runtime.halt(0) - shutdown hooks will NOT run");
        // Use Runtime.halt(0) instead of System.exit(0) to forcefully terminate
        // without triggering shutdown hooks that might interfere with child process
        // All cleanup has already been completed above, so this is safe
        Runtime.getRuntime().halt(0);
    }
    
    /**
     * Gets update history for the last N updates.
     * @param limit Maximum number of updates to return
     * @return List of UpdateHistory records, most recent first
     */
    public static java.util.List<dev.coolbot.bot.db.objects.UpdateHistory> getUpdateHistory(int limit) {
        try {
            java.util.List<dev.coolbot.bot.db.objects.UpdateHistory> history = new java.util.ArrayList<>();
            var cursor = Bot.database.getCollection("update_history")
                    .find()
                    .sort(new org.bson.Document("startedAt", -1))
                    .limit(limit);
            
            for (org.bson.Document doc : cursor) {
                try {
                    dev.coolbot.bot.db.objects.UpdateHistory update = dev.coolbot.bot.utils.GsonUtils.getGson()
                            .fromJson(doc.toJson(), dev.coolbot.bot.db.objects.UpdateHistory.class);
                    history.add(update);
                } catch (Exception e) {
                    Log.warn("Failed to parse update history record: " + e.getMessage());
                }
            }
            
            return history;
        } catch (Exception e) {
            Log.error("Failed to retrieve update history: " + e.getMessage());
            return new java.util.ArrayList<>();
        }
    }

}
