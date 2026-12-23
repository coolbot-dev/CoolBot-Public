package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.services.DefaultFeatureLimits;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.TicketCategoryUtils;
import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.GuildLifecycleMember;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.db.objects.TicketCategory;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.services.GuildAuditService;
import dev.coolbot.bot.services.TicketService;
import dev.coolbot.bot.db.objects.RsiCompareConfig;
import dev.coolbot.bot.services.lifecycle.LifecycleConfig;
import dev.coolbot.bot.services.lifecycle.LifecycleRoleOpException;
import dev.coolbot.bot.services.lifecycle.LifecycleService;
import dev.coolbot.bot.services.lifecycle.LifecycleStageSchema;
import dev.coolbot.bot.services.rsi.RsiCompareConfigService;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.Collections;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class LifecycleController {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();

    private final LifecycleService lifecycleService = new LifecycleService();

    public LifecycleController() {
        Spark.get(path("/guilds/:guildid/lifecycle"), this::handleList);
        Spark.get(path("/guilds/:guildid/lifecycle/:userid"), this::handleGet);
        // POST stage action (restore, approve, etc.). Restore is idempotent: same stage + roles => no-op.
        Spark.post(path("/guilds/:guildid/lifecycle/:userid/stage"), this::handleStageAction);
        Spark.post(path("/guilds/:guildid/lifecycle/:userid/pause"), this::handlePause);
        Spark.post(path("/guilds/:guildid/lifecycle/:userid/protect"), this::handleProtect);
        Spark.post(path("/guilds/:guildid/lifecycle/:userid/mark-active"), this::handleMarkActive);
        Spark.post(path("/guilds/:guildid/lifecycle/config"), this::handleConfigUpdate);
        Spark.post(path("/guilds/:guildid/lifecycle/automation-preview"), this::handleAutomationPreview);
        Spark.post(path("/guilds/:guildid/lifecycle/:userid/notes"), this::handleAddStaffNote);
        Spark.delete(path("/guilds/:guildid/lifecycle/:userid/notes/:noteid"), this::handleDeleteStaffNote);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    /**
     * Single-member API payloads: include {@code staffNotes} when available.
     */
    private Map<String, Object> memberDetailMap(Guild guild, Member target, GuildLifecycleMember lifecycle) {
        boolean includeStaffNotes = true;
        return lifecycleService.toApiMap(guild, target, lifecycle, null, includeStaffNotes);
    }

    private Object[] requireLifecycleAccess(Request req, Response res, String guildId, boolean requireManage, String route) {
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            res.status(400);
            return new Object[]{ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", route, req)};
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            res.status(404);
            return new Object[]{ApiResponse.error("NOT_FOUND", "Guild not found", "guildid", route, req)};
        }

        String userId = ParamValidator.convertUserID(JwtUtils.extractUserId(req));
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(userId, "User ID");
        if (!userCheck.isOk()) {
            res.status(401);
            return new Object[]{ApiResponse.error("UNAUTHORIZED", "User could not be resolved", null, route, req)};
        }

        Member member = guild.getMemberById(userId);
        if (member == null) {
            res.status(403);
            return new Object[]{ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", route, req)};
        }

        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
        if (guildConfig == null || !guildConfig.getFeature(GuildFeatureType.ACTIVITYMONITOR).isEnabled()) {
            res.status(404);
            return new Object[]{ApiResponse.error("NOT_FOUND", "Lifecycle is not enabled for this guild", null, route, req)};
        }

        boolean hasAccess = Authz.canManageServer(member);
        if (!hasAccess || (requireManage && !hasAccess)) {
            res.status(403);
            return new Object[]{ApiResponse.error("FORBIDDEN", "Insufficient permissions", null, route, req)};
        }

        return new Object[]{guild, member, guildConfig};
    }

    private Object handleList(Request req, Response res) {
        String guildId = req.params(":guildid");
        Object[] auth = requireLifecycleAccess(req, res, guildId, false, path("/guilds/:guildid/lifecycle"));
        if (auth.length == 1) {
            return auth[0];
        }

        Guild guild = (Guild) auth[0];
        GuildConfig guildConfig = (GuildConfig) auth[2];
        LifecycleConfig lifecycleConfig = lifecycleService.getConfig(guild);
        List<GuildLifecycleMember> lifecycleMembers = lifecycleService.ensureAllMembers(guild);
        Map<String, List<Ticket>> activeTicketsByInitiator = TicketsUtils.groupActiveTicketsByInitiator(guildId);
        List<Map<String, Object>> members = new ArrayList<>();
        for (Member member : guild.getMembers()) {
            if (member.getUser().isBot()) {
                continue;
            }
            GuildLifecycleMember lifecycle = lifecycleService.ensureLifecycleRecord(guild, member);
            members.add(lifecycleService.toApiMap(guild, member, lifecycle, activeTicketsByInitiator));
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("config", lifecycleConfig);
        payload.put("coreConfig", toCoreConfig(guildConfig));
        payload.put("summary", toStageCounts(lifecycleService.summarize(lifecycleMembers)));
        payload.put("members", members);
        payload.put("ticketsEnabled", guildConfig.getFeature(GuildFeatureType.TICKETS).isEnabled());
        payload.put("applicationTicketsEnabled", lifecycleConfig.isApplicationTicketsEnabled());
        payload.put("applicationTicketSetup", lifecycleService.buildApplicationTicketSetup(guild, lifecycleConfig));
        payload.put("compareAuthorityEnabled", guildConfig.getFeature(GuildFeatureType.RSICOMPARE).isEnabled());
        payload.put("ticketCategories", TicketCategoryUtils.findByGuildId(guildId).stream().map(this::toCategoryMap).toList());
        payload.put("stageSchema", LifecycleStageSchema.toApiList());
        return ApiResponse.success(payload, path("/guilds/:guildid/lifecycle"), req);
    }

    private Object handleGet(Request req, Response res) {
        String guildId = req.params(":guildid");
        String userId = req.params(":userid");
        Object[] auth = requireLifecycleAccess(req, res, guildId, false, path("/guilds/:guildid/lifecycle/:userid"));
        if (auth.length == 1) {
            return auth[0];
        }
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(userId, "User ID");
        if (!userCheck.isOk()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "userid", path("/guilds/:guildid/lifecycle/:userid"), req);
        }

        Guild guild = (Guild) auth[0];
        Member target = guild.getMemberById(userId);
        if (target == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Member not found", "userid", path("/guilds/:guildid/lifecycle/:userid"), req);
        }

        GuildLifecycleMember lifecycle = lifecycleService.ensureLifecycleRecord(guild, target);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("member", memberDetailMap(guild, target, lifecycle));
        payload.put("config", lifecycleService.getConfig(guild));
        payload.put("coreConfig", toCoreConfig(GuildsUtils.findGuildByID(guildId)));
        payload.put("ticketsEnabled", TicketService.isTicketsFeatureEnabled(guild));
        payload.put("applicationTicketSetup", lifecycleService.buildApplicationTicketSetup(guild, lifecycleService.getConfig(guild)));
        payload.put("compareAuthorityEnabled", GuildsUtils.findGuildByID(guildId).getFeature(GuildFeatureType.RSICOMPARE).isEnabled());
        payload.put("stageSchema", LifecycleStageSchema.toApiList());
        return ApiResponse.success(payload, path("/guilds/:guildid/lifecycle/:userid"), req);
    }

    private Object handleStageAction(Request req, Response res) {
        String guildId = req.params(":guildid");
        String userId = req.params(":userid");
        Object[] auth = requireLifecycleAccess(req, res, guildId, true, path("/guilds/:guildid/lifecycle/:userid/stage"));
        if (auth.length == 1) {
            return auth[0];
        }

        Guild guild = (Guild) auth[0];
        Member actor = (Member) auth[1];
        Member target = guild.getMemberById(userId);
        if (target == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Member not found", "userid", path("/guilds/:guildid/lifecycle/:userid/stage"), req);
        }

        JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : new JsonObject();
        String action = body.has("action") ? body.get("action").getAsString() : body.has("stage") ? body.get("stage").getAsString() : null;
        if (action == null || action.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "action is required", "action", path("/guilds/:guildid/lifecycle/:userid/stage"), req);
        }
        String reason = body.has("reason") && !body.get("reason").isJsonNull() ? body.get("reason").getAsString() : null;
        boolean closeLinkedTicket = body.has("closeLinkedTicket") && body.get("closeLinkedTicket").getAsBoolean();
        String closeReason = body.has("closeReason") && !body.get("closeReason").isJsonNull() ? body.get("closeReason").getAsString() : null;

        GuildLifecycleMember lifecycle;
        try {
            String actionNorm = action != null ? action.trim().toLowerCase() : "";
            if ("transition".equals(actionNorm)) {
                String targetStageId = body.has("targetStageId") && !body.get("targetStageId").isJsonNull()
                        ? body.get("targetStageId").getAsString()
                        : null;
                boolean bypassGates = body.has("bypassGates") && body.get("bypassGates").getAsBoolean();
                boolean recordReview = body.has("recordReview") && body.get("recordReview").getAsBoolean();
                List<String> replaceTracks = null;
                if (body.has("approvedTrackStageIds") && body.get("approvedTrackStageIds").isJsonArray()) {
                    replaceTracks = new ArrayList<>();
                    JsonArray arr = body.get("approvedTrackStageIds").getAsJsonArray();
                    for (JsonElement el : arr) {
                        if (el != null && !el.isJsonNull() && el.isJsonPrimitive()) {
                            replaceTracks.add(el.getAsString());
                        }
                    }
                }
                lifecycle = lifecycleService.applyStageTransition(
                        guild,
                        target,
                        targetStageId,
                        actor != null ? actor.getId() : "system",
                        reason,
                        closeLinkedTicket,
                        closeReason,
                        !bypassGates,
                        replaceTracks,
                        recordReview,
                        bypassGates
                );
            } else {
                lifecycle = lifecycleService.applyManualAction(
                        guild,
                        target,
                        action,
                        actor != null ? actor.getId() : "system",
                        reason,
                        closeLinkedTicket,
                        closeReason
                );
            }
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), "userid", path("/guilds/:guildid/lifecycle/:userid/stage"), req);
        } catch (LifecycleRoleOpException e) {
            int status = switch (e.getKind()) {
                case FORBIDDEN -> 403;
                case NOT_FOUND -> 404;
                case RATE_LIMIT, TIMEOUT, UNKNOWN -> 503;
            };
            res.status(status);
            return ApiResponse.error("LIFECYCLE_ROLE_OP_FAILED", e.getMessage(), "userid", path("/guilds/:guildid/lifecycle/:userid/stage"), req);
        }

        Map<String, Object> auditMeta = new LinkedHashMap<>();
        auditMeta.put("action", action != null ? action : "");
        auditMeta.put("targetStage", lifecycle.getStage().getApiValue());
        if (body.has("targetStageId") && !body.get("targetStageId").isJsonNull()) {
            auditMeta.put("requestedTargetStageId", body.get("targetStageId").getAsString());
        }
        GuildAuditService.record(
                guildId,
                "lifecycle_member",
                target.getId(),
                target.getEffectiveName(),
                "restore".equalsIgnoreCase(action != null ? action.trim() : "") ? "restored" : "stage_action",
                actor != null ? actor.getId() : "system",
                "user",
                "api",
                Collections.emptyList(),
                auditMeta
        );

        return ApiResponse.success(memberDetailMap(guild, target, lifecycle), path("/guilds/:guildid/lifecycle/:userid/stage"), req);
    }

    private Object handlePause(Request req, Response res) {
        return handleBooleanToggle(req, res, true, path("/guilds/:guildid/lifecycle/:userid/pause"));
    }

    private Object handleProtect(Request req, Response res) {
        return handleBooleanToggle(req, res, false, path("/guilds/:guildid/lifecycle/:userid/protect"));
    }

    private Object handleBooleanToggle(Request req, Response res, boolean pausedToggle, String route) {
        String guildId = req.params(":guildid");
        String userId = req.params(":userid");
        Object[] auth = requireLifecycleAccess(req, res, guildId, true, route);
        if (auth.length == 1) {
            return auth[0];
        }
        Guild guild = (Guild) auth[0];
        Member actor = (Member) auth[1];
        Member target = guild.getMemberById(userId);
        if (target == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Member not found", "userid", route, req);
        }

        JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : new JsonObject();
        boolean enabled = body.has("enabled") && body.get("enabled").getAsBoolean();
        String reason = body.has("reason") && !body.get("reason").isJsonNull() ? body.get("reason").getAsString() : null;

        GuildLifecycleMember lifecycle = pausedToggle
                ? lifecycleService.setAutomationPaused(guild, target, enabled, actor != null ? actor.getId() : "system", reason)
                : lifecycleService.setProtectedFromInactivity(guild, target, enabled, actor != null ? actor.getId() : "system", reason);
        return ApiResponse.success(memberDetailMap(guild, target, lifecycle), route, req);
    }

    private Object handleMarkActive(Request req, Response res) {
        String guildId = req.params(":guildid");
        String userId = req.params(":userid");
        String route = path("/guilds/:guildid/lifecycle/:userid/mark-active");
        Object[] auth = requireLifecycleAccess(req, res, guildId, true, route);
        if (auth.length == 1) {
            return auth[0];
        }
        Guild guild = (Guild) auth[0];
        Member actor = (Member) auth[1];
        Member target = guild.getMemberById(userId);
        if (target == null || target.getUser().isBot()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Member not found", "userid", route, req);
        }
        JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : new JsonObject();
        String reason = body.has("reason") && !body.get("reason").isJsonNull() ? body.get("reason").getAsString() : null;
        try {
            GuildLifecycleMember lifecycle = lifecycleService.recordStaffMarkedActive(
                    guild,
                    target,
                    actor != null ? actor.getId() : "system",
                    reason
            );
            res.type("application/json");
            return ApiResponse.success(memberDetailMap(guild, target, lifecycle), route, req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), null, route, req);
        }
    }

    private Object handleAddStaffNote(Request req, Response res) {
        String guildId = req.params(":guildid");
        String userId = req.params(":userid");
        String route = path("/guilds/:guildid/lifecycle/:userid/notes");
        Object[] auth = requireLifecycleAccess(req, res, guildId, true, route);
        if (auth.length == 1) {
            return auth[0];
        }
        Guild guild = (Guild) auth[0];
        Member actor = (Member) auth[1];
        Member target = guild.getMemberById(userId);
        if (target == null || target.getUser().isBot()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Member not found", "userid", route, req);
        }
        JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : new JsonObject();
        if (!body.has("body") || body.get("body").isJsonNull()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "body is required", "body", route, req);
        }
        String text = body.get("body").getAsString();
        try {
            GuildLifecycleMember lifecycle = lifecycleService.addStaffNote(
                guild,
                target,
                actor != null ? actor.getId() : "system",
                text
            );
            return ApiResponse.success(memberDetailMap(guild, target, lifecycle), route, req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), "body", route, req);
        }
    }

    private Object handleDeleteStaffNote(Request req, Response res) {
        String guildId = req.params(":guildid");
        String userId = req.params(":userid");
        String noteId = req.params(":noteid");
        String route = path("/guilds/:guildid/lifecycle/:userid/notes/:noteid");
        Object[] auth = requireLifecycleAccess(req, res, guildId, true, route);
        if (auth.length == 1) {
            return auth[0];
        }
        Guild guild = (Guild) auth[0];
        Member target = guild.getMemberById(userId);
        if (target == null || target.getUser().isBot()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Member not found", "userid", route, req);
        }
        boolean removed = lifecycleService.deleteStaffNote(guild, target, noteId);
        if (!removed) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Note not found", "noteid", route, req);
        }
        GuildLifecycleMember lifecycle = lifecycleService.ensureLifecycleRecord(guild, target);
        return ApiResponse.success(memberDetailMap(guild, target, lifecycle), route, req);
    }

    private Object handleConfigUpdate(Request req, Response res) {
        String guildId = req.params(":guildid");
        Object[] auth = requireLifecycleAccess(req, res, guildId, true, path("/guilds/:guildid/lifecycle/config"));
        if (auth.length == 1) {
            return auth[0];
        }
        Guild guild = (Guild) auth[0];
        GuildConfig guildConfig = (GuildConfig) auth[2];
        String requestBody = req.body();
        JsonObject body = requestBody != null && !requestBody.isBlank()
                ? gson.fromJson(requestBody, JsonObject.class)
                : new JsonObject();
        LifecycleConfig config = lifecycleService.getConfig(guild);
        GuildFeature activityMonitor = guildConfig.getFeature(GuildFeatureType.ACTIVITYMONITOR);
        GuildFeature autorole = guildConfig.getFeature(GuildFeatureType.AUTOROLE);

        if (body.has("enabled")) {
            activityMonitor.enabled = body.get("enabled").getAsBoolean();
            guildConfig.updateFeature(activityMonitor, false);
        }
        if (body.has("autoroleEnabled")) {
            autorole.enabled = body.get("autoroleEnabled").getAsBoolean();
            guildConfig.updateFeature(autorole, false);
        }

        if (body.has("approvedStageDefault") && !body.get("approvedStageDefault").isJsonNull()) {
            config.setApprovedStageDefault(body.get("approvedStageDefault").getAsString());
        }
        if (body.has("memberJoinStageId")) {
            if (body.get("memberJoinStageId").isJsonNull()) {
                config.setMemberJoinStageId(null);
            } else {
                config.setMemberJoinStageId(body.get("memberJoinStageId").getAsString());
            }
        }
        if (body.has("autoCloseOnApprove")) {
            config.setAutoCloseOnApprove(body.get("autoCloseOnApprove").getAsBoolean());
        }
        if (body.has("autoCloseOnReject")) {
            config.setAutoCloseOnReject(body.get("autoCloseOnReject").getAsBoolean());
        }
        if (body.has("applicationPanelEnabled")) {
            config.setApplicationPanelEnabled(body.get("applicationPanelEnabled").getAsBoolean());
        }
        if (body.has("autoCreateOnJoin")) {
            config.setAutoCreateOnJoin(body.get("autoCreateOnJoin").getAsBoolean());
        }
        if (body.has("activityRoleDryRun")) {
            config.setActivityRoleDryRun(body.get("activityRoleDryRun").getAsBoolean());
        }
        if (body.has("activityMonitorLegacyRoleStrip")) {
            config.setActivityMonitorLegacyRoleStrip(body.get("activityMonitorLegacyRoleStrip").getAsBoolean());
        }
        if (body.has("activityMonitorDiscordIsolateOnCutoff")) {
            config.setActivityMonitorDiscordIsolateOnCutoff(body.get("activityMonitorDiscordIsolateOnCutoff").getAsBoolean());
        }
        if (body.has("minEngagementScoreForPromotion")) {
            config.setMinEngagementScoreForPromotion(
                    body.get("minEngagementScoreForPromotion").isJsonNull()
                            ? null
                            : body.get("minEngagementScoreForPromotion").getAsDouble()
            );
        }
        if (body.has("minRosterAttendancesForPromotion")) {
            config.setMinRosterAttendancesForPromotion(
                    body.get("minRosterAttendancesForPromotion").isJsonNull()
                            ? null
                            : body.get("minRosterAttendancesForPromotion").getAsInt()
            );
        }
        if (body.has("applicationCategoryIds")) {
            Object categoryTree = gson.fromJson(body.get("applicationCategoryIds"), Object.class);
            config.setApplicationCategoryIds(LifecycleConfig.coerceStringIdList(categoryTree));
        }
        if (body.has("roleActions")) {
            Map<String, LifecycleConfig.RoleActionConfig> roleActions = gson.fromJson(
                    body.get("roleActions"),
                    new TypeToken<Map<String, LifecycleConfig.RoleActionConfig>>() {}.getType()
            );
            config.setRoleActions(roleActions);
        }
        if (body.has("lifecycleManagedRoleIds")) {
            Object managedTree = gson.fromJson(body.get("lifecycleManagedRoleIds"), Object.class);
            config.setLifecycleManagedRoleIds(LifecycleConfig.coerceStringIdList(managedTree));
        }
        if (body.has("stageManagedRoleIds")) {
            Map<String, List<String>> stageManaged = gson.fromJson(
                    body.get("stageManagedRoleIds"),
                    new TypeToken<Map<String, List<String>>>() {}.getType()
            );
            config.setStageManagedRoleIds(stageManaged);
        }
        if (body.has("stageRenames") && body.get("stageRenames").isJsonArray()) {
            for (var el : body.get("stageRenames").getAsJsonArray()) {
                if (el.isJsonObject()) {
                    var o = el.getAsJsonObject();
                    if (o.has("from") && o.has("to") && !o.get("from").isJsonNull() && !o.get("to").isJsonNull()) {
                        String renameErr = LifecycleStageSchema.validateStageRenameFrom(o.get("from").getAsString());
                        if (renameErr != null) {
                            res.status(400);
                            return ApiResponse.error("VALIDATION_ERROR", renameErr, "stageRenames", path("/guilds/:guildid/lifecycle/config"), req);
                        }
                        lifecycleService.renameStage(guild.getId(), o.get("from").getAsString(), o.get("to").getAsString());
                    }
                }
            }
        }
        if (body.has("stageDefinitions")) {
            List<LifecycleConfig.StageDefinition> stageDefinitions = gson.fromJson(
                    body.get("stageDefinitions"),
                    new TypeToken<List<LifecycleConfig.StageDefinition>>() {}.getType()
            );
            List<LifecycleConfig.StageDefinition> merged = LifecycleStageSchema.mergeAndNormalizeStageDefinitions(stageDefinitions);
            LifecycleStageSchema.normalizeDisabledStagesAndEdges(merged);
            long customStageCount = merged.stream()
                .map(LifecycleConfig.StageDefinition::getId)
                .filter(id -> id != null && !LifecycleStageSchema.isSystemStageId(id))
                .count();
            int maxCustomStages = DefaultFeatureLimits.LIFECYCLE_CUSTOM_STAGES;
            if (!DefaultFeatureLimits.isUnlimitedInt(maxCustomStages)
                && customStageCount > maxCustomStages) {
                res.status(403);
                return ApiResponse.error(
                    "PLAN_UPGRADE_REQUIRED",
                    "Custom lifecycle stages exceed your plan limit.",
                    "planTier",
                    path("/guilds/:guildid/lifecycle/config"),
                    req
                );
            }
            config.setStageDefinitions(merged);
        }
        if (body.has("stageRoleRules")) {
            Map<String, LifecycleConfig.LifecycleRoleRule> stageRoleRules = gson.fromJson(
                    body.get("stageRoleRules"),
                    new TypeToken<Map<String, LifecycleConfig.LifecycleRoleRule>>() {}.getType()
            );
            config.setStageRoleRules(stageRoleRules);
        }
        if (body.has("trackApplicationTargetByCategoryId")) {
            Map<String, String> trackApplicationTargetByCategoryId = gson.fromJson(
                    body.get("trackApplicationTargetByCategoryId"),
                    new TypeToken<Map<String, String>>() {}.getType()
            );
            config.setTrackApplicationTargetByCategoryId(trackApplicationTargetByCategoryId);
        }
        if (body.has("applicationCategoryIds") || body.has("trackApplicationTargetByCategoryId")) {
            lifecycleService.syncStaffApprovalTicketCategoriesFromApplicationFlows(config);
        }
        if (body.has("applicationFlowPolicyByCategoryId")) {
            Map<String, LifecycleConfig.ApplicationFlowPolicy> parsed = gson.fromJson(
                    body.get("applicationFlowPolicyByCategoryId"),
                    new TypeToken<Map<String, LifecycleConfig.ApplicationFlowPolicy>>() {}.getType()
            );
            if (parsed != null) {
                for (Map.Entry<String, LifecycleConfig.ApplicationFlowPolicy> e : parsed.entrySet()) {
                    if (e.getKey() == null || e.getKey().isBlank() || e.getValue() == null) {
                        continue;
                    }
                    String kid = e.getKey().trim();
                    if (!config.getApplicationCategoryIds().contains(kid)) {
                        continue;
                    }
                    config.getApplicationFlowPolicyByCategoryId().put(kid, e.getValue());
                }
            }
            config.normalizeApplicationFlowPolicies();
        }
        if (body.has("cutoff") && !body.get("cutoff").isJsonNull()) {
            activityMonitor.getOption("cutoff").setValue(String.valueOf(body.get("cutoff").getAsInt()));
            guildConfig.updateFeature(activityMonitor, false);
        }
        if (body.has("inactiveRoleId")) {
            String inactiveRoleId = body.get("inactiveRoleId").isJsonNull() ? null : body.get("inactiveRoleId").getAsString();
            activityMonitor.getOption("inactive_role").setValue(inactiveRoleId);
            guildConfig.updateFeature(activityMonitor, false);
        }
        if (body.has("logChannelId")) {
            String logChannelId = body.get("logChannelId").isJsonNull() ? null : body.get("logChannelId").getAsString();
            activityMonitor.getOption("log_channel").setValue(logChannelId);
            guildConfig.updateFeature(activityMonitor, false);
        }
        if (body.has("showHierarchyErrors")) {
            activityMonitor.getOption("showhierarchyerrors").setValue(String.valueOf(body.get("showHierarchyErrors").getAsBoolean()));
            guildConfig.updateFeature(activityMonitor, false);
        }
        if (body.has("ignoredRoleIds")) {
            Object ignoredTree = gson.fromJson(body.get("ignoredRoleIds"), Object.class);
            List<String> ignoredRoleIds = LifecycleConfig.coerceStringIdList(ignoredTree);
            activityMonitor.getOption("ignored_roles").setValue(ignoredRoleIds.toArray(new String[0]));
            guildConfig.updateFeature(activityMonitor, false);
        }
        if (body.has("autoJoinRoleId")) {
            String autoJoinRoleId = body.get("autoJoinRoleId").isJsonNull() ? null : body.get("autoJoinRoleId").getAsString();
            autorole.getOption("role").setValue(autoJoinRoleId);
            guildConfig.updateFeature(autorole, false);
        }
        if (body.has("stageDefinitions") || body.has("stageRoleRules") || body.has("roleActions") || body.has("stageManagedRoleIds")) {
            Set<String> effectiveIds = LifecycleStageSchema.stageIdSet(config.getEffectiveStageDefinitions());
            LifecycleStageSchema.pruneMapsForStages(config, effectiveIds);
        }
        Optional<String> lifecycleValidation = LifecycleStageSchema.validateLifecycleConfig(config);
        if (lifecycleValidation.isPresent()) {
            res.status(400);
            return ApiResponse.error(
                    "VALIDATION_ERROR",
                    lifecycleValidation.get(),
                    "lifecycle",
                    path("/guilds/:guildid/lifecycle/config"),
                    req
            );
        }
        config.setAutoPromoteProbationEnabled(false);
        // Apply last so intermediate setters (e.g. applicationCategoryIds normalization) cannot drop the selection before persist.
        if (body.has("applicationAutoCreateOnJoinCategoryId")) {
            if (body.get("applicationAutoCreateOnJoinCategoryId").isJsonNull()) {
                config.setApplicationAutoCreateOnJoinCategoryId(null);
            } else {
                config.setApplicationAutoCreateOnJoinCategoryId(body.get("applicationAutoCreateOnJoinCategoryId").getAsString());
            }
            config.normalizeApplicationAutoCreateOnJoinCategoryId();
        }
        guildConfig.updateSelf();

        LifecycleConfig updatedConfig = body.has("applicationTicketsEnabled")
                ? lifecycleService.setApplicationTicketsEnabled(guild, body.get("applicationTicketsEnabled").getAsBoolean(), config)
                : lifecycleService.updateConfig(guild, config);

        if (body.has("applicationCategoryManagerRoleIds") && body.get("applicationCategoryManagerRoleIds").isJsonObject()) {
            JsonObject roleMap = body.get("applicationCategoryManagerRoleIds").getAsJsonObject();
            for (String key : roleMap.keySet()) {
                if (key == null || key.isBlank() || !config.isApplicationCategory(key)) {
                    continue;
                }
                JsonElement el = roleMap.get(key);
                String managerRoleId = el == null || el.isJsonNull() ? null : el.getAsString();
                if (managerRoleId != null && managerRoleId.isBlank()) {
                    managerRoleId = null;
                }
                String finalManagerRoleId = managerRoleId;
                TicketCategoryUtils.findById(key.trim()).ifPresent(category -> {
                    if (guildId.equals(category.getGuildId())) {
                        category.setManagerRoleId(finalManagerRoleId);
                        TicketCategoryUtils.save(category);
                    }
                });
            }
            updatedConfig = lifecycleService.getConfig(guild);
        } else if (body.has("applicationManagerRoleId")) {
            String managerRoleId = body.get("applicationManagerRoleId").isJsonNull() ? null : body.get("applicationManagerRoleId").getAsString();
            LifecycleConfig effectiveConfig = lifecycleService.getConfig(guild);
            for (String categoryId : effectiveConfig.getApplicationCategoryIds()) {
                Optional<TicketCategory> categoryOpt = TicketCategoryUtils.findById(categoryId);
                if (categoryOpt.isPresent() && guildId.equals(categoryOpt.get().getGuildId())) {
                    TicketCategory category = categoryOpt.get();
                    category.setManagerRoleId(managerRoleId == null || managerRoleId.isBlank() ? null : managerRoleId);
                    TicketCategoryUtils.save(category);
                    break;
                }
            }
            updatedConfig = lifecycleService.getConfig(guild);
        }
        return ApiResponse.success(updatedConfig, path("/guilds/:guildid/lifecycle/config"), req);
    }

    private Object handleAutomationPreview(Request req, Response res) {
        String guildId = req.params(":guildid");
        String route = path("/guilds/:guildid/lifecycle/automation-preview");
        Object[] auth = requireLifecycleAccess(req, res, guildId, true, route);
        if (auth.length == 1) {
            return auth[0];
        }
        Guild guild = (Guild) auth[0];
        GuildConfig guildConfig = (GuildConfig) auth[2];
        JsonObject body = req.body() != null && !req.body().isBlank()
                ? gson.fromJson(req.body(), JsonObject.class)
                : new JsonObject();
        res.type("application/json");
        LifecycleConfig previewConfig = null;
        LifecycleService.AutomationPreviewOptions previewOptions = null;
        if (body != null
                && body.has("previewOnly")
                && body.get("previewOnly").getAsBoolean()
                && body.has("overrides")
                && body.get("overrides").isJsonObject()) {
            JsonObject overrides = body.getAsJsonObject("overrides");
            previewConfig = buildAutomationPreviewConfig(guild, overrides);
            previewOptions = buildAutomationPreviewOptions(guildConfig, overrides);
        }
        Map<String, Object> report = lifecycleService.buildAutomationPreview(guild, previewConfig, previewOptions);
        if (previewConfig != null) {
            report.put("source", "draft");
            report.put("usedOverrides", true);
        } else {
            report.put("source", "saved");
            report.put("usedOverrides", false);
        }
        return ApiResponse.success(report, route, req);
    }

    private LifecycleConfig buildAutomationPreviewConfig(Guild guild, JsonObject overrides) {
        LifecycleConfig base = lifecycleService.getConfig(guild);
        LifecycleConfig config = gson.fromJson(gson.toJson(base), LifecycleConfig.class);
        if (config == null) {
            config = new LifecycleConfig();
        }
        if (overrides == null) {
            return config;
        }
        if (overrides.has("approvedStageDefault") && !overrides.get("approvedStageDefault").isJsonNull()) {
            config.setApprovedStageDefault(overrides.get("approvedStageDefault").getAsString());
        }
        if (overrides.has("activityRoleDryRun")) {
            config.setActivityRoleDryRun(overrides.get("activityRoleDryRun").getAsBoolean());
        }
        if (overrides.has("activityMonitorLegacyRoleStrip")) {
            config.setActivityMonitorLegacyRoleStrip(overrides.get("activityMonitorLegacyRoleStrip").getAsBoolean());
        }
        if (overrides.has("activityMonitorDiscordIsolateOnCutoff")) {
            config.setActivityMonitorDiscordIsolateOnCutoff(overrides.get("activityMonitorDiscordIsolateOnCutoff").getAsBoolean());
        }
        if (overrides.has("minEngagementScoreForPromotion")) {
            config.setMinEngagementScoreForPromotion(
                    overrides.get("minEngagementScoreForPromotion").isJsonNull()
                            ? null
                            : overrides.get("minEngagementScoreForPromotion").getAsDouble()
            );
        }
        if (overrides.has("minRosterAttendancesForPromotion")) {
            config.setMinRosterAttendancesForPromotion(
                    overrides.get("minRosterAttendancesForPromotion").isJsonNull()
                            ? null
                            : overrides.get("minRosterAttendancesForPromotion").getAsInt()
            );
        }
        if (overrides.has("stageDefinitions")) {
            List<LifecycleConfig.StageDefinition> stageDefinitions = gson.fromJson(
                    overrides.get("stageDefinitions"),
                    new TypeToken<List<LifecycleConfig.StageDefinition>>() {}.getType()
            );
            List<LifecycleConfig.StageDefinition> merged = LifecycleStageSchema.mergeAndNormalizeStageDefinitions(stageDefinitions);
            LifecycleStageSchema.normalizeDisabledStagesAndEdges(merged);
            config.setStageDefinitions(merged);
        }
        if (overrides.has("memberJoinStageId")) {
            if (overrides.get("memberJoinStageId").isJsonNull()) {
                config.setMemberJoinStageId(null);
            } else {
                config.setMemberJoinStageId(overrides.get("memberJoinStageId").getAsString());
            }
        }
        if (overrides.has("stageRoleRules")) {
            Map<String, LifecycleConfig.LifecycleRoleRule> stageRoleRules = gson.fromJson(
                    overrides.get("stageRoleRules"),
                    new TypeToken<Map<String, LifecycleConfig.LifecycleRoleRule>>() {}.getType()
            );
            config.setStageRoleRules(stageRoleRules);
        }
        if (overrides.has("roleActions")) {
            Map<String, LifecycleConfig.RoleActionConfig> roleActions = gson.fromJson(
                    overrides.get("roleActions"),
                    new TypeToken<Map<String, LifecycleConfig.RoleActionConfig>>() {}.getType()
            );
            config.setRoleActions(roleActions);
        }
        if (overrides.has("lifecycleManagedRoleIds")) {
            Object managedTree = gson.fromJson(overrides.get("lifecycleManagedRoleIds"), Object.class);
            config.setLifecycleManagedRoleIds(LifecycleConfig.coerceStringIdList(managedTree));
        }
        if (overrides.has("stageManagedRoleIds")) {
            Map<String, List<String>> stageManaged = gson.fromJson(
                    overrides.get("stageManagedRoleIds"),
                    new TypeToken<Map<String, List<String>>>() {}.getType()
            );
            config.setStageManagedRoleIds(stageManaged);
        }
        if (overrides.has("applicationCategoryIds")) {
            Object categoryTree = gson.fromJson(overrides.get("applicationCategoryIds"), Object.class);
            config.setApplicationCategoryIds(LifecycleConfig.coerceStringIdList(categoryTree));
        }
        if (overrides.has("trackApplicationTargetByCategoryId")) {
            Map<String, String> trackApplicationTargetByCategoryId = gson.fromJson(
                    overrides.get("trackApplicationTargetByCategoryId"),
                    new TypeToken<Map<String, String>>() {}.getType()
            );
            config.setTrackApplicationTargetByCategoryId(trackApplicationTargetByCategoryId);
        }
        if (overrides.has("applicationFlowPolicyByCategoryId")) {
            Map<String, LifecycleConfig.ApplicationFlowPolicy> parsed = gson.fromJson(
                    overrides.get("applicationFlowPolicyByCategoryId"),
                    new TypeToken<Map<String, LifecycleConfig.ApplicationFlowPolicy>>() {}.getType()
            );
            config.setApplicationFlowPolicyByCategoryId(parsed);
        }
        if (overrides.has("applicationAutoCreateOnJoinCategoryId")) {
            if (overrides.get("applicationAutoCreateOnJoinCategoryId").isJsonNull()) {
                config.setApplicationAutoCreateOnJoinCategoryId(null);
            } else {
                config.setApplicationAutoCreateOnJoinCategoryId(overrides.get("applicationAutoCreateOnJoinCategoryId").getAsString());
            }
        }
        if (overrides.has("applicationTicketsEnabled")) {
            boolean enabled = overrides.get("applicationTicketsEnabled").getAsBoolean();
            if (!enabled) {
                config.setApplicationCategoryIds(List.of());
            }
        }
        Set<String> effectiveIds = LifecycleStageSchema.stageIdSet(config.getEffectiveStageDefinitions());
        LifecycleStageSchema.pruneMapsForStages(config, effectiveIds);
        config.setAutoPromoteProbationEnabled(false);
        return config;
    }

    private LifecycleService.AutomationPreviewOptions buildAutomationPreviewOptions(GuildConfig guildConfig, JsonObject overrides) {
        LifecycleService.AutomationPreviewOptions opts = new LifecycleService.AutomationPreviewOptions();
        if (overrides == null) {
            return opts;
        }
        if (overrides.has("enabled")) {
            opts.setActivityMonitorEnabled(overrides.get("enabled").getAsBoolean());
        } else {
            GuildFeature am = guildConfig.getFeature(GuildFeatureType.ACTIVITYMONITOR);
            opts.setActivityMonitorEnabled(am != null && am.isEnabled());
        }
        if (overrides.has("cutoff") && !overrides.get("cutoff").isJsonNull()) {
            opts.setCutoffDays(overrides.get("cutoff").getAsInt());
        }
        if (overrides.has("inactiveRoleId")) {
            opts.setInactiveRoleId(overrides.get("inactiveRoleId").isJsonNull() ? null : overrides.get("inactiveRoleId").getAsString());
        }
        if (overrides.has("ignoredRoleIds")) {
            Object ignoredTree = gson.fromJson(overrides.get("ignoredRoleIds"), Object.class);
            opts.setIgnoredRoleIds(new LinkedHashSet<>(LifecycleConfig.coerceStringIdList(ignoredTree)));
        }
        return opts;
    }

    private Map<String, Long> toStageCounts(Map<GuildLifecycleMember.LifecycleStage, Long> counts) {
        Map<String, Long> payload = new LinkedHashMap<>();
        for (GuildLifecycleMember.LifecycleStage stage : GuildLifecycleMember.LifecycleStage.values()) {
            payload.put(stage.getApiValue(), counts.getOrDefault(stage, 0L));
        }
        return payload;
    }

    private Map<String, Object> toCategoryMap(TicketCategory category) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", category.getSnowflakeID());
        data.put("name", category.getName());
        data.put("slug", category.getSlug());
        return data;
    }

    /** Snapshot of guild feature flags and lifecycle-related options for the dashboard (recomputed every GET from {@link GuildConfig}). */
    private Map<String, Object> toCoreConfig(GuildConfig guildConfig) {
        Map<String, Object> data = new LinkedHashMap<>();
        GuildFeature activityMonitor = guildConfig.getFeature(GuildFeatureType.ACTIVITYMONITOR);
        GuildFeature autorole = guildConfig.getFeature(GuildFeatureType.AUTOROLE);
        data.put("enabled", activityMonitor.isEnabled());
        data.put("cutoff", activityMonitor.getOption("cutoff").getValueAsInt());
        data.put("inactiveRoleId", activityMonitor.getOption("inactive_role").getValue());
        data.put("ignoredRoleIds", activityMonitor.getOption("ignored_roles").getValues());
        data.put("logChannelId", activityMonitor.getOption("log_channel").getValue());
        data.put("showHierarchyErrors", Boolean.parseBoolean(activityMonitor.getOption("showhierarchyerrors").getValue()));
        data.put("autoroleEnabled", autorole.isEnabled());
        data.put("autoJoinRoleId", autorole.getOption("role").getValue());
        data.put("analyticsEnabled", guildConfig.getFeature(GuildFeatureType.ANALYTICS).isEnabled());
        data.put("rostersEnabled", guildConfig.getFeature(GuildFeatureType.ROSTER).isEnabled());
        boolean compareEnabled = guildConfig.getFeature(GuildFeatureType.RSICOMPARE).isEnabled();
        data.put("compareEnabled", compareEnabled);
        boolean lifecycleIsSourceOfTruth = false;
        if (compareEnabled) {
            RsiCompareConfig rsiConfig = new RsiCompareConfigService().get(guildConfig.getSnowflakeID());
            lifecycleIsSourceOfTruth = rsiConfig != null && "lifecycle".equalsIgnoreCase(rsiConfig.getSourceOfTruthEffective());
        }
        data.put("lifecycleIsSourceOfTruth", lifecycleIsSourceOfTruth);
        LifecycleConfig lifecycleConfig = LifecycleConfig.fromGuildConfig(guildConfig);
        data.put("autoPromoteProbationEnabled", false);
        data.put("probationPromotionDays", lifecycleConfig.getProbationPromotionDays());
        data.put("activityRoleDryRun", lifecycleConfig.isActivityRoleDryRun());
        data.put("activityMonitorLegacyRoleStrip", lifecycleConfig.isActivityMonitorLegacyRoleStrip());
        data.put("activityMonitorDiscordIsolateOnCutoff", lifecycleConfig.isActivityMonitorDiscordIsolateOnCutoff());
        data.put("minEngagementScoreForPromotion", lifecycleConfig.getMinEngagementScoreForPromotion());
        data.put("minRosterAttendancesForPromotion", lifecycleConfig.getMinRosterAttendancesForPromotion());
        Guild guild = Bot.jda != null ? Bot.jda.getGuildById(guildConfig.getSnowflakeID()) : null;
        data.put("ticketsEnabled", guild != null && TicketService.isTicketsFeatureEnabled(guild));
        data.put("ccuListingsEnabled", guildConfig.getFeature(GuildFeatureType.CCU_LISTINGS).isEnabled());
        return data;
    }
}
