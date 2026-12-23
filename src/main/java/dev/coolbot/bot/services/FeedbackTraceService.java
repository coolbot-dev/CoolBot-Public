package dev.coolbot.bot.services;

import com.google.gson.JsonElement;
import dev.coolbot.bot.api.realtime.LogRingBuffer;
import dev.coolbot.bot.api.realtime.LogRingBuffer.LogEntry;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds a feedback debug zip: client trace JSON, ring buffer, and on-disk log tails.
 */
public final class FeedbackTraceService {

    public static final long TRACE_WINDOW_MS = 5 * 60_000L;
    private static final int MAX_ZIP_BYTES = 7 * 1024 * 1024;
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private FeedbackTraceService() {}

    public static byte[] buildTraceZip(String feedbackId, String submitterUserId, JsonElement clientTrace) {
        long sinceMs = System.currentTimeMillis() - TRACE_WINDOW_MS;
        String date = LocalDate.now().format(DATE_FORMAT);

        Map<String, String> files = new LinkedHashMap<>();

        if (clientTrace != null && !clientTrace.isJsonNull()) {
            files.put("client-trace.json", GsonUtils.getGson().toJson(clientTrace));
        } else {
            files.put("client-trace.json", "{}");
        }

        files.put("ring-buffer.txt", formatRingBuffer(sinceMs));

        String botTail = FeedbackLogTailReader.readBotLogTail(sinceMs);
        files.put("Bot-" + date + ".log.tail.txt", botTail.isEmpty() ? "# (no matching lines)\n" : botTail);

        String apiTail = FeedbackLogTailReader.readApiLogTail(sinceMs);
        files.put("API-" + date + ".log.tail.txt", apiTail.isEmpty() ? "# (no matching lines)\n" : apiTail);

        Map<String, Object> manifest = new HashMap<>();
        manifest.put("feedbackId", feedbackId);
        manifest.put("submitterUserId", submitterUserId);
        manifest.put("createdAt", Instant.now().toString());
        manifest.put("windowMs", TRACE_WINDOW_MS);
        manifest.put("sinceMs", sinceMs);
        manifest.put("files", new ArrayList<>(files.keySet()));
        Map<String, Integer> lineCounts = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : files.entrySet()) {
            lineCounts.put(e.getKey(), countLines(e.getValue()));
        }
        manifest.put("lineCounts", lineCounts);
        files.put("manifest.json", GsonUtils.getGson().toJson(manifest));

        try {
            return zipFiles(files);
        } catch (IOException e) {
            Log.error("Failed to build feedback trace zip: " + e.getMessage());
            return null;
        }
    }

    private static String formatRingBuffer(long sinceMs) {
        List<LogEntry> entries = LogRingBuffer.getInstance().getSince(sinceMs);
        if (entries.isEmpty()) {
            return "# (no ring buffer entries in window)\n";
        }
        StringBuilder sb = new StringBuilder();
        for (LogEntry e : entries) {
            sb.append(Instant.ofEpochMilli(e.ts)).append(" [").append(e.level).append("-").append(e.thread).append("]: ")
                    .append(e.message).append('\n');
        }
        return sb.toString();
    }

    private static int countLines(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int count = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        return count;
    }

    private static byte[] zipFiles(Map<String, String> files) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            for (Map.Entry<String, String> entry : files.entrySet()) {
                byte[] data = entry.getValue().getBytes(StandardCharsets.UTF_8);
                if (baos.size() + data.length > MAX_ZIP_BYTES) {
                    data = truncateUtf8(entry.getValue(), MAX_ZIP_BYTES - baos.size() - 256);
                    data = (new String(data, StandardCharsets.UTF_8) + "\n# ... truncated\n").getBytes(StandardCharsets.UTF_8);
                }
                ZipEntry zipEntry = new ZipEntry(entry.getKey());
                zos.putNextEntry(zipEntry);
                zos.write(data);
                zos.closeEntry();
                if (baos.size() >= MAX_ZIP_BYTES) {
                    break;
                }
            }
        }
        byte[] result = baos.toByteArray();
        if (result.length > MAX_ZIP_BYTES) {
            Log.warn("Feedback trace zip exceeded max size; truncating.");
            byte[] truncated = new byte[MAX_ZIP_BYTES];
            System.arraycopy(result, 0, truncated, 0, MAX_ZIP_BYTES);
            return truncated;
        }
        return result;
    }

    private static byte[] truncateUtf8(String text, int maxBytes) {
        byte[] full = text.getBytes(StandardCharsets.UTF_8);
        if (full.length <= maxBytes) {
            return full;
        }
        int end = maxBytes;
        while (end > 0 && (full[end] & 0xC0) == 0x80) {
            end--;
        }
        byte[] out = new byte[end];
        System.arraycopy(full, 0, out, 0, end);
        return out;
    }
}
