package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * When {@code --update} handoff misses {@code SHUTDOWN_COMPLETE} on TCP (common on flaky Windows setups),
 * detect the old JVM shutting down via lines it appends to the shared daily {@code Bot-YYYY-MM-DD.log}.
 */
public final class UpdateHandoffLogWatcher {

    private static final Pattern LINE_TIME = Pattern.compile("^(?:\\x1b\\[[0-9;]*m)*(\\d{2}:\\d{2}:\\d{2}\\.\\d{3})\\s");
    private static final Pattern LINE_PID = Pattern.compile("\\[PID:(\\d+)\\]");
    private static final String HALT_MARKER = "About to call Runtime.halt(0)";
    private static final String EXIT_MARKER = "Shutdown complete. Exiting.";

    private static final Object LOCK = new Object();
    private static ScheduledFuture<?> future;
    private static long tailSearchFromOffset;

    private UpdateHandoffLogWatcher() {}

    public static void startWatching() {
        if (!Bot.inUpdateScenario || Bot.apiManagerInitialized) {
            return;
        }
        synchronized (LOCK) {
            if (future != null && !future.isCancelled()) {
                return;
            }
            File log = botMainLogToday();
            tailSearchFromOffset = log.exists() ? Math.max(0L, log.length() - (2 * 1024 * 1024)) : 0L;
            Log.info("Update handoff log watcher started (polling Bot log for old process halt markers)");
            future = Bot.scheduler.scheduleWithFixedDelay(UpdateHandoffLogWatcher::tick, 2L, 2L, TimeUnit.SECONDS);
        }
    }

    public static void cancelWatching() {
        synchronized (LOCK) {
            if (future != null) {
                future.cancel(false);
                future = null;
            }
        }
    }

    private static void tick() {
        try {
            if (!Bot.inUpdateScenario || Bot.apiManagerInitialized || UpdateHandoffCoordinator.handoffAlreadyApplied()) {
                cancelWatching();
                return;
            }
            File log = botMainLogToday();
            if (!log.isFile()) {
                return;
            }
            long ownPid = ProcessHandle.current().pid();
            LocalDateTime botStart = Instant.ofEpochMilli(Bot.startTime).atZone(ZoneId.systemDefault()).toLocalDateTime();
            if (seekOtherProcessShutdown(log, tailSearchFromOffset, ownPid, botStart)) {
                Log.info("Update handoff log watcher detected old JVM shutdown in log tail - triggering API startup");
                UpdateHandoffCoordinator.tryApplyOldProcessReleased("bot_log_tail_old_pid_halt", ReadySignalServer.getActiveServerSocket());
            }
            tailSearchFromOffset = Math.max(0L, log.length() - (2 * 1024 * 1024));
        } catch (Exception e) {
            Log.warn("Update handoff log watcher tick failed: " + e.getMessage());
        }
    }

    private static File botMainLogToday() {
        String sep = Bot.fileSep;
        return new File(Bot.config.getDirectory() + sep + "Logs" + sep + "Bot-" + LocalDate.now() + ".log");
    }

    /**
     * Scans trailing bytes once; returns true when a sentinel line belongs to another PID and is timed after JVM start (with slack).
     */
    private static boolean seekOtherProcessShutdown(File logFile, long startOffset, long ownPid, LocalDateTime botStart) {
        long len = logFile.length();
        if (len <= 0) {
            return false;
        }
        long from = Math.max(0L, Math.min(startOffset, len));

        byte[] chunk;
        try (RandomAccessFile raf = new RandomAccessFile(logFile, "r")) {
            int toRead = (int) Math.min(Integer.MAX_VALUE, len - from);
            chunk = new byte[toRead];
            raf.seek(from);
            raf.readFully(chunk);
        } catch (Exception e) {
            return false;
        }

        String text = stripAnsiFallback(new String(chunk, StandardCharsets.UTF_8));
        String[] lines = text.split("\r?\n");
        LocalDateTime cutoff = botStart.minusMinutes(2);

        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i];
            if (!line.contains(HALT_MARKER) && !line.contains(EXIT_MARKER)) {
                continue;
            }
            Matcher pidM = LINE_PID.matcher(line);
            if (!pidM.find()) {
                continue;
            }
            long linePid;
            try {
                linePid = Long.parseLong(pidM.group(1));
            } catch (NumberFormatException e) {
                continue;
            }
            if (linePid == ownPid) {
                continue;
            }
            Matcher timeM = LINE_TIME.matcher(line);
            if (timeM.find()) {
                try {
                    LocalTime lt = LocalTime.parse(timeM.group(1));
                    LocalDateTime lineLdt = LocalDateTime.of(LocalDate.now(ZoneId.systemDefault()), lt);
                    if (lineLdt.isBefore(cutoff)) {
                        continue;
                    }
                } catch (Exception ignored) {
                    // If time parse fails, still accept other-PID halt line
                }
            }
            return true;
        }
        return false;
    }

    private static String stripAnsiFallback(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        return s.replaceAll("\\x1B\\[[0-9;]*m", "");
    }
}
