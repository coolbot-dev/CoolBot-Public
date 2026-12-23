package dev.coolbot.bot.services;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterTimelineEntryUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.RosterTimelineEntry;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Creates and validates roster timeline notes (single manual entry type: {@code note}).
 */
public final class RosterTimelineService {

    private static final String ENTRY_TYPE_NOTE = "note";
    private static final Pattern DISCORD_TIMESTAMP = Pattern.compile("<t:(\\d+)(?::[tTdDfFR])?>");
    private static final long SEVEN_DAYS_MS = 7L * 24 * 60 * 60 * 1000;
    private static final long ONE_DAY_MS = 24L * 60 * 60 * 1000;
    private static final long ONE_HOUR_MS = 60L * 60 * 1000;

    private RosterTimelineService() {}

    public static Optional<Roster> resolveRoster(String rosterId) {
        if (rosterId == null || rosterId.isBlank()) {
            return Optional.empty();
        }
        Optional<Roster> live = DBUtils.findRosterByID(rosterId);
        if (live.isPresent()) {
            return live;
        }
        return DBUtils.findArchiveRosterByID(rosterId);
    }

    public static RosterTimelineEntry createNote(
            String guildId,
            String rosterId,
            String label,
            String body,
            String authorId,
            Long eventAtMs,
            String source
    ) {
        Roster roster = resolveRoster(rosterId)
                .filter(r -> guildId.equals(r.getGuildID()))
                .orElseThrow(() -> new IllegalArgumentException("Roster not found for guild"));

        long eventAt = resolveEventAt(roster, eventAtMs);
        String snowflake = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        RosterTimelineEntry entry = new RosterTimelineEntry(
                snowflake,
                guildId,
                rosterId,
                ENTRY_TYPE_NOTE,
                label,
                body,
                authorId,
                eventAt
        );
        Map<String, Object> meta = new HashMap<>();
        meta.put("source", source == null || source.isBlank() ? "unknown" : source);
        entry.setMetadata(meta);

        if (!RosterTimelineEntryUtils.save(entry)) {
            throw new IllegalStateException("Failed to persist timeline note");
        }
        return entry;
    }

    public static long resolveEventAt(Roster roster, Long requestedMs) {
        long now = System.currentTimeMillis();
        if (requestedMs == null || requestedMs <= 0) {
            return now;
        }
        long min = minAllowedEventAt(roster);
        long max = maxAllowedEventAt(roster);
        return Math.max(min, Math.min(max, requestedMs));
    }

    public static long minAllowedEventAt(Roster roster) {
        long createdMs = roster.getCreatedAt() > 0
                ? (roster.getCreatedAt() < 1_000_000_000_000L ? roster.getCreatedAt() * 1000L : roster.getCreatedAt())
                : 0L;
        if (createdMs > 0) {
            return createdMs - SEVEN_DAYS_MS;
        }
        long startMs = roster.getStartTimeMs();
        if (startMs > 0) {
            return startMs - SEVEN_DAYS_MS;
        }
        return System.currentTimeMillis() - (30L * ONE_DAY_MS);
    }

    public static long maxAllowedEventAt(Roster roster) {
        long now = System.currentTimeMillis();
        if (roster.isEnded() || roster.isArchived()) {
            return now + ONE_DAY_MS;
        }
        return now + ONE_HOUR_MS;
    }

    /**
     * Parses Discord {@code when} option: unix digits, {@code <t:unix:f>}, ISO-8601, or {@code now}.
     */
    public static Long parseWhenString(String when, Roster roster) {
        if (when == null || when.isBlank() || "now".equalsIgnoreCase(when.trim())) {
            return null;
        }
        String trimmed = when.trim();
        Matcher discord = DISCORD_TIMESTAMP.matcher(trimmed);
        if (discord.find()) {
            long sec = Long.parseLong(discord.group(1));
            return sec < 1_000_000_000_000L ? sec * 1000L : sec;
        }
        if (trimmed.matches("\\d{10,13}")) {
            long n = Long.parseLong(trimmed);
            return n < 1_000_000_000_000L ? n * 1000L : n;
        }
        try {
            return Instant.parse(trimmed).toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // fall through
        }
        try {
            return Instant.parse(trimmed + "Z").toEpochMilli();
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    public static Map<String, Object> toEntryMap(RosterTimelineEntry entry) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", entry.getSnowflakeID());
        String type = entry.getEntryType();
        row.put("entryType", "tag".equalsIgnoreCase(type) ? ENTRY_TYPE_NOTE : (type == null ? ENTRY_TYPE_NOTE : type));
        row.put("label", entry.getLabel());
        row.put("body", entry.getBody());
        row.put("authorId", entry.getAuthorId());
        row.put("eventAt", entry.getEventAt());
        row.put("metadata", entry.getMetadata() == null ? Map.of() : entry.getMetadata());
        return row;
    }

    public static boolean isManualNote(RosterTimelineEntry entry) {
        if (entry == null) {
            return false;
        }
        String type = entry.getEntryType();
        return type == null || ENTRY_TYPE_NOTE.equalsIgnoreCase(type) || "tag".equalsIgnoreCase(type);
    }
}
