package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildMessage;
import dev.coolbot.bot.interactions.commands.ai.GPTThread;
import dev.coolbot.bot.interactions.commands.handler.HybridCommandHandler;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.emoji.CustomEmoji;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.concurrent.TimeUnit;

import static dev.coolbot.bot.Bot.gptSessions;
import static dev.coolbot.bot.utils.ConfigUtils.saveConfig;
import static dev.coolbot.bot.utils.Log.*;
import static java.lang.Thread.sleep;

public class GeneralUtils {
    
    // Hold references to restart processes in a static final collection that NEVER gets cleared
    // This prevents the Process finalizer from ever running, which would call destroy()
    // and kill the child process. The collection will only be garbage collected after
    // the JVM exits, at which point it's safe.
    // Using a final collection ensures the Process objects are never eligible for GC.
    private static final java.util.List<Process> restartProcessReferences = new java.util.ArrayList<>();
    private static Thread restartShutdownHook = null;

    /**
     * Calculates the uptime based on the given difference in milliseconds.
     *
     * @param diff the difference in milliseconds
     * @return a formatted string representing the uptime
     */
    public static String getUptime(long diff) {
        long seconds = (TimeUnit.MILLISECONDS.toSeconds(diff) % 60);
        long minutes = (TimeUnit.MILLISECONDS.toMinutes(diff) % 60);
        long hours = TimeUnit.MILLISECONDS.toHours(diff) % 24;
        long days = TimeUnit.MILLISECONDS.toDays(diff);

        if (days == 0) {
            return String.format("%02d", hours) + ":" + String.format("%02d", minutes) + ":" + String.format("%02d", seconds);
        }

        return days + " days, " + String.format("%02d", hours) + ":" + String.format("%02d", minutes) + ":" + String.format("%02d", seconds);
    }

    /**
     * Censors a given string by replacing all characters except the first 5 and last 5 with asterisks.
     *
     * @param input the string to be censored
     * @return the censored string
     */
    public static String censorString(String input) {
        String newString = "";
        for (int i = 0; i < input.toCharArray().length; i++) {
            newString += i < 5 || input.toCharArray().length - i < 5 ? input.toCharArray()[i] : "*";
        }

        return newString;
    }

    /**
     * Parses a time string and converts it to milliseconds.
     *
     * @param time the time string to parse
     * @return the time value in milliseconds
     */
    public static long parseTime(String time) {
        long timeMS = 0;
        final long l = Long.parseLong(time.substring(0, time.length() - 1));
        if (time.contains("y")) {
            timeMS = l * 31557600000L;
        } else if (time.contains("M")) {
            timeMS = l * 2629800000L;
        } else if (time.contains("d")) {
            timeMS = l * 86400000;
        } else if (time.contains("h")) {
            timeMS = l * 3600000;
        } else if (time.contains("m")) {
            timeMS = l * 60000;
        }

        return timeMS;
    }

    /**
     * Returns the current time as a formatted string in UTC.
     *
     * @return the current time in the format "MM/dd - hh:mm:ss UTC"
     */
    public static String getTime() {
        Date date = new Date();
        SimpleDateFormat sdf = new SimpleDateFormat("MM/dd - hh:mm:ss");
        sdf.applyPattern("MM/dd - kk:mm:ss");
        String dateString = sdf.format(date.getTime());
        return dateString + " UTC";
    }

    /**
     * Capitalizes the first letter of each word in a given string.
     *
     * @param string the string to be capitalized
     * @return the capitalized string
     */
    public static String capitalizeString(String string) {
        char[] chars = string.toLowerCase().toCharArray();
        boolean found = false;
        for (int i = 0; i < chars.length; i++) {
            if (!found && Character.isLetter(chars[i])) {
                chars[i] = Character.toUpperCase(chars[i]);
                found = true;
            } else if (Character.isWhitespace(chars[i]) || chars[i] == '.' || chars[i] == '\'') { // You can add other chars here
                found = false;
            }
        }
        return String.valueOf(chars);
    }

