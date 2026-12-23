package dev.coolbot.bot.services;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildAIConfigUtils;
import dev.coolbot.bot.db.dbutils.GuildEmbeddingUtils;
import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildAnalytics;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.db.objects.RecurrencePattern;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.analytics.InsightsService;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.Permission;
import org.bson.Document;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Admin-only tools for the AI chat: analytics and roster stats.
 * Used when the conversation is in a channel listed in AI feature's admin_tools_channels
 * and the user has permission to view analytics (or manage server).
 */
public final class AIAdminTools {

    private static final Set<String> ADMIN_TOOL_NAMES = Set.of(
            "admin_analytics",
            "admin_rosters",
            "admin_server"
    );

    private static final int ROSTER_DESCRIPTION_TRUNCATE = 80;

    private AIAdminTools() {}

    public static boolean isAdminTool(String toolName) {
        return toolName != null && ADMIN_TOOL_NAMES.contains(toolName);
    }

    /**
     * Returns a formatted list of available slash commands for this server (global + guild-specific).
     * Use so the AI only suggests real commands (e.g. /roster list), not made-up ones like /rosters top --since 30.
     */
    public static String runListCommands(String guildId) {
        List<String> names = new ArrayList<>();
        if (Bot.globalInteractionsManager != null && Bot.globalInteractionsManager.slashCommandHandler != null) {
            names.addAll(Bot.globalInteractionsManager.slashCommandHandler.getFullCommandNames());
        }
        if (guildId != null && Bot.guildManagers != null) {
            GuildManager gm = Bot.guildManagers.get(guildId);
            if (gm != null) {
                List<String> guildNames = gm.getFullCommandNames();
                for (String n : guildNames) {
                    if (n != null && !n.isBlank() && !names.contains(n)) names.add(n);
                }
            }
        }
        if (names.isEmpty()) return "No slash commands available.";
        names.sort(String.CASE_INSENSITIVE_ORDER);
        StringBuilder sb = new StringBuilder("Available slash commands (suggest only these; no others exist):\n");
        for (String n : names) sb.append("/").append(n).append("\n");
        return sb.toString();
    }

    /**
     * Execute an admin tool and return a short text result for the model.
     */
    public static String run(String guildId, Member member, String toolName, String argsJson) {
        String argsLog = argsJson != null && argsJson.length() > 500 ? argsJson.substring(0, 500) + "..." : argsJson;
        Log.info("[AIAdminTools] tool=" + toolName + " guildId=" + guildId + " args=" + argsLog);
        if (!isAdminTool(toolName)) {
            return "[Unknown admin tool: " + toolName + "]";
        }
        try {
            if ("admin_analytics".equals(toolName)) {
                return runAdminAnalytics(guildId, argsJson);
            }
            if ("admin_rosters".equals(toolName)) {
                return runAdminRosters(guildId, argsJson);
            }
            if ("admin_server".equals(toolName)) {
                return runAdminServer(guildId, member, argsJson);
            }
            return "[Unknown admin tool: " + toolName + "]";
        } catch (Exception e) {
            Log.warn("AIAdminTools " + toolName + " failed: " + e.getMessage());
            return "[Error: " + e.getMessage() + "]";
        }
    }

    private static String runAdminAnalytics(String guildId, String argsJson) {
        String action = normalizeAction(parseStringArg(argsJson, "action"));
        if (action == null || action.isBlank()) {
            Log.warn("[AIAdminTools] admin_analytics missing required 'action'; args=" + (argsJson != null ? argsJson : "null"));
            return "[admin_analytics requires 'action': peak_activity_times, top_rosters_by_attendance, insights_summary, top_users_by_engagement, guild_analytics_summary]";
        }
        String inner = buildJson(argsJson, "limit", "since_days", "min_attendances", "format", "include_trend");
        switch (action) {
            case "peak_activity_times":
                return runGetPeakActivityTimes(guildId);
            case "top_rosters_by_attendance":
                return runGetTopRostersByAttendance(guildId, inner);
            case "insights_summary":
                return runGetInsightsSummary(guildId, inner);
            case "top_users_by_engagement":
                return runGetTopUsersByEngagement(guildId, inner);
            case "guild_analytics_summary":
                return runGetGuildAnalyticsSummary(guildId, inner);
            default:
                return "[Unknown admin_analytics action: " + action + "]";
        }
    }

    private static String runAdminRosters(String guildId, String argsJson) {
        String action = normalizeAction(parseStringArg(argsJson, "action"));
        if (action == null || action.isBlank()) {
            Log.warn("[AIAdminTools] admin_rosters missing required 'action'; args=" + (argsJson != null ? argsJson : "null"));
            return "[admin_rosters requires 'action': list, details, search, top_by_attendance, signup_summary, slow_summary, recurrence_status]";
        }
        // Alias so the model can use either name
        if ("top_rosters_by_attendance".equals(action)) {
            action = "top_by_attendance";
        }
        if ("search_templates".equals(action) || "search_roster_templates".equals(action)) {
            action = "search";
        }
        String rosterId = parseStringArg(argsJson, "roster_id");
        if (rosterId != null) rosterId = rosterId.trim();
        if (rosterId != null && rosterId.isEmpty()) rosterId = null;
        if ("details".equals(action) || "signup_summary".equals(action) || "recurrence_status".equals(action)) {
            if (rosterId == null || rosterId.isBlank()) {
                Log.warn("[AIAdminTools] admin_rosters action '" + action + "' missing required 'roster_id'; args=" + (argsJson != null ? argsJson : "null"));
                return "[admin_rosters action '" + action + "' requires 'roster_id'. Use action 'list' first to get roster IDs.]";
            }
        }
        if ("search".equals(action)) {
            String query = parseStringArg(argsJson, "query");
            if (query == null || query.isBlank()) {
                Log.warn("[AIAdminTools] admin_rosters action 'search' missing required 'query'; args=" + (argsJson != null ? argsJson : "null"));
                return "[admin_rosters action 'search' requires 'query'. Optional: roster_type (linked|draft|template|all), roster_types (array), limit.]";
            }
        }
        String inner = buildJson(argsJson, "roster_id", "query", "limit", "upcoming_only", "include_templates",
                "since_days", "min_attendances", "max_rosters", "roster_type", "roster_types");
        switch (action) {
            case "list":
                return runListRosters(guildId, inner);
            case "details":
                return runGetRosterDetails(guildId, inner);
            case "search":
                return runSearchRosters(guildId, inner);
            case "top_by_attendance":
                return runGetTopRostersByAttendance(guildId, inner);
            case "signup_summary":
                return runGetRosterSignupSummary(guildId, inner);
            case "slow_summary":
                return runGetSlowRosterSummary(guildId, inner);
            case "recurrence_status":
                return runGetRecurrenceStatus(guildId, inner);
            default:
                return "[Unknown admin_rosters action: " + action + "]";
        }
    }

