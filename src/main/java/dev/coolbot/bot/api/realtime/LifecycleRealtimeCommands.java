package dev.coolbot.bot.api.realtime;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.GuildLifecycleMember;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.lifecycle.LifecycleRoleOpException;
import dev.coolbot.bot.services.lifecycle.LifecycleService;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

import java.util.ArrayList;
import java.util.List;

public final class LifecycleRealtimeCommands {
    private static final LifecycleService lifecycleService = new LifecycleService();

    private LifecycleRealtimeCommands() {
    }

    private static JsonElement memberPayloadJson(Guild guild, Member target, GuildLifecycleMember lifecycle) {
        boolean notes = true;
        return toJson(lifecycleService.toApiMap(guild, target, lifecycle, null, notes));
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
        Context context = resolveContext(connection, requestId, action, effectivePayload);
        if (context == null) {
            return;
        }

        switch (action) {
            case "lifecycle.member.stage" -> handleStageAction(connection, requestId, action, effectivePayload, context);
            case "lifecycle.member.pause" -> handlePauseToggle(connection, requestId, action, effectivePayload, context);
            case "lifecycle.member.protect" -> handleProtectToggle(connection, requestId, action, effectivePayload, context);
            case "lifecycle.member.mark_active" -> handleMarkActive(connection, requestId, action, effectivePayload, context);
            default -> sendError(connection, requestId, action, "UNKNOWN_ACTION", "Unknown lifecycle action: " + action);
        }
    }

    private static void handleStageAction(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload,
            Context context
    ) {
        String stageAction = getString(payload, "action");
        if (stageAction == null || stageAction.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "action is required");
            return;
        }

        String reason = getString(payload, "reason");
        boolean closeLinkedTicket = getBoolean(payload, "closeLinkedTicket");
        String closeReason = getString(payload, "closeReason");
        String actorId = context.actor != null ? context.actor.getId() : "system";

        try {
            GuildLifecycleMember lifecycle;
            if ("transition".equalsIgnoreCase(stageAction.trim())) {
                String targetStageId = getString(payload, "targetStageId");
                boolean bypassGates = getBoolean(payload, "bypassGates");
                boolean recordReview = getBoolean(payload, "recordReview");
                List<String> replaceTracks = null;
                if (payload.has("approvedTrackStageIds") && payload.get("approvedTrackStageIds").isJsonArray()) {
                    replaceTracks = new ArrayList<>();
                    JsonArray arr = payload.getAsJsonArray("approvedTrackStageIds");
                    for (JsonElement el : arr) {
                        if (el != null && !el.isJsonNull() && el.isJsonPrimitive()) {
                            replaceTracks.add(el.getAsString());
                        }
                    }
                }
                lifecycle = lifecycleService.applyStageTransition(
                        context.guild,
                        context.target,
                        targetStageId,
                        actorId,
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
                        context.guild,
                        context.target,
                        stageAction,
                        actorId,
                        reason,
                        closeLinkedTicket,
                        closeReason
                );
            }

            JsonObject data = new JsonObject();
            data.add("member", memberPayloadJson(context.guild, context.target, lifecycle));
            RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
        } catch (IllegalArgumentException e) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", e.getMessage());
        } catch (LifecycleRoleOpException e) {
            sendError(connection, requestId, action, "LIFECYCLE_ROLE_OP_FAILED", e.getMessage());
        }
    }

    private static void handlePauseToggle(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload,
            Context context
    ) {
        boolean enabled = getBoolean(payload, "enabled");
        String reason = getString(payload, "reason");
        String actorId = context.actor != null ? context.actor.getId() : "system";
        GuildLifecycleMember lifecycle = lifecycleService.setAutomationPaused(
                context.guild,
                context.target,
                enabled,
                actorId,
                reason
        );
        JsonObject data = new JsonObject();
        data.add("member", memberPayloadJson(context.guild, context.target, lifecycle));
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleProtectToggle(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload,
            Context context
    ) {
        boolean enabled = getBoolean(payload, "enabled");
        String reason = getString(payload, "reason");
        String actorId = context.actor != null ? context.actor.getId() : "system";
        GuildLifecycleMember lifecycle = lifecycleService.setProtectedFromInactivity(
                context.guild,
                context.target,
                enabled,
                actorId,
                reason
        );
        JsonObject data = new JsonObject();
        data.add("member", memberPayloadJson(context.guild, context.target, lifecycle));
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleMarkActive(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload,
            Context context
    ) {
        if (context.target.getUser().isBot()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Member not found");
            return;
        }
        String reason = getString(payload, "reason");
        String actorId = context.actor != null ? context.actor.getId() : "system";
        try {
            GuildLifecycleMember lifecycle = lifecycleService.recordStaffMarkedActive(
                    context.guild,
                    context.target,
                    actorId,
                    reason
            );
            JsonObject data = new JsonObject();
            data.add("member", memberPayloadJson(context.guild, context.target, lifecycle));
            RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
        } catch (IllegalArgumentException e) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", e.getMessage());
        }
    }

    private static Context resolveContext(
            RealtimeSocketHub.ClientConnection connection,
            String requestId,
            String action,
            JsonObject payload
    ) {
        String guildId = getString(payload, "guildId");
        if (guildId == null || guildId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId is required");
            return null;
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return null;
        }

        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
        if (guildConfig == null || !guildConfig.getFeature(GuildFeatureType.ACTIVITYMONITOR).isEnabled()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Lifecycle is not enabled for this guild");
            return null;
        }

        Member actor = guild.getMemberById(connection.getUserId());
        if (actor == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return null;
        }
        if (!actor.hasPermission(Permission.MANAGE_SERVER)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions");
            return null;
        }

        String userId = getString(payload, "userId");
        if (userId == null || userId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "userId is required");
            return null;
        }

        Member target = guild.getMemberById(userId);
        if (target == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Member not found");
            return null;
        }

        return new Context(guild, actor, target);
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

    private static boolean getBoolean(JsonObject payload, String key) {
        if (payload == null || key == null || !payload.has(key) || payload.get(key).isJsonNull()) {
            return false;
        }
        try {
            return payload.get(key).getAsBoolean();
        } catch (Exception ignored) {
            return false;
        }
    }

    private static JsonElement toJson(Object value) {
        return com.google.gson.JsonParser.parseString(dev.coolbot.bot.utils.GsonUtils.toJson(value));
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

    private static final class Context {
        private final Guild guild;
        private final Member actor;
        private final Member target;

        private Context(Guild guild, Member actor, Member target) {
            this.guild = guild;
            this.actor = actor;
            this.target = target;
        }
    }
}