    /**
     * Restarts the bot by performing the necessary cleanup and shutting down the current instance.
     *
     * <p>
     * This method performs the following steps in order:
     * <ul>
     *   <li>Calls the {@link #cleanupGPT()} method to clean up any active GPT threads.</li>
     *   <li>Waits for any command threads in the {@link HybridCommandHandler} to finish processing.</li>
     *   <li>Saves the bot configuration using the {@link ConfigUtils#saveConfig()}} method.</li>
     *   <li>Closes the MongoDB client connection.</li>
     *   <li>Shuts down the Discord bot instance.</li>
     *   <li>Executes a new process to start the bot using the "CoolBot.jar" file.</li>
     *   <li>Terminates the current Java process.</li>
     * </ul>
     * </p>
     *
     * <p>
     * Note that this method may throw an {@link IOException} if there is an error in executing the new process to restart the bot.
     * </p>
     */
    public static void restartBot() {
        logInfo("Bot restarting (zero-downtime mode)!");
        saveConfig();
        
        // Stop our ReadySignalServer FIRST to free up port 45678 for the new process
        // The new process needs this port to signal when it's ready
        // We must stop it BEFORE starting the new process, otherwise the new process can't bind to the port
        logInfo("Stopping old process ReadySignalServer to free port for new process...");
        dev.coolbot.bot.utils.ReadySignalServer.stop();
        
        // Start new process in parallel (don't wait)
        Process newProcess = null;
        try {
            logInfo("Starting new process in parallel...");
            java.io.File workingDir = new java.io.File(System.getProperty("user.dir"));
            
            // Find the current JAR file (supports versioned JARs)
            java.io.File currentJar = dev.coolbot.bot.utils.JarUtils.getCurrentJarFile();
            if (currentJar == null) {
                // Fallback to CoolBot.jar if we can't determine current JAR
                currentJar = new java.io.File(workingDir, "CoolBot.jar");
                logInfo("Could not determine current JAR, using fallback: " + currentJar.getName());
            } else {
                logInfo("Detected current JAR: " + currentJar.getName());
            }
            
            // Use absolute path to the current JAR
            String jarPath = currentJar.getAbsolutePath();
            logInfo("Working directory: " + workingDir.getAbsolutePath());
            logInfo("JAR path: " + jarPath);
            logInfo("JAR exists: " + currentJar.exists());
            
            if (!currentJar.exists()) {
                logInfo("JAR file not found at: " + jarPath + " - aborting restart");
                return;
            }
            
            // On Windows, use cmd /c start /B to launch a truly detached process
            // This prevents Windows from killing the child process when the parent exits
            // On Unix-like systems, use java normally
            java.lang.ProcessBuilder processBuilder;
            if (System.getProperty("os.name").toLowerCase().contains("windows")) {
                // Use cmd /c start /B to launch detached process on Windows
                // /B prevents new window, and start creates a detached process
                // Pass --restart arg to indicate this is a zero-downtime restart scenario
                String javaExecutable = "javaw"; // Use javaw to avoid console window
                logInfo("Executing (Windows detached): " + javaExecutable + " --enable-native-access=ALL-UNNAMED -jar " + new java.io.File(jarPath).getName() + " --restart");
                processBuilder = new java.lang.ProcessBuilder("cmd", "/c", "start", "/B", javaExecutable, "--enable-native-access=ALL-UNNAMED", "-jar", jarPath, "--restart");
            } else {
                // On Unix-like systems, use java normally
                // Pass --restart arg to indicate this is a zero-downtime restart scenario
                logInfo("Executing: java --enable-native-access=ALL-UNNAMED -jar " + new java.io.File(jarPath).getName() + " --restart");
                processBuilder = new java.lang.ProcessBuilder("java", "--enable-native-access=ALL-UNNAMED", "-jar", jarPath, "--restart");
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
            newProcess = processBuilder.start();
            
            // Immediately close streams to help detach
            try {
                newProcess.getOutputStream().close();
                newProcess.getInputStream().close();
                newProcess.getErrorStream().close();
            } catch (IOException e) {
                // Ignore
            }
            
            // On Windows with detached process (cmd /c start /B), the cmd process exits immediately
            // which is normal - we'll verify the actual Java process is running via the socket server
            logInfo("New process started (will verify via socket server)");
            
            // Store Process reference in static final collection to prevent finalizer from EVER running
            // The Process finalizer calls destroy() which would kill the child process
            // By adding to a final collection, the Process object will never be eligible for GC
            // until the JVM exits, at which point it's safe
            synchronized (restartProcessReferences) {
                restartProcessReferences.add(newProcess);
            }
            
            // Register shutdown hook (empty - we never clear the collection)
            // The collection stays alive forever, preventing Process finalization
            if (restartShutdownHook == null) {
                restartShutdownHook = new Thread(() -> {
                    // Do nothing - we never clear the collection
                    // The Process objects stay alive until JVM exit
                });
                Runtime.getRuntime().addShutdownHook(restartShutdownHook);
            }
        } catch (IOException e) {
            logStackTrace(e);
            logInfo("Failed to start new process, aborting restart");
            return;
        }
        
        // Wait for new process to become ready (max 60 seconds)
        // ReadySignalServer was already stopped above before starting the new process
        logInfo("Waiting for new process to become ready (max 60 seconds)...");
        boolean newProcessReady = dev.coolbot.bot.utils.ReadySignalClient.waitForReady(60);
        
        if (!newProcessReady) {
            logInfo("New process did not become ready within timeout. Aborting restart and continuing with current process.");
            if (newProcess != null && newProcess.isAlive()) {
                newProcess.destroy();
            }
            
            // Restart ReadySignalServer since we're continuing to run
            logInfo("Restarting ReadySignalServer for continued operation...");
            dev.coolbot.bot.utils.ReadySignalServer.start();
            return;
        }
        
        logInfo("New process is ready! Flushing caches while old process still handles interactions...");
        // Flush all caches to ensure database is up to date before shutdown
        // Do this BEFORE setting isReady=false so old process continues handling interactions during flush
        logInfo("Flushing all caches synchronously...");
        boolean flushSuccess = dev.coolbot.bot.services.analytics.AnalyticsCacheFlushScheduler.flushAllCachesSync(10);
        
        logInfo("Cache flush complete. Disabling interactions in old process...");
        // Set isReady to false so old process stops handling interactions
        // The new process will handle all interactions going forward
        Bot.setReady(false);
        dev.coolbot.bot.services.coordination.CoordinationService.INSTANCE.drain();
        dev.coolbot.bot.utils.audio.PlayerManager.drainForShutdown();
        logInfo("Old process isReady set to false - interactions will be handled by new process");
        if (!flushSuccess) {
            logInfo("Cache flush had errors but continuing with shutdown");
        } else {
            logInfo("Cache flush completed successfully");
        }
        
        logInfo("Shutting down gracefully...");
        cleanupGPT();
        while (!HybridCommandHandler.commandQueue.isEmpty()) {
            try {
                Log.info("Waiting for Command Threads to finish before stopping!");
                sleep(500);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }

        try {
            Bot.closeMongoClients();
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
        dev.coolbot.bot.utils.ReadySignalClient.sendShutdownComplete();
        
        // DO NOT clear restartProcessReferences - the static final collection ensures
        // Process objects are never eligible for GC, preventing finalization.
        // The collection will only be garbage collected after the JVM exits,
        // at which point it's safe. This is the only way to truly prevent
        // the Process finalizer from running and killing the child process.
        
        // Remove shutdown hook since we're about to exit
        // The collection stays alive forever (until JVM exit)
        if (restartShutdownHook != null) {
            try {
                Runtime.getRuntime().removeShutdownHook(restartShutdownHook);
            } catch (IllegalStateException e) {
                // Shutdown already in progress, ignore
            }
            restartShutdownHook = null;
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
     * Stops the bot by performing the necessary cleanup and shutting down the current instance.
     *
     * <p>
     * This method performs the following steps in order:
     * - Calls the {@link #cleanupGPT()} method to clean up any active GPT threads.
     * - Waits for any command threads in the {@link HybridCommandHandler} to finish processing.
     * - Saves the bot configuration using the {@link ConfigUtils#saveConfig()} method.
     * - Closes the MongoDB client connection.
     * - Shuts down the Discord bot instance.
     * - Exits the current Java process.
     * </p>
     *
     * <p>
     * Note that this method may log an exception stack trace if an error occurs during the cleanup process.
     * </p>
     */
    public static void stopBot() {
        cleanupGPT();
        while (!HybridCommandHandler.commandQueue.isEmpty()) {
            try {
                Log.info("Waiting for Command Threads to finish before stopping!");
                sleep(500);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }

        try {
            try {
                Log.info("Shutting down!");
            } catch (Exception ignored) {

            }

            saveConfig();
            logInfo("Flushing analytics cache before shutdown...");
            dev.coolbot.bot.services.analytics.AnalyticsCacheFlushScheduler.flushAllCaches();
            Bot.setReady(false);
            dev.coolbot.bot.services.coordination.CoordinationService.INSTANCE.drain();
            dev.coolbot.bot.utils.audio.PlayerManager.drainForShutdown();
            Bot.closeMongoClients();
            if (Bot.jda != null) {
                Bot.jda.shutdown();
                Bot.reminderManager.close();
            }
            System.exit(0);
        } catch (Exception e) {
            logStackTrace(e);
        }
    }

    /**
     * Cleans up any active GPT sessions.
     *
     * <p>
     * This method iterates through all active GPT threads in the {@code gptSessions} map and calls the {@code cleanup()} method
     * on each thread to perform cleanup operations. Afterwards, it waits until all GPT sessions have been closed before
     * proceeding.
     * </p>
     *
     * <p>
     * Note that this method may throw a {@code RuntimeException} if an {@code InterruptedException} occurs while waiting for
     * GPT sessions to close.
     * </p>
     */
    public static void cleanupGPT() {
        for (GPTThread gptThread : gptSessions.values()) {
            gptThread.cleanup();
        }
        while (!gptSessions.keySet().isEmpty()) {
            try {
                Log.info("Waiting for GPT Threads to close before stopping!");
                sleep(500);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
    }

    /**
     * Saves the given CustomEmoji as an image file.
     *
     * @param emote the CustomEmoji to be saved as an image file
     */
    public static void saveEmote(CustomEmoji emote) {
        String emotesPath = Bot.config.getDirectory() + Bot.fileSep + "Emotes" + Bot.fileSep;
        String emotePath;
        BufferedImage image = null;
        URL url = null;
        try {
            url = new URL(emote.getImageUrl());
        } catch (MalformedURLException e) {
            error(e.getMessage());
        }
        if (!emote.isAnimated()) {
            emotePath = emotesPath + emote.getName() + emote.getId() + ".png";
        } else {
            emotePath = emotesPath + emote.getName() + emote.getId() + ".gif";
        }
        InputStream in = null;
        try {
            in = url.openStream();
        } catch (IOException e) {
            logStackTrace(e);
        }
        try {
            Files.copy(in, Path.of(emotePath), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            logStackTrace(e);
        }
        logInfo("Emote saved at: " + emotePath);
    }


    /**
     * Constructs a jump link URL for a given Discord message.
     *
     * @param message the Discord message
     * @return the jump link URL for the message
     */
    public static String getJumpLinkFromMessage(Message message) {
        return "https://discord.com/channels/" + message.getGuild().getId() + "/" + message.getChannel().getId() + "/" + message.getChannel().getId();
    }

    /**
     * Constructs a jump link URL for a given Discord message.
     *
     * @param message the GuildMessage object representing the Discord message
     * @return the jump link URL for the message
     */
    public static String getJumpLinkFromMessage(GuildMessage message) {
        return "https://discord.com/channels/" + message.getGuildID() + "/" + message.getChannelID() + "/" + message.getSnowflakeID();
    }

    /**
     * Capitalizes the first letter of a given string.
     *
     * @param input the string to be capitalized
     * @return the capitalized string
     */
    public String capitalizeFirst(String input) {
        String output = "";
        output += input.charAt(0);
        output = output.toUpperCase();
        output += input.substring(1);
        return output;
    }

    /**
     * Removes all non-numeric characters from the given string and returns the resulting number as a string.
     *
     * @param str the input string from which to extract the number
     * @return the number extracted from the string
     */
    public String getNumberFromString(String str) {
        return str.replaceAll("[^\\d.]", "");
    }

}
