package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterChangelogUtils;
import dev.coolbot.bot.db.dbutils.RosterTimelineEntryUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.RosterChangelog;
import dev.coolbot.bot.db.objects.RosterTimelineEntry;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.RosterAttendanceCompareService;
import dev.coolbot.bot.services.RosterTimelineService;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class RosterTimelineControllerV2 {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();

    public RosterTimelineControllerV2() {
        Spark.get(path("/rosters/:rosterid/timeline"), this::handleGetTimeline);
        Spark.post(path("/rosters/:rosterid/timeline/entries"), this::handleCreateEntry);
        Spark.get(path("/guilds/:guildid/rosters/timeline-labels"), this::handleTimelineLabels);
        Spark.get(path("/guilds/:guildid/rosters/archive/attendance-compare"), this::handleAttendanceCompare);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    private Object handleGetTimeline(Request req, Response res) {
        String endpoint = "/rosters/:rosterid/timeline";
        RosterContext context = resolveContext(req, endpoint, false);
        if (context.errorResponse != null) {
            return context.errorResponse;
        }

        try {
            List<Map<String, Object>> items = new ArrayList<>();

            if (context.roster.getCreatedAt() > 0) {
                items.add(systemEntry("created", "Roster created", "Roster entry was created.", context.roster.getCreatedAt() * 1000L));
            }
            if (context.roster.isStarted()) {
                long startAt = context.roster.getStartTime() > 0 ? context.roster.getStartTimeMs() : System.currentTimeMillis();
                items.add(systemEntry("started", "Roster marked live", "Roster is currently marked as started.", startAt));
            }
            if (context.roster.isEnded()) {
                items.add(systemEntry("ended", "Roster ended", "Roster is currently marked as ended.", System.currentTimeMillis()));
            }

            List<RosterChangelog> changelog = RosterChangelogUtils.getChangelog(context.roster.getSnowflakeID());
            for (RosterChangelog entry : changelog) {
                Map<String, Object> row = new HashMap<>();
                row.put("id", "edit-" + entry.getSnowflakeID());
                row.put("entryType", "edit");
                row.put("label", "Roster updated");
                row.put("body", summarizeChanges(entry.getChanges()));
                row.put("authorId", entry.getEditorId());
                row.put("eventAt", entry.getTimestamp());
                row.put("metadata", Map.of("changeCount", entry.getChanges() == null ? 0 : entry.getChanges().size()));
                items.add(row);
            }

            for (RosterTimelineEntry entry : RosterTimelineEntryUtils.findByRosterId(context.roster.getSnowflakeID())) {
                if (RosterTimelineService.isManualNote(entry)) {
                    items.add(RosterTimelineService.toEntryMap(entry));
                }
            }

            items.sort(Comparator.comparingLong(item -> (Long) item.get("eventAt")));
            java.util.Collections.reverse(items);

            Map<String, Object> payload = new HashMap<>();
            payload.put("items", items);
            payload.put("roster", buildRosterMeta(context.roster));
            return ApiResponse.success(payload, endpoint, req);
        } catch (Exception ex) {
            Log.logStackTrace(ex);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to load roster timeline: " + ex.getMessage(), null, endpoint, req);
        }
    }

    private Object handleCreateEntry(Request req, Response res) {
        String endpoint = "/rosters/:rosterid/timeline/entries";
        RosterContext context = resolveContext(req, endpoint, true);
        if (context.errorResponse != null) {
            return context.errorResponse;
        }

        try {
            Map<String, Object> body = gson.fromJson(req.body(), Map.class);
            String label = asString(body.get("label"));
            String text = asString(body.get("body"));
            Long eventAt = parseEventAt(body.get("eventAt"));

            if (label == null || label.length() < 2) {
                return ApiResponse.error("VALIDATION_ERROR", "Timeline label must be at least 2 characters", "label", endpoint, req);
            }
            if (text == null || text.length() < 2) {
                return ApiResponse.error("VALIDATION_ERROR", "Timeline details must be at least 2 characters", "body", endpoint, req);
            }

            RosterTimelineEntry entry = RosterTimelineService.createNote(
                context.guild.getId(),
                context.roster.getSnowflakeID(),
                label,
                text,
                context.userId,
                eventAt,
                "dashboard"
            );

            return ApiResponse.success(Map.of("ok", true, "entry", RosterTimelineService.toEntryMap(entry)), endpoint, req);
        } catch (IllegalArgumentException ex) {
            return ApiResponse.error("NOT_FOUND", ex.getMessage(), "rosterid", endpoint, req);
        } catch (IllegalStateException ex) {
            return ApiResponse.error("INTERNAL_ERROR", ex.getMessage(), null, endpoint, req);
        } catch (Exception ex) {
            Log.logStackTrace(ex);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create timeline entry: " + ex.getMessage(), null, endpoint, req);
        }
    }

    private Object handleTimelineLabels(Request req, Response res) {
        String endpoint = "/guilds/:guildid/rosters/timeline-labels";
        GuildContext guildContext = resolveGuildContext(req, endpoint, false);
        if (guildContext.errorResponse != null) {
            return guildContext.errorResponse;
        }

        try {
            List<String> labels = RosterTimelineEntryUtils.findNoteLabelsByGuild(guildContext.guildId);
            Map<String, List<String>> rosterLabels = new HashMap<>();
            for (String label : labels) {
                Set<String> rosterIds = RosterTimelineEntryUtils.findRosterIdsByGuildAndLabels(
                        guildContext.guildId, List.of(label));
                for (String rosterId : rosterIds) {
                    rosterLabels.computeIfAbsent(rosterId, k -> new ArrayList<>()).add(label);
                }
            }
            Map<String, Object> payload = new HashMap<>();
            payload.put("labels", labels);
            payload.put("rosterLabels", rosterLabels);
            return ApiResponse.success(payload, endpoint, req);
        } catch (Exception ex) {
            Log.logStackTrace(ex);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to load timeline labels: " + ex.getMessage(), null, endpoint, req);
        }
    }

    private Object handleAttendanceCompare(Request req, Response res) {
        String endpoint = "/guilds/:guildid/rosters/archive/attendance-compare";
        GuildContext guildContext = resolveGuildContext(req, endpoint, false);
        if (guildContext.errorResponse != null) {
            return guildContext.errorResponse;
        }

        String rostersParam = req.queryParams("rosters");
        if (rostersParam == null || rostersParam.isBlank()) {
            rostersParam = req.queryParams("roster");
        }
        if (rostersParam == null || rostersParam.isBlank()) {
            return ApiResponse.error("VALIDATION_ERROR", "Query parameter rosters is required", "rosters", endpoint, req);
        }

        List<String> rosterIds = Arrays.stream(rostersParam.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .collect(Collectors.toList());

        try {
            RosterAttendanceCompareService.CompareResult result =
                    RosterAttendanceCompareService.buildCompare(guildContext.guildId, rosterIds);
            Map<String, Object> payload = new HashMap<>();
            payload.put("rosters", result.rosters());
            payload.put("members", result.members());
            payload.put("cells", result.cells());
            return ApiResponse.success(payload, endpoint, req);
        } catch (IllegalArgumentException ex) {
            return ApiResponse.error("VALIDATION_ERROR", ex.getMessage(), "rosters", endpoint, req);
        } catch (Exception ex) {
            Log.logStackTrace(ex);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to build attendance compare: " + ex.getMessage(), null, endpoint, req);
        }
    }

    private RosterContext resolveContext(Request req, String endpoint, boolean requireManage) {
        String rosterId = req.params(":rosterid");
        ParamValidationResult rosterCheck = ParamValidator.requireRosterId(rosterId, "Roster ID");
        if (!rosterCheck.isOk()) {
            return RosterContext.error(ApiResponse.error("VALIDATION_ERROR", rosterCheck.getError(), "rosterid", endpoint, req));
        }

        String userIdRaw = JwtUtils.extractUserId(req);
        String userId = ParamValidator.convertUserID(userIdRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(userId, "User ID");
        if (!userCheck.isOk()) {
            return RosterContext.error(ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", endpoint, req));
        }

        return resolveRosterContext(req, endpoint, requireManage, rosterId, userId);
    }

    private GuildContext resolveGuildContext(Request req, String endpoint, boolean requireManage) {
        String guildId = req.params(":guildid");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return GuildContext.error(ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", endpoint, req));
        }

        String userIdRaw = JwtUtils.extractUserId(req);
        String userId = ParamValidator.convertUserID(userIdRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(userId, "User ID");
        if (!userCheck.isOk()) {
            return GuildContext.error(ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", endpoint, req));
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return GuildContext.error(ApiResponse.error("NOT_FOUND", "Guild not found", "guildid", endpoint, req));
        }

        Member member = guild.getMemberById(userId);
        if (member == null) {
            return GuildContext.error(ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", endpoint, req));
        }

        if (requireManage) {
            if (!RosterChecks.canCreate(guildId, member)) {
                return GuildContext.error(
                    ApiResponse.error("FORBIDDEN", "A roster create or manage role is required", "user", endpoint, req)
                );
            }
        } else {
            if (!canViewRoster(req, member, guild)) {
                return GuildContext.error(ApiResponse.error("FORBIDDEN", "Insufficient permissions to view rosters", "user", endpoint, req));
            }
        }

        return new GuildContext(guildId, null);
    }

    private static Map<String, Object> buildRosterMeta(Roster roster) {
        Map<String, Object> meta = new HashMap<>();
        meta.put("id", roster.getSnowflakeID());
        meta.put("name", roster.getName() != null ? roster.getName() : "Untitled roster");
        boolean liveExists = DBUtils.findRosterByID(roster.getSnowflakeID()).isPresent();
        meta.put("archived", !liveExists || roster.isArchived());
        meta.put("started", roster.isStarted());
        meta.put("ended", roster.isEnded());
        meta.put("startTime", roster.getStartTime());
        return meta;
    }

    private RosterContext resolveRosterContext(Request req, String endpoint, boolean requireManage, String rosterId, String userId) {
        var rosterOpt = RosterTimelineService.resolveRoster(rosterId);
        if (rosterOpt.isEmpty()) {
            return RosterContext.error(ApiResponse.error("NOT_FOUND", "Roster not found", "rosterid", endpoint, req));
        }
        Roster roster = rosterOpt.get();

        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            return RosterContext.error(ApiResponse.error("NOT_FOUND", "Guild not found", "guild", endpoint, req));
        }

        Member member = guild.getMemberById(userId);
        if (member == null) {
            return RosterContext.error(ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", endpoint, req));
        }

        if (requireManage) {
            if (!RosterChecks.canCreate(roster.getGuildID(), member)) {
                return RosterContext.error(
                    ApiResponse.error("FORBIDDEN", "A roster create or manage role is required", "user", endpoint, req)
                );
            }
        } else {
            if (!canViewRoster(req, member, guild)) {
                return RosterContext.error(ApiResponse.error("FORBIDDEN", "Insufficient permissions to view rosters", "user", endpoint, req));
            }
        }

        return new RosterContext(guild, roster, userId, null);
    }

    private static boolean canViewRoster(Request req, Member member, Guild guild) {
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return false;
        }
        GuildConfig guildConfig = guildManager.getConfig();
        GuildFeature rosterFeature = guildConfig.getFeature(GuildFeatureType.ROSTER);

        List<String> viewRoleIds = new ArrayList<>(rosterFeature.getOption("view_role").getValues());
        if (viewRoleIds.isEmpty()) {
            return true;
        }

        viewRoleIds.addAll(rosterFeature.getOption("create_role").getValues());
        viewRoleIds.addAll(rosterFeature.getOption("manage_role").getValues());
        for (String roleId : viewRoleIds) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                continue;
            }
            Role role = guild.getRoleById(roleId);
            if (role != null && member != null && member.getRoles().contains(role)) {
                return true;
            }
        }

        return false;
    }

    private Map<String, Object> systemEntry(String idSuffix, String label, String body, long eventAt) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", "system-" + idSuffix + "-" + eventAt);
        row.put("entryType", "system");
        row.put("label", label);
        row.put("body", body);
        row.put("authorId", null);
        row.put("eventAt", eventAt);
        row.put("metadata", Map.of("source", "system"));
        return row;
    }

    private String summarizeChanges(List<RosterChangelog.FieldChange> changes) {
        if (changes == null || changes.isEmpty()) {
            return "Updated roster fields.";
        }
        if (changes.size() == 1) {
            return "Updated " + changes.get(0).getFieldName() + ".";
        }
        return "Updated " + changes.size() + " fields.";
    }

    private Long parseEventAt(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Number n) {
            long v = n.longValue();
            return v <= 0 ? null : v;
        }
        try {
            long v = Long.parseLong(raw.toString().trim());
            return v <= 0 ? null : v;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String asString(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private static class RosterContext {
        private final Guild guild;
        private final Roster roster;
        private final String userId;
        private final Object errorResponse;

        private RosterContext(Guild guild, Roster roster, String userId, Object errorResponse) {
            this.guild = guild;
            this.roster = roster;
            this.userId = userId;
            this.errorResponse = errorResponse;
        }

        private static RosterContext error(Object errorResponse) {
            return new RosterContext(null, null, null, errorResponse);
        }
    }

    private static class GuildContext {
        private final String guildId;
        private final Object errorResponse;

        private GuildContext(String guildId, Object errorResponse) {
            this.guildId = guildId;
            this.errorResponse = errorResponse;
        }

        private static GuildContext error(Object errorResponse) {
            return new GuildContext(null, errorResponse);
        }
    }
}
