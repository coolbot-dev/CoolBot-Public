package dev.coolbot.bot.api.realtime;

import com.google.gson.JsonObject;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.RsiCompareConfig;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.GuildAuditService;
import dev.coolbot.bot.services.rsi.RsiCompareConfigService;
import dev.coolbot.bot.services.rsi.RsiMember;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.exceptions.HierarchyException;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;
import net.dv8tion.jda.api.entities.Role;

import java.util.List;
import java.util.Map;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Handles WebSocket requests for RSI Compare (e.g. member kick from Discord).
 * Enforces Discord role hierarchy: actor must not have a lower role than the target.
 */
public final class RsiCompareRealtimeCommands {
    private static final int DISCORD_AUDIT_REASON_MAX_LENGTH = 512;
    private static final RsiCompareConfigService CONFIG_SERVICE = new RsiCompareConfigService();
    private static final String ACTION_MEMBER_KICK = "rsi_compare.member.kick";
    private static final String DEFAULT_AUDIT_REASON = "Kicked via RSI Compare (dashboard)";

    private RsiCompareRealtimeCommands() {}

    public static void handle(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        if (connection == null || !connection.isAuthenticated()) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "NOT_AUTHENTICATED", "Send auth first");
            return;
        }
        if (ACTION_MEMBER_KICK.equals(action)) {
            handleMemberKick(connection, requestId, action, payload != null ? payload : new JsonObject());
            return;
        }
        RealtimeCommandSupport.sendError(connection, requestId, action, "UNKNOWN_ACTION", "Unknown RSI Compare action: " + action);
    }

    private static String getString(JsonObject payload, String key) {
        if (payload == null || !payload.has(key) || !payload.get(key).isJsonPrimitive()) return null;
        String v = payload.get(key).getAsString();
        return v != null && !v.isBlank() ? v : null;
    }

    private static int getHighestRolePosition(Member member) {
        if (member == null || member.getRoles().isEmpty()) return 0;
        return member.getRoles().stream().mapToInt(Role::getPosition).max().orElse(0);
    }

    /**
     * True if actor can manage target (set roles / kick). Actor's highest role must be >= target's.
     */
    private static boolean actorCanManageTarget(Guild guild, String actorUserId, Member targetMember) {
        if (targetMember == null) return true;
        if (actorUserId == null || actorUserId.isBlank()) return false;
        if (actorUserId.equals(targetMember.getId())) return true;
        Member actor = guild.getMemberById(actorUserId);
        if (actor == null) return false;
        return getHighestRolePosition(actor) >= getHighestRolePosition(targetMember);
    }

    private static boolean hasRsiCompareManagePermission(Guild guild, Member member) {
        if (member == null) return false;
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        if (guildConfig == null) return false;
        GuildFeature feature = guildConfig.getFeature(GuildFeatureType.RSICOMPARE);
        if (!feature.isEnabled()) return false;
        return member.hasPermission(Permission.MANAGE_SERVER);
    }

    private static void handleMemberKick(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        String discordUserId = getString(payload, "discordUserId");
        if (guildId == null || discordUserId == null) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId and discordUserId are required");
            return;
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }

        Member actor = guild.getMemberById(connection.getUserId());
        if (actor == null) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "FORBIDDEN", "You are not a member of this guild");
            return;
        }

        if (!hasRsiCompareManagePermission(guild, actor)) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "FORBIDDEN", "You do not have permission to kick members in RSI Compare");
            return;
        }

        Member targetMember = guild.getMemberById(discordUserId);
        if (targetMember == null) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "NOT_FOUND", "Member not found in guild (may have already left)");
            return;
        }

        if (!actorCanManageTarget(guild, connection.getUserId(), targetMember)) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "FORBIDDEN", "You cannot kick a member with a higher role than yours (Discord role hierarchy)");
            return;
        }

        String reason = getString(payload, "reason");
        String auditReason = reason != null ? reason : DEFAULT_AUDIT_REASON;

        boolean removedFromRsiRoster = false;
        boolean alreadyMissingFromRsiRoster = true;
        String rsiMemberId = getString(payload, "rsiMemberId");
        RsiCompareConfigService configService = new RsiCompareConfigService();
        RsiCompareConfig config = configService.get(guildId);
        if (config != null && rsiMemberId != null && !rsiMemberId.isBlank()) {
            List<RsiMember> roster = config.getStoredRoster();
            if (roster != null) {
                alreadyMissingFromRsiRoster = !roster.removeIf(m -> rsiMemberId.equals(m.getMemberId()));
                if (!alreadyMissingFromRsiRoster) {
                    removedFromRsiRoster = true;
                    config.setStoredRoster(roster);
                    config.setStoredRosterAt(System.currentTimeMillis());
                    config.updateSelf();
                    configService.updateCache(guildId, config);
                }
            }
        }

        final boolean removedFromRsiRosterFinal = removedFromRsiRoster;
        final boolean alreadyMissingFromRsiRosterFinal = alreadyMissingFromRsiRoster;
        try {
            guild.kick(targetMember.getUser()).reason(auditReason).queue(
                    success -> {
                        Map<String, Object> data = new java.util.LinkedHashMap<>();
                        data.put("guildId", guildId);
                        data.put("discordUserId", discordUserId);
                        data.put("rsiMemberId", rsiMemberId != null ? rsiMemberId : "");
                        data.put("kicked", true);
                        data.put("removedFromRsiRoster", removedFromRsiRosterFinal);
                        data.put("alreadyMissingFromRsiRoster", alreadyMissingFromRsiRosterFinal);
                        data.put("discordAuditReason", auditReason);
                        RealtimeCommandSupport.sendSuccess(connection, requestId, action, data);
                    },
                    failure -> {
                        Log.warn("RSI Compare WS kick failed: " + failure.getMessage());
                        RealtimeCommandSupport.sendError(connection, requestId, action, "APPLY_FAILED",
                                "Kick could not be applied: " + (failure.getMessage() != null ? failure.getMessage() : "Discord permission or hierarchy"));
                    }
            );
        } catch (Exception e) {
            Log.warn("RSI Compare WS kick error: " + e.getMessage());
            RealtimeCommandSupport.sendError(connection, requestId, action, "INTERNAL_ERROR", "Kick failed: " + e.getMessage());
        }
    }
}
