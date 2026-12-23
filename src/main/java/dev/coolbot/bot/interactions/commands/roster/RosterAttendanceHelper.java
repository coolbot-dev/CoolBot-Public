package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterFeedbackUtils;
import dev.coolbot.bot.db.dbutils.RosterUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.RosterFeedback;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.db.objects.VCTimelineChannel;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.User;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Builds archive attendance / feedback history embeds for {@link RosterAttendanceCommand}.
 * Durations come from VC timelines (join/leave pairs): embedded {@linkplain Roster#getVoiceTimelines()} on the archive
 * row; the {@code timeline} collection is read only when a voice channel id has no embedded timeline (legacy/incomplete).
 * Candidate archived rosters for a user are discovered via {@link GuildManager}'s embedded-timeline index when loaded.
 * Merged with {@code user_analytics} when that document still exists.
 */
public final class RosterAttendanceHelper {

    public static final int PAGE_SIZE = 15;
    public static final String BUTTON_PREFIX = "roster_attendance_page";

    private RosterAttendanceHelper() {}

    public record AttendanceRow(Roster roster, long durationSeconds, RosterFeedback feedback) {}

    private record ArchiveAttendanceEval(long mergedSeconds, boolean include) {}

    /**
     * All normalized (digits-only) user ids that appear as keys in embedded {@link VCTimelineChannel#getEvents()} maps
     * under {@link Roster#getVoiceTimelines()} - used to build the guild attendance index (no {@code timeline} collection).
     */
    public static Set<String> normalizedUserIdsFromEmbeddedVoiceTimelinesOnly(Roster roster) {
        Set<String> out = new HashSet<>();
        if (roster == null || roster.getVoiceTimelines() == null) {
            return out;
        }
        for (VCTimelineChannel tl : roster.getVoiceTimelines().values()) {
            if (tl == null || tl.getEvents() == null) {
                continue;
            }
            for (String key : tl.getEvents().keySet()) {
                String norm = normalizeDiscordSnowflake(key);
                if (!norm.isEmpty()) {
                    out.add(norm);
                }
            }
        }
        return out;
    }

    private static ArchiveAttendanceEval evaluateArchiveRosterForTarget(
            Roster arch,
            String guildId,
            String targetUserId,
            Map<String, Long> uaSecondsByRoster,
            Map<String, RosterFeedback> feedbackByRoster,
            Map<String, Optional<VCTimelineChannel>> timelineByChannelId) {
        if (arch == null || !guildId.equals(arch.getGuildID())) {
            return new ArchiveAttendanceEval(0L, false);
        }
        String rid = arch.getSnowflakeID();
        if (rid == null || rid.isBlank()) {
            return new ArchiveAttendanceEval(0L, false);
        }
        long voiceSec = voiceDurationSecondsFromTimelines(arch, targetUserId, timelineByChannelId);
        long uaSec = uaSecondsByRoster.getOrDefault(rid, 0L);
        long merged = Math.max(voiceSec, uaSec);
        boolean presence = userHasVoiceTimelinePresence(arch, targetUserId, timelineByChannelId);
        boolean inFeedback = feedbackByRoster.containsKey(rid);
        boolean include = merged > 0L || presence || inFeedback;
        return new ArchiveAttendanceEval(merged, include);
    }

    public static List<AttendanceRow> loadRows(String guildId, String targetUserId) {
        Map<String, Long> uaSecondsByRoster = new HashMap<>();
        Optional<UserAnalytics> uaOpt = DBUtils.getObjInDB("user_analytics", targetUserId + ":" + guildId, UserAnalytics.class);
        if (uaOpt.isPresent() && uaOpt.get().getAttendedRosters() != null) {
            for (UserAnalytics.RosterSessionEntry e : uaOpt.get().getAttendedRosters()) {
                if (e.getRosterId() == null || e.getRosterId().isBlank()) {
                    continue;
                }
                uaSecondsByRoster.merge(e.getRosterId(), Math.max(0L, e.getDurationSeconds()), Long::sum);
            }
        }

        Map<String, RosterFeedback> feedbackByRoster = new HashMap<>();
        for (RosterFeedback f : RosterFeedbackUtils.findFeedbackByUserId(targetUserId)) {
            if (f.getRosterId() == null || f.getUserId() == null || !targetUserId.equals(f.getUserId())) {
                continue;
            }
            RosterFeedback existing = feedbackByRoster.get(f.getRosterId());
            if (existing == null || f.getTimestamp() > existing.getTimestamp()) {
                feedbackByRoster.put(f.getRosterId(), f);
            }
        }

        Map<String, Long> mergedSecondsByRoster = new HashMap<>(uaSecondsByRoster);
        Set<String> candidates = new HashSet<>(feedbackByRoster.keySet());
        candidates.addAll(uaSecondsByRoster.keySet());
        Map<String, Roster> archiveById = new HashMap<>();
        Map<String, Optional<VCTimelineChannel>> timelineByChannelId = new HashMap<>();

        String normTarget = normalizeDiscordSnowflake(targetUserId);
        GuildManager gm = Bot.guildManagers != null ? Bot.guildManagers.get(guildId) : null;
        boolean indexReady = gm != null && gm.isRosterEmbeddedAttendanceIndexReady();

        if (indexReady) {
            candidates.addAll(gm.getEmbeddedVoiceAttendanceRosterIds(normTarget));
            for (String rid : candidates) {
                Optional<Roster> archOpt = DBUtils.findArchiveRosterByID(rid);
                if (archOpt.isEmpty()) {
                    continue;
                }
                Roster arch = archOpt.get();
                ArchiveAttendanceEval ev = evaluateArchiveRosterForTarget(arch, guildId, targetUserId,
                        uaSecondsByRoster, feedbackByRoster, timelineByChannelId);
                if (ev.include()) {
                    archiveById.put(rid, arch);
                    mergedSecondsByRoster.put(rid, ev.mergedSeconds());
                }
            }
        } else {
            for (Roster arch : RosterUtils.findAllArchiveRostersForGuild(guildId)) {
                String rid = arch.getSnowflakeID();
                if (rid == null || rid.isBlank()) {
                    continue;
                }
                ArchiveAttendanceEval ev = evaluateArchiveRosterForTarget(arch, guildId, targetUserId,
                        uaSecondsByRoster, feedbackByRoster, timelineByChannelId);
                if (ev.include()) {
                    archiveById.put(rid, arch);
                    mergedSecondsByRoster.put(rid, ev.mergedSeconds());
                }
            }
        }

        for (String rid : uaSecondsByRoster.keySet()) {
            if (archiveById.containsKey(rid)) {
                continue;
            }
            Optional<Roster> fallback = DBUtils.findArchiveRosterByID(rid);
            if (fallback.isEmpty()) {
                continue;
            }
            Roster r = fallback.get();
            if (!guildId.equals(r.getGuildID())) {
                continue;
            }
            archiveById.put(rid, r);
            mergedSecondsByRoster.put(rid, uaSecondsByRoster.getOrDefault(rid, 0L));
        }

        List<AttendanceRow> rows = new ArrayList<>();
        for (String rosterId : archiveById.keySet()) {
            Roster r = archiveById.get(rosterId);
            if (r == null) {
                continue;
            }
            long dur = mergedSecondsByRoster.getOrDefault(rosterId, 0L);
            rows.add(new AttendanceRow(r, dur, feedbackByRoster.get(rosterId)));
        }

        rows.sort(Comparator.comparingLong((AttendanceRow row) -> row.roster().getStartTimeMs()).reversed());
        return rows;
    }

    /**
     * Uses embedded {@linkplain Roster#getVoiceTimelines()} from the archive document. The separate {@code timeline}
     * collection is queried only for a voice channel id that is still missing after merging embedded timelines (legacy
     * or incomplete archives). When both exist, prefers whichever copy has more total events.
     */
    static List<VCTimelineChannel> timelinesForRosterAttendance(Roster roster,
                                                                Map<String, Optional<VCTimelineChannel>> timelineByChannelId) {
        Map<String, VCTimelineChannel> best = new LinkedHashMap<>();
        if (roster.getVoiceTimelines() != null) {
            for (VCTimelineChannel tl : roster.getVoiceTimelines().values()) {
                mergeTimelineCandidate(best, tl);
            }
        }
        if (roster.getVoiceChannels() != null) {
            for (String chId : roster.getVoiceChannels().values()) {
                if (chId == null || chId.isBlank()) {
                    continue;
                }
                if (best.containsKey(chId)) {
                    continue;
                }
                Optional<VCTimelineChannel> tlOpt = timelineByChannelId.computeIfAbsent(chId, DBUtils::findTimelineByID);
                tlOpt.ifPresent(tl -> mergeTimelineCandidate(best, tl));
            }
        }
        return new ArrayList<>(best.values());
    }

    private static void mergeTimelineCandidate(Map<String, VCTimelineChannel> best, VCTimelineChannel tl) {
        if (tl == null || tl.getSnowflakeID() == null || tl.getSnowflakeID().isBlank()) {
            return;
        }
        String id = tl.getSnowflakeID();
        VCTimelineChannel existing = best.get(id);
        if (existing == null || totalTimelineEventCount(tl) > totalTimelineEventCount(existing)) {
            best.put(id, tl);
        }
    }

    private static int totalTimelineEventCount(VCTimelineChannel tl) {
        if (tl == null || tl.getEvents() == null) {
            return 0;
        }
        int n = 0;
        for (List<VCTimelineChannel.VCTimelineEvent> list : tl.getEvents().values()) {
            if (list != null) {
                n += list.size();
            }
        }
        return n;
    }

    /** Resolves event lists when map keys differ slightly from {@code userId} (e.g. BSON/string quirks). */
    public static List<VCTimelineChannel.VCTimelineEvent> eventsForUser(VCTimelineChannel tl, String userId) {
        Map<String, List<VCTimelineChannel.VCTimelineEvent>> events = tl.getEvents();
        if (events == null) {
            return List.of();
        }
        List<VCTimelineChannel.VCTimelineEvent> direct = events.get(userId);
        if (direct != null && !direct.isEmpty()) {
            return direct;
        }
        String normTarget = normalizeDiscordSnowflake(userId);
        if (normTarget.isEmpty()) {
            return List.of();
        }
        for (Map.Entry<String, List<VCTimelineChannel.VCTimelineEvent>> e : events.entrySet()) {
            if (normalizeDiscordSnowflake(e.getKey()).equals(normTarget)) {
                return e.getValue() != null ? e.getValue() : List.of();
            }
        }
        return List.of();
    }

    private static String normalizeDiscordSnowflake(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replaceAll("[^0-9]", "");
    }

    /** Sums join→leave segments per VC timeline for this user (snowflake id). */
    public static long voiceDurationSecondsFromTimelines(Roster roster, String userId,
                                                  Map<String, Optional<VCTimelineChannel>> timelineByChannelId) {
        long totalSec = 0L;
        for (VCTimelineChannel tl : timelinesForRosterAttendance(roster, timelineByChannelId)) {
            List<VCTimelineChannel.VCTimelineEvent> userEvents = eventsForUser(tl, userId);
            if (userEvents.isEmpty()) {
                continue;
            }
            List<VCTimelineChannel.VCTimelineEvent> sorted = new ArrayList<>(userEvents);
            sorted.sort(Comparator.comparingLong(RosterAttendanceHelper::eventEpochMs));
            Long openJoinMs = null;
            for (VCTimelineChannel.VCTimelineEvent ev : sorted) {
                String type = ev.getType();
                if (type == null) {
                    continue;
                }
                long tms = eventEpochMs(ev);
                if (type.equalsIgnoreCase("join")) {
                    openJoinMs = tms;
                } else if (type.equalsIgnoreCase("leave") && openJoinMs != null) {
                    if (tms > openJoinMs) {
                        totalSec += (tms - openJoinMs) / 1000L;
                    }
                    openJoinMs = null;
                }
            }
        }
        return totalSec;
    }

    public static boolean userHasVoiceTimelinePresence(Roster roster, String userId,
                                              Map<String, Optional<VCTimelineChannel>> timelineByChannelId) {
        for (VCTimelineChannel tl : timelinesForRosterAttendance(roster, timelineByChannelId)) {
            if (!eventsForUser(tl, userId).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static long eventEpochMs(VCTimelineChannel.VCTimelineEvent ev) {
        try {
            String ts = ev.getTimestamp();
            if (ts == null || ts.isBlank()) {
                return 0L;
            }
            return ZonedDateTime.parse(ts).toInstant().toEpochMilli();
        } catch (Exception e) {
            return 0L;
        }
    }

    /**
     * @param targetUserOrNull resolved Discord user, or null if the account was deleted / API returned nothing (snowflake still used for data lookup)
     * @param targetUserId      snowflake for labels when {@code targetUserOrNull} is null
     */
    public static MessageEmbed buildEmbed(User targetUserOrNull, Member targetMemberOrNull, String targetUserId,
                                          List<AttendanceRow> pageRows, int pageIndex, int totalPages, int totalRows) {
        String display = embedSubjectLabel(targetUserOrNull, targetMemberOrNull, targetUserId);
        String title = escapeDiscordMarkdown(display) + "'s attendance history";
        if (title.length() > 256) {
            title = title.substring(0, 253) + "...";
        }

        EmbedBuilder eb = EmbedUtils.getBuilder().setTitle(title);

        if (targetUserOrNull != null) {
            eb.setAuthor(display, null, targetUserOrNull.getEffectiveAvatarUrl());
        } else {
            eb.setAuthor(display, null, null);
        }

        StringBuilder desc = new StringBuilder();
        for (AttendanceRow row : pageRows) {
            appendRow(desc, row);
        }
        if (desc.length() == 0) {
            desc.append("_No archived attendance or reviews found for ").append(escapeDiscordMarkdown(display)).append("._");
        }

        eb.setDescription(desc.toString());

        int from = totalRows == 0 ? 0 : pageIndex * PAGE_SIZE + 1;
        int to = totalRows == 0 ? 0 : Math.min(totalRows, (pageIndex + 1) * PAGE_SIZE);
        eb.setFooter(String.format("Page %d/%d - Entries %d-%d of %d",
                pageIndex + 1, Math.max(1, totalPages), from, to, totalRows));

        return eb.build();
    }

    /** Display name / author line for the embed (handles deleted Discord accounts). */
    public static String embedSubjectLabel(User userOrNull, Member memberOrNull, String userIdFallback) {
        if (userOrNull != null) {
            return authorDisplayName(userOrNull, memberOrNull);
        }
        if (userIdFallback != null && !userIdFallback.isBlank()) {
            return "Unknown user (" + userIdFallback + ")";
        }
        return "Unknown user";
    }

    /** Guild nickname when present; otherwise global name or username (for users who left the server). */
    public static String authorDisplayName(User user, Member memberOrNull) {
        if (memberOrNull != null) {
            return memberOrNull.getEffectiveName();
        }
        String global = user.getGlobalName();
        if (global != null && !global.isBlank()) {
            return global;
        }
        return user.getName();
    }

    /**
     * Extracts a Discord snowflake from raw input (digits only; supports {@code <@id>} mentions).
     * @return normalized id or null if invalid
     */
    public static String normalizeUserSnowflake(String raw) {
        if (raw == null) {
            return null;
        }
        String digits = raw.trim().replaceAll("[^0-9]", "");
        if (digits.length() < 17 || digits.length() > 22) {
            return null;
        }
        return digits;
    }

    private static void appendRow(StringBuilder desc, AttendanceRow row) {
        Roster r = row.roster();
        String guildId = r.getGuildID();
        String rosterId = r.getSnowflakeID();
        String url = dev.coolbot.bot.utils.DashboardUrls.guild(guildId, "/roster/archive/" + rosterId);
        String name = escapeDiscordMarkdown(r.getName() != null ? r.getName() : "Untitled roster");

        String durationPart;
        if (row.durationSeconds() > 0) {
            durationPart = formatDuration(row.durationSeconds());
        } else {
            durationPart = "no duration";
        }

        long startSec = r.getStartTimeSeconds();
        String startTs = "<t:" + startSec + ":f>";
        desc.append(startTs).append(" - **").append(name).append("** - [Link](").append(url).append(") - ")
                .append(durationPart).append("\n");

        if (row.feedback() != null) {
            desc.append(formatStars(row.feedback().getRating()));
            String comment = row.feedback().getComment();
            if (comment != null && !comment.isBlank()) {
                desc.append(" - `").append(sanitizeInline(comment)).append("`");
            }
            desc.append("\n");
        }
    }

    static String formatDuration(long seconds) {
        if (seconds < 0) {
            seconds = 0;
        }
        long h = seconds / 3600;
        long m = (seconds % 3600) / 60;
        long s = seconds % 60;
        if (h > 0) {
            return String.format("%d:%02d:%02d", h, m, s);
        }
        return String.format("%d:%02d", m, s);
    }

    private static String formatStars(int rating) {
        int r = Math.min(5, Math.max(0, rating));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < r; i++) {
            sb.append("⭐");
        }
        for (int i = r; i < 5; i++) {
            sb.append("☆");
        }
        return sb.toString();
    }

    private static String sanitizeInline(String comment) {
        String trimmed = comment.trim();
        if (trimmed.length() > 350) {
            trimmed = trimmed.substring(0, 347) + "...";
        }
        return trimmed.replace("`", "'");
    }

    private static String escapeDiscordMarkdown(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\")
                .replace("*", "\\*")
                .replace("_", "\\_")
                .replace("~", "\\~")
                .replace("|", "\\|");
    }

    public static ActionRow paginationRow(String guildId, String targetUserId, int pageIndex, int totalPages, String commandIssuerUserId) {
        boolean prevDisabled = pageIndex <= 0;
        boolean nextDisabled = pageIndex >= totalPages - 1 || totalPages <= 1;
        String issuer = commandIssuerUserId != null ? commandIssuerUserId : "0";
        String base = BUTTON_PREFIX + ":" + guildId + ":" + targetUserId + ":";
        String suffix = ":" + issuer;
        return ActionRow.of(
                Button.secondary(base + (pageIndex - 1) + suffix, "Previous").withDisabled(prevDisabled),
                Button.secondary(base + (pageIndex + 1) + suffix, "Next").withDisabled(nextDisabled)
        );
    }

    public static List<AttendanceRow> pageSlice(List<AttendanceRow> all, int pageIndex) {
        int from = pageIndex * PAGE_SIZE;
        if (from >= all.size()) {
            return List.of();
        }
        int to = Math.min(all.size(), from + PAGE_SIZE);
        return all.subList(from, to);
    }

    public static int totalPages(int rowCount) {
        if (rowCount <= 0) {
            return 1;
        }
        return (rowCount + PAGE_SIZE - 1) / PAGE_SIZE;
    }
}
