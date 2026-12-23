package dev.coolbot.bot.services;

import dev.coolbot.bot.Bot;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the last N minutes of lines from on-disk CoolBot log files (Bot-*.log, API-*.log).
 */
public final class FeedbackLogTailReader {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static final Pattern LINE_TIME_PREFIX = Pattern.compile(
            "^(\\d{2}:\\d{2}:\\d{2}\\.\\d{3})\\s+\\[PID:");
    private static final Pattern ANSI_ESCAPE = Pattern.compile("\u001B\\[[0-9;]*m");

    /** Max bytes to read from end of each log file. */
    private static final int MAX_TAIL_BYTES = 512 * 1024;

    private FeedbackLogTailReader() {}

    public static String readBotLogTail(long sinceMs) {
        return readTailForFile(logFileName("Bot"), sinceMs);
    }

    public static String readApiLogTail(long sinceMs) {
        return readTailForFile(logFileName("API"), sinceMs);
    }

    private static String logFileName(String prefix) {
        String date = LocalDate.now().format(DATE_FORMAT);
        return prefix + "-" + date + ".log";
    }

    private static String readTailForFile(String fileName, long sinceMs) {
        String directory = Bot.config.getDirectory() + Bot.fileSep + "Logs";
        java.io.File file = new java.io.File(directory, fileName);
        if (!file.exists() || !file.isFile()) {
            return "";
        }
        try {
            List<String> lines = readRecentLines(file, MAX_TAIL_BYTES);
            List<String> matched = filterLinesSince(lines, sinceMs);
            return String.join("\n", matched);
        } catch (IOException e) {
            return "# Failed to read " + fileName + ": " + e.getMessage();
        }
    }

    static List<String> readRecentLines(java.io.File file, int maxBytes) throws IOException {
        long length = file.length();
        if (length == 0) {
            return Collections.emptyList();
        }
        int readSize = (int) Math.min(length, maxBytes);
        long start = length - readSize;

        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            raf.seek(start);
            byte[] buf = new byte[readSize];
            raf.readFully(buf);
            String chunk = new String(buf, StandardCharsets.UTF_8);
            if (start > 0) {
                int firstNewline = chunk.indexOf('\n');
                if (firstNewline >= 0 && firstNewline < chunk.length() - 1) {
                    chunk = chunk.substring(firstNewline + 1);
                }
            }
            String[] parts = chunk.split("\n", -1);
            List<String> lines = new ArrayList<>();
            for (String part : parts) {
                String line = stripAnsi(part);
                if (!line.isEmpty()) {
                    lines.add(line);
                }
            }
            return lines;
        }
    }

    static List<String> filterLinesSince(List<String> lines, long sinceMs) {
        if (lines.isEmpty()) {
            return lines;
        }
        LocalDate today = LocalDate.now();
        List<String> result = new ArrayList<>();
        for (String line : lines) {
            Long lineMs = parseLineTimestampMs(line, today);
            if (lineMs != null && lineMs >= sinceMs) {
                result.add(line);
            }
        }
        return result;
    }

    static Long parseLineTimestampMs(String line, LocalDate baseDate) {
        if (line == null || line.isEmpty()) {
            return null;
        }
        Matcher m = LINE_TIME_PREFIX.matcher(line);
        if (!m.find()) {
            return null;
        }
        try {
            LocalTime time = LocalTime.parse(m.group(1), TIME_FORMAT);
            LocalDate date = baseDate;
            LocalDateTime ldt = LocalDateTime.of(date, time);
            long ms = ldt.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
            long now = System.currentTimeMillis();
            // Midnight rollover: if parsed time is far in the future, treat as previous day
            if (ms > now + 60_000) {
                ldt = LocalDateTime.of(date.minusDays(1), time);
                ms = ldt.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
            }
            return ms;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    static String stripAnsi(String line) {
        if (line == null) {
            return "";
        }
        return ANSI_ESCAPE.matcher(line).replaceAll("");
    }
}