    private static String runSearchRosters(String guildId, String argsJson) {
        String query = null;
        int limit = 10;
        Set<String> rosterTypes = new LinkedHashSet<>();
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("query") && !args.get("query").isJsonNull()) query = args.get("query").getAsString();
                if (args.has("limit") && !args.get("limit").isJsonNull()) {
                    limit = Math.min(30, Math.max(1, args.get("limit").getAsInt()));
                }
                if (args.has("roster_type") && !args.get("roster_type").isJsonNull()) {
                    rosterTypes.add(normalizeRosterType(args.get("roster_type").getAsString()));
                }
                if (args.has("roster_types") && args.get("roster_types").isJsonArray()) {
                    for (var el : args.getAsJsonArray("roster_types")) {
                        if (el == null || el.isJsonNull()) continue;
                        rosterTypes.add(normalizeRosterType(el.getAsString()));
                    }
                }
            } catch (Exception ignored) {}
        }
        if (query == null || query.isBlank()) {
            return "[admin_rosters search requires 'query'. Example: {\"action\":\"search\",\"query\":\"jumptown\",\"roster_type\":\"template\"}]";
        }
        rosterTypes.removeIf(Objects::isNull);
        if (rosterTypes.contains("all")) {
            rosterTypes.clear();
        }

        List<Roster> rosters = DBUtils.findRostersByServer(guildId);
        if (rosters == null || rosters.isEmpty()) {
            return "No rosters found for this server.";
        }

        String normQuery = normalizeFuzzyText(query);
        List<Map.Entry<Roster, Double>> scored = new ArrayList<>();
        for (Roster r : rosters) {
            if (r == null) continue;
            String rosterType = getRosterTypeLabel(r);
            if (!rosterTypes.isEmpty() && !rosterTypes.contains(rosterType)) continue;
            String name = r.getName() != null ? r.getName() : "";
            String description = r.getDescription() != null ? r.getDescription() : "";
            double score = scoreRosterMatch(normQuery, name, description);
            if (score > 0.25) {
                scored.add(new AbstractMap.SimpleEntry<>(r, score));
            }
        }

        scored.sort((a, b) -> {
            int cmp = Double.compare(b.getValue(), a.getValue());
            if (cmp != 0) return cmp;
            return Long.compare(rosterStartTimeMs(a.getKey().getStartTime()), rosterStartTimeMs(b.getKey().getStartTime()));
        });

        if (scored.isEmpty()) {
            String typeHint = rosterTypes.isEmpty() ? "linked, draft, and template" : String.join(", ", rosterTypes);
            return "No " + typeHint + " rosters matched \"" + query + "\".";
        }

        List<Map.Entry<Roster, Double>> top = scored.stream().limit(limit).collect(Collectors.toList());
        StringBuilder sb = new StringBuilder("Roster matches for \"").append(query).append("\"");
        if (!rosterTypes.isEmpty()) {
            sb.append(" (types: ").append(String.join(", ", rosterTypes)).append(")");
        }
        sb.append(":\n");
        for (int i = 0; i < top.size(); i++) {
            Roster r = top.get(i).getKey();
            String type = getRosterTypeLabel(r);
            String name = r.getName() != null && !r.getName().isBlank() ? r.getName() : "(unnamed roster)";
            String when = r.isTemplate() ? "template (no start time)" : formatRosterStartTime(r.getStartTime());
            sb.append(i + 1)
                    .append(". ")
                    .append(name)
                    .append(" (id: ").append(r.getSnowflakeID()).append(")")
                    .append(" - [").append(type).append("]")
                    .append(" - ").append(when);
            String desc = r.getDescription();
            if (desc != null && !desc.isBlank()) {
                String shortDesc = desc.length() > ROSTER_DESCRIPTION_TRUNCATE ? desc.substring(0, ROSTER_DESCRIPTION_TRUNCATE) + "..." : desc;
                sb.append(" | ").append(shortDesc.replace("\n", " "));
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    private static String normalizeRosterType(String value) {
        if (value == null) return null;
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (v.isEmpty()) return null;
        return switch (v) {
            case "templates", "template" -> "template";
            case "draft", "drafts" -> "draft";
            case "linked", "published", "live", "active" -> "linked";
            case "all", "*" -> "all";
            default -> null;
        };
    }

    private static String getRosterTypeLabel(Roster roster) {
        if (roster == null) return "linked";
        if (roster.isTemplate()) return "template";
        if (roster.isDraft()) return "draft";
        return "linked";
    }

    private static String normalizeFuzzyText(String input) {
        if (input == null) return "";
        String s = input.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ");
        s = s.replaceAll("\\s+", " ").trim();
        return s;
    }

    private static double scoreRosterMatch(String normQuery, String name, String description) {
        String normName = normalizeFuzzyText(name);
        String normDesc = normalizeFuzzyText(description);
        if (normQuery.isEmpty() || normName.isEmpty()) return 0.0;

        double nameScore = fuzzySimilarity(normQuery, normName);
        double descScore = normDesc.isEmpty() ? 0.0 : fuzzySimilarity(normQuery, normDesc) * 0.55;
        double score = Math.max(nameScore, descScore);

        if (normName.equals(normQuery)) score += 0.4;
        else if (normName.contains(normQuery)) score += 0.25;
        else if (containsAllTokens(normName, normQuery)) score += 0.18;
        else if (startsWithToken(normName, normQuery)) score += 0.12;

        return Math.min(1.0, score);
    }

    private static boolean containsAllTokens(String haystack, String needle) {
        if (haystack == null || needle == null) return false;
        String[] tokens = needle.split(" ");
        for (String token : tokens) {
            if (token == null || token.isBlank()) continue;
            if (!haystack.contains(token)) return false;
        }
        return true;
    }

    private static boolean startsWithToken(String haystack, String needle) {
        if (haystack == null || needle == null || needle.isBlank()) return false;
        String first = needle.split(" ")[0];
        return first != null && !first.isBlank() && haystack.startsWith(first);
    }

    private static double fuzzySimilarity(String left, String right) {
        if (left == null || right == null || left.isBlank() || right.isBlank()) return 0.0;
        if (left.equals(right)) return 1.0;
        if (right.contains(left) || left.contains(right)) return 0.92;

        int maxLen = Math.max(left.length(), right.length());
        int lev = levenshteinDistance(left, right);
        double levScore = 1.0 - ((double) lev / (double) maxLen);

        Set<String> a = Arrays.stream(left.split(" ")).filter(t -> !t.isBlank()).collect(Collectors.toSet());
        Set<String> b = Arrays.stream(right.split(" ")).filter(t -> !t.isBlank()).collect(Collectors.toSet());
        double tokenScore = 0.0;
        if (!a.isEmpty() && !b.isEmpty()) {
            Set<String> inter = new HashSet<>(a);
            inter.retainAll(b);
            Set<String> union = new HashSet<>(a);
            union.addAll(b);
            tokenScore = union.isEmpty() ? 0.0 : ((double) inter.size() / (double) union.size());
        }
        return Math.max(levScore, tokenScore);
    }

    private static int levenshteinDistance(String a, String b) {
        int n = a.length();
        int m = b.length();
        int[] prev = new int[m + 1];
        int[] curr = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            curr[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= m; j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(
                        Math.min(curr[j - 1] + 1, prev[j] + 1),
                        prev[j - 1] + cost
                );
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[m];
    }

    private static String runAdminServer(String guildId, Member member, String argsJson) {
        String action = normalizeAction(parseStringArg(argsJson, "action"));
        if (action == null || action.isBlank()) {
            Log.warn("[AIAdminTools] admin_server missing required 'action'; args=" + (argsJson != null ? argsJson : "null"));
            return "[admin_server requires 'action': channels, features, guild_info, roles, pinned_messages, voice_usage, my_context, kb_article]";
        }
        if ("pinned_messages".equals(action)) {
            String channelId = parseStringArg(argsJson, "channel_id");
            if (channelId == null || channelId.isBlank()) {
                Log.warn("[AIAdminTools] admin_server action 'pinned_messages' missing required 'channel_id'; args=" + (argsJson != null ? argsJson : "null"));
                return "[admin_server action 'pinned_messages' requires 'channel_id'.]";
            }
        }
        if ("kb_article".equals(action)) {
            String articleId = parseStringArg(argsJson, "article_id");
            String slug = parseStringArg(argsJson, "slug");
            if ((articleId == null || articleId.isBlank()) && (slug == null || slug.isBlank())) {
                Log.warn("[AIAdminTools] admin_server action 'kb_article' missing 'article_id' or 'slug'; args=" + (argsJson != null ? argsJson : "null"));
                return "[admin_server action 'kb_article' requires 'article_id' or 'slug'.]";
            }
        }
        String inner = buildJson(argsJson, "channel_id", "type", "include_id", "include_topic", "limit", "article_id", "slug", "max_content_chars");
        switch (action) {
            case "channels":
                return runGetChannelList(guildId, member, inner);
            case "features":
                return runGetFeatureStatus(guildId);
            case "guild_info":
                return runGetGuildInfo(guildId);
            case "roles":
                return runGetRoleList(guildId, inner);
            case "pinned_messages":
                return runGetPinnedMessages(guildId, inner);
            case "voice_usage":
                return runGetVoiceChannelUsage(guildId);
            case "my_context":
                return runGetMyContext(guildId);
            case "kb_article":
                return runGetKbArticle(guildId, inner);
            default:
                return "[Unknown admin_server action: " + action + "]";
        }
    }

    private static String parseStringArg(String argsJson, String key) {
        if (argsJson == null || argsJson.isBlank()) return null;
        try {
            JsonObject o = JsonParser.parseString(argsJson).getAsJsonObject();
            return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Normalize action param: trim and lowercase so "Peak_Activity_Times" and " peak_activity_times " work. */
    private static String normalizeAction(String action) {
        if (action == null) return null;
        String s = action.trim();
        return s.isEmpty() ? null : s.toLowerCase();
    }

    private static String buildJson(String argsJson, String... keys) {
        if (argsJson == null || argsJson.isBlank()) return "{}";
        try {
            JsonObject in = JsonParser.parseString(argsJson).getAsJsonObject();
            JsonObject out = new JsonObject();
            for (String key : keys) {
                if (in.has(key) && !in.get(key).isJsonNull()) {
                    out.add(key, in.get(key));
                }
            }
            return out.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    private static String runGetPeakActivityTimes(String guildId) {
        GuildManager gm = Bot.guildManagers.get(guildId);
        if (gm == null) return "Guild not found or analytics not loaded.";
        GuildAnalytics ga = gm.getGuildAnalytics();
        if (ga == null) return "No guild analytics available yet. Aggregation may not have run.";
        List<GuildAnalytics.PeakActivityWindow> windows = ga.getPeakActivityWindows();
        if (windows == null || windows.isEmpty()) {
            return "No peak activity windows computed yet. Activity data may be insufficient.";
        }
        StringBuilder sb = new StringBuilder("Peak activity times (UTC):\n");
        for (int i = 0; i < Math.min(5, windows.size()); i++) {
            GuildAnalytics.PeakActivityWindow w = windows.get(i);
            sb.append("- ").append(w.getWindowLabel())
                    .append(": total activity ").append(w.getTotalActivity()).append("\n");
        }
        return sb.toString();
    }

    /** Epoch ms before which we treat roster start time as unset (avoids showing 1970). */
    private static final long ROSTER_START_UNSET_THRESHOLD_MS = 1577836800000L; // 2020-01-01 UTC
    /** Values below this are likely epoch seconds, not milliseconds (e.g. from archive or Discord). */
    private static final long LIKELY_SECONDS_THRESHOLD = 1_000_000_000_000L;

    /** Return roster start time in milliseconds (normalizes from seconds if stored that way). Use for comparisons and sorting. */
    private static long rosterStartTimeMs(long startTime) {
        if (startTime <= 0) return 0;
        return startTime < LIKELY_SECONDS_THRESHOLD ? startTime * 1000 : startTime;
    }

    /** Format roster start time for tool output; shows "date not set" if unset or epoch. Normalizes seconds to ms (archived rosters may store seconds). */
    private static String formatRosterStartTime(long startTime) {
        if (startTime <= 0) {
            return "date not set";
        }
        // Archived or some sources store startTime in seconds; normalize to ms
        long ms = (startTime < LIKELY_SECONDS_THRESHOLD) ? startTime * 1000 : startTime;
        if (ms < ROSTER_START_UNSET_THRESHOLD_MS) {
            return "date not set";
        }
        return Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) + " UTC";
    }

    /** Parse ISO-8601 timestamp to epoch ms; return null if invalid or null. */
    private static Long parseIso8601ToEpochMs(String iso) {
        if (iso == null || iso.isBlank()) return null;
        try {
            return Instant.parse(iso).toEpochMilli();
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * Resolve roster start time for an attendance entry. Attendance is stored with rosterStartTime often null;
     * rosters that have run (and thus have attendance) are in the archive, so we look up roster/archive by ID.
     */
    private static Long resolveRosterStartTimeForEntry(UserAnalytics.RosterSessionEntry entry) {
        Long fromEntry = parseIso8601ToEpochMs(entry.getRosterStartTime());
        if (fromEntry != null) return fromEntry;
        String rid = entry.getRosterId();
        if (rid == null || rid.isEmpty()) return null;
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rid).or(() -> DBUtils.findArchiveRosterByID(rid));
        return rosterOpt.map(r -> r.getStartTimeMs()).orElse(null);
    }

    /** When did this attendance occur? Prefer user join time, then user leave time. Used for since_days filtering. */
    private static Long resolveAttendanceTimeForEntry(UserAnalytics.RosterSessionEntry entry) {
        Long join = parseIso8601ToEpochMs(entry.getUserJoinTime());
        if (join != null) return join;
        return parseIso8601ToEpochMs(entry.getUserLeaveTime());
    }

    private static String runGetTopRostersByAttendance(String guildId, String argsJson) {
        int limit = 10;
        int sinceDays = 0;
        final long[] minAttendancesHolder = { 0 };
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("limit")) limit = Math.min(50, Math.max(1, args.get("limit").getAsInt()));
                if (args.has("min_attendances")) minAttendancesHolder[0] = Math.max(0, args.get("min_attendances").getAsLong());
                if (args.has("since_days")) sinceDays = Math.min(365, Math.max(0, args.get("since_days").getAsInt()));
            } catch (Exception ignored) {}
        }
        final long minAttendances = minAttendancesHolder[0];
        long cutoffMs = 0;
        if (sinceDays > 0) {
            cutoffMs = System.currentTimeMillis() - (long) sinceDays * 24 * 60 * 60 * 1000;
        }
        final long cutoff = cutoffMs;
        final int sinceDaysFinal = sinceDays;

        // Source: archived rosters (past events). Attendance = unique user IDs in each roster's voice timelines (not analytics).
        List<Roster> archivedRosters = DBUtils.findArchiveRostersByServer(guildId);
        if (archivedRosters == null || archivedRosters.isEmpty()) {
            return "No archived rosters (past events) for this server yet. Once events are run and archived with voice timelines linked, they will appear here.";
        }

        // When since_days is set, only consider rosters that ran in that window (by start time)
        List<Roster> candidates = archivedRosters;
        if (sinceDaysFinal > 0) {
            candidates = archivedRosters.stream()
                    .filter(r -> r != null && r.getStartTimeMs() >= cutoff)
                    .collect(Collectors.toList());
        }

        // For each roster, attendance = number of unique user IDs across its voice timelines (each user in a timeline = one attendance)
        List<Roster> withCount = new ArrayList<>();
        for (Roster r : candidates) {
            if (r == null) continue;
            int count = countAttendanceFromVoiceTimelines(r);
            if (count < minAttendances) continue;
            withCount.add(r);
        }
        withCount.sort((a, b) -> Integer.compare(countAttendanceFromVoiceTimelines(b), countAttendanceFromVoiceTimelines(a)));
        List<Roster> top = withCount.stream().limit(limit).collect(Collectors.toList());

        if (top.isEmpty()) {
            if (sinceDaysFinal > 0) {
                return "No archived rosters in the last " + sinceDaysFinal + " days with attendance. Try again with the same action but omit since_days to see all-time top rosters by attendance.";
            }
            return "No archived rosters with voice timeline attendance yet. Link voice timelines to rosters when archiving so attendance can be calculated.";
        }

        String periodNote = sinceDaysFinal > 0 ? " (last " + sinceDaysFinal + " days)" : " (all time)";
        StringBuilder sb = new StringBuilder("Top rosters by attendance").append(periodNote).append(" (from voice timelines):\n");
        for (int i = 0; i < top.size(); i++) {
            Roster r = top.get(i);
            int count = countAttendanceFromVoiceTimelines(r);
            String name = (r.getName() != null && !r.getName().isBlank()) ? r.getName() : ("roster " + r.getSnowflakeID());
            String shortDesc = null;
            String desc = r.getDescription();
            if (desc != null && !desc.isBlank()) {
                shortDesc = desc.length() > ROSTER_DESCRIPTION_TRUNCATE ? desc.substring(0, ROSTER_DESCRIPTION_TRUNCATE) + "..." : desc;
                shortDesc = shortDesc.replace("\n", " ");
            }
            String datePart = " (started: " + formatRosterStartTime(r.getStartTime()) + ")";
            sb.append(i + 1).append(". ").append(name).append(" - ").append(count).append(" attendees").append(datePart);
            if (shortDesc != null) sb.append(" | ").append(shortDesc);
            sb.append("\n");
        }
        return sb.toString();
    }

    /**
     * Count unique user IDs in a roster's voice timelines. Each user ID in any linked timeline = one attendee.
     * Same logic as RosterSummaryDTO (API) and RosterFeedbackService: HashSet of user IDs, size = attendance.
     */
    private static int countAttendanceFromVoiceTimelines(Roster roster) {
        if (roster == null || roster.getVoiceTimelines() == null || roster.getVoiceTimelines().isEmpty()) {
            return 0;
        }
        Set<String> userIds = new HashSet<>();
        for (dev.coolbot.bot.db.objects.VCTimelineChannel timeline : roster.getVoiceTimelines().values()) {
            if (timeline != null && timeline.getEvents() != null) {
                userIds.addAll(timeline.getEvents().keySet());
            }
        }
        return userIds.size();
    }

    private static String runGetInsightsSummary(String guildId, String argsJson) {
        boolean formatShort = false;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("format")) formatShort = "short".equalsIgnoreCase(args.get("format").getAsString());
            } catch (Exception ignored) {}
        }
        InsightsService insightsService = new InsightsService();
        Map<String, Object> insights = insightsService.generateInsights(guildId);
        if (insights == null || insights.isEmpty()) return "No insights available yet.";
        StringBuilder sb = formatShort ? new StringBuilder() : new StringBuilder("Insights summary:\n\n");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> recommendations = (List<Map<String, Object>>) insights.get("recommendations");
        if (recommendations != null && !recommendations.isEmpty()) {
            if (!formatShort) sb.append("Recommendations:\n");
            for (int i = 0; i < Math.min(5, recommendations.size()); i++) {
                Map<String, Object> r = recommendations.get(i);
                sb.append("- ").append(r.get("title")).append(": ").append(r.get("message")).append("\n");
            }
            if (!formatShort) sb.append("\n");
        }
        Map<String, Object> rosterInsights = (Map<String, Object>) insights.get("rosterInsights");
        if (rosterInsights != null && !rosterInsights.isEmpty()) {
            sb.append("Roster insights: ");
            sb.append("Members with roster activity: ").append(rosterInsights.getOrDefault("membersWithRosters", 0));
            sb.append(", Total signups: ").append(rosterInsights.getOrDefault("totalSignups", 0));
            sb.append(", Total attendances: ").append(rosterInsights.getOrDefault("totalAttendances", 0));
            if (rosterInsights.containsKey("attendanceRate")) {
                sb.append(", Attendance rate: ").append(String.format("%.1f%%", rosterInsights.get("attendanceRate")));
            }
            sb.append(formatShort ? "\n" : "\n\n");
        }
        Map<String, Object> weekOverWeek = (Map<String, Object>) insights.get("weekOverWeek");
        if (weekOverWeek != null && weekOverWeek.containsKey("overallTrend")) {
            sb.append("Week-over-week trend: ").append(weekOverWeek.get("overallTrend"));
            if (weekOverWeek.containsKey("overallChange")) {
                sb.append(" (").append(String.format("%.1f%%", weekOverWeek.get("overallChange"))).append(")");
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    private static String runGetTopUsersByEngagement(String guildId, String argsJson) {
        int limit = 10;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("limit")) limit = Math.min(50, Math.max(1, args.get("limit").getAsInt()));
            } catch (Exception ignored) {}
        }
        GuildManager gm = Bot.guildManagers.get(guildId);
        if (gm == null) return "Guild not found or analytics not loaded.";
        Guild guild = Bot.jda.getGuildById(guildId);
        List<Map.Entry<String, Double>> sorted = new ArrayList<>();
        for (String key : gm.getUserAnalyticsKeys()) {
            String userId = key.split(":")[0];
            UserAnalytics ua = gm.getUserAnalytics(userId);
            if (ua == null || ua.getEngagementScore() <= 0.0) continue;
            sorted.add(new AbstractMap.SimpleEntry<>(userId, ua.getEngagementScore()));
        }
        sorted.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        sorted = sorted.stream().limit(limit).collect(Collectors.toList());
        if (sorted.isEmpty()) return "No engagement data yet.";
        StringBuilder sb = new StringBuilder("Top users by engagement:\n");
        for (int i = 0; i < sorted.size(); i++) {
            String uid = sorted.get(i).getKey();
            double score = sorted.get(i).getValue();
            String name = guild != null && guild.getMemberById(uid) != null
                    ? guild.getMemberById(uid).getEffectiveName() : uid;
            sb.append(i + 1).append(". ").append(name).append(" - ").append(String.format("%.1f", score)).append("\n");
        }
        return sb.toString();
    }

    private static String runGetGuildAnalyticsSummary(String guildId, String argsJson) {
        boolean includeTrend = false;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("include_trend")) includeTrend = args.get("include_trend").getAsBoolean();
            } catch (Exception ignored) {}
        }
        GuildManager gm = Bot.guildManagers.get(guildId);
        if (gm == null) return "Guild not found or analytics not loaded.";
        GuildAnalytics ga = gm.getGuildAnalytics();
        if (ga == null) return "No guild analytics available yet.";
        StringBuilder sb = new StringBuilder("Guild analytics summary:\n");
        sb.append("Members evaluated: ").append(ga.getMemberCountEvaluated()).append("\n");
        sb.append("Active members (30d): ").append(ga.getActiveMembers30d()).append("\n");
        sb.append("Avg engagement score: ").append(String.format("%.2f", ga.getEngagementScoreAvg())).append("\n");
        sb.append("Avg messages/day: ").append(String.format("%.2f", ga.getAvgMessagesPerDay())).append("\n");
        sb.append("Avg voice min/day: ").append(String.format("%.2f", ga.getAvgVoiceMinutesPerDay())).append("\n");
        sb.append("Churn rate (30d): ").append(String.format("%.1f%%", ga.getChurnRate30d())).append("\n");
        if (includeTrend) {
            InsightsService insightsService = new InsightsService();
            Map<String, Object> insights = insightsService.generateInsights(guildId);
            if (insights != null) {
                @SuppressWarnings("unchecked")
                Map<String, Object> weekOverWeek = (Map<String, Object>) insights.get("weekOverWeek");
                if (weekOverWeek != null && weekOverWeek.containsKey("overallTrend")) {
                    sb.append("Trend: ").append(weekOverWeek.get("overallTrend"));
                    if (weekOverWeek.containsKey("overallChange"))
                        sb.append(" (").append(String.format("%.1f%%", weekOverWeek.get("overallChange"))).append(")");
                    sb.append("\n");
                }
            }
        }
        return sb.toString();
    }

    private static String runListRosters(String guildId, String argsJson) {
        int limit = 20;
        boolean upcomingOnlyArg = false;
        boolean includeTemplates = false;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("limit")) limit = Math.min(50, Math.max(1, args.get("limit").getAsInt()));
                if (args.has("upcoming_only")) upcomingOnlyArg = args.get("upcoming_only").getAsBoolean();
                if (args.has("include_templates")) includeTemplates = args.get("include_templates").getAsBoolean();
            } catch (Exception ignored) {}
        }
        final boolean upcomingOnly = upcomingOnlyArg;
        final boolean includeTemplatesFinal = includeTemplates;
        List<Roster> rosters = DBUtils.findRostersByServer(guildId);
        long now = System.currentTimeMillis();
        List<Roster> filtered = rosters.stream()
                .filter(r -> includeTemplatesFinal || (!r.isDraft() && !r.isTemplate()))
                .filter(r -> !upcomingOnly || r.getStartTimeMs() >= now)
                .sorted(Comparator.comparingLong(Roster::getStartTimeMs))
                .limit(limit)
                .collect(Collectors.toList());
        if (filtered.isEmpty()) {
            if (upcomingOnly) return "No upcoming rosters.";
            return includeTemplatesFinal ? "No rosters found." : "No rosters found (templates and drafts are excluded by default; use include_templates: true to include them).";
        }
        StringBuilder sb = new StringBuilder();
        if (includeTemplatesFinal) {
            sb.append("Rosters (including templates/drafts; labeled below):\n");
        } else {
            sb.append(upcomingOnly ? "Upcoming rosters (templates and drafts excluded):\n" : "Rosters (templates and drafts excluded):\n");
        }
        for (int i = 0; i < filtered.size(); i++) {
            Roster r = filtered.get(i);
            String when = r.isTemplate() ? "template (no start time)" : formatRosterStartTime(r.getStartTime());
            sb.append(i + 1).append(". ").append(r.getName()).append(" - ").append(when).append(" (id: ").append(r.getSnowflakeID()).append(")");
            if (includeTemplatesFinal && (r.isTemplate() || r.isDraft())) {
                if (r.isTemplate() && r.isDraft()) sb.append(" [template, draft]");
                else if (r.isTemplate()) sb.append(" [template]");
                else sb.append(" [draft]");
            }
            int signups = countRosterSignups(r);
            sb.append(" | signups: ").append(signups);
            String desc = r.getDescription();
            if (desc != null && !desc.isBlank()) {
                String shortDesc = desc.length() > ROSTER_DESCRIPTION_TRUNCATE ? desc.substring(0, ROSTER_DESCRIPTION_TRUNCATE) + "..." : desc;
                sb.append(" | ").append(shortDesc.replace("\n", " "));
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    private static String runGetRosterDetails(String guildId, String argsJson) {
        String rosterId = null;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("roster_id")) rosterId = args.get("roster_id").getAsString();
            } catch (Exception ignored) {}
        }
        if (rosterId == null || rosterId.isBlank()) return "Please provide roster_id.";
        Optional<Roster> opt = DBUtils.findRosterByID(rosterId);
        if (opt.isEmpty()) return "Roster not found.";
        Roster r = opt.get();
        if (!r.getGuildID().equals(guildId)) return "Roster not in this server.";
        int signups = countRosterSignups(r);
        int capacity = totalRosterCapacity(r);
        StringBuilder sb = new StringBuilder("Roster: ").append(r.getName()).append("\n");
        sb.append("ID: ").append(r.getSnowflakeID()).append("\n");
        sb.append("Start: ").append(formatRosterStartTime(r.getStartTime())).append("\n");
        sb.append("Signups: ").append(signups).append(capacity >= 0 ? " / " + capacity : " (unlimited capacity)").append("\n");
        if (r.getDescription() != null && !r.getDescription().isBlank()) sb.append("Description: ").append(r.getDescription()).append("\n");
        RecurrencePattern rec = r.getRecurrence();
        if (rec != null && rec.isEnabled()) {
            String next = formatRecurrenceNext(rec);
            sb.append("Recurring: ").append(rec.getDayOfWeek()).append(" ").append(rec.getHour()).append(":").append(String.format("%02d", rec.getMinute())).append(" UTC");
            if (next != null) sb.append(" | Next: ").append(next);
            sb.append("\n");
        }
        sb.append("Draft: ").append(r.isDraft()).append(", Template: ").append(r.isTemplate()).append("\n");
        return sb.toString();
    }

    private static String runGetChannelList(String guildId, Member member, String argsJson) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return "Guild not found.";
        String typeFilter = null;
        boolean includeId = true;
        boolean includeTopic = false;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("type")) typeFilter = args.get("type").getAsString();
                includeId = args.has("include_id") ? args.get("include_id").getAsBoolean() : true;
                includeTopic = args.has("include_topic") && args.get("include_topic").getAsBoolean();
            } catch (Exception ignored) {}
        }
        final boolean includeIdFinal = includeId;
        final boolean includeTopicFinal = includeTopic;
        StringBuilder sb = new StringBuilder("Channels:\n");
        boolean wantText = typeFilter == null || "text".equalsIgnoreCase(typeFilter);
        boolean wantVoice = typeFilter == null || "voice".equalsIgnoreCase(typeFilter);
        if (wantText) {
            guild.getTextChannels().forEach(c -> {
                if (member != null && !member.hasPermission(c, Permission.VIEW_CHANNEL)) return;
                sb.append("# ").append(c.getName());
                if (includeIdFinal) sb.append(" (id: ").append(c.getId()).append(")");
                if (includeTopicFinal && c.getTopic() != null && !c.getTopic().isBlank())
                    sb.append(" - ").append(c.getTopic().length() > 80 ? c.getTopic().substring(0, 80) + "..." : c.getTopic());
                sb.append(" (text)\n");
            });
        }
        if (wantVoice) {
            guild.getVoiceChannels().forEach(c -> {
                if (member != null && !member.hasPermission(c, Permission.VIEW_CHANNEL)) return;
                sb.append("🔊 ").append(c.getName());
                if (includeIdFinal) sb.append(" (id: ").append(c.getId()).append(")");
                sb.append(" (voice)\n");
            });
        }
        return sb.length() > "Channels:\n".length() ? sb.toString() : "No visible channels found.";
    }

    private static String runGetFeatureStatus(String guildId) {
        GuildManager gm = Bot.guildManagers.get(guildId);
        if (gm == null) return "Guild not found.";
        List<String> enabled = new ArrayList<>();
        for (GuildFeatureType type : GuildFeatureType.values()) {
            try {
                if (gm.getConfig().getFeature(type).isEnabled()) {
                    enabled.add(type.getName());
                }
            } catch (Exception ignored) {}
        }
        if (enabled.isEmpty()) return "No features enabled.";
        return "Enabled features: " + String.join(", ", enabled);
    }

    // --- New tools ---

    private static String runGetGuildInfo(String guildId) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return "Guild not found.";
        String icon = guild.getIconUrl();
        return "Guild: " + guild.getName()
                + " | Members: " + guild.getMemberCount()
                + " | Boost tier: " + (guild.getBoostTier() != null ? guild.getBoostTier().getKey() : "none")
                + (icon != null ? " | Icon: " + icon : "");
    }

    private static int countRosterSignups(Roster r) {
        if (r.getVcGroups() == null) return 0;
        Set<String> userIds = new HashSet<>();
        for (Roster.VCGroup vcGroup : r.getVcGroups().values()) {
            if (vcGroup.getRoles() == null) continue;
            for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                if (role.getMemberIDs() != null) userIds.addAll(role.getMemberIDs());
                if (role.getTentativeMemberIDs() != null) userIds.addAll(role.getTentativeMemberIDs());
                if (role.getSubRoles() != null) {
                    for (Roster.RosterRole sub : role.getSubRoles().values()) {
                        if (sub.getMemberIDs() != null) userIds.addAll(sub.getMemberIDs());
                        if (sub.getTentativeMemberIDs() != null) userIds.addAll(sub.getTentativeMemberIDs());
                    }
                }
            }
        }
        return userIds.size();
    }

    /** Total capacity (sum of maxMembers); 0 means unlimited for that role, we treat as no cap so return -1 or report "unlimited". */
    private static int totalRosterCapacity(Roster r) {
        if (r.getVcGroups() == null) return 0;
        int total = 0;
        boolean hasUnlimited = false;
        for (Roster.VCGroup vcGroup : r.getVcGroups().values()) {
            if (vcGroup.getRoles() == null) continue;
            for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                if (role.getBaseRoleId() != null) continue; // skip overflow roles for capacity
                if (role.getMaxMembers() <= 0) hasUnlimited = true;
                else total += role.getMaxMembers();
                if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                    for (Roster.RosterRole sub : role.getSubRoles().values()) {
                        if (sub.getMaxMembers() <= 0) hasUnlimited = true;
                        else total += sub.getMaxMembers();
                    }
                }
            }
        }
        return hasUnlimited ? -1 : total;
    }

    private static String formatRecurrenceNext(RecurrencePattern p) {
        if (p == null || !p.isEnabled()) return null;
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of("UTC"));
        DayOfWeek targetDay = DayOfWeek.of(p.getDayOfWeek() == 0 ? 7 : p.getDayOfWeek());
        ZonedDateTime next = now.with(TemporalAdjusters.nextOrSame(targetDay))
                .withHour(p.getHour()).withMinute(p.getMinute()).withSecond(0).withNano(0);
        if (next.isBefore(now)) next = next.plusWeeks(1);
        if (p.getEndDate() != null && next.toEpochSecond() > p.getEndDate()) return "ended";
        return next.toString();
    }

    private static String runGetRosterSignupSummary(String guildId, String argsJson) {
        String rosterId = null;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("roster_id")) rosterId = args.get("roster_id").getAsString();
            } catch (Exception ignored) {}
        }
        if (rosterId == null || rosterId.isBlank()) return "Please provide roster_id.";
        Optional<Roster> opt = DBUtils.findRosterByID(rosterId);
        if (opt.isEmpty()) return "Roster not found.";
        Roster r = opt.get();
        if (!r.getGuildID().equals(guildId)) return "Roster not in this server.";
        int signups = countRosterSignups(r);
        int capacity = totalRosterCapacity(r);
        StringBuilder sb = new StringBuilder("Roster: ").append(r.getName()).append(" (id: ").append(r.getSnowflakeID()).append(")\n");
        sb.append("When: ").append(formatRosterStartTime(r.getStartTime())).append("\n");
        sb.append("Signups: ").append(signups);
        if (capacity >= 0) sb.append(" / ").append(capacity);
        else sb.append(" (unlimited capacity)");
        sb.append("\n");
        if (r.getVcGroups() != null && !r.getVcGroups().isEmpty()) {
            sb.append("By role: ");
            List<String> parts = new ArrayList<>();
            for (Roster.VCGroup vcGroup : r.getVcGroups().values()) {
                if (vcGroup.getRoles() == null) continue;
                for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                    if (role.getBaseRoleId() != null) continue;
                    int filled = role.getMemberIDs() != null ? role.getMemberIDs().size() : 0;
                    int tent = role.getTentativeMemberIDs() != null ? role.getTentativeMemberIDs().size() : 0;
                    String cap = role.getMaxMembers() <= 0 ? "∞" : String.valueOf(role.getMaxMembers());
                    parts.add(role.getRoleName() + " " + filled + "+" + tent + "/" + cap);
                }
            }
            sb.append(String.join(", ", parts));
        }
        return sb.toString();
    }

    private static String runSearchKb(String guildId, String argsJson) {
        String query = "";
        int limit = 10;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("query")) query = args.get("query").getAsString();
                if (args.has("limit")) limit = Math.min(25, Math.max(1, args.get("limit").getAsInt()));
            } catch (Exception ignored) {}
        }
        if (query == null || query.isBlank()) return "Please provide a search query.";
        EmbeddingService embSvc = new EmbeddingService();
        EmbeddingService.EmbeddingResult emb = embSvc.embed(guildId, EmbeddingService.getEmbeddingModelForGuild(guildId), query);
        if (emb == null || emb.getFirstEmbedding() == null) return "Search not available (embedding service unavailable).";
        List<Document> docs = GuildKbArticleUtils.vectorSearchForSearch(guildId, emb.getFirstEmbedding(), limit);
        if (docs.isEmpty()) return "No matching articles.";
        List<String> lines = new ArrayList<>();
        for (Document d : docs) {
            String title = d.getString("title");
            String slug = d.getString("slug");
            String cat = d.getString("category");
            if (title == null) title = "(no title)";
            if (slug == null) slug = "";
            String line = "• " + title + " (slug: " + slug + ")";
            if (cat != null && !cat.isBlank()) line += " - " + cat;
            lines.add(line);
        }
        return "KB search for \"" + query + "\":\n" + String.join("\n", lines);
    }

    private static String runGetKbArticle(String guildId, String argsJson) {
        String idOrSlug = null;
        int maxContentChars = 500;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("article_id") || args.has("slug")) idOrSlug = args.has("article_id") ? args.get("article_id").getAsString() : args.get("slug").getAsString();
                if (args.has("max_content_chars")) maxContentChars = Math.min(2000, Math.max(100, args.get("max_content_chars").getAsInt()));
            } catch (Exception ignored) {}
        }
        if (idOrSlug == null || idOrSlug.isBlank()) return "Please provide article_id or slug.";
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, idOrSlug);
        if (doc == null) return "Article not found.";
        String title = doc.getString("title");
        String slug = doc.getString("slug");
        String content = doc.getString("content");
        Object updatedAt = doc.get("updatedAt");
        String contentPreview = content == null ? "" : GuildKbArticleUtils.stripHtmlForEmbedding(content);
        if (contentPreview.length() > maxContentChars) contentPreview = contentPreview.substring(0, maxContentChars) + "...";
        StringBuilder sb = new StringBuilder("Article: ").append(title != null ? title : "(no title)").append(" (slug: ").append(slug != null ? slug : "").append(")\n");
        if (updatedAt != null) sb.append("Updated: ").append(updatedAt).append("\n");
        sb.append("Content: ").append(contentPreview);
        return sb.toString();
    }

    private static String runGetVoiceChannelUsage(String guildId) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return "Guild not found.";
        StringBuilder sb = new StringBuilder("Voice channels (current members):\n");
        guild.getVoiceChannels().forEach(vc -> sb.append("🔊 ").append(vc.getName()).append(" (id: ").append(vc.getId()).append(") - ").append(vc.getMembers().size()).append(" now\n"));
        return sb.length() > 0 ? sb.toString() : "No voice channels.";
    }

    private static String runGetSlowRosterSummary(String guildId, String argsJson) {
        int limit = 10;
        int maxRosters = 20;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("limit")) limit = Math.min(30, Math.max(1, args.get("limit").getAsInt()));
                if (args.has("max_rosters")) maxRosters = Math.min(50, Math.max(5, args.get("max_rosters").getAsInt()));
            } catch (Exception ignored) {}
        }
        List<Roster> rosters = DBUtils.findRostersByServer(guildId);
        long now = System.currentTimeMillis();
        List<Roster> upcoming = rosters.stream()
                .filter(r -> !r.isDraft() && !r.isTemplate() && r.getStartTimeMs() >= now)
                .sorted(Comparator.comparingLong(Roster::getStartTimeMs))
                .limit(maxRosters)
                .collect(Collectors.toList());
        List<String> lines = new ArrayList<>();
        for (Roster r : upcoming) {
            int signups = countRosterSignups(r);
            int capacity = totalRosterCapacity(r);
            double fill = (capacity > 0) ? (100.0 * signups / capacity) : (signups > 0 ? 100 : 0);
            if (capacity > 0 && fill < 50) {
                String when = formatRosterStartTime(r.getStartTime());
                lines.add(r.getName() + " (id: " + r.getSnowflakeID() + ") - " + when + " - " + signups + "/" + capacity + " (" + String.format("%.0f%%", fill) + ")");
                if (lines.size() >= limit) break;
            }
        }
        if (lines.isEmpty()) return "No upcoming rosters with low signups (under 50% fill). Templates and drafts are excluded.";
        return "Upcoming rosters with low signups (templates/drafts excluded):\n" + String.join("\n", lines);
    }

    private static String runGetRoleList(String guildId, String argsJson) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return "Guild not found.";
        int limit = 50;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("limit")) limit = Math.min(100, Math.max(1, args.get("limit").getAsInt()));
            } catch (Exception ignored) {}
        }
        StringBuilder sb = new StringBuilder("Roles (name - id - members):\n");
        guild.getRoles().stream()
                .filter(role -> !role.isPublicRole())
                .limit(limit)
                .forEach(role -> sb.append(role.getName()).append(" - ").append(role.getId()).append(" - ").append(role.getGuild().getMembersWithRoles(role).size()).append("\n"));
        return sb.toString();
    }

    private static String runGetPinnedMessages(String guildId, String argsJson) {
        String channelId = null;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("channel_id")) channelId = args.get("channel_id").getAsString();
            } catch (Exception ignored) {}
        }
        if (channelId == null || channelId.isBlank()) return "Please provide channel_id.";
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return "Guild not found.";
        var channel = guild.getTextChannelById(channelId);
        if (channel == null) return "Channel not found or not a text channel.";
        try {
            var pinnedList = channel.retrievePinnedMessages().complete();
            if (pinnedList == null || pinnedList.isEmpty()) return "No pinned messages in this channel.";
            StringBuilder sb = new StringBuilder("Pinned messages in #").append(channel.getName()).append(":\n");
            int max = Math.min(10, pinnedList.size());
            for (int i = 0; i < max; i++) {
                String content = pinnedList.get(i).getMessage().getContentDisplay();
                if (content.length() > 200) content = content.substring(0, 200) + "...";
                sb.append(i + 1).append(". ").append(content).append("\n");
            }
            return sb.toString();
        } catch (Exception e) {
            return "[Error retrieving pins: " + e.getMessage() + "]";
        }
    }

    private static String runGetRecurrenceStatus(String guildId, String argsJson) {
        String rosterId = null;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("roster_id")) rosterId = args.get("roster_id").getAsString();
            } catch (Exception ignored) {}
        }
        if (rosterId == null || rosterId.isBlank()) return "Please provide roster_id.";
        Optional<Roster> opt = DBUtils.findRosterByID(rosterId);
        if (opt.isEmpty()) return "Roster not found.";
        Roster r = opt.get();
        if (!r.getGuildID().equals(guildId)) return "Roster not in this server.";
        RecurrencePattern rec = r.getRecurrence();
        if (rec == null || !rec.isEnabled()) return "Roster is not recurring.";
        String next = formatRecurrenceNext(rec);
        StringBuilder sb = new StringBuilder("Recurrence: ").append(r.getName()).append(" (id: ").append(r.getSnowflakeID()).append(")\n");
        sb.append("Schedule: day ").append(rec.getDayOfWeek()).append(", ").append(rec.getHour()).append(":").append(String.format("%02d", rec.getMinute())).append(" UTC\n");
        if (rec.getEndDate() != null) sb.append("End date: ").append(new Date(rec.getEndDate())).append("\n");
        sb.append("Next occurrence: ").append(next);
        return sb.toString();
    }

    private static String runGetMyContext(String guildId) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return "Guild not found.";
        GuildManager gm = Bot.guildManagers.get(guildId);
        List<String> enabled = new ArrayList<>();
        if (gm != null) {
            for (GuildFeatureType type : GuildFeatureType.values()) {
                try {
                    if (gm.getConfig().getFeature(type).isEnabled()) enabled.add(type.getName());
                } catch (Exception ignored) {}
            }
        }
        return "Guild: " + guild.getName() + " | Members: " + guild.getMemberCount() + " | Enabled features: " + (enabled.isEmpty() ? "none" : String.join(", ", enabled));
    }

    /**
     * Get server custom emojis (name and usage format). Available to any user in the guild so the model can use server emojis in replies.
     */
    public static String runGetEmojis(String guildId) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return "Guild not found.";
        List<net.dv8tion.jda.api.entities.emoji.RichCustomEmoji> emojis = guild.getEmojis();
        if (emojis == null || emojis.isEmpty()) return "No custom emojis in this server.";
        StringBuilder sb = new StringBuilder("Server emojis (use in Discord as :name:):\n");
        for (net.dv8tion.jda.api.entities.emoji.RichCustomEmoji e : emojis) {
            String name = e.getName();
            if (name != null && !name.isBlank())
                sb.append(":").append(name).append(" (id: ").append(e.getId()).append(")\n");
        }
        return sb.toString();
    }

    /**
     * Global RAG tool: search indexed server messages and KB by meaning, return relevant context.
     * Available in any guild so the model can pull server context on demand (e.g. Discord chat, other entry points).
     */
    public static String runGetRagContext(String guildId, String argsJson) {
        String query = null;
        int limit = 30;
        int maxChars = 3500;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("query")) query = args.get("query").getAsString();
                if (args.has("limit")) limit = Math.min(50, Math.max(5, args.get("limit").getAsInt()));
                if (args.has("max_chars")) maxChars = Math.min(6000, Math.max(500, args.get("max_chars").getAsInt()));
            } catch (Exception ignored) {}
        }
        if (query == null || query.isBlank()) return "Please provide a query (e.g. the user's question or a topic to look up).";
        if (!GuildAIConfigUtils.isEmbeddingsEnabled(guildId)) {
            return "RAG is not enabled for this server (embeddings disabled). Use search_kb if the server has a knowledge base.";
        }
        GuildConfig gConfig = GuildsUtils.findGuildByID(guildId);
        if (gConfig == null) return "Guild not found.";
        GuildFeature aiFeature = gConfig.getFeature(GuildFeatureType.AI);
        List<String> embeddingChannels = (aiFeature != null && aiFeature.getOption("embedding_channels") != null)
                ? aiFeature.getOption("embedding_channels").getValues() : null;
        EmbeddingService embSvc = new EmbeddingService();
        EmbeddingService.EmbeddingResult embResult = embSvc.embed(guildId, EmbeddingService.getEmbeddingModelForGuild(guildId), query);
        if (embResult == null || embResult.getFirstEmbedding() == null) return "Embedding failed; RAG unavailable.";
        double[] embedding = embResult.getFirstEmbedding();
        List<Document> hitsWithTime = (embeddingChannels != null && !embeddingChannels.isEmpty())
                ? GuildEmbeddingUtils.vectorSearchWithTimestamps(guildId, embedding, embeddingChannels, limit)
                : List.of();
        List<String> kbHits = gConfig.getFeature(GuildFeatureType.GUILD_KB).isEnabled()
                ? GuildKbArticleUtils.vectorSearch(guildId, embedding, null, limit)
                : List.of();
        if (hitsWithTime.isEmpty() && kbHits.isEmpty()) return "No relevant server messages or KB articles found for that query.";
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC);
        StringBuilder sb = new StringBuilder("Use this context only when relevant; ignore irrelevant snippets. Relevant context from this server (each snippet prefixed with [date UTC] or [KB]).\n\n");
        for (Document hit : hitsWithTime) {
            Object c = hit.get("content");
            if (c == null) continue;
            String content = c.toString();
            String timePrefix = "[no date] ";
            if (hit.containsKey("createdAt")) {
                Object ts = hit.get("createdAt");
                if (ts instanceof Number) {
                    long ms = ((Number) ts).longValue();
                    timePrefix = "[" + Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC).format(fmt) + " UTC] ";
                }
            }
            String line = "- " + timePrefix + content + "\n";
            if (sb.length() + line.length() > maxChars) break;
            sb.append(line);
        }
        for (String h : kbHits) {
            if (sb.length() + h.length() + 4 > maxChars) break;
            sb.append("[KB] ").append(h).append("\n");
        }
        return sb.toString();
    }
}
