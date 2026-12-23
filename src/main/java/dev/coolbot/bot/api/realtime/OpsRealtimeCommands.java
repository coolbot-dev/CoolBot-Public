package dev.coolbot.bot.api.realtime;

import com.google.gson.JsonObject;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.ops.OpsService;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

import java.util.Map;
import java.util.Optional;

public final class OpsRealtimeCommands {

    private OpsRealtimeCommands() {
    }

    public static void handle(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        if (connection == null || !connection.isAuthenticated()) {
            sendError(connection, requestId, action, "NOT_AUTHENTICATED", "Send auth first");
            return;
        }
        if (action == null || action.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "action is required");
            return;
        }

        JsonObject effectivePayload = payload != null ? payload : new JsonObject();
        try {
            switch (action) {
                case "ops.context.get" -> handleContextGet(connection, requestId, action, effectivePayload);
                case "ops.rosters.start" -> handleStart(connection, requestId, action, effectivePayload);
                case "ops.rosters.end" -> handleEnd(connection, requestId, action, effectivePayload);
                case "ops.voice.action" -> handleVoiceAction(connection, requestId, action, effectivePayload);
                case "ops.voice.ptt" -> handleVoicePtt(connection, requestId, action, effectivePayload);
                case "ops.announce" -> handleAnnounce(connection, requestId, action, effectivePayload);
                case "ops.rosters.publish" -> handlePublish(connection, requestId, action, effectivePayload);
                default -> sendError(connection, requestId, action, "UNKNOWN_ACTION", "Unknown ops action: " + action);
            }
        } catch (Exception ex) {
            dev.coolbot.bot.utils.Log.error("[WS] ops command failed: " + action, ex);
            sendError(connection, requestId, action, "INTERNAL_ERROR", "Ops request failed");
        }
    }

    private static void handleContextGet(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload
    ) {
        Guild guild = resolveGuild(connection, requestId, action, payload, false);
        if (guild == null) {
            return;
        }
        Map<String, Object> context = OpsService.buildContextPayload(guild);
        JsonObject data = new JsonObject();
        data.add("context", com.google.gson.JsonParser.parseString(dev.coolbot.bot.utils.GsonUtils.toJson(context)));
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleStart(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload
    ) {
        GuildCtx ctx = resolveGuildCtx(connection, requestId, action, payload, true);
        if (ctx == null) {
            return;
        }
        String rosterId = getString(payload, "rosterId");
        String categoryId = getString(payload, "categoryId");
        String pttMode = getString(payload, "pttMode");
        if (pttMode == null) {
            pttMode = "use_group_config";
        }
        ParamValidationResult r = ParamValidator.requireRosterId(rosterId, "Roster ID");
        if (!r.isOk()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", r.getError());
            return;
        }
        ParamValidationResult cat = ParamValidator.requireSnowflake(categoryId, "Category ID");
        if (!cat.isOk()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", cat.getError());
            return;
        }
        String err = requireRosterVoiceState(ctx.guild(), rosterId);
        if (err != null) {
            sendError(connection, requestId, action, err.startsWith("VALIDATION") ? "VALIDATION_ERROR" : "FORBIDDEN", err);
            return;
        }
        Optional<String> out = OpsService.startRoster(ctx.guild(), rosterId, categoryId, pttMode);
        if (applyServiceResult(connection, requestId, action, out)) {
            OpsRealtimePublisher.scheduleContextRefresh(ctx.guild().getId());
        }
    }

    private static void handleEnd(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload
    ) {
        GuildCtx ctx = resolveGuildCtx(connection, requestId, action, payload, true);
        if (ctx == null) {
            return;
        }
        String rosterId = getString(payload, "rosterId");
        String moveToVoiceChannelId = getString(payload, "moveToVoiceChannelId");
        ParamValidationResult mv = ParamValidator.requireSnowflake(moveToVoiceChannelId, "Move-to Voice Channel ID");
        if (!mv.isOk()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", mv.getError());
            return;
        }
        String err = requireRosterVoiceState(ctx.guild(), rosterId);
        if (err != null) {
            sendError(connection, requestId, action, err.startsWith("VALIDATION") ? "VALIDATION_ERROR" : "FORBIDDEN", err);
            return;
        }
        Optional<String> out = OpsService.endRoster(ctx.guild(), rosterId, moveToVoiceChannelId);
        if (applyServiceResult(connection, requestId, action, out)) {
            OpsRealtimePublisher.scheduleContextRefresh(ctx.guild().getId());
        }
    }

    private static void handleVoiceAction(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload
    ) {
        GuildCtx ctx = resolveGuildCtx(connection, requestId, action, payload, true);
        if (ctx == null) {
            return;
        }
        String rosterId = getString(payload, "rosterId");
        String voiceAction = getString(payload, "voiceAction");
        if (voiceAction == null) {
            voiceAction = getString(payload, "action");
        }
        String channelId = getString(payload, "channelId");
        String userId = getString(payload, "userId");
        Integer limit = getInt(payload, "limit");

        String err = requireRosterVoiceState(ctx.guild(), rosterId);
        if (err != null) {
            sendError(connection, requestId, action, err.startsWith("VALIDATION") ? "VALIDATION_ERROR" : "FORBIDDEN", err);
            return;
        }
        ParamValidationResult ch = ParamValidator.requireSnowflake(channelId, "Channel ID");
        if (!ch.isOk()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", ch.getError());
            return;
        }
        if (voiceAction == null || voiceAction.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "voiceAction is required");
            return;
        }
        Optional<String> out = OpsService.voiceAction(ctx.guild(), rosterId, voiceAction, channelId, userId, limit);
        if (applyServiceResult(connection, requestId, action, out)) {
            OpsRealtimePublisher.scheduleContextRefresh(ctx.guild().getId());
        }
    }

    private static void handleVoicePtt(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload
    ) {
        GuildCtx ctx = resolveGuildCtx(connection, requestId, action, payload, true);
        if (ctx == null) {
            return;
        }
        String rosterId = getString(payload, "rosterId");
        String channelId = getString(payload, "channelId");
        boolean pttRequired = payload.has("pttRequired") && !payload.get("pttRequired").isJsonNull() && payload.get("pttRequired").getAsBoolean();

        ParamValidationResult ch = ParamValidator.requireSnowflake(channelId, "Channel ID");
        if (!ch.isOk()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", ch.getError());
            return;
        }
        String err = requireRosterVoiceState(ctx.guild(), rosterId);
        if (err != null) {
            sendError(connection, requestId, action, err.startsWith("VALIDATION") ? "VALIDATION_ERROR" : "FORBIDDEN", err);
            return;
        }
        Optional<String> out = OpsService.voicePtt(ctx.guild(), rosterId, channelId, pttRequired);
        if (applyServiceResult(connection, requestId, action, out)) {
            OpsRealtimePublisher.scheduleContextRefresh(ctx.guild().getId());
        }
    }

    private static void handleAnnounce(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload
    ) {
        GuildCtx ctx = resolveGuildCtx(connection, requestId, action, payload, true);
        if (ctx == null) {
            return;
        }
        String channelId = getString(payload, "channelId");
        String title = getString(payload, "title");
        String content = getString(payload, "content");
        String mentionRoleId = getString(payload, "mentionRoleId");
        String presetKey = getString(payload, "presetKey");
        Boolean asEmbed = null;
        if (payload.has("asEmbed") && !payload.get("asEmbed").isJsonNull()) {
            asEmbed = payload.get("asEmbed").getAsBoolean();
        }
        ParamValidationResult ch = ParamValidator.requireSnowflake(channelId, "Channel ID");
        if (!ch.isOk()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", ch.getError());
            return;
        }
        if ((content == null || content.isBlank()) && (title == null || title.isBlank())) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "Announcement title or content is required");
            return;
        }
        Optional<String> out = OpsService.announce(ctx.guild(), channelId, title, content, mentionRoleId, presetKey, asEmbed);
        applyServiceResult(connection, requestId, action, out);
    }

    private static void handlePublish(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload
    ) {
        GuildCtx ctx = resolveGuildCtx(connection, requestId, action, payload, true);
        if (ctx == null) {
            return;
        }
        String rosterId = getString(payload, "rosterId");
        String err = requireDraftNonTemplateRoster(ctx.guild(), rosterId);
        if (err != null) {
            sendError(connection, requestId, action, err.startsWith("VALIDATION") ? "VALIDATION_ERROR" : "FORBIDDEN", err);
            return;
        }
        if (ctx.member() == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "Publishing requires a guild member session");
            return;
        }
        Optional<String> out = OpsService.publishRoster(ctx.member(), rosterId);
        if (applyServiceResult(connection, requestId, action, out)) {
            OpsRealtimePublisher.scheduleContextRefresh(ctx.guild().getId());
        }
    }

    /**
     * @return null if OK, else error message for client
     */
    private static String requireRosterVoiceState(Guild guild, String rosterId) {
        ParamValidationResult r = ParamValidator.requireRosterId(rosterId, "Roster ID");
        if (!r.isOk()) {
            return "VALIDATION_ERROR:" + r.getError();
        }
        Optional<Roster> opt = DBUtils.findRosterByID(rosterId);
        if (opt.isEmpty()) {
            return "VALIDATION_ERROR:Roster not found";
        }
        Roster roster = opt.get();
        if (!guild.getId().equals(roster.getGuildID())) {
            return "VALIDATION_ERROR:Roster does not belong to guild";
        }
        if (roster.isTemplate()) {
            return "VALIDATION_ERROR:Template rosters cannot be used in the Ops Console";
        }
        if (roster.isDraft()) {
            return "VALIDATION_ERROR:Only linked (published) rosters can run voice ops actions";
        }
        return null;
    }

    private static String requireDraftNonTemplateRoster(Guild guild, String rosterId) {
        ParamValidationResult r = ParamValidator.requireRosterId(rosterId, "Roster ID");
        if (!r.isOk()) {
            return "VALIDATION_ERROR:" + r.getError();
        }
        Optional<Roster> opt = DBUtils.findRosterByID(rosterId);
        if (opt.isEmpty()) {
            return "Roster not found";
        }
        Roster roster = opt.get();
        if (!guild.getId().equals(roster.getGuildID())) {
            return "VALIDATION_ERROR:Roster does not belong to guild";
        }
        if (roster.isTemplate()) {
            return "VALIDATION_ERROR:Template rosters cannot be used in the Ops Console";
        }
        if (!roster.isDraft()) {
            return "VALIDATION_ERROR:Selected roster is already linked/published";
        }
        return null;
    }

    private record GuildCtx(Guild guild, Member member) {
    }

    /** Read-only ops context: owner-user may be outside the guild. */
    private static Guild resolveGuild(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload,
            boolean enforcePro
    ) {
        GuildCtx ctx = resolveGuildCtx(connection, requestId, action, payload, enforcePro, false);
        return ctx == null ? null : ctx.guild();
    }

    private static GuildCtx resolveGuildCtx(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload,
            boolean enforcePro
    ) {
        return resolveGuildCtx(connection, requestId, action, payload, enforcePro, true);
    }

    private static GuildCtx resolveGuildCtx(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload,
            boolean enforcePro,
            boolean requireMember
    ) {
        String guildId = getString(payload, "guildId");
        ParamValidationResult g = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!g.isOk()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", g.getError());
            return null;
        }
        if (Bot.jda == null) {
            sendError(connection, requestId, action, "INTERNAL_ERROR", "Bot not ready");
            return null;
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return null;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (requireMember && member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return null;
        }
        if (member == null || !member.hasPermission(Permission.MANAGE_SERVER)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Manage Server permission is required");
            return null;
        }
        if (!OpsService.canAccessOpsPlan(guild, enforcePro)) {
            sendError(connection, requestId, action, "PLAN_UPGRADE_REQUIRED", "Ops Console requires Pro.");
            return null;
        }
        return new GuildCtx(guild, member);
    }

    /**
     * @return true if success (and optional refresh already scheduled by caller)
     */
    private static boolean applyServiceResult(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            Optional<String> result
    ) {
        if (result.isEmpty()) {
            sendError(connection, requestId, action, "INTERNAL_ERROR", "Empty result");
            return false;
        }
        String raw = result.get();
        if (raw.startsWith("OK:")) {
            JsonObject data = new JsonObject();
            data.addProperty("ok", true);
            data.addProperty("message", raw.substring(3));
            RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
            return true;
        }
        int colon = raw.indexOf(':');
        String code = colon > 0 ? raw.substring(0, colon) : "ERROR";
        String msg = colon > 0 && colon < raw.length() - 1 ? raw.substring(colon + 1) : raw;
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", msg);
        RealtimeSocketHub.sendResponse(connection, requestId, action, false, new JsonObject(), error);
        return false;
    }

    private static String getString(JsonObject payload, String key) {
        if (payload == null || key == null || !payload.has(key) || payload.get(key).isJsonNull()) {
            return null;
        }
        try {
            return payload.get(key).getAsString();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Integer getInt(JsonObject payload, String key) {
        if (payload == null || key == null || !payload.has(key) || payload.get(key).isJsonNull()) {
            return null;
        }
        try {
            return payload.get(key).getAsInt();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void sendError(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            String code,
            String message
    ) {
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message);
        RealtimeSocketHub.sendResponse(connection, requestId, action, false, new JsonObject(), error);
    }
}
