package dev.coolbot.bot.api.realtime;
import dev.coolbot.bot.services.DefaultFeatureLimits;
import dev.coolbot.bot.api.realtime.RealtimeEventSchema;
import dev.coolbot.bot.api.realtime.RealtimeSocketHub;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterChangelogUtils;
import dev.coolbot.bot.db.dbutils.RosterFeedbackUtils;
import dev.coolbot.bot.db.dbutils.RosterUtils;
import dev.coolbot.bot.db.dbutils.RosterVoteConfigUtils;
import dev.coolbot.bot.db.dbutils.RosterVoteSlotUtils;
import dev.coolbot.bot.db.dbutils.RosterVoteUtils;
import dev.coolbot.bot.db.dbutils.RecurringRosterUtils;
import dev.coolbot.bot.db.objects.RosterChangelog;
import dev.coolbot.bot.db.objects.RosterVote;
import dev.coolbot.bot.db.objects.RosterVoteConfig;
import dev.coolbot.bot.db.objects.RosterVoteSlot;
import dev.coolbot.bot.db.objects.RosterFeedback;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.services.RosterVoteService;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.MessageUtil;
import dev.coolbot.bot.utils.RosterDiscordMessageSync;
import dev.coolbot.bot.utils.RosterRoleLimits;
import dev.coolbot.bot.utils.RosterUtil;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class RosterRealtimeCommands {

    private RosterRealtimeCommands() {}

    /**
     * Utility: Extract roster from payload, with error handling (active rosters only).
     */
    private static Roster requireRoster(JsonObject payload, RealtimeSocketHub.ClientConnection connection, String requestId, String action) {
        String rosterId = getString(payload, RealtimeEventSchema.PayloadKey.ROSTER_ID);
        if (rosterId == null) {
            sendError(connection, requestId, action, "MISSING_ROSTER_ID", "Missing rosterId");
            return null;
        }
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        if (rosterOpt.isEmpty()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Roster not found");
            return null;
        }
        return rosterOpt.get();
    }

    /**
     * Utility: Extract roster from payload, checking active first then archive (for feedback, etc.).
     */
    private static Roster requireRosterOrArchived(JsonObject payload, RealtimeSocketHub.ClientConnection connection, String requestId, String action) {
        String rosterId = getString(payload, RealtimeEventSchema.PayloadKey.ROSTER_ID);
        if (rosterId == null) {
            sendError(connection, requestId, action, "MISSING_ROSTER_ID", "Missing rosterId");
            return null;
        }
        Optional<Roster> activeOpt = DBUtils.findRosterByID(rosterId);
        if (activeOpt.isPresent()) return activeOpt.get();
        Optional<Roster> archivedOpt = DBUtils.findArchiveRosterByID(rosterId);
        if (archivedOpt.isEmpty()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Roster not found");
            return null;
        }
        return archivedOpt.get();
    }

    /**
     * Whether this action requires roster manage permission (only managers/owner can perform it).
     * Used by checkRosterPermission and by tests to document the contract.
     */
    static boolean isManageOnlyAction(String action) {
        return "roster.delete".equals(action) || "roster.archive".equals(action);
    }

    /**
     * Central permission check for roster realtime actions. All mutation handlers that have
     * a roster and member should use this (except roster.create, which uses canCreateOrManageRoster with guild).
     * Rules: delete/archive/update/publish require canManage; transfer requires owner or canManage;
     * join/leave/switch require canView.
     */
    private static boolean checkRosterPermission(Member member, Roster roster, String action) {
        if (member == null || roster == null) {
            return false;
        }
        switch (action) {
            case "roster.delete":
            case "roster.archive":
            case "roster.update":
            case "roster.publish":
                return RosterChecks.canManage(roster, member);
            case "roster.transfer":
                return member.getId().equals(roster.getOwnerID()) || RosterChecks.canManage(roster, member);
            case "roster.join":
            case "roster.leave":
            case "roster.switch":
                return RosterChecks.canView(roster, member);
            default:
                return false;
        }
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

        switch (action) {
            case "roster.list" -> handleRosterList(connection, requestId, action, effectivePayload);
            case "roster.get" -> handleRosterGet(connection, requestId, action, effectivePayload);
            case "roster.create" -> handleRosterMutation(connection, requestId, action, effectivePayload);
            case "roster.update" -> handleRosterMutation(connection, requestId, action, effectivePayload);
            case "roster.delete" -> handleRosterMutation(connection, requestId, action, effectivePayload);
            case "roster.archive" -> handleRosterMutation(connection, requestId, action, effectivePayload);
            case "roster.join" -> handleRosterMutation(connection, requestId, action, effectivePayload);
            case "roster.leave" -> handleRosterMutation(connection, requestId, action, effectivePayload);
            case "roster.switch" -> handleRosterMutation(connection, requestId, action, effectivePayload);
            case "roster.transfer" -> handleRosterMutation(connection, requestId, action, effectivePayload);
            case "roster.publish" -> handleRosterMutation(connection, requestId, action, effectivePayload);
            case "roster.feedback" -> handleFeedback(connection, requestId, action, effectivePayload);
            case "roster.changelog" -> handleChangelog(connection, requestId, action, effectivePayload);
            case "roster.names" -> handleRosterNames(connection, requestId, action, effectivePayload);
            case "roster.banned-words" -> handleGetBannedWords(connection, requestId, action, effectivePayload);
            case "roster.vote.slots.list" -> handleVoteSlotsList(connection, requestId, action, effectivePayload);
            case "roster.vote.slot.get" -> handleVoteSlotGet(connection, requestId, action, effectivePayload);
            case "roster.vote.slot.results" -> handleVoteSlotResults(connection, requestId, action, effectivePayload);
            case "roster.vote.slot.vote" -> handleVoteSlotVote(connection, requestId, action, effectivePayload);
            case "roster.vote.slot.create" -> handleVoteSlotCreate(connection, requestId, action, effectivePayload);
            case "roster.vote.slot.update" -> handleVoteSlotUpdate(connection, requestId, action, effectivePayload);
            case "roster.vote.slot.delete" -> handleVoteSlotDelete(connection, requestId, action, effectivePayload);
            case "roster.vote.board.get" -> handleVoteBoardGet(connection, requestId, action, effectivePayload);
            default -> sendError(connection, requestId, action, "UNKNOWN_ACTION", "Unknown roster action: " + action);
        }
    }

    /**
     * Shared mutation handler for all roster mutation actions.
     * Delegates to business logic in controllers, extracts shared permission/lookup/error handling.
     */
    private static void handleRosterMutation(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        switch (action) {
            case "roster.create" -> handleCreateRoster(connection, requestId, action, payload);
            case "roster.update" -> handleUpdateRoster(connection, requestId, action, payload);
            case "roster.archive" -> handleArchiveRoster(connection, requestId, action, payload);
            case "roster.delete" -> handleDeleteRoster(connection, requestId, action, payload);
            case "roster.join" -> handleJoinRoster(connection, requestId, action, payload, false);
            case "roster.switch" -> handleJoinRoster(connection, requestId, action, payload, true);
            case "roster.leave" -> handleLeaveRoster(connection, requestId, action, payload);
            case "roster.transfer" -> handleTransferRoster(connection, requestId, action, payload);
            case "roster.publish" -> handlePublishRoster(connection, requestId, action, payload);
            default -> sendError(connection, requestId, action, "UNSUPPORTED_ACTION", "Action is not implemented for realtime roster commands");
        }
    }

    private static void handleCreateRoster(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        JsonObject rosterObj = payload != null && payload.has("roster") && payload.get("roster").isJsonObject()
                ? payload.getAsJsonObject("roster")
                : payload;
        if (rosterObj == null) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "roster payload is required");
            return;
        }

        Roster roster;
        try {
            roster = GsonUtils.getGson().fromJson(rosterObj, Roster.class);
        } catch (Exception e) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "Invalid roster payload");
            return;
        }

        if (roster == null || roster.getGuildID() == null || roster.getGuildID().isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId is required");
            return;
        }

        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }
        if (!canCreateOrManageRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to create rosters");
            return;
        }

        // Plan limit: active roster count
        String rosterGuildId = roster.getGuildID();
        boolean isTemplate = roster.isTemplate();
        if (isTemplate) {
            int maxTemplates = DefaultFeatureLimits.TEMPLATE_ROSTERS;
            if (maxTemplates >= 0) {
                long currentTemplates = RosterUtils.countRostersByGuild(rosterGuildId, true, null, null);
                if (currentTemplates >= maxTemplates) {
                    sendError(connection, requestId, action, "PLAN_UPGRADE_REQUIRED",
                        "Your current plan allows a maximum of " + maxTemplates + " roster templates.");
                    return;
                }
            }
        } else {
            int maxActive = DefaultFeatureLimits.ACTIVE_ROSTERS;
            if (maxActive >= 0) {
                long currentActive = RosterUtils.countRostersByGuild(rosterGuildId, false, null, null);
                if (currentActive >= maxActive) {
                    sendError(connection, requestId, action, "PLAN_UPGRADE_REQUIRED",
                        "Your current plan allows a maximum of " + maxActive + " active rosters.");
                    return;
                }
            }
        }

        Optional<String> roleLimitsError = RosterRoleLimits.validate(roster);
        if (roleLimitsError.isPresent()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", roleLimitsError.get());
            return;
        }

        roster.setOwnerID(connection.getUserId());
        roster.bumpRosterStructureRevision();
        roster.updateSelf();
        RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "created", connection.getUserId(), roster);

        JsonObject data = new JsonObject();
        data.addProperty("rosterId", roster.getSnowflakeID());
        data.add("roster", JsonParser.parseString(GsonUtils.toJson(roster)).getAsJsonObject());
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleUpdateRoster(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String rosterId = getString(payload, RealtimeEventSchema.PayloadKey.ROSTER_ID);
        if (rosterId == null && payload != null && payload.has("roster") && payload.get("roster").isJsonObject()) {
            JsonObject rosterPayload = payload.getAsJsonObject("roster");
            rosterId = getString(rosterPayload, RealtimeEventSchema.PayloadKey.ROSTER_ID);
        }
        if (rosterId == null || rosterId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "rosterId is required");
            return;
        }

        Optional<Roster> existingOpt = DBUtils.findRosterByID(rosterId);
        if (existingOpt.isEmpty()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Roster not found");
            return;
        }
        Roster existing = existingOpt.get();

        Guild guild = Bot.jda.getGuildById(existing.getGuildID());
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }
        if (!checkRosterPermission(member, existing, action)) {
            sendError(connection, requestId, action, "FORBIDDEN", "No permission to manage this roster");
            return;
        }

        JsonObject rosterObj = payload != null && payload.has("roster") && payload.get("roster").isJsonObject()
                ? payload.getAsJsonObject("roster")
                : payload;
        if (rosterObj == null) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "roster payload is required");
            return;
        }

        Roster updated;
        try {
            updated = GsonUtils.getGson().fromJson(rosterObj, Roster.class);
        } catch (Exception e) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "Invalid roster payload");
            return;
        }
        if (updated == null) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "Invalid roster payload");
            return;
        }

        updated.setSnowflakeID(existing.getSnowflakeID());
        updated.setGuildID(existing.getGuildID());
        updated.setOwnerID(existing.getOwnerID());
        if (updated.getMessageID() == null || updated.getMessageID().isBlank()) {
            updated.setMessageID(existing.getMessageID());
        }
        if (updated.getChannelID() == null || updated.getChannelID().isBlank()) {
            updated.setChannelID(existing.getChannelID());
        }
        if (updated.getOwner() == null && existing.getOwner() != null) {
            updated.setOwner(existing.getOwner());
        }

        // Optimistic concurrency on definition only: rosterStructureUpdatedAt is not bumped on join/leave/switch.
        long clientStruct = updated.getRosterStructureUpdatedAt();
        long serverStruct = existing.getRosterStructureUpdatedAt();
        if (clientStruct > 0 && serverStruct > 0 && serverStruct > clientStruct) {
            sendError(connection, requestId, action, "CONFLICT", "A newer version of this roster exists");
            return;
        }

        Optional<String> roleLimitsError = RosterRoleLimits.validate(updated);
        if (roleLimitsError.isPresent()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", roleLimitsError.get());
            return;
        }

        boolean applyMembershipChanges = getBoolean(payload, "applyMembershipChanges", false);
        if (applyMembershipChanges) {
            Log.info("Roster update: applying client membership rosterId=" + rosterId + " userId=" + connection.getUserId());
        } else {
            // Structure edits: dashboard payloads can carry stale member lists - keep DB sign-ups
            updated.preserveMembershipStateFromExisting(existing);
            Log.debug("Roster update: preserved membership from DB rosterId=" + rosterId);
        }

        updated.bumpRosterStructureRevision();
        long previousStartTime = existing.getStartTime();
        updated.updateSelf();

        RosterDiscordMessageSync.updateDiscordMessageAsync(updated, guild);
        boolean startTimeChanged = previousStartTime != updated.getStartTime();
        if (startTimeChanged && !updated.isDraft() && updated.getChannelID() != null && !updated.getChannelID().isBlank()) {
            if (RosterUtil.wouldPositionChange(
                    guild,
                    updated.getChannelID(),
                    rosterId,
                    previousStartTime,
                    updated.getStartTime()
            )) {
                CompletableFuture.runAsync(() -> {
                    try {
                        RosterUtil.clearChannel(guild, updated.getChannelID());
                        RosterUtil.postToChannel(guild, updated.getChannelID());
                    } catch (Exception e) {
                        Log.logStackTrace(e);
                    }
                });
            }
        }

        RealtimeEvents.publishRosterUpdated(existing.getGuildID(), existing.getSnowflakeID(), "updated", connection.getUserId(), updated);
        JsonObject data = new JsonObject();
        data.addProperty("rosterId", existing.getSnowflakeID());
        data.add("roster", JsonParser.parseString(GsonUtils.toJson(updated)).getAsJsonObject());
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleArchiveRoster(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        Roster roster = requireRoster(payload, connection, requestId, action);
        if (roster == null) return;

        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }

        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }

        if (!checkRosterPermission(member, roster, action)) {
            sendError(connection, requestId, action, "FORBIDDEN", "No permission to manage this roster");
            return;
        }

        if (!RosterChecks.canArchive(roster)) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "Cannot archive a roster that has been started but not ended");
            return;
        }

        String archiveGuildId = roster.getGuildID();
        int maxArchive = DefaultFeatureLimits.ARCHIVE_ROSTERS;
        if (maxArchive < Integer.MAX_VALUE) {
            long currentArchive = RosterUtils.countArchiveRostersByGuild(archiveGuildId);
            if (currentArchive >= maxArchive) {
                sendError(
                    connection,
                    requestId,
                    action,
                    "PLAN_UPGRADE_REQUIRED",
                    "Your current plan allows a maximum of " + maxArchive + " archived rosters."
                );
                return;
            }
        }

        DBUtils.archiveRoster(roster);
        RosterDiscordMessageSync.deleteDiscordMessageAsync(roster, guild);
        RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "archived", connection.getUserId(), roster);

        JsonObject data = new JsonObject();
        data.addProperty("rosterId", roster.getSnowflakeID());
        data.addProperty("archived", true);
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleDeleteRoster(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String rosterId = getString(payload, RealtimeEventSchema.PayloadKey.ROSTER_ID);
        if (rosterId == null || rosterId.isBlank()) {
            sendError(connection, requestId, action, "MISSING_ROSTER_ID", "Missing rosterId");
            return;
        }

        Optional<Roster> activeRoster = DBUtils.findRosterByID(rosterId);
        Optional<Roster> archivedRoster = activeRoster.isEmpty() ? DBUtils.findArchiveRosterByID(rosterId) : Optional.empty();
        if (activeRoster.isEmpty() && archivedRoster.isEmpty()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Roster not found");
            return;
        }

        Roster roster = activeRoster.orElseGet(archivedRoster::get);
        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }

        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }

        if (activeRoster.isPresent()) {
            if (!checkRosterPermission(member, roster, action)) {
                sendError(connection, requestId, action, "FORBIDDEN", "No permission to manage this roster");
                return;
            }

            DBUtils.deleteObject("roster", rosterId);
            RosterDiscordMessageSync.deleteDiscordMessageAsync(roster, guild);
            RealtimeEvents.publishRosterUpdated(roster.getGuildID(), rosterId, "deleted", connection.getUserId(), roster);
        } else {
            if (!RosterChecks.canManageAtGuildLevel(roster.getGuildID(), member)) {
                sendError(
                    connection,
                    requestId,
                    action,
                    "FORBIDDEN",
                    "A roster manage role is required to delete archived rosters"
                );
                return;
            }

            DBUtils.deleteObject("roster_archive", rosterId);
            RosterDiscordMessageSync.deleteDiscordMessageAsync(roster, guild);
            RealtimeEvents.publishRosterUpdated(roster.getGuildID(), rosterId, "archive_deleted", connection.getUserId(), roster);
        }

        JsonObject data = new JsonObject();
        data.addProperty("rosterId", rosterId);
        data.addProperty("deleted", true);
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleJoinRoster(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload, boolean forceConfirmed) {
        Roster roster = requireRoster(payload, connection, requestId, action);
        if (roster == null) return;

        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }

        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }
        if (!checkRosterPermission(member, roster, action)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to view rosters");
            return;
        }

        String roleId = getString(payload, "roleId");
        String vcGroupId = getString(payload, "vcGroupId");
        String subRoleId = getString(payload, "subRoleId");
        boolean tentative = forceConfirmed ? false : getBoolean(payload, "tentative", false);
        if (roleId == null || roleId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "roleId is required");
            return;
        }

        Roster.RosterRole requestedRole = roster.findRoleById(roleId);
        if (requestedRole == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Role not found in this roster");
            return;
        }

        if (vcGroupId == null || vcGroupId.isBlank()) {
            vcGroupId = resolveVCGroupIdForRole(roster, roleId);
        }
        if (vcGroupId == null || vcGroupId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "Unable to resolve vcGroupId for role");
            return;
        }

        roster.removeUserFromRoles(connection.getUserId());
        roster.addUserToRole(vcGroupId, roleId, subRoleId, connection.getUserId(), new APIMember(member), tentative);
        roster.updateSelf();
        RosterDiscordMessageSync.updateDiscordMessageAsync(roster, guild);

        RealtimeEvents.publishRosterJoin(roster.getGuildID(), connection.getUserId(), roster.getSnowflakeID(), tentative, roleId);

        JsonObject data = new JsonObject();
        data.addProperty("rosterId", roster.getSnowflakeID());
        data.addProperty("roleId", roleId);
        data.addProperty("tentative", tentative);
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleLeaveRoster(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        Roster roster = requireRoster(payload, connection, requestId, action);
        if (roster == null) return;

        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }

        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }
        if (!checkRosterPermission(member, roster, action)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to view rosters");
            return;
        }

        roster.removeUserFromRoles(connection.getUserId());
        roster.updateSelf();
        RosterDiscordMessageSync.updateDiscordMessageAsync(roster, guild);
        RealtimeEvents.publishRosterLeave(roster.getGuildID(), connection.getUserId(), roster.getSnowflakeID());

        JsonObject data = new JsonObject();
        data.addProperty("rosterId", roster.getSnowflakeID());
        data.addProperty("left", true);
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleTransferRoster(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        Roster roster = requireRoster(payload, connection, requestId, action);
        if (roster == null) return;
        String newOwnerId = getString(payload, "newOwnerId");
        if (newOwnerId == null || newOwnerId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "newOwnerId is required");
            return;
        }

        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member transferrer = guild.getMemberById(connection.getUserId());
        if (transferrer == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }

        if (!checkRosterPermission(transferrer, roster, action)) {
            sendError(connection, requestId, action, "FORBIDDEN", "No permission to transfer this roster");
            return;
        }

        Member newOwner = guild.getMemberById(newOwnerId);
        if (newOwner == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "New owner is not a member of this guild");
            return;
        }
        if (newOwnerId.equals(roster.getOwnerID())) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "New owner must be different from current owner");
            return;
        }

        String oldOwnerId = roster.getOwnerID();
        roster.setOwnerID(newOwnerId);
        roster.bumpRosterStructureRevision();
        roster.updateSelf();
        RosterDiscordMessageSync.updateDiscordMessageAsync(roster, guild);
        RealtimeEvents.publishRosterOwnershipTransferred(roster.getGuildID(), roster.getSnowflakeID(), oldOwnerId, newOwnerId, roster);

        JsonObject data = new JsonObject();
        data.addProperty("rosterId", roster.getSnowflakeID());
        data.addProperty("oldOwnerId", oldOwnerId);
        data.addProperty("newOwnerId", newOwnerId);
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handlePublishRoster(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        Roster roster = requireRoster(payload, connection, requestId, action);
        if (roster == null) return;

        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }
        if (!checkRosterPermission(member, roster, action)) {
            sendError(connection, requestId, action, "FORBIDDEN", "No permission to publish this roster");
            return;
        }

        String channelId = getString(payload, "channelId");
        if (channelId == null || channelId.isBlank()) {
            GuildManager guildManager = Bot.guildManagers.get(guild.getId());
            if (guildManager != null) {
                GuildFeature feature = guildManager.getConfig().getFeature(GuildFeatureType.ROSTER);
                if (feature != null) {
                    String defaultChannel = feature.getOption("default_channel").getValue();
                    if (defaultChannel != null && !defaultChannel.equals("DEFAULT_VALUE") && !defaultChannel.equals("unknown")) {
                        channelId = defaultChannel;
                    }
                }
            }
        }
        if (channelId == null || channelId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "No publish channel available");
            return;
        }

        TextChannel channel = guild.getTextChannelById(channelId);
        if (channel == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Publish channel not found");
            return;
        }

        roster.setDraft(false);
        roster.setChannelID(channelId);
        try {
            Message message = channel.sendMessage("").useComponentsV2().setComponents(roster.asContainer()).complete();
            roster.setMessageID(message.getId());
            roster.bumpRosterStructureRevision();
            roster.updateSelf();
            RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "published", connection.getUserId(), roster);
        } catch (Exception e) {
            sendError(connection, requestId, action, "INTERNAL_ERROR", "Failed to publish roster message");
            return;
        }

        JsonObject data = new JsonObject();
        data.addProperty("rosterId", roster.getSnowflakeID());
        data.addProperty("published", true);
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleGetBannedWords(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        if (guildId == null || guildId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId is required");
            return;
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }

        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }
        if (!canViewRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to view rosters");
            return;
        }

        GuildManager guildManager = Bot.guildManagers.get(guildId);
        if (guildManager == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild manager not found");
            return;
        }

        GuildFeature rosterFeature = guildManager.getConfig().getFeature(GuildFeatureType.ROSTER);
        if (rosterFeature == null || !rosterFeature.isEnabled()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Roster feature not enabled");
            return;
        }

        List<String> bannedWords = sanitizeFeatureValues(safeValues(rosterFeature, "banned_words"));
        List<String> whitelistRoleNames = sanitizeFeatureValues(safeValues(rosterFeature, "whitelist_role_names"));
        List<String> whitelistVcGroupNames = sanitizeFeatureValues(safeValues(rosterFeature, "whitelist_vc_group_names"));

        JsonObject data = new JsonObject();
        data.add("bannedWords", JsonParser.parseString(GsonUtils.toJson(bannedWords)).getAsJsonArray());
        data.add("whitelistRoleNames", JsonParser.parseString(GsonUtils.toJson(whitelistRoleNames)).getAsJsonArray());
        data.add("whitelistVcGroupNames", JsonParser.parseString(GsonUtils.toJson(whitelistVcGroupNames)).getAsJsonArray());
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleFeedback(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String mode = getString(payload, "mode");
        if (mode == null || mode.isBlank()) {
            mode = "get";
        }

        switch (mode) {
            case "summary" -> handleFeedbackSummary(connection, requestId, action, payload);
            case "delete" -> handleDeleteFeedback(connection, requestId, action, payload);
            default -> handleGetFeedback(connection, requestId, action, payload);
        }
    }

    private static void handleGetFeedback(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        Roster roster = requireRosterOrArchived(payload, connection, requestId, action);
        if (roster == null) return;

        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }
        boolean canSeeFeedback = roster.getOwnerID().equals(connection.getUserId()) || RosterChecks.canManage(roster, member);
        if (!canSeeFeedback) {
            sendError(connection, requestId, action, "FORBIDDEN", "Only roster owners and managers can view feedback");
            return;
        }

        List<RosterFeedback> feedback = RosterFeedbackUtils.getFeedbackForRoster(roster.getSnowflakeID());
        double avgRating = RosterFeedbackUtils.getAverageRating(roster.getSnowflakeID());

        JsonObject data = new JsonObject();
        data.add("feedback", JsonParser.parseString(GsonUtils.toJson(feedback)).getAsJsonArray());
        data.addProperty("averageRating", avgRating);
        data.addProperty("totalFeedback", feedback.size());
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleDeleteFeedback(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        Roster roster = requireRosterOrArchived(payload, connection, requestId, action);
        if (roster == null) return;
        String feedbackId = getString(payload, "feedbackId");
        if (feedbackId == null || feedbackId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "feedbackId is required");
            return;
        }

        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }
        if (!RosterChecks.canManage(roster, member)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Only roster managers can delete feedback");
            return;
        }

        boolean exists = RosterFeedbackUtils.getFeedbackForRoster(roster.getSnowflakeID()).stream()
                .anyMatch(f -> feedbackId.equals(f.getSnowflakeID()));
        if (!exists) {
            sendError(connection, requestId, action, "NOT_FOUND", "Feedback not found");
            return;
        }

        boolean deleted = RosterFeedbackUtils.deleteFeedback(feedbackId);
        if (!deleted) {
            sendError(connection, requestId, action, "INTERNAL_ERROR", "Failed to delete feedback");
            return;
        }

        JsonObject data = new JsonObject();
        data.addProperty("feedbackId", feedbackId);
        data.addProperty("deleted", true);
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleFeedbackSummary(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        JsonArray rosterIdsArray = payload != null && payload.has("rosterIds") && payload.get("rosterIds").isJsonArray()
                ? payload.getAsJsonArray("rosterIds")
                : null;

        if (rosterIdsArray == null || rosterIdsArray.isEmpty()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "rosterIds is required");
            return;
        }

        JsonObject summaries = new JsonObject();
        for (JsonElement element : rosterIdsArray) {
            if (!element.isJsonPrimitive()) continue;
            String rosterId = element.getAsString();
            if (rosterId == null || rosterId.isBlank()) continue;

            Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                rosterOpt = DBUtils.findArchiveRosterByID(rosterId);
            }
            if (rosterOpt.isEmpty()) continue;

            Roster roster = rosterOpt.get();
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                sendError(connection, requestId, action, "FORBIDDEN", "Unable to verify access for one or more rosters");
                return;
            }
            Member member = guild.getMemberById(connection.getUserId());
            if (member == null) {
                sendError(connection, requestId, action, "FORBIDDEN", "Unable to verify access for one or more rosters");
                return;
            }
            boolean canSeeFeedback = roster.getOwnerID().equals(connection.getUserId()) || RosterChecks.canManage(roster, member);
            if (!canSeeFeedback) {
                sendError(connection, requestId, action, "FORBIDDEN", "Unable to verify access for one or more rosters");
                return;
            }

            List<RosterFeedback> feedbackList = RosterFeedbackUtils.getFeedbackForRoster(rosterId);
            JsonObject summary = new JsonObject();
            if (feedbackList.isEmpty()) {
                summary.addProperty("count", 0);
                summary.add("averageRating", null);
            } else {
                int totalRating = 0;
                for (RosterFeedback feedback : feedbackList) {
                    totalRating += feedback.getRating();
                }
                double avg = Math.round(((double) totalRating / feedbackList.size()) * 10.0) / 10.0;
                summary.addProperty("count", feedbackList.size());
                summary.addProperty("averageRating", avg);
            }
            summaries.add(rosterId, summary);
        }

        JsonObject data = new JsonObject();
        data.add("summaries", summaries);
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleChangelog(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        Roster roster = requireRoster(payload, connection, requestId, action);
        if (roster == null) return;

        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "Unable to verify guild access");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }
        if (!canViewRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to view rosters");
            return;
        }

        List<RosterChangelog> changelog = RosterChangelogUtils.getChangelog(roster.getSnowflakeID());
        JsonObject data = new JsonObject();
        data.add("items", JsonParser.parseString(GsonUtils.toJson(changelog)).getAsJsonArray());
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleRosterNames(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        if (guildId == null || guildId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId is required");
            return;
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }
        if (!canViewRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to view rosters");
            return;
        }

        List<Roster> active = RosterUtils.findRostersByGuild(guildId, 1, 500, null, null, null);
        List<Roster> archive = RosterUtils.findArchiveRostersByGuild(guildId, 1, 500);

        Set<String> names = new LinkedHashSet<>();
        for (Roster roster : active) {
            if (roster.getName() != null && !roster.getName().isBlank()) {
                names.add(roster.getName().trim());
            }
        }
        for (Roster roster : archive) {
            if (roster.getName() != null && !roster.getName().isBlank()) {
                names.add(roster.getName().trim());
            }
        }

        JsonObject data = new JsonObject();
        data.add("names", JsonParser.parseString(GsonUtils.toJson(names)).getAsJsonArray());
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleRosterList(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        if (guildId == null || guildId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId is required");
            return;
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }

        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }

        if (!canViewRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to view rosters");
            return;
        }

        int page = getInt(payload, "page", 1, 1, Integer.MAX_VALUE);
        int pageSize = getInt(payload, "pageSize", 200, 1, 200);

        Boolean template = getBooleanOrNull(payload, "template");
        Boolean draft = getBooleanOrNull(payload, "draft");
        Boolean linked = getBooleanOrNull(payload, "linked");
        boolean archived = getBoolean(payload, "archived", false);

        List<Roster> items;
        long total;

        if (archived) {
            items = RosterUtils.findArchiveRostersByGuild(guildId, page, pageSize);
            total = RosterUtils.countArchiveRostersByGuild(guildId);
        } else {
            items = RosterUtils.findRostersByGuild(guildId, page, pageSize, template, draft, linked);
            total = RosterUtils.countRostersByGuild(guildId, template, draft, linked);
        }

        for (Roster r : items) {
            RosterUtil.hydrateOwnerFromGuild(r, guild);
        }

        JsonObject data = new JsonObject();
        data.add("items", JsonParser.parseString(GsonUtils.toJson(items)).getAsJsonArray());
        data.addProperty("page", page);
        data.addProperty("pageSize", pageSize);
        data.addProperty("total", total);
        data.addProperty("hasMore", (long) page * pageSize < total);

        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleRosterGet(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String rosterId = getString(payload, RealtimeEventSchema.PayloadKey.ROSTER_ID);
        if (rosterId == null || rosterId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "rosterId is required");
            return;
        }

        boolean archived = getBoolean(payload, "archived", false);

        Optional<Roster> rosterOpt = archived
                ? DBUtils.findArchiveRosterByID(rosterId)
                : DBUtils.findRosterByID(rosterId);

        if (rosterOpt.isEmpty()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Roster not found");
            return;
        }

        Roster roster = rosterOpt.get();
        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }

        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }

        if (!canViewRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to view rosters");
            return;
        }

        RosterUtil.hydrateOwnerFromGuild(roster, guild);

        JsonObject data = new JsonObject();
        JsonElement rosterJson = JsonParser.parseString(GsonUtils.toJson(roster));
        data.add("roster", rosterJson);

        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static boolean isRosterVotingEnabled(Guild guild) {
        return RosterVoteService.isRosterVotingEnabled(guild);
    }

    private static Map<String, Object> buildVoteResultsSummary(String guildId, String userId) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> results = new ArrayList<>();
        Map<String, Object> myVote = null;
        Optional<RosterVoteConfig> configOpt = RosterVoteConfigUtils.findByGuildId(guildId);
        if (configOpt.isEmpty()) {
            out.put("results", results);
            if (myVote != null) out.put("myVote", myVote);
            return out;
        }
        RosterVoteConfig config = configOpt.get();
        Set<String> validOptions = new HashSet<>();
        for (RosterVoteConfig.TimeslotEntry ts : config.getTimeslots()) {
            if (ts.getId() == null) continue;
            for (String tid : config.getTemplateIds()) {
                if (tid != null && !tid.isBlank()) validOptions.add(tid + ":" + ts.getId());
            }
        }
        Map<String, Integer> countByKey = new HashMap<>();
        for (String key : validOptions) {
            countByKey.put(key, 0);
        }
        List<RosterVote> votes = RosterVoteUtils.findByGuild(guildId);
        for (RosterVote v : votes) {
            String k = v.getTemplateId() + ":" + v.getTimeslotId();
            if (!validOptions.contains(k)) continue;
            countByKey.merge(k, 1, Integer::sum);
            if (userId != null && userId.equals(v.getUserId())) {
                myVote = new LinkedHashMap<>();
                myVote.put("templateId", v.getTemplateId());
                myVote.put("timeslotId", v.getTimeslotId());
            }
        }
        for (String tid : config.getTemplateIds()) {
            if (tid == null || tid.isBlank()) continue;
            for (RosterVoteConfig.TimeslotEntry ts : config.getTimeslots()) {
                if (ts.getId() == null) continue;
                String key = tid + ":" + ts.getId();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("templateId", tid);
                row.put("timeslotId", ts.getId());
                row.put("count", countByKey.getOrDefault(key, 0));
                results.add(row);
            }
        }
        out.put("results", results);
        if (myVote != null) out.put("myVote", myVote);
        return out;
    }

    private static void handleVoteConfigGet(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        if (guildId == null || guildId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId is required");
            return;
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }
        if (!canViewRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to view rosters");
            return;
        }
        if (!isRosterVotingEnabled(guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Roster voting is not enabled for this guild");
            return;
        }
        Optional<RosterVoteConfig> configOpt = RosterVoteConfigUtils.findByGuildId(guildId);
        JsonObject configJson = new JsonObject();
        JsonArray timeslots = new JsonArray();
        JsonArray templateIds = new JsonArray();
        Map<String, String> templateNames = new LinkedHashMap<>();
        if (configOpt.isPresent()) {
            RosterVoteConfig c = configOpt.get();
            for (RosterVoteConfig.TimeslotEntry e : c.getTimeslots()) {
                JsonObject o = new JsonObject();
                o.addProperty("id", e.getId());
                o.addProperty("label", e.getLabel());
                if (e.getStartTime() != null) o.addProperty("startTime", e.getStartTime());
                timeslots.add(o);
            }
            for (String id : c.getTemplateIds()) {
                templateIds.add(id);
                Optional<Roster> r = DBUtils.findRosterByID(id);
                if (r.isPresent() && r.get().getName() != null) {
                    templateNames.put(id, r.get().getName());
                }
            }
            configJson.add("timeslots", timeslots);
            configJson.add("templateIds", templateIds);
            if (c.getVoteEndTime() != null) configJson.addProperty("voteEndTime", c.getVoteEndTime());
        } else {
            configJson.add("timeslots", timeslots);
            configJson.add("templateIds", templateIds);
        }
        JsonObject data = new JsonObject();
        data.add("config", configJson);
        data.add("templateNames", JsonParser.parseString(GsonUtils.toJson(templateNames)).getAsJsonObject());
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleVoteConfigSet(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        if (guildId == null || guildId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId is required");
            return;
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "User is not a member of this guild");
            return;
        }
        if (!canCreateOrManageRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to manage roster vote config");
            return;
        }
        if (!isRosterVotingEnabled(guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Roster voting is not enabled for this guild");
            return;
        }
        JsonArray timeslotsArr = payload != null && payload.has("timeslots") && payload.get("timeslots").isJsonArray()
            ? payload.getAsJsonArray("timeslots") : new JsonArray();
        JsonArray templateIdsArr = payload != null && payload.has("templateIds") && payload.get("templateIds").isJsonArray()
            ? payload.getAsJsonArray("templateIds") : new JsonArray();
        List<RosterVoteConfig.TimeslotEntry> timeslots = new ArrayList<>();
        for (JsonElement el : timeslotsArr) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            String id = getString(o, "id");
            if (id == null || id.isBlank()) continue;
            timeslots.add(new RosterVoteConfig.TimeslotEntry(
                id,
                getString(o, "label"),
                o.has("startTime") && o.get("startTime").isJsonPrimitive() ? o.get("startTime").getAsLong() : null
            ));
        }
        List<String> templateIds = new ArrayList<>();
        for (JsonElement el : templateIdsArr) {
            if (!el.isJsonPrimitive()) continue;
            String id = el.getAsString();
            if (id == null || id.isBlank()) continue;
            Optional<Roster> r = DBUtils.findRosterByID(id);
            if (r.isEmpty() || !r.get().isTemplate() || !guildId.equals(r.get().getGuildID())) {
                sendError(connection, requestId, action, "VALIDATION_ERROR", "Template " + id + " not found or not a template in this guild");
                return;
            }
            templateIds.add(id);
        }
        if (timeslots.isEmpty() || templateIds.isEmpty()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "At least one timeslot and one template are required");
            return;
        }
        RosterVoteConfig config = new RosterVoteConfig(guildId);
        config.setTimeslots(timeslots);
        config.setTemplateIds(templateIds);
        if (payload != null && payload.has("voteEndTime") && payload.get("voteEndTime").isJsonPrimitive()) {
            config.setVoteEndTime(payload.get("voteEndTime").getAsLong());
        }
        RosterVoteConfigUtils.upsert(config);
        RealtimeEvents.publishRosterVoteUpdated(guildId, null);
        JsonObject data = new JsonObject();
        data.addProperty("ok", true);
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleVoteResults(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        String slotId = getString(payload, "slotId");
        if (guildId == null || guildId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId is required");
            return;
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null || !canViewRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions");
            return;
        }
        if (!isRosterVotingEnabled(guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Roster voting is not enabled for this guild");
            return;
        }
        if (slotId != null && !slotId.isBlank()) {
            Optional<RosterVoteSlot> slotOpt = RosterVoteSlotUtils.findById(slotId);
            if (slotOpt.isEmpty() || !guildId.equals(slotOpt.get().getGuildId())) {
                sendError(connection, requestId, action, "NOT_FOUND", "Slot not found");
                return;
            }
            Map<String, Object> slotResults = buildVoteResultsForSlot(slotId, connection.getUserId());
            JsonObject data = new JsonObject();
            data.addProperty("slotId", slotId);
            data.add("results", JsonParser.parseString(GsonUtils.toJson(slotResults.get("results"))).getAsJsonArray());
            if (slotResults.containsKey("myVote")) {
                data.add("myVote", JsonParser.parseString(GsonUtils.toJson(slotResults.get("myVote"))).getAsJsonObject());
            }
            RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
            return;
        }
        Map<String, Object> summary = buildVoteResultsSummary(guildId, connection.getUserId());
        JsonObject data = new JsonObject();
        data.add("results", JsonParser.parseString(GsonUtils.toJson(summary.get("results"))).getAsJsonArray());
        if (summary.containsKey("myVote")) {
            data.add("myVote", JsonParser.parseString(GsonUtils.toJson(summary.get("myVote"))).getAsJsonObject());
        }
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleVoteSubmit(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        String templateId = getString(payload, "templateId");
        String slotId = getString(payload, "slotId");
        String timeslotId = getString(payload, "timeslotId");
        if (guildId == null || guildId.isBlank() || templateId == null || templateId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId and templateId are required");
            return;
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null || !canViewRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions");
            return;
        }
        if (!isRosterVotingEnabled(guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Roster voting is not enabled for this guild");
            return;
        }
        if (slotId != null && !slotId.isBlank()) {
            Optional<RosterVoteSlot> slotOpt = RosterVoteSlotUtils.findById(slotId);
            if (slotOpt.isEmpty() || !guildId.equals(slotOpt.get().getGuildId())) {
                sendError(connection, requestId, action, "NOT_FOUND", "Slot not found");
                return;
            }
            RosterVoteSlot slot = slotOpt.get();
            if (!RosterVoteSlot.STATUS_OPEN.equals(slot.getStatus())) {
                sendError(connection, requestId, action, "FORBIDDEN", "Voting has ended for this slot");
                return;
            }
            if (slot.getVoteClosesAtMs() != null && slot.getVoteClosesAtMs() < System.currentTimeMillis()) {
                sendError(connection, requestId, action, "FORBIDDEN", "Voting has ended for this slot");
                return;
            }
            if (!slot.getTemplateIds().contains(templateId)) {
                sendError(connection, requestId, action, "VALIDATION_ERROR", "Template not in slot options");
                return;
            }
            RosterVoteUtils.upsertVoteBySlot(guildId, connection.getUserId(), slotId, templateId);
            Map<String, Object> slotResults = buildVoteResultsForSlot(slotId, connection.getUserId());
            RealtimeEvents.publishRosterVoteUpdated(guildId, slotResults);
            RealtimeEvents.publishRosterVoteSlotUpdated(
                    guildId,
                    "results_updated",
                    slot.getSnowflakeID(),
                    slot,
                    RealtimeEventSchema.Source.DISCORD
            );
            JsonObject data = new JsonObject();
            data.addProperty("ok", true);
            data.addProperty("slotId", slotId);
            data.add("results", JsonParser.parseString(GsonUtils.toJson(slotResults.get("results"))).getAsJsonArray());
            if (slotResults.get("myVote") != null) {
                data.add("myVote", JsonParser.parseString(GsonUtils.toJson(slotResults.get("myVote"))).getAsJsonObject());
            }
            RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
            return;
        }
        if (timeslotId == null || timeslotId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "slotId or timeslotId is required");
            return;
        }
        Optional<RosterVoteConfig> configOpt = RosterVoteConfigUtils.findByGuildId(guildId);
        if (configOpt.isEmpty()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "No vote config for this guild");
            return;
        }
        RosterVoteConfig config = configOpt.get();
        boolean validOption = false;
        for (RosterVoteConfig.TimeslotEntry ts : config.getTimeslots()) {
            if (timeslotId.equals(ts.getId())) {
                for (String tid : config.getTemplateIds()) {
                    if (templateId.equals(tid)) {
                        validOption = true;
                        break;
                    }
                }
                break;
            }
        }
        if (!validOption) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "Option not in current vote config");
            return;
        }
        if (config.getVoteEndTime() != null && config.getVoteEndTime() < System.currentTimeMillis()) {
            sendError(connection, requestId, action, "FORBIDDEN", "Voting has ended");
            return;
        }
        RosterVoteUtils.upsertVote(guildId, connection.getUserId(), templateId, timeslotId);
        Map<String, Object> summary = buildVoteResultsSummary(guildId, connection.getUserId());
        RealtimeEvents.publishRosterVoteUpdated(guildId, summary);
        JsonObject data = new JsonObject();
        data.addProperty("ok", true);
        data.add("results", JsonParser.parseString(GsonUtils.toJson(summary.get("results"))).getAsJsonArray());
        if (summary.get("myVote") != null) {
            data.add("myVote", JsonParser.parseString(GsonUtils.toJson(summary.get("myVote"))).getAsJsonObject());
        }
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static Map<String, Object> buildVoteResultsForSlot(String slotId, String userId) {
        List<RosterVote> votes = RosterVoteUtils.findBySlotId(slotId);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (RosterVote v : votes) {
            if (v.getTemplateId() != null) {
                counts.merge(v.getTemplateId(), 1, Integer::sum);
            }
        }
        List<Map<String, Object>> results = new ArrayList<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("templateId", e.getKey());
            row.put("count", e.getValue());
            results.add(row);
        }
        Map<String, Object> myVote = null;
        for (RosterVote v : votes) {
            if (userId.equals(v.getUserId())) {
                myVote = new LinkedHashMap<>();
                myVote.put("templateId", v.getTemplateId());
                break;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("results", results);
        if (myVote != null) out.put("myVote", myVote);
        return out;
    }

    private static void handleVoteSlotsList(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        if (guildId == null || guildId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId is required");
            return;
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null || !canViewRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions");
            return;
        }
        if (!isRosterVotingEnabled(guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Roster voting is not enabled");
            return;
        }
        long now = System.currentTimeMillis();
        long fromMs = getLong(payload, "fromMs") != null ? getLong(payload, "fromMs") : now - 7L * 24 * 60 * 60 * 1000L;
        long toMs = getLong(payload, "toMs") != null ? getLong(payload, "toMs") : now + 60L * 24 * 60 * 60 * 1000L;
        List<RosterVoteSlot> slots = RosterVoteService.listSlots(guild, fromMs, toMs, RealtimeEventSchema.Source.DASHBOARD_API);
        JsonObject data = new JsonObject();
        data.add("slots", JsonParser.parseString(GsonUtils.toJson(slots)).getAsJsonArray());
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleVoteSlotGet(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        String slotId = getString(payload, "slotId");
        if (guildId == null || guildId.isBlank() || slotId == null || slotId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId and slotId are required");
            return;
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null || !canViewRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions");
            return;
        }
        if (!isRosterVotingEnabled(guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Roster voting is not enabled");
            return;
        }
        Optional<RosterVoteSlot> slotOpt = RosterVoteService.getSlot(guild, slotId, RealtimeEventSchema.Source.DASHBOARD_API);
        if (slotOpt.isEmpty()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Slot not found");
            return;
        }
        RosterVoteSlot slot = slotOpt.get();
        JsonObject data = new JsonObject();
        data.add("slot", JsonParser.parseString(GsonUtils.toJson(slot)).getAsJsonObject());
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleVoteSlotResults(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        String slotId = getString(payload, "slotId");
        if (guildId == null || guildId.isBlank() || slotId == null || slotId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId and slotId are required");
            return;
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null || !canViewRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions");
            return;
        }
        if (!isRosterVotingEnabled(guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Roster voting is not enabled");
            return;
        }

        Optional<RosterVoteSlot> slotOpt = RosterVoteService.getSlot(guild, slotId, RealtimeEventSchema.Source.DASHBOARD_API);
        if (slotOpt.isEmpty()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Slot not found");
            return;
        }

        boolean includeBreakdown = canCreateOrManageRoster(member, guild);
        RosterVoteService.SlotResultsView results =
            RosterVoteService.getSlotResults(slotOpt.get(), connection.getUserId(), includeBreakdown);
        JsonObject data = new JsonObject();
        data.addProperty("slotId", slotId);
        data.add("results", JsonParser.parseString(GsonUtils.toJson(results.results)).getAsJsonArray());
        if (results.myVote != null) {
            data.add("myVote", JsonParser.parseString(GsonUtils.toJson(results.myVote)).getAsJsonObject());
        }
        if (results.leaderTemplateId != null) {
            data.addProperty("leaderTemplateId", results.leaderTemplateId);
        }
        data.addProperty("tie", results.tie);
        data.addProperty("totalVotes", results.totalVotes);
        if (includeBreakdown && results.voterBreakdown != null) {
            data.add("voterBreakdown", JsonParser.parseString(GsonUtils.toJson(results.voterBreakdown)).getAsJsonArray());
        }
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleVoteSlotVote(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        String slotId = getString(payload, "slotId");
        String templateId = getString(payload, "templateId");
        if (guildId == null || guildId.isBlank() || slotId == null || slotId.isBlank() || templateId == null || templateId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId, slotId, and templateId are required");
            return;
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null || !canViewRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions");
            return;
        }
        if (!isRosterVotingEnabled(guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Roster voting is not enabled");
            return;
        }

        try {
            boolean includeBallotBreakdown = canCreateOrManageRoster(member, guild);
            RosterVoteService.VoteSubmission submission = RosterVoteService.submitVote(
                guild,
                connection.getUserId(),
                slotId,
                templateId,
                RealtimeEventSchema.Source.DASHBOARD_API,
                includeBallotBreakdown
            );
            JsonObject data = new JsonObject();
            data.addProperty("slotId", submission.slot.getSnowflakeID());
            data.add("results", JsonParser.parseString(GsonUtils.toJson(submission.results.results)).getAsJsonArray());
            if (submission.results.myVote != null) {
                data.add("myVote", JsonParser.parseString(GsonUtils.toJson(submission.results.myVote)).getAsJsonObject());
            }
            if (submission.results.leaderTemplateId != null) {
                data.addProperty("leaderTemplateId", submission.results.leaderTemplateId);
            }
            data.addProperty("tie", submission.results.tie);
            data.addProperty("totalVotes", submission.results.totalVotes);
            if (includeBallotBreakdown && submission.results.voterBreakdown != null) {
                data.add(
                    "voterBreakdown",
                    JsonParser.parseString(GsonUtils.toJson(submission.results.voterBreakdown)).getAsJsonArray()
                );
            }
            RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
        } catch (IllegalArgumentException e) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", e.getMessage());
        }
    }

    private static void handleVoteBoardGet(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        if (guildId == null || guildId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId is required");
            return;
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null || !canViewRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions");
            return;
        }
        if (!isRosterVotingEnabled(guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Roster voting is not enabled");
            return;
        }

        JsonObject data = new JsonObject();
        data.add("board", JsonParser.parseString(GsonUtils.toJson(RosterVoteService.getBoardStatus(guild))).getAsJsonObject());
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
    }

    private static void handleVoteSlotCreate(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        if (guildId == null || guildId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId is required");
            return;
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        if (!isRosterVotingEnabled(guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Roster voting is not enabled");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null || !canCreateOrManageRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to manage vote slots");
            return;
        }
        Long scheduledAtMs = getLong(payload, "scheduledAtMs");
        if (scheduledAtMs == null || scheduledAtMs < System.currentTimeMillis()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "scheduledAtMs is required and must be in the future");
            return;
        }
        List<String> templateIds = readStringArray(payload, "templateIds");
        Long voteClosesAtMs = getLong(payload, "voteClosesAtMs");
        boolean explicitOwnerPayload = payload.has("ownerUserId");
        String resolvedOrganizerId = connection.getUserId();
        if (explicitOwnerPayload) {
            JsonElement ownerEl = payload.get("ownerUserId");
            if (ownerEl == null || ownerEl.isJsonNull()) {
                resolvedOrganizerId = null;
            } else if (ownerEl.isJsonPrimitive()) {
                String raw = ownerEl.getAsString();
                resolvedOrganizerId = (raw == null || raw.trim().isEmpty()) ? null : raw.trim();
            } else {
                resolvedOrganizerId = null;
            }
        }
        if (resolvedOrganizerId != null && !resolvedOrganizerId.isBlank()) {
            if (guild.getMemberById(resolvedOrganizerId) == null) {
                sendError(connection, requestId, action, "NOT_FOUND", "Slot organizer must be a member of this guild");
                return;
            }
        }
        try {
            RosterVoteSlot slot = RosterVoteService.createSlot(
                guild,
                scheduledAtMs,
                voteClosesAtMs,
                templateIds,
                resolvedOrganizerId,
                RealtimeEventSchema.Source.DASHBOARD_API
            );
            JsonObject data = new JsonObject();
            data.add("slot", JsonParser.parseString(GsonUtils.toJson(slot)).getAsJsonObject());
            RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
        } catch (IllegalArgumentException e) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", e.getMessage());
        }
    }

    private static void handleVoteSlotUpdate(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        String slotId = getString(payload, "slotId");
        if (guildId == null || guildId.isBlank() || slotId == null || slotId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId and slotId are required");
            return;
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null || !canCreateOrManageRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to manage vote slots");
            return;
        }
        if (!isRosterVotingEnabled(guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Roster voting is not enabled");
            return;
        }
        Long scheduledAtMs = payload.has("scheduledAtMs") ? getLong(payload, "scheduledAtMs") : null;
        Long voteClosesAtMs = payload.has("voteClosesAtMs") ? getLong(payload, "voteClosesAtMs") : null;
        List<String> templateIds = payload.has("templateIds") ? readStringArray(payload, "templateIds") : null;
        boolean patchOwnerUserId = payload.has("ownerUserId");
        String ownerUserIdPatch = null;
        if (patchOwnerUserId) {
            JsonElement el = payload.get("ownerUserId");
            if (el != null && !el.isJsonNull() && el.isJsonPrimitive()) {
                ownerUserIdPatch = el.getAsString();
            }
        }
        try {
            RosterVoteSlot slot = RosterVoteService.updateSlot(
                guild,
                slotId,
                scheduledAtMs,
                voteClosesAtMs,
                templateIds,
                patchOwnerUserId,
                ownerUserIdPatch,
                RealtimeEventSchema.Source.DASHBOARD_API
            );
            JsonObject data = new JsonObject();
            data.add("slot", JsonParser.parseString(GsonUtils.toJson(slot)).getAsJsonObject());
            RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
        } catch (IllegalArgumentException e) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", e.getMessage());
        }
    }

    private static void handleVoteSlotDelete(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);
        String slotId = getString(payload, "slotId");
        if (guildId == null || guildId.isBlank() || slotId == null || slotId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId and slotId are required");
            return;
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null || !canCreateOrManageRoster(member, guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to manage vote slots");
            return;
        }
        if (!isRosterVotingEnabled(guild)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Roster voting is not enabled");
            return;
        }
        try {
            RosterVoteService.deleteSlot(guild, slotId, RealtimeEventSchema.Source.DASHBOARD_API);
            JsonObject data = new JsonObject();
            data.addProperty("deleted", true);
            RealtimeSocketHub.sendResponse(connection, requestId, action, true, data, null);
        } catch (IllegalArgumentException e) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", e.getMessage());
        }
    }

    /** Close slot, determine winner, create roster from template, post to default channel. */
    private static void closeSlotAndPostWinner(Guild guild, RosterVoteSlot slot) {
        List<RosterVote> votes = RosterVoteUtils.findBySlotId(slot.getSnowflakeID());
        Map<String, Integer> counts = new HashMap<>();
        for (RosterVote v : votes) {
            if (v.getTemplateId() != null && slot.getTemplateIds().contains(v.getTemplateId())) {
                counts.merge(v.getTemplateId(), 1, Integer::sum);
            }
        }
        String winnerId = null;
        int maxCount = 0;
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() > maxCount) {
                maxCount = e.getValue();
                winnerId = e.getKey();
            }
        }
        if (winnerId == null || maxCount == 0) {
            slot.setStatus(RosterVoteSlot.STATUS_CLOSED);
            RosterVoteSlotUtils.update(slot);
            return;
        }
        Optional<Roster> templateOpt = DBUtils.findRosterByID(winnerId);
        if (templateOpt.isEmpty() || !templateOpt.get().isTemplate()) {
            slot.setStatus(RosterVoteSlot.STATUS_CLOSED);
            RosterVoteSlotUtils.update(slot);
            return;
        }
        long startTimeSeconds = slot.getScheduledAtMs() != null ? slot.getScheduledAtMs() / 1000 : 0;
        Roster instance = RecurringRosterUtils.createInstanceFromTemplate(templateOpt.get(), startTimeSeconds);
        RosterVoteService.applyVoteSlotOwnerToPostedRoster(instance, slot, guild);
        instance.bumpRosterStructureRevision();
        instance.updateSelf();
        String channelId = null;
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager != null) {
            GuildFeature feature = guildManager.getConfig().getFeature(GuildFeatureType.ROSTER);
            if (feature != null) {
                String defaultChannel = feature.getOption("default_channel").getValue();
                if (defaultChannel != null && !defaultChannel.equals("DEFAULT_VALUE") && !defaultChannel.equals("unknown")) {
                    channelId = defaultChannel;
                }
            }
        }
        if (channelId == null) {
            slot.setStatus(RosterVoteSlot.STATUS_CLOSED);
            slot.setWinnerTemplateId(winnerId);
            RosterVoteSlotUtils.update(slot);
            return;
        }
        TextChannel channel = guild.getTextChannelById(channelId);
        if (channel == null) {
            slot.setStatus(RosterVoteSlot.STATUS_CLOSED);
            slot.setWinnerTemplateId(winnerId);
            RosterVoteSlotUtils.update(slot);
            return;
        }
        instance.setDraft(false);
        instance.setChannelID(channelId);
        try {
            Message message = channel.sendMessage("").useComponentsV2().setComponents(instance.asContainer()).complete();
            instance.setMessageID(message.getId());
            instance.bumpRosterStructureRevision();
            instance.updateSelf();
        } catch (Exception ignored) {
            slot.setStatus(RosterVoteSlot.STATUS_CLOSED);
            slot.setWinnerTemplateId(winnerId);
            RosterVoteSlotUtils.update(slot);
            return;
        }
        slot.setStatus(RosterVoteSlot.STATUS_POSTED);
        slot.setWinnerTemplateId(winnerId);
        slot.setPostedRosterId(instance.getSnowflakeID());
        RosterVoteSlotUtils.update(slot);
        RealtimeEvents.publishRosterUpdated(
            guild.getId(),
            instance.getSnowflakeID(),
            "published",
            null,
            RealtimeEventSchema.Source.SCHEDULER,
            instance
        );
    }

    /**
     * Matches {@link dev.coolbot.bot.api.v2.controllers.RosterControllerV2#canViewRoster} (HTTP):
     * when {@code view_role} is not configured (empty list), everyone in the guild may view rosters.
     * Only when view roles are configured must the member hold one of view / create / manage roles.
     */
    private static boolean canViewRoster(Member member, Guild guild) {
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return false;
        }

        GuildConfig guildConfig = guildManager.getConfig();
        GuildFeature rosterFeature = guildConfig.getFeature(GuildFeatureType.ROSTER);
        if (rosterFeature == null || !rosterFeature.isEnabled()) {
            return false;
        }

        List<String> viewRoleIds = new ArrayList<>(safeValues(rosterFeature, "view_role"));
        if (viewRoleIds.isEmpty()) {
            return true;
        }

        List<String> allowedRoleIds = new ArrayList<>(viewRoleIds);
        allowedRoleIds.addAll(safeValues(rosterFeature, "create_role"));
        allowedRoleIds.addAll(safeValues(rosterFeature, "manage_role"));

        for (String roleId : allowedRoleIds) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                continue;
            }

            Role role = guild.getRoleById(roleId);
            if (role != null && member.getRoles().contains(role)) {
                return true;
            }
        }

        return false;
    }

    private static boolean canCreateOrManageRoster(Member member, Guild guild) {
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return false;
        }
        GuildConfig guildConfig = guildManager.getConfig();
        GuildFeature rosterFeature = guildConfig.getFeature(GuildFeatureType.ROSTER);
        if (rosterFeature == null || !rosterFeature.isEnabled()) {
            return false;
        }

        Set<String> allowed = new HashSet<>();
        allowed.addAll(safeValues(rosterFeature, "create_role"));
        allowed.addAll(safeValues(rosterFeature, "manage_role"));
        if (allowed.isEmpty()) {
            return true;
        }
        for (String roleId : allowed) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) continue;
            Role role = guild.getRoleById(roleId);
            if (role != null && member.getRoles().contains(role)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> safeValues(GuildFeature feature, String option) {
        try {
            return feature.getOption(option).getValues();
        } catch (Exception ignored) {
            return new ArrayList<>();
        }
    }

    private static String resolveVCGroupIdForRole(Roster roster, String roleId) {
        if (roster.getVcGroups() == null) return null;
        for (Map.Entry<String, Roster.VCGroup> entry : roster.getVcGroups().entrySet()) {
            Roster.VCGroup group = entry.getValue();
            if (group == null || group.getRoles() == null) continue;
            if (group.getRoles().containsKey(roleId)) {
                return group.getId() != null ? group.getId() : entry.getKey();
            }
            for (Roster.RosterRole role : group.getRoles().values()) {
                if (role != null && role.getSubRoles() != null && role.getSubRoles().containsKey(roleId)) {
                    return group.getId() != null ? group.getId() : entry.getKey();
                }
            }
        }
        return null;
    }

    private static List<String> sanitizeFeatureValues(List<String> input) {
        List<String> cleaned = new ArrayList<>();
        for (String value : input) {
            if (value == null) continue;
            String normalized = value.trim();
            if (normalized.isEmpty()) continue;
            if (normalized.equals("DEFAULT_VALUE")) continue;
            if (normalized.equals("unknown")) continue;
            cleaned.add(normalized);
        }
        return cleaned;
    }

    private static List<String> readStringArray(JsonObject body, String key) {
        List<String> values = new ArrayList<>();
        if (body == null || key == null || !body.has(key) || !body.get(key).isJsonArray()) {
            return values;
        }

        for (JsonElement element : body.getAsJsonArray(key)) {
            if (!element.isJsonPrimitive()) continue;
            String value = element.getAsString();
            if (value == null || value.isBlank()) continue;
            values.add(value);
        }
        return values;
    }

    private static void sendError(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String code, String message) {
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message);
        RealtimeSocketHub.sendResponse(connection, requestId, action, false, new JsonObject(), error);
    }

    private static String getString(JsonObject body, String key) {
        if (body == null || key == null || !body.has(key) || !body.get(key).isJsonPrimitive()) {
            return null;
        }
        return body.get(key).getAsString();
    }

    private static boolean getBoolean(JsonObject body, String key, boolean defaultValue) {
        if (body == null || key == null || !body.has(key) || !body.get(key).isJsonPrimitive()) {
            return defaultValue;
        }
        try {
            return body.get(key).getAsBoolean();
        } catch (Exception ignored) {
            return defaultValue;
        }
    }

    private static Boolean getBooleanOrNull(JsonObject body, String key) {
        if (body == null || key == null || !body.has(key) || !body.get(key).isJsonPrimitive()) {
            return null;
        }
        try {
            return body.get(key).getAsBoolean();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Long getLong(JsonObject body, String key) {
        if (body == null || key == null || !body.has(key)) return null;
        try {
            if (body.get(key).isJsonPrimitive() && body.get(key).getAsJsonPrimitive().isNumber()) {
                return body.get(key).getAsLong();
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static int getInt(JsonObject body, String key, int defaultValue, int min, int max) {
        if (body == null || key == null || !body.has(key) || !body.get(key).isJsonPrimitive()) {
            return defaultValue;
        }

        int value;
        try {
            value = body.get(key).getAsInt();
        } catch (Exception ignored) {
            return defaultValue;
        }

        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }
}
