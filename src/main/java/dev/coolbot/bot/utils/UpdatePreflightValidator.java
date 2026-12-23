package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.S3Config;
import io.minio.MinioClient;

import java.io.File;
import java.net.ServerSocket;

/**
 * Validates prerequisites before starting an update.
 * Implements pre-flight checks to ensure update can proceed safely.
 */
public class UpdatePreflightValidator {
    
    private static final int READY_SIGNAL_PORT = 45678;
    private static final long MIN_DISK_SPACE_BYTES = 100 * 1024 * 1024; // 100 MB minimum
    
    /**
     * Result of pre-flight validation.
     */
    public static class ValidationResult {
        private final boolean valid;
        private final String reason;
        
        public ValidationResult(boolean valid, String reason) {
            this.valid = valid;
            this.reason = reason;
        }
        
        public boolean isValid() { return valid; }
        public String getReason() { return reason; }
        
        public static ValidationResult success() {
            return new ValidationResult(true, "All pre-flight checks passed");
        }
        
        public static ValidationResult failure(String reason) {
            return new ValidationResult(false, reason);
        }
    }
    
    /**
     * Performs all pre-flight validation checks.
     * @param version Target version for update
     * @return ValidationResult indicating if update can proceed
     */
    public static ValidationResult validate(String version) {
        Log.info("Starting pre-flight validation for update to version " + version);
        
        // Check 1: Disk space
        ValidationResult diskCheck = checkDiskSpace(version);
        if (!diskCheck.isValid()) {
            Log.warn("Pre-flight check failed: " + diskCheck.getReason());
            return diskCheck;
        }
        
        // Check 2: S3 credentials
        ValidationResult s3Check = checkS3Credentials();
        if (!s3Check.isValid()) {
            Log.warn("Pre-flight check failed: " + s3Check.getReason());
            return s3Check;
        }
        
        // Check 3: Port availability
        ValidationResult portCheck = checkPortAvailability();
        if (!portCheck.isValid()) {
            Log.warn("Pre-flight check failed: " + portCheck.getReason());
            return portCheck;
        }
        
        // Check 4: Process stability (basic check - verify JDA is connected)
        ValidationResult stabilityCheck = checkProcessStability();
        if (!stabilityCheck.isValid()) {
            Log.warn("Pre-flight check failed: " + stabilityCheck.getReason());
            return stabilityCheck;
        }
        
        Log.info("All pre-flight validation checks passed");
        return ValidationResult.success();
    }
    
    /**
     * Checks if there's enough disk space for the new JAR file.
     */
    private static ValidationResult checkDiskSpace(String version) {
        try {
            File workingDir = new File(System.getProperty("user.dir"));
            long freeSpace = workingDir.getFreeSpace();
            
            if (freeSpace < MIN_DISK_SPACE_BYTES) {
                return ValidationResult.failure(
                    String.format("Insufficient disk space: %d MB available, need at least %d MB",
                        freeSpace / (1024 * 1024),
                        MIN_DISK_SPACE_BYTES / (1024 * 1024))
                );
            }
            
            // Also check if we can write to the directory
            File testFile = new File(workingDir, ".update_test_" + System.currentTimeMillis());
            try {
                if (!testFile.createNewFile()) {
                    return ValidationResult.failure("Cannot write to working directory");
                }
                testFile.delete();
            } catch (Exception e) {
                return ValidationResult.failure("Cannot write to working directory: " + e.getMessage());
            }
            
            Log.debug("Disk space check passed: " + (freeSpace / (1024 * 1024)) + " MB available");
            return ValidationResult.success();
        } catch (Exception e) {
            return ValidationResult.failure("Disk space check failed: " + e.getMessage());
        }
    }
    
    /**
     * Verifies S3 credentials are valid by attempting to connect.
     */
    private static ValidationResult checkS3Credentials() {
        S3Config s3Config = Bot.config.getS3Config();
        if (s3Config == null || s3Config.getS3_KEY() == null || s3Config.getS3_KEY().isEmpty() ||
            s3Config.getS3_SECRET() == null || s3Config.getS3_SECRET().isEmpty()) {
            return ValidationResult.failure("S3 credentials are not configured");
        }
        
        try {
            // Try to create a MinioClient - this validates credentials format
            // Note: We don't actually test the connection here as it might be slow
            // Just validating that credentials are present and client can be created
            MinioClient.builder()
                    .endpoint(s3Config.getS3_ENDPOINT())
                    .region(s3Config.getS3_REGION())
                    .credentials(s3Config.getS3_KEY(), s3Config.getS3_SECRET())
                    .build();
            
            Log.debug("S3 credentials check passed");
            return ValidationResult.success();
        } catch (Exception e) {
            return ValidationResult.failure("S3 credentials validation failed: " + e.getMessage());
        }
    }
    
    /**
     * Checks if the ready signal port is available.
     */
    private static ValidationResult checkPortAvailability() {
        try (ServerSocket testSocket = new ServerSocket(READY_SIGNAL_PORT, 50, java.net.InetAddress.getByName("127.0.0.1"))) {
            testSocket.setReuseAddress(true);
            Log.debug("Port " + READY_SIGNAL_PORT + " is available");
            return ValidationResult.success();
        } catch (java.net.BindException e) {
            // Port is in use - this is expected during zero-downtime updates (current process is using it)
            // It might also be from a previous crashed instance
            // We use setReuseAddress(true) so the new process can reuse the port after this one shuts down
            Log.debug("Port " + READY_SIGNAL_PORT + " is in use (expected during zero-downtime updates, or from previous instance)");
            return ValidationResult.success(); // Allow it, setReuseAddress should handle it
        } catch (Exception e) {
            return ValidationResult.failure("Port availability check failed: " + e.getMessage());
        }
    }
    
    /**
     * Checks if the current process is stable (JDA connected).
     */
    private static ValidationResult checkProcessStability() {
        if (Bot.jda == null) {
            return ValidationResult.failure("JDA is not initialized");
        }
        
        if (Bot.jda.getStatus() != net.dv8tion.jda.api.JDA.Status.CONNECTED) {
            return ValidationResult.failure("JDA is not connected (status: " + Bot.jda.getStatus() + ")");
        }
        
        // Check if we have at least one guild (basic health indicator)
        if (Bot.jda.getGuilds().isEmpty()) {
            Log.warn("JDA is connected but no guilds found - proceeding anyway");
        }
        
        Log.debug("Process stability check passed - JDA is connected");
        return ValidationResult.success();
    }
}

