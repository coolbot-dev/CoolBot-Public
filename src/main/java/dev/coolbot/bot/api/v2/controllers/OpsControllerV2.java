package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.ops.OpsService;
import dev.coolbot.bot.api.realtime.OpsRealtimePublisher;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.Map;
import java.util.Optional;

public class OpsControllerV2 {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();

    public OpsControllerV2() {
        Spark.get(path("/guilds/:guildid/ops/context"), this::handleGetOpsContext);
        Spark.post(path("/guilds/:guildid/ops/rosters/start"), this::handleStartRoster);
        Spark.post(path("/guilds/:guildid/ops/rosters/end"), this::handleEndRoster);
        Spark.post(path("/guilds/:guildid/ops/voice/lock"), this::handleVoiceLock);
        Spark.post(path("/guilds/:guildid/ops/voice/unlock"), this::handleVoiceUnlock);
        Spark.post(path("/guilds/:guildid/ops/voice/limit"), this::handleVoiceLimit);
        Spark.post(path("/guilds/:guildid/ops/voice/permit"), this::handleVoicePermit);
        Spark.post(path("/guilds/:guildid/ops/voice/reject"), this::handleVoiceReject);
        Spark.post(path("/guilds/:guildid/ops/announce"), this::handleAnnouncement);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    private Object handleGetOpsContext(Request req, Response res) {
        OpsRequestContext context = resolveOpsContext(req, "/guilds/:guildid/ops/context");
        if (context.errorResponse != null) {
            return context.errorResponse;
        }

        if (!requireOpsPlan(context, req, "/guilds/:guildid/ops/context", false)) {
            return ApiResponse.error("PLAN_UPGRADE_REQUIRED", "Ops Console requires Pro.", "planTier", "/guilds/:guildid/ops/context", req);
        }

        try {
            Map<String, Object> payload = OpsService.buildContextPayload(context.guild);
            return ApiResponse.success(payload, "/guilds/:guildid/ops/context", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to load ops context: " + e.getMessage(), null, "/guilds/:guildid/ops/context", req);
        }
    }

    private Object handleStartRoster(Request req, Response res) {
        OpsRequestContext context = resolveOpsContext(req, "/guilds/:guildid/ops/rosters/start");
        if (context.errorResponse != null) {
            return context.errorResponse;
        }
        if (!requireOpsPlan(context, req, "/guilds/:guildid/ops/rosters/start", true)) {
            return ApiResponse.error("PLAN_UPGRADE_REQUIRED", "Ops Console requires Pro.", "planTier", "/guilds/:guildid/ops/rosters/start", req);
        }

        try {
            Map<String, Object> body = gson.fromJson(req.body(), Map.class);
            String rosterId = asString(body.get("rosterId"));
            String categoryId = asString(body.get("categoryId"));
            String pttMode = asString(body.get("pttMode"));

            ParamValidationResult rosterCheck = ParamValidator.requireRosterId(rosterId, "Roster ID");
            if (!rosterCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", rosterCheck.getError(), "rosterId", "/guilds/:guildid/ops/rosters/start", req);
            }
            ParamValidationResult categoryCheck = ParamValidator.requireSnowflake(categoryId, "Category ID");
            if (!categoryCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", categoryCheck.getError(), "categoryId", "/guilds/:guildid/ops/rosters/start", req);
            }

            if (pttMode == null || pttMode.isBlank()) {
                pttMode = "use_group_config";
            }

            Optional<String> out = OpsService.startRoster(context.guild, rosterId, categoryId, pttMode);
            return mapOpsServiceResult(out, "/guilds/:guildid/ops/rosters/start", req, context.guild.getId());
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to start roster: " + e.getMessage(), null, "/guilds/:guildid/ops/rosters/start", req);
        }
    }

    private Object handleEndRoster(Request req, Response res) {
        OpsRequestContext context = resolveOpsContext(req, "/guilds/:guildid/ops/rosters/end");
        if (context.errorResponse != null) {
            return context.errorResponse;
        }
        if (!requireOpsPlan(context, req, "/guilds/:guildid/ops/rosters/end", true)) {
            return ApiResponse.error("PLAN_UPGRADE_REQUIRED", "Ops Console requires Pro.", "planTier", "/guilds/:guildid/ops/rosters/end", req);
        }

        try {
            Map<String, Object> body = gson.fromJson(req.body(), Map.class);
            String rosterId = asString(body.get("rosterId"));
            String moveToVoiceChannelId = asString(body.get("moveToVoiceChannelId"));

            ParamValidationResult rosterCheck = ParamValidator.requireRosterId(rosterId, "Roster ID");
            if (!rosterCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", rosterCheck.getError(), "rosterId", "/guilds/:guildid/ops/rosters/end", req);
            }
            ParamValidationResult moveToCheck = ParamValidator.requireSnowflake(moveToVoiceChannelId, "Move-to Voice Channel ID");
            if (!moveToCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", moveToCheck.getError(), "moveToVoiceChannelId", "/guilds/:guildid/ops/rosters/end", req);
            }

            Optional<String> out = OpsService.endRoster(context.guild, rosterId, moveToVoiceChannelId);
            return mapOpsServiceResult(out, "/guilds/:guildid/ops/rosters/end", req, context.guild.getId());
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to end roster: " + e.getMessage(), null, "/guilds/:guildid/ops/rosters/end", req);
        }
    }

    private Object handleVoiceLock(Request req, Response res) {
        return handleVoiceAction(req, "lock");
    }

    private Object handleVoiceUnlock(Request req, Response res) {
        return handleVoiceAction(req, "unlock");
    }

    private Object handleVoiceLimit(Request req, Response res) {
        return handleVoiceAction(req, "limit");
    }

    private Object handleVoicePermit(Request req, Response res) {
        return handleVoiceAction(req, "permit");
    }

    private Object handleVoiceReject(Request req, Response res) {
        return handleVoiceAction(req, "reject");
    }

    private Object handleAnnouncement(Request req, Response res) {
        String endpoint = "/guilds/:guildid/ops/announce";
        OpsRequestContext context = resolveOpsContext(req, endpoint);
        if (context.errorResponse != null) {
            return context.errorResponse;
        }
        if (!requireOpsPlan(context, req, endpoint, true)) {
            return ApiResponse.error("PLAN_UPGRADE_REQUIRED", "Ops Console requires Pro.", "planTier", endpoint, req);
        }

        try {
            Map<String, Object> body = gson.fromJson(req.body(), Map.class);
            String channelId = asString(body.get("channelId"));
            String title = asString(body.get("title"));
            String content = asString(body.get("content"));
            String mentionRoleId = asString(body.get("mentionRoleId"));
            String presetKey = asString(body.get("presetKey"));
            Boolean asEmbed = asBoolean(body.get("asEmbed"));

            ParamValidationResult channelCheck = ParamValidator.requireSnowflake(channelId, "Channel ID");
            if (!channelCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", channelCheck.getError(), "channelId", endpoint, req);
            }
            if ((content == null || content.isBlank()) && (title == null || title.isBlank())) {
                return ApiResponse.error("VALIDATION_ERROR", "Announcement title or content is required", "content", endpoint, req);
            }

            Optional<String> out = OpsService.announce(context.guild, channelId, title, content, mentionRoleId, presetKey, asEmbed);
            return mapOpsServiceResult(out, endpoint, req, null);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to send announcement: " + e.getMessage(), null, endpoint, req);
        }
    }

    private Object handleVoiceAction(Request req, String action) {
        String endpoint = "/guilds/:guildid/ops/voice/" + action;
        OpsRequestContext context = resolveOpsContext(req, endpoint);
        if (context.errorResponse != null) {
            return context.errorResponse;
        }
        if (!requireOpsPlan(context, req, endpoint, true)) {
            return ApiResponse.error("PLAN_UPGRADE_REQUIRED", "Ops Console requires Pro.", "planTier", endpoint, req);
        }

        try {
            Map<String, Object> body = gson.fromJson(req.body(), Map.class);
            String channelId = asString(body.get("channelId"));
            ParamValidationResult channelCheck = ParamValidator.requireSnowflake(channelId, "Channel ID");
            if (!channelCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", channelCheck.getError(), "channelId", endpoint, req);
            }

            String userId = asString(body.get("userId"));
            Integer limit = asInt(body.get("limit"));
            String rosterId = asString(body.get("rosterId"));
            Optional<String> out = OpsService.voiceAction(context.guild, rosterId, action, channelId, userId, limit);
            return mapOpsServiceResult(out, endpoint, req, context.guild.getId());
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to execute voice action: " + e.getMessage(), null, endpoint, req);
        }
    }

    private Object mapOpsServiceResult(Optional<String> result, String endpoint, Request req, String guildIdForRefresh) {
        if (result.isEmpty()) {
            return ApiResponse.error("INTERNAL_ERROR", "Empty result", null, endpoint, req);
        }
        String raw = result.get();
        if (raw.startsWith("OK:")) {
            if (guildIdForRefresh != null) {
                OpsRealtimePublisher.scheduleContextRefresh(guildIdForRefresh);
            }
            return ApiResponse.success(Map.of("ok", true, "message", raw.substring(3)), endpoint, req);
        }
        int colon = raw.indexOf(':');
        String code = colon > 0 ? raw.substring(0, colon) : "ERROR";
        String msg = colon >= 0 && colon < raw.length() - 1 ? raw.substring(colon + 1) : raw;
        return ApiResponse.error(code, msg, null, endpoint, req);
    }

    private OpsRequestContext resolveOpsContext(Request req, String endpoint) {
        String guildId = req.params(":guildid");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return OpsRequestContext.error(ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", endpoint, req));
        }

        String userIdRaw = JwtUtils.extractUserId(req);
        String userId = ParamValidator.convertUserID(userIdRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(userId, "User ID");
        if (!userCheck.isOk()) {
            return OpsRequestContext.error(ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", endpoint, req));
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return OpsRequestContext.error(ApiResponse.error("NOT_FOUND", "Unable to find guild (" + guildId + ")", "guildid", endpoint, req));
        }

        Member member = guild.getMemberById(userId);
        if (member == null) {
            return OpsRequestContext.error(ApiResponse.error("FORBIDDEN", "User cannot be found or does not have access", "user", endpoint, req));
        }

        if (!Authz.canManageServer(member)) {
            return OpsRequestContext.error(ApiResponse.error("FORBIDDEN", "Manage Server permission is required", "user", endpoint, req));
        }

        return new OpsRequestContext(guild, member, null);
    }

    private boolean requireOpsPlan(OpsRequestContext context, Request req, String endpoint, boolean enforce) {
        return true;
    }

    private String asString(Object value) {
        if (value == null) {
            return null;
        }
        String stringValue = value.toString().trim();
        return stringValue.isEmpty() ? null : stringValue;
    }

    private Integer asInt(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    private Boolean asBoolean(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text) {
            return Boolean.parseBoolean(text.trim());
        }
        return null;
    }

    private static class OpsRequestContext {
        private final Guild guild;
        private final Member member;
        private final Object errorResponse;

        private OpsRequestContext(Guild guild, Member member, Object errorResponse) {
            this.guild = guild;
            this.member = member;
            this.errorResponse = errorResponse;
        }

        private static OpsRequestContext error(Object errorResponse) {
            return new OpsRequestContext(null, null, errorResponse);
        }
    }
}