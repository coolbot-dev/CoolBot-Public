package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.api.v2.dto.RosterSummaryDTO;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.FederationUtils;
import dev.coolbot.bot.db.dbutils.RosterFeedbackUtils;
import dev.coolbot.bot.db.dbutils.RosterReminderUtils;
import dev.coolbot.bot.db.dbutils.RosterShowcaseConfigUtils;
import dev.coolbot.bot.db.dbutils.RosterUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.RosterShowcaseConfig;
import dev.coolbot.bot.db.objects.RosterFeedback;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.RosterActions;
import dev.coolbot.bot.utils.RosterDiscordMessageSync;
import dev.coolbot.bot.utils.RosterRoleLimits;
import dev.coolbot.bot.utils.RosterUtil;
import dev.coolbot.bot.services.federation.FederationVersusCapService;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public class RosterControllerV2 {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();

    /**
     * Checks if a member can view rosters.
     * A member can view if:
     * - They are the bot owner (operator routes only)
     * - view_role is not configured (everyone can view)
     * - They have any of the view_role, create_role, or manage_role roles
     */
    private static boolean canViewRoster(Request req, Member member, Guild guild) {
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return false;
        }
        GuildConfig guildConfig = guildManager.getConfig();
        
        GuildFeature rosterFeature = guildConfig.getFeature(GuildFeatureType.ROSTER);
        
        // If view_role is not configured, everyone can view
        List<String> viewRoleIds = rosterFeature.getOption("view_role").getValues();
        if (viewRoleIds.isEmpty()) {
            return true;
        }
        
        // Add create_role and manage_role to the list of allowed roles (OR logic)
        viewRoleIds.addAll(rosterFeature.getOption("create_role").getValues());
        viewRoleIds.addAll(rosterFeature.getOption("manage_role").getValues());
        
        // Check if member has any of the allowed roles
        for (String roleId : viewRoleIds) {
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

    /** Configured roster create + manage role IDs (may contain duplicates across options). */
    private static List<String> rosterCreateAndManageRoleIds(Guild guild) {
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return List.of();
        }
        GuildFeature rosterFeature = guildManager.getConfig().getFeature(GuildFeatureType.ROSTER);
        List<String> ids = new ArrayList<>();
        ids.addAll(rosterFeature.getOption("create_role").getValues());
        ids.addAll(rosterFeature.getOption("manage_role").getValues());
        return ids;
    }

    /** Resolved guild Role entities for roster staff (deduped by role ID). */
    private static List<Role> resolveRosterStaffRoles(Guild guild) {
        LinkedHashSet<String> seenIds = new LinkedHashSet<>(rosterCreateAndManageRoleIds(guild));
        List<Role> roles = new ArrayList<>();
        for (String roleId : seenIds) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                continue;
            }
            Role role = guild.getRoleById(roleId);
            if (role != null) {
                roles.add(role);
            }
        }
        return roles;
    }

    /**
     * Checks if a member can create or manage rosters (create_role or manage_role).
     * This checks the member's actual roles.
     * A member can create/manage if:
     * - They are the Discord guild owner (implicit full access), or
     * - They have any of the create_role roles
     * - They have any of the manage_role roles
     */
    private static boolean canCreateOrManageRoster(Member member, Guild guild) {
        if (member.isOwner()) {
            return true;
        }
        for (String roleId : rosterCreateAndManageRoleIds(guild)) {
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

    /**
     * Returns the list of roster managers (members who can create or manage rosters) for the guild.
     * Used by GET /api/v2/guilds/:guildid/rosters/context. Caller must have already validated guild and member.
     * @return list of APIMember, or null if requesting member does not have view permission
     */
    public static List<APIMember> getRosterManagersList(Guild guild, Member requestingMember, Request req) {
        if (!canViewRoster(req, requestingMember, guild)) {
            return null;
        }
        /*
         * Prefer union of Guild#getMembersWithRoles(Role) per configured staff role instead of scanning
         * guild#getMembers(): both are backed by the member cache, but JDA filters by role first so we do not
         * iterate the whole guild when only a handful of members hold roster roles.
         * Anyone not cached (including rarely-seen accounts) may still be missing until loaded (same as before).
         */
        LinkedHashMap<String, Member> byId = new LinkedHashMap<>();
        for (Role staffRole : resolveRosterStaffRoles(guild)) {
            try {
                for (Member m : guild.getMembersWithRoles(staffRole)) {
                    byId.putIfAbsent(m.getId(), m);
                }
            } catch (Exception e) {
                Log.warn(
                    "Roster managers list: failed scanning members for role "
                        + staffRole.getId()
                        + " (guild "
                        + guild.getId()
                        + "): "
                        + e.getMessage()
                );
            }
        }
        String ownerId = guild.getOwnerId();
        if (ownerId != null && !byId.containsKey(ownerId)) {
            try {
                Member ownerMember = guild.retrieveMemberById(ownerId).complete();
                byId.put(ownerId, ownerMember);
            } catch (Exception e) {
                Log.warn("Could not retrieve guild owner for roster managers list (guild " + guild.getId() + "): " + e.getMessage());
            }
        }
        List<APIMember> managers = new ArrayList<>();
        for (Member m : byId.values()) {
            if (canCreateOrManageRoster(m, guild)) {
                managers.add(new APIMember(m, true));
            }
        }
        return managers;
    }

    /**
     * Checks if a member can manage a specific roster.
     * A member can manage if:
     * - They are the owner of the roster
     * - They have any of the manage_role roles
     */
    private boolean canManageRoster(Request req, Member member, Roster roster, Guild guild) {
        // Check if member is the roster owner
        if (member.getId().equals(roster.getOwnerID())) {
            return true;
        }
        
        // Check if member has any of the manage roles
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return false;
        }
        GuildConfig guildConfig = guildManager.getConfig();
        
        List<String> manageRoleIds = guildConfig.getFeature(GuildFeatureType.ROSTER)
            .getOption("manage_role")
            .getValues();
        
        for (String roleId : manageRoleIds) {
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

    private boolean hasManageRole(Request req, Member member, Roster roster, Guild guild) {
        // Check if member has any of the manage roles
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return false;
        }
        GuildConfig guildConfig = guildManager.getConfig();

        List<String> manageRoleIds = guildConfig.getFeature(GuildFeatureType.ROSTER)
                .getOption("manage_role")
                .getValues();

        for (String roleId : manageRoleIds) {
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

    public RosterControllerV2() {
        Spark.get(path("/rosters/feedback-summary"), this::handleGetFeedbackSummary);
        Spark.get(path("/rosters/showcase-config/:guildid"), this::handleGetShowcaseConfig);
        Spark.post(path("/rosters/showcase-cache/invalidate/:guildid"), this::handleShowcaseCacheInvalidate);
        Spark.put(path("/rosters/showcase-config/:guildid"), this::handlePutShowcaseConfig);
        // More specific path first (archive) so :guildid does not capture "archive"
        Spark.get(path("/rosters/byguild/archive/:guildid"), this::handleGetArchiveRostersByGuild);
        Spark.get(path("/rosters/byguild/:guildid"), this::handleGetRostersByGuild);
    }

    private Object handleGetRoster(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String rosterId = req.params(":rosterid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/:rosterid", req);
            }
            
            // Fetch roster to get guildId
            Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Roster not found", "rosterid", "/rosters/:rosterid", req);
            }
            
            Roster roster = rosterOpt.get();
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/:rosterid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/:rosterid", req);
            }
            
            // Check view permission
            if (!canViewRoster(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view rosters", "user", "/rosters/:rosterid", req);
            }

            RosterUtil.hydrateOwnerFromGuild(roster, guild);
            return ApiResponse.success(roster, "/rosters/:rosterid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve roster", null, "/rosters/:rosterid", req);
        }
    }

    private Object handleGetArchiveRoster(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String rosterId = req.params(":rosterid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/archive/:rosterid", req);
            }
            
            Optional<Roster> rosterOpt = DBUtils.findArchiveRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Archive roster not found", "rosterid", "/rosters/archive/:rosterid", req);
            }
            
            Roster roster = rosterOpt.get();
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/archive/:rosterid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/archive/:rosterid", req);
            }
            
            // Check view permission
            if (!canViewRoster(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view rosters", "user", "/rosters/archive/:rosterid", req);
            }

            RosterUtil.hydrateOwnerFromGuild(roster, guild);
            return ApiResponse.success(roster, "/rosters/archive/:rosterid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve archive roster", null, "/rosters/archive/:rosterid", req);
        }
    }

    private Object handleUpdateRoster(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String rosterId = req.params(":rosterid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/:rosterid", req);
            }
            
            // Fetch existing roster
            Optional<Roster> existingOpt = DBUtils.findRosterByID(rosterId);
            if (existingOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Roster not found", "rosterid", "/rosters/:rosterid", req);
            }
            
            Roster existingRoster = existingOpt.get();
            Guild guild = Bot.jda.getGuildById(existingRoster.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/:rosterid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/:rosterid", req);
            }
            
            // Check manage permission
            if (!canManageRoster(req, member, existingRoster, guild)) {
                return ApiResponse.error("FORBIDDEN", "No permission to manage this roster", "user", "/rosters/:rosterid", req);
            }
            
            // Parse updated roster
            Roster updatedRoster = gson.fromJson(req.body(), Roster.class);
            
            // Security: Validate that roster ID and guild ID match (prevent ID tampering)
            if (!updatedRoster.getSnowflakeID().equals(rosterId)) {
                return ApiResponse.error("VALIDATION_ERROR", "Roster ID mismatch", "rosterid", "/rosters/:rosterid", req);
            }
            
            if (!updatedRoster.getGuildID().equals(existingRoster.getGuildID())) {
                return ApiResponse.error("VALIDATION_ERROR", "Guild ID cannot be changed", "guildid", "/rosters/:rosterid", req);
            }
            
            // Definition-only concurrency (join/leave do not bump rosterStructureUpdatedAt)
            long cStruct = updatedRoster.getRosterStructureUpdatedAt();
            long sStruct = existingRoster.getRosterStructureUpdatedAt();
            if (cStruct > 0 && sStruct > 0 && sStruct > cStruct) {
                return ApiResponse.error("CONFLICT", "A newer version of this roster exists", null, "/rosters/:rosterid", req);
            }

            // Whitelist validation (role names and VC group names)
            Optional<String> whitelistError = validateWhitelist(updatedRoster, guild);
            if (whitelistError.isPresent()) {
                return ApiResponse.error("VALIDATION_ERROR", whitelistError.get(), "roster", "/rosters/:rosterid", req);
            }

            Optional<String> roleLimitsError = RosterRoleLimits.validate(updatedRoster);
            if (roleLimitsError.isPresent()) {
                return ApiResponse.error("VALIDATION_ERROR", roleLimitsError.get(), "roster", "/rosters/:rosterid", req);
            }
            
            // Security: Prevent ownership changes - keep existing owner
            String existingOwnerId = existingRoster.getOwnerID();
            updatedRoster.setOwnerID(existingOwnerId);

            // Track what changed for changelog with old and new values
            java.util.List<dev.coolbot.bot.db.objects.RosterChangelog.FieldChange> changes = new java.util.ArrayList<>();
            
            if (!java.util.Objects.equals(existingRoster.getName(), updatedRoster.getName())) {
                changes.add(new dev.coolbot.bot.db.objects.RosterChangelog.FieldChange(
                    "name",
                    existingRoster.getName(),
                    updatedRoster.getName()
                ));
            }
            if (!java.util.Objects.equals(existingRoster.getDescription(), updatedRoster.getDescription())) {
                changes.add(new dev.coolbot.bot.db.objects.RosterChangelog.FieldChange(
                    "description",
                    existingRoster.getDescription(),
                    updatedRoster.getDescription()
                ));
            }
            if (!java.util.Objects.equals(existingRoster.getRondevous(), updatedRoster.getRondevous())) {
                changes.add(new dev.coolbot.bot.db.objects.RosterChangelog.FieldChange(
                    "location",
                    existingRoster.getRondevous(),
                    updatedRoster.getRondevous()
                ));
            }
            if (existingRoster.getStartTime() != updatedRoster.getStartTime()) {
                changes.add(new dev.coolbot.bot.db.objects.RosterChangelog.FieldChange(
                    "startTime",
                    String.valueOf(existingRoster.getStartTime()),
                    String.valueOf(updatedRoster.getStartTime())
                ));
            }
            if (existingRoster.getReadyTimeOffset() != updatedRoster.getReadyTimeOffset()) {
                changes.add(new dev.coolbot.bot.db.objects.RosterChangelog.FieldChange(
                    "readyTimeOffset",
                    String.valueOf(existingRoster.getReadyTimeOffset()),
                    String.valueOf(updatedRoster.getReadyTimeOffset())
                ));
            }
            if (!java.util.Objects.equals(existingRoster.getRoles(), updatedRoster.getRoles())) {
                changes.add(new dev.coolbot.bot.db.objects.RosterChangelog.FieldChange(
                    "roles",
                    gson.toJson(existingRoster.getRoles()),
                    gson.toJson(updatedRoster.getRoles())
                ));
            }
            if (!java.util.Objects.equals(existingRoster.getTags(), updatedRoster.getTags())) {
                changes.add(new dev.coolbot.bot.db.objects.RosterChangelog.FieldChange(
                    "tags",
                    existingRoster.getTags() != null ? String.join(", ", existingRoster.getTags()) : "",
                    updatedRoster.getTags() != null ? String.join(", ", updatedRoster.getTags()) : ""
                ));
            }
            if (!java.util.Objects.equals(existingRoster.getMediaUrl(), updatedRoster.getMediaUrl())) {
                String previousMedia = existingRoster.getMediaUrl() != null ? existingRoster.getMediaUrl() : "";
                String newMedia = updatedRoster.getMediaUrl() != null ? updatedRoster.getMediaUrl() : "";
                changes.add(new dev.coolbot.bot.db.objects.RosterChangelog.FieldChange(
                    "mediaUrl",
                    previousMedia,
                    newMedia
                ));
            }
            if (!java.util.Objects.equals(existingRoster.getRecurrence(), updatedRoster.getRecurrence())) {
                changes.add(new dev.coolbot.bot.db.objects.RosterChangelog.FieldChange(
                    "recurrence",
                    existingRoster.getRecurrence() != null ? gson.toJson(existingRoster.getRecurrence()) : "disabled",
                    updatedRoster.getRecurrence() != null ? gson.toJson(updatedRoster.getRecurrence()) : "disabled"
                ));
            }
            
            // Handle start time changes
            boolean startTimeChanged = existingRoster.getStartTime() != updatedRoster.getStartTime();
            
            updatedRoster.preserveMembershipStateFromExisting(existingRoster);
            updatedRoster.bumpRosterStructureRevision();
            // Keep embedded owner from DB, then align with ownerID from Discord (fixes stale owner vs ownerID after partial updates / legacy rows)
            updatedRoster.setOwner(existingRoster.getOwner());
            RosterUtil.hydrateOwnerFromGuild(updatedRoster, guild);
            updatedRoster.updateSelf();
            RealtimeEvents.publishRosterUpdated(existingRoster.getGuildID(), rosterId, "updated", uId, existingRoster, updatedRoster);
            
            // Record changelog
            if (!changes.isEmpty()) {
                dev.coolbot.bot.db.dbutils.RosterChangelogUtils.recordChange(rosterId, uId, changes);
            }
            
            // Update Discord message in background thread
            RosterDiscordMessageSync.updateDiscordMessageAsync(updatedRoster, guild);
            
            // Handle start time changes - only repost if position would change
            if (startTimeChanged && !updatedRoster.isDraft() && updatedRoster.getChannelID() != null) {
                boolean positionWouldChange = RosterUtil.wouldPositionChange(
                    guild, 
                    updatedRoster.getChannelID(), 
                    rosterId, 
                    existingRoster.getStartTime(), 
                    updatedRoster.getStartTime()
                );
                
                if (positionWouldChange) {
                    Log.info("API v2 - Update Roster: StartTime changed and position would change, triggering repost - rosterId=" + rosterId);
                    CompletableFuture.runAsync(() -> {
                        try {
                            RosterUtil.clearChannel(guild, updatedRoster.getChannelID());
                            RosterUtil.postToChannel(guild, updatedRoster.getChannelID());
                        } catch (Exception e) {
                            Log.error("API v2 - Update Roster: Error during repost - rosterId=" + rosterId);
                            Log.logStackTrace(e);
                        }
                    });
                } else {
                    Log.debug("API v2 - Update Roster: StartTime changed but position would not change, skipping repost - rosterId=" + rosterId);
                }
            }
            
            return ApiResponse.success("Roster updated successfully", "/rosters/:rosterid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update roster: " + e.getMessage(), null, "/rosters/:rosterid", req);
        }
    }

    private Object handleDeleteRoster(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String rosterId = req.params(":rosterid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/:rosterid", req);
            }
            
            Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Roster not found", "rosterid", "/rosters/:rosterid", req);
            }
            
            Roster roster = rosterOpt.get();
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/:rosterid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/:rosterid", req);
            }
            
            // Check manage permission
            if (!canManageRoster(req, member, roster, guild)) {
                return ApiResponse.error("FORBIDDEN", "No permission to delete this roster", "user", "/rosters/:rosterid", req);
            }

            if (!FederationUtils.findByLinkedRosterId(rosterId).isEmpty()) {
                return ApiResponse.error(
                    "FEDERATION_LINKED",
                    "This roster is linked to a federated operation. Unlink it in the federation dashboard, or complete/cancel the operation first.",
                    "rosterid",
                    "/rosters/:rosterid",
                    req
                );
            }
            
            DBUtils.deleteObject("roster", rosterId);
            RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "deleted", uId, roster);
            
            // Delete Discord message in background thread
            RosterDiscordMessageSync.deleteDiscordMessageAsync(roster, guild);
            
            return ApiResponse.success("Roster deleted successfully", "/rosters/:rosterid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to delete roster", null, "/rosters/:rosterid", req);
        }
    }

    private Object handleDeleteArchiveRoster(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String rosterId = req.params(":rosterid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/archive/:rosterid", req);
            }
            
            Optional<Roster> rosterOpt = DBUtils.findArchiveRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Archive roster not found", "rosterid", "/rosters/archive/:rosterid", req);
            }
            
            Roster roster = rosterOpt.get();
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/archive/:rosterid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/archive/:rosterid", req);
            }
            
            if (!RosterChecks.canManageAtGuildLevel(roster.getGuildID(), member)) {
                return ApiResponse.error(
                    "FORBIDDEN",
                    "A roster manage role is required to delete archived rosters",
                    "user",
                    "/rosters/archive/:rosterid",
                    req
                );
            }

            if (!FederationUtils.findByLinkedRosterId(rosterId).isEmpty()) {
                return ApiResponse.error(
                    "FEDERATION_LINKED",
                    "This roster is linked to a federated operation. Unlink it in the federation dashboard, or complete/cancel the operation first.",
                    "rosterid",
                    "/rosters/archive/:rosterid",
                    req
                );
            }
            
            DBUtils.deleteObject("roster_archive", rosterId);
            RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "archive_deleted", uId, roster);
            
            // Delete Discord message in background thread
            RosterDiscordMessageSync.deleteDiscordMessageAsync(roster, guild);
            
            return ApiResponse.success("Archive roster deleted successfully", "/rosters/archive/:rosterid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to delete archive roster", null, "/rosters/archive/:rosterid", req);
        }
    }

    private Object handleArchiveRoster(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String rosterId = req.params(":rosterid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/:rosterid/archive", req);
            }
            
            Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Roster not found", "rosterid", "/rosters/:rosterid/archive", req);
            }
            
            Roster roster = rosterOpt.get();
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/:rosterid/archive", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/:rosterid/archive", req);
            }
            
            // Check manage permission
            if (!canManageRoster(req, member, roster, guild)) {
                return ApiResponse.error("FORBIDDEN", "No permission to archive this roster", "user", "/rosters/:rosterid/archive", req);
            }

            if (!FederationUtils.findByLinkedRosterId(rosterId).isEmpty()) {
                return ApiResponse.error(
                    "FEDERATION_LINKED",
                    "This roster is linked to a federated operation. Unlink it in the federation dashboard, or complete/cancel the operation first.",
                    "rosterid",
                    "/rosters/:rosterid/archive",
                    req
                );
            }
            
            // Check if roster can be archived
            if (!RosterChecks.canArchive(roster)) {
                return ApiResponse.error("VALIDATION_ERROR", "Cannot archive roster that has been started but not ended", "rosterid", "/rosters/:rosterid/archive", req);
            }
            
            // Link voice timelines
            RosterActions.linkVoiceTimelines(roster);

            if(!roster.isStarted() && !roster.isDraft()){
                DBUtils.deleteObject("roster", roster.getSnowflakeID());
            } else {
                // Archive the roster
                DBUtils.archiveRoster(roster);
            }

            RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "archived", uId, roster);
            

            
            // Delete Discord message in background thread
            RosterDiscordMessageSync.deleteDiscordMessageAsync(roster, guild);
            
            return ApiResponse.success("Roster archived successfully", "/rosters/:rosterid/archive", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to archive roster: " + e.getMessage(), null, "/rosters/:rosterid/archive", req);
        }
    }

    private Object handleGetRostersByGuild(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/byguild/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/rosters/byguild/:guildid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/byguild/:guildid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/byguild/:guildid", req);
            }
            
            // Check view permission
            if (!canViewRoster(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view rosters", "user", "/rosters/byguild/:guildid", req);
            }
            
            // Parse query parameters
            int page = ParamValidator.getInt(req, "page", 1, 1, Integer.MAX_VALUE);
            int pageSize = ParamValidator.getInt(req, "pageSize", 50, 1, 200);
            boolean simple = Boolean.parseBoolean(req.queryParamOrDefault("simple", "false"));
            
            Boolean template = null;
            Boolean draft = null;
            Boolean linked = null;
            
            String templateStr = req.queryParams("template");
            if (templateStr != null) {
                template = Boolean.parseBoolean(templateStr);
            }
            
            String draftStr = req.queryParams("draft");
            if (draftStr != null) {
                draft = Boolean.parseBoolean(draftStr);
            }
            
            String linkedStr = req.queryParams("linked");
            if (linkedStr != null) {
                linked = Boolean.parseBoolean(linkedStr);
            }
            
            // Fetch rosters
            List<Roster> rosters = RosterUtils.findRostersByGuild(guildId, page, pageSize, template, draft, linked);
            long total = RosterUtils.countRostersByGuild(guildId, template, draft, linked);
            
            if (simple) {
                List<RosterSummaryDTO> summaries = new ArrayList<>();
                for (Roster roster : rosters) {
                    summaries.add(new RosterSummaryDTO(roster));
                }
                
                Map<String, Object> envelope = Map.of(
                    "items", summaries,
                    "page", page,
                    "pageSize", pageSize,
                    "total", total,
                    "hasMore", (page * pageSize) < total
                );
                return ApiResponse.success(envelope, "/rosters/byguild/:guildid", req);
            } else {
                Map<String, Object> envelope = Map.of(
                    "items", rosters,
                    "page", page,
                    "pageSize", pageSize,
                    "total", total,
                    "hasMore", (page * pageSize) < total
                );
                return ApiResponse.success(envelope, "/rosters/byguild/:guildid", req);
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve rosters", null, "/rosters/byguild/:guildid", req);
        }
    }

    private Object handleGetArchiveRostersByGuild(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/byguild/archive/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/rosters/byguild/archive/:guildid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/byguild/archive/:guildid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/byguild/archive/:guildid", req);
            }
            
            // Check view permission
            if (!canViewRoster(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view rosters", "user", "/rosters/byguild/archive/:guildid", req);
            }
            
            // Parse query parameters
            int page = ParamValidator.getInt(req, "page", 1, 1, Integer.MAX_VALUE);
            int pageSize = ParamValidator.getInt(req, "pageSize", 50, 1, 200);
            
            // Fetch archived rosters
            List<Roster> rosters = RosterUtils.findArchiveRostersByGuild(guildId, page, pageSize);
            long total = RosterUtils.countArchiveRostersByGuild(guildId);
            
            // Always use simple mode for archives to include attendedCount
            List<RosterSummaryDTO> summaries = new ArrayList<>();
            for (Roster roster : rosters) {
                summaries.add(new RosterSummaryDTO(roster));
            }
            
            Map<String, Object> envelope = Map.of(
                "items", summaries,
                "page", page,
                "pageSize", pageSize,
                "total", total,
                "hasMore", (page * pageSize) < total
            );
            return ApiResponse.success(envelope, "/rosters/byguild/archive/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve archive rosters", null, "/rosters/byguild/archive/:guildid", req);
        }
    }

    private Object handleGetShowcaseConfig(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/showcase-config/:guildid", req);
            }
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/showcase-config/:guildid", req);
            }
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/showcase-config/:guildid", req);
            }
            if (!canCreateOrManageRoster(member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to manage roster showcase", "user", "/rosters/showcase-config/:guildid", req);
            }
            Optional<RosterShowcaseConfig> config = RosterShowcaseConfigUtils.findByGuildId(guildId);
            if (config.isEmpty()) {
                Map<String, Object> empty = new HashMap<>();
                empty.put("guildId", guildId);
                empty.put("pageTitle", null);
                empty.put("pageDescription", null);
                empty.put("logoUrl", null);
                empty.put("rosters", Collections.emptyList());
                return ApiResponse.success(empty, "/rosters/showcase-config/:guildid", req);
            }
            RosterShowcaseConfig c = config.get();
            Map<String, Object> data = new HashMap<>();
            data.put("guildId", c.getGuildId());
            data.put("pageTitle", c.getPageTitle());
            data.put("pageDescription", c.getPageDescription());
            data.put("logoUrl", c.getLogoUrl());
            data.put("rosters", c.getRosters().stream()
                    .map(e -> Map.<String, Object>of(
                            "rosterId", e.getRosterId() != null ? e.getRosterId() : "",
                            "showCount", e.isShowCount(),
                            "showDuration", e.isShowDuration(),
                            "showDate", e.isShowDate()))
                    .collect(Collectors.toList()));
            return ApiResponse.success(data, "/rosters/showcase-config/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to get showcase config", null, "/rosters/showcase-config/:guildid", req);
        }
    }

    private Object handlePutShowcaseConfig(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/showcase-config/:guildid", req);
            }
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/showcase-config/:guildid", req);
            }
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/showcase-config/:guildid", req);
            }
            if (!canCreateOrManageRoster(member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to manage roster showcase", "user", "/rosters/showcase-config/:guildid", req);
            }
            Map<String, Object> body = gson.fromJson(req.body(), Map.class);
            if (body == null) body = new HashMap<>();
            RosterShowcaseConfig config = new RosterShowcaseConfig(guildId);
            if (body.get("pageTitle") != null) config.setPageTitle(body.get("pageTitle").toString());
            if (body.get("pageDescription") != null) config.setPageDescription(body.get("pageDescription").toString());
            if (body.get("logoUrl") != null) config.setLogoUrl(body.get("logoUrl").toString());
            List<RosterShowcaseConfig.RosterShowcaseEntry> entries = new ArrayList<>();
            if (body.get("rosters") instanceof List<?> list) {
                for (Object o : list) {
                    if (!(o instanceof Map)) continue;
                    Map<?, ?> m = (Map<?, ?>) o;
                    String rosterId = m.get("rosterId") != null ? m.get("rosterId").toString() : null;
                    if (rosterId == null || rosterId.isBlank()) continue;
                    Boolean showCount = m.get("showCount") instanceof Boolean b ? b : Boolean.FALSE;
                    Boolean showDuration = m.get("showDuration") instanceof Boolean b ? b : Boolean.FALSE;
                    Boolean showDate = m.get("showDate") instanceof Boolean b ? b : Boolean.FALSE;
                    entries.add(new RosterShowcaseConfig.RosterShowcaseEntry(rosterId, showCount, showDuration, showDate));
                }
                if (entries.size() > 10) entries = entries.subList(0, 10);
            }
            config.setRosters(entries);
            for (RosterShowcaseConfig.RosterShowcaseEntry e : config.getRosters()) {
                Optional<Roster> r = DBUtils.findRosterByID(e.getRosterId()).or(() -> DBUtils.findArchiveRosterByID(e.getRosterId()));
                if (r.isEmpty() || !guildId.equals(r.get().getGuildID())) {
                    return ApiResponse.error("VALIDATION_ERROR", "Roster " + e.getRosterId() + " not found or not in this guild", "rosters", "/rosters/showcase-config/:guildid", req);
                }
            }
            RosterShowcaseConfigUtils.upsert(config);
            PublicRostersController.invalidateCache(guildId);
            RealtimeEvents.publishRosterShowcaseUpdated(guildId, uId);
            return ApiResponse.success(Map.of("ok", true), "/rosters/showcase-config/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to save showcase config", null, "/rosters/showcase-config/:guildid", req);
        }
    }

    private Object handleShowcaseCacheInvalidate(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/showcase-cache/invalidate/:guildid", req);
            }
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/showcase-cache/invalidate/:guildid", req);
            }
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/showcase-cache/invalidate/:guildid", req);
            }
            if (!canCreateOrManageRoster(member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to invalidate showcase cache", "user", "/rosters/showcase-cache/invalidate/:guildid", req);
            }
            PublicRostersController.invalidateCache(guildId);
            return ApiResponse.success(Map.of("ok", true), "/rosters/showcase-cache/invalidate/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to invalidate cache", null, "/rosters/showcase-cache/invalidate/:guildid", req);
        }
    }

    private Object handleJoinRole(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String rosterId = req.params(":rosterid");
            String targetUserId = req.params(":userid");
            String roleId = req.params(":roleid");
            
            // Validate user can only join for themselves
            if (!uId.equals(targetUserId)) {
                return ApiResponse.error("FORBIDDEN", "You can only join roles for yourself", "userid", "/rosters/:rosterid/:userid/join/:roleid", req);
            }
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/:rosterid/:userid/join/:roleid", req);
            }
            
            // Fetch roster
            Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Roster not found", "rosterid", "/rosters/:rosterid/:userid/join/:roleid", req);
            }
            
            Roster roster = rosterOpt.get();
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/:rosterid/:userid/join/:roleid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/:rosterid/:userid/join/:roleid", req);
            }
            
            // Check view permission
            if (!canViewRoster(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view rosters", "user", "/rosters/:rosterid/:userid/join/:roleid", req);
            }
            
            // Validate role exists - use vcGroups structure
            Roster.RosterRole role = roster.findRoleById(roleId);
            if (role == null) {
                return ApiResponse.error("NOT_FOUND", "Role not found in this roster", "roleid", "/rosters/:rosterid/:userid/join/:roleid", req);
            }

            // Check role prerequisites
            if (role.getRequiredRoleIds() != null && !role.getRequiredRoleIds().isEmpty()) {
                boolean hasRequiredRole = false;
                StringBuilder roleNames = new StringBuilder();
                
                for (String requiredRoleId : role.getRequiredRoleIds()) {
                    net.dv8tion.jda.api.entities.Role discordRole = guild.getRoleById(requiredRoleId);
                    if (discordRole != null) {
                        if (roleNames.length() > 0) roleNames.append(", ");
                        roleNames.append("@").append(discordRole.getName());
                        
                        if (member.getRoles().contains(discordRole)) {
                            hasRequiredRole = true;
                        }
                    }
                }
                
                if (!hasRequiredRole) {
                    return ApiResponse.error("FORBIDDEN", 
                        "You need one of these roles to join " + role.getRoleName() + ": " + roleNames.toString(), 
                        "roleid", "/rosters/:rosterid/:userid/join/:roleid", req);
                }
            }
            
            // Check role capacity limit
            if (role != null && role.getMaxMembers() > 0) {
                int currentMembers = role.getMemberIDs().size();
                // Check if user is already in this role (switching from another role)
                boolean alreadyInRole = role.getMemberIDs().contains(uId);
                
                if (!alreadyInRole && currentMembers >= role.getMaxMembers()) {
                    return ApiResponse.error("FORBIDDEN",
                        role.getRoleName() + " is full! (" + currentMembers + " / " + role.getMaxMembers() + ")",
                        "roleid", "/rosters/:rosterid/:userid/join/:roleid", req);
                }
            }

            String versusCapErr = FederationVersusCapService.checkJoinAllowed(roster, uId);
            if (versusCapErr != null) {
                return ApiResponse.error("FORBIDDEN", versusCapErr, "roleid", "/rosters/:rosterid/:userid/join/:roleid", req);
            }
            
            // Remove user from all other roles
            roster = roster.removeUserFromRoles(uId);
            
            // Find which vcGroup this role belongs to
            String vcGroupId = null;
            String subRoleId = null;
            String actualRoleId = roleId;
            if (roster.getVcGroups() != null) {
                for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
                    if (vcGroup.getRoles().containsKey(roleId)) {
                        vcGroupId = vcGroup.getId();
                        actualRoleId = roleId;
                        break;
                    }
                    // Check sub-roles
                    for (Roster.RosterRole parentRole : vcGroup.getRoles().values()) {
                        if (parentRole.getSubRoles() != null && parentRole.getSubRoles().containsKey(roleId)) {
                            vcGroupId = vcGroup.getId();
                            subRoleId = roleId;
                            actualRoleId = parentRole.getId(); // Use parent role ID
                            break;
                        }
                    }
                    if (vcGroupId != null) break;
                }
            }
            
            // Add user to the specified role
            APIMember apiMember = new APIMember(member);
            if (vcGroupId != null) {
                roster = roster.addUserToRole(vcGroupId, actualRoleId, subRoleId, uId, apiMember, false);
            } else {
                // Fallback to deprecated method if vcGroup not found (shouldn't happen with migrated rosters)
                roster = roster.addUserToRole(roleId, uId, apiMember);
            }
            
            // Update roster in database
            roster.updateSelf();

            RealtimeEvents.publishRosterJoin(roster.getGuildID(), uId, roster.getSnowflakeID(), false, roleId);
            
            // Update Discord message in background thread
            RosterDiscordMessageSync.updateDiscordMessageAsync(roster, guild);
            
            return ApiResponse.success("Successfully joined role", "/rosters/:rosterid/:userid/join/:roleid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to join role: " + e.getMessage(), null, "/rosters/:rosterid/:userid/join/:roleid", req);
        }
    }

    private Object handleLeaveRole(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String rosterId = req.params(":rosterid");
            String targetUserId = req.params(":userid");
            String roleId = req.params(":roleid");
            
            // Validate user can only leave for themselves
            if (!uId.equals(targetUserId)) {
                return ApiResponse.error("FORBIDDEN", "You can only leave roles for yourself", "userid", "/rosters/:rosterid/:userid/leave/:roleid", req);
            }
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/:rosterid/:userid/leave/:roleid", req);
            }
            
            // Fetch roster
            Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Roster not found", "rosterid", "/rosters/:rosterid/:userid/leave/:roleid", req);
            }
            
            Roster roster = rosterOpt.get();
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/:rosterid/:userid/leave/:roleid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/:rosterid/:userid/leave/:roleid", req);
            }
            
            // Check view permission
            if (!canViewRoster(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view rosters", "user", "/rosters/:rosterid/:userid/leave/:roleid", req);
            }
            
            // Validate role exists - use vcGroups structure
            Roster.RosterRole role = roster.findRoleById(roleId);
            if (role == null) {
                return ApiResponse.error("NOT_FOUND", "Role not found in this roster", "roleid", "/rosters/:rosterid/:userid/leave/:roleid", req);
            }
            
            // Check if user is in this role
            if (!role.isUserMember(uId)) {
                return ApiResponse.error("VALIDATION_ERROR", "User is not in this role", "roleid", "/rosters/:rosterid/:userid/leave/:roleid", req);
            }
            
            // Remove user from the specified role
            roster = roster.removeUserFromRole(roleId, uId);
            
            // Check if user is no longer in any role, if so clean up reminders
            // Search vcGroups structure
            boolean stillInRoster = false;
            if (roster.getVcGroups() != null) {
                for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
                    for (Roster.RosterRole rosterRole : vcGroup.getRoles().values()) {
                        if (rosterRole.getMemberIDs().contains(uId)) {
                            stillInRoster = true;
                            break;
                        }
                        // Check sub-roles
                        if (rosterRole.getSubRoles() != null) {
                            for (Roster.RosterRole subRole : rosterRole.getSubRoles().values()) {
                                if (subRole.getMemberIDs().contains(uId)) {
                                    stillInRoster = true;
                                    break;
                                }
                            }
                        }
                        if (stillInRoster) break;
                    }
                    if (stillInRoster) break;
                }
            }
            if (!stillInRoster) {
                RosterReminderUtils.deleteRosterReminder(uId, rosterId);
            }
            
            // Update roster in database (analytics cleanup happens in removeUserFromRole)
            roster.updateSelf();

            RealtimeEvents.publishRosterLeave(roster.getGuildID(), uId, roster.getSnowflakeID());
            
            // Update Discord message in background thread
            RosterDiscordMessageSync.updateDiscordMessageAsync(roster, guild);
            
            return ApiResponse.success("Successfully left role", "/rosters/:rosterid/:userid/leave/:roleid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to leave role: " + e.getMessage(), null, "/rosters/:rosterid/:userid/leave/:roleid", req);
        }
    }
    private Object handleGetRosterManagers(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/managers/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/rosters/managers/:guildid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/managers/:guildid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/managers/:guildid", req);
            }
            
            // Check view permission
            if (!canViewRoster(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view rosters", "user", "/rosters/managers/:guildid", req);
            }
            
            // Get all guild members
            List<Member> allMembers = guild.getMembers();
            
            // Filter members who can create or manage rosters (>=create permission)
            List<APIMember> managers = new ArrayList<>();
            for (Member m : allMembers) {
                if (canCreateOrManageRoster(m, guild)) {
                    managers.add(new APIMember(m, true));
                }
            }
            
            Map<String, Object> response = Map.of(
                "managers", managers,
                "total", managers.size(),
                "guildId", guildId
            );
            
            return ApiResponse.success(response, "/rosters/managers/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve roster managers: " + e.getMessage(), null, "/rosters/managers/:guildid", req);
        }
    }

    private Object handleGetBannedWords(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/banned-words/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/rosters/banned-words/:guildid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/banned-words/:guildid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/banned-words/:guildid", req);
            }
            
            // Check view permission
            if (!canViewRoster(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view rosters", "user", "/rosters/banned-words/:guildid", req);
            }
            
            // Get the roster feature configuration
            GuildManager guildManager = Bot.guildManagers.get(guild.getId());
            if (guildManager == null) {
                return ApiResponse.error("NOT_FOUND", "Guild manager not found", "guild", "/rosters/banned-words/:guildid", req);
            }
            
            GuildConfig guildConfig = guildManager.getConfig();
            GuildFeature rosterFeature = guildConfig.getFeature(GuildFeatureType.ROSTER);
            if (rosterFeature == null) {
                return ApiResponse.error("NOT_FOUND", "Roster feature not enabled", "feature", "/rosters/banned-words/:guildid", req);
            }
            
            // Get banned words and whitelists from the feature options; filter out placeholders (e.g. from getOption fallback or default values)
            List<String> bannedWords = filterOptionValues(rosterFeature.getOption("banned_role_name_words").getValues());
            List<String> whitelistedRoleNames = filterOptionValues(rosterFeature.getOption("whitelisted_role_names").getValues());
            List<String> whitelistedVcGroupNames = filterOptionValues(rosterFeature.getOption("whitelisted_vcgroup_names").getValues());

            Map<String, Object> response = new HashMap<>();
            response.put("bannedWords", bannedWords);
            response.put("guildId", guildId);
            response.put("whitelistedRoleNames", whitelistedRoleNames);
            response.put("whitelistedVcGroupNames", whitelistedVcGroupNames);

            return ApiResponse.success(response, "/rosters/banned-words/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve banned words: " + e.getMessage(), null, "/rosters/banned-words/:guildid", req);
        }
    }

    private Object handleGetRosterNames(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");

            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/roster-names/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/rosters/roster-names/:guildid", req);
            }

            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/roster-names/:guildid", req);
            }

            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/roster-names/:guildid", req);
            }

            if (!canViewRoster(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view rosters", "user", "/rosters/roster-names/:guildid", req);
            }

            Set<String> roleNames = new TreeSet<>();
            Set<String> vcGroupNames = new TreeSet<>();
            List<Roster> active = DBUtils.findRostersByServer(guildId);
            for (Roster r : active) collectRosterRoleAndVcGroupNames(r, roleNames, vcGroupNames);

            Map<String, Object> response = new HashMap<>();
            response.put("roleNames", new ArrayList<>(roleNames));
            response.put("vcGroupNames", new ArrayList<>(vcGroupNames));
            return ApiResponse.success(response, "/rosters/roster-names/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve roster names: " + e.getMessage(), null, "/rosters/roster-names/:guildid", req);
        }
    }

    private void collectRosterRoleAndVcGroupNames(Roster roster, Set<String> roleNames, Set<String> vcGroupNames) {
        if (roster.getVcGroups() == null) return;
        for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
            if (vcGroup.getName() != null && !vcGroup.getName().isEmpty()) {
                vcGroupNames.add(vcGroup.getName());
            }
            if (vcGroup.getRoles() == null) continue;
            for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                if (role.getRoleName() != null && !role.getRoleName().isEmpty()) {
                    roleNames.add(role.getRoleName());
                }
                if (role.getSubRoles() != null) {
                    for (Roster.RosterRole sub : role.getSubRoles().values()) {
                        if (sub.getRoleName() != null && !sub.getRoleName().isEmpty()) {
                            roleNames.add(sub.getRoleName());
                        }
                    }
                }
            }
        }
    }

    /** Removes placeholder values (unknown, DEFAULT_VALUE, null, empty) from option value lists. */
    private static List<String> filterOptionValues(List<String> values) {
        if (values == null) return Collections.emptyList();
        return values.stream()
                .filter(v -> v != null && !v.trim().isEmpty()
                        && !"unknown".equalsIgnoreCase(v.trim())
                        && !"DEFAULT_VALUE".equalsIgnoreCase(v.trim()))
                .collect(Collectors.toList());
    }

    /** Returns error message if roster violates whitelist; empty if valid or whitelists not configured. */
    private Optional<String> validateWhitelist(Roster roster, Guild guild) {
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) return Optional.empty();
        GuildFeature rosterFeature = guildManager.getConfig().getFeature(GuildFeatureType.ROSTER);
        if (rosterFeature == null) return Optional.empty();
        List<String> allowedRoleNames = filterOptionValues(rosterFeature.getOption("whitelisted_role_names").getValues());
        List<String> allowedVcGroupNames = filterOptionValues(rosterFeature.getOption("whitelisted_vcgroup_names").getValues());
        if (allowedRoleNames.isEmpty() && allowedVcGroupNames.isEmpty()) return Optional.empty();

        Set<String> allowedRoleLower = new HashSet<>();
        for (String s : allowedRoleNames) {
            if (s != null && !s.isEmpty()) allowedRoleLower.add(s.trim().toLowerCase(Locale.ROOT));
        }
        Set<String> allowedVcGroupLower = new HashSet<>();
        for (String s : allowedVcGroupNames) {
            if (s != null && !s.isEmpty()) allowedVcGroupLower.add(s.trim().toLowerCase(Locale.ROOT));
        }

        if (roster.getVcGroups() != null) {
            for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
                String vcName = vcGroup.getName();
                if (vcName != null && !vcName.isEmpty() && !allowedVcGroupNames.isEmpty()) {
                    if (!allowedVcGroupLower.contains(vcName.trim().toLowerCase(Locale.ROOT))) {
                        return Optional.of("VC group name '" + vcName + "' is not in the allowed list.");
                    }
                }
                if (vcGroup.getRoles() == null) continue;
                for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                    String roleName = role.getRoleName();
                    if (roleName != null && !roleName.isEmpty() && !allowedRoleNames.isEmpty()) {
                        if (!allowedRoleLower.contains(roleName.trim().toLowerCase(Locale.ROOT))) {
                            return Optional.of("Role name '" + roleName + "' is not in the allowed list.");
                        }
                    }
                    if (role.getSubRoles() != null) {
                        for (Roster.RosterRole sub : role.getSubRoles().values()) {
                            String subName = sub.getRoleName();
                            if (subName != null && !subName.isEmpty() && !allowedRoleNames.isEmpty()) {
                                if (!allowedRoleLower.contains(subName.trim().toLowerCase(Locale.ROOT))) {
                                    return Optional.of("Role name '" + subName + "' is not in the allowed list.");
                                }
                            }
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    private Object handleTransferRoster(Request req, Response res) {
        try {
            Log.info("=== TRANSFER ROSTER START ===");
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String rosterId = req.params(":rosterid");
            String oldOwnerId = req.params(":oldOwnerId");
            String newOwnerId = req.params(":newOwnerId");
            
            Log.info("Transfer params - rosterId: " + rosterId + ", oldOwnerId: " + oldOwnerId + ", newOwnerId: " + newOwnerId + ", requester: " + uId);
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            // Roster IDs are UUIDs (16 hex chars), not snowflakes, so use require() instead
            ParamValidationResult rosterCheck = ParamValidator.require(rosterId, "Roster ID");
            ParamValidationResult oldOwnerCheck = ParamValidator.requireSnowflake(oldOwnerId, "Old Owner ID");
            ParamValidationResult newOwnerCheck = ParamValidator.requireSnowflake(newOwnerId, "New Owner ID");
            
            Log.info("Validation checks - user: " + userCheck.isOk() + ", roster: " + rosterCheck.isOk() + ", oldOwner: " + oldOwnerCheck.isOk() + ", newOwner: " + newOwnerCheck.isOk());
            
            if (!userCheck.isOk()) {
                Log.info("Returning validation error for user");
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
            }
            if (!rosterCheck.isOk()) {
                Log.info("Returning validation error for roster");
                return ApiResponse.error("VALIDATION_ERROR", rosterCheck.getError(), "rosterid", "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
            }
            if (!oldOwnerCheck.isOk()) {
                Log.info("Returning validation error for oldOwner");
                return ApiResponse.error("VALIDATION_ERROR", oldOwnerCheck.getError(), "oldOwnerId", "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
            }
            if (!newOwnerCheck.isOk()) {
                Log.info("Returning validation error for newOwner");
                return ApiResponse.error("VALIDATION_ERROR", newOwnerCheck.getError(), "newOwnerId", "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
            }
            
            // Fetch roster
            Log.info("Fetching roster from database: " + rosterId);
            Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                Log.info("Roster not found");
                return ApiResponse.error("NOT_FOUND", "Roster not found", "rosterid", "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
            }
            
            Roster roster = rosterOpt.get();
            Log.info("Roster found - current ownerID: " + roster.getOwnerID() + ", guildID: " + roster.getGuildID());
            
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                Log.info("Guild not found: " + roster.getGuildID());
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                Log.info("Requester not a member of guild");
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
            }
            
            // Verify oldOwnerId matches current roster owner
            Log.info("Checking oldOwner match - current: " + roster.getOwnerID() + ", provided: " + oldOwnerId);
            if (!roster.getOwnerID().equals(oldOwnerId)) {
                Log.info("Old owner mismatch");
                return ApiResponse.error("VALIDATION_ERROR", "Old owner ID does not match current roster owner", "oldOwnerId", "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
            }
            
            // Check permission: requester must be the current owner OR have manage_role
            boolean canTransfer = false;
            if (member.getId().equals(oldOwnerId)) {
                canTransfer = true;
                Log.info("Transfer allowed - requester is current owner");
            } else if (canManageRoster(req, member, roster, guild)) {
                canTransfer = true;
                Log.info("Transfer allowed - requester has manage_role");
            } else {
                Log.info("Transfer denied - insufficient permissions");
            }
            
            if (!canTransfer) {
                return ApiResponse.error("FORBIDDEN", "No permission to transfer this roster. You must be the current owner or have manage_role", "user", "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
            }
            
            // Verify new owner is a member of the guild
            Log.info("Verifying new owner is guild member: " + newOwnerId);
            Member newOwnerMember = guild.getMemberById(newOwnerId);
            if (newOwnerMember == null) {
                Log.info("New owner not found in guild");
                return ApiResponse.error("NOT_FOUND", "New owner is not a member of this guild", "newOwnerId", "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
            }
            
            // Prevent transferring to the same owner
            if (oldOwnerId.equals(newOwnerId)) {
                Log.info("Attempted to transfer to same owner");
                return ApiResponse.error("VALIDATION_ERROR", "New owner must be different from current owner", "newOwnerId", "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
            }
            
            // Update roster owner
            Log.info("Transferring roster " + rosterId + " from " + oldOwnerId + " to " + newOwnerId);
            Log.info("Before update - Current ownerID: " + roster.getOwnerID() + ", owner object exists: " + (roster.getOwner() != null));
            
            roster.setOwnerID(newOwnerId);
            roster.setOwner(new APIMember(newOwnerMember));
            
            Log.info("After setting in memory - ownerID: " + roster.getOwnerID() + ", owner object exists: " + (roster.getOwner() != null));
            
            // updateSelf() will automatically set lastUpdated, but we set it explicitly for clarity
            roster.setLastUpdated(System.currentTimeMillis());
            roster.bumpRosterStructureRevision();
            
            // Update the roster in the database
            roster.updateSelf();
            Log.info("Called updateSelf() for roster " + rosterId);

            RealtimeEvents.publishRosterOwnershipTransferred(roster.getGuildID(), roster.getSnowflakeID(), uId, newOwnerId, roster);
            
            // Verify the update persisted by reloading the roster
            Optional<Roster> verifyRoster = DBUtils.findRosterByID(rosterId);
            if (verifyRoster.isEmpty()) {
                Log.error("Roster " + rosterId + " not found after update attempt");
                return ApiResponse.error("INTERNAL_ERROR", "Roster disappeared after update", null, "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
            }
            
            Log.info("After reload - ownerID: " + verifyRoster.get().getOwnerID() + ", owner object exists: " + (verifyRoster.get().getOwner() != null));
            
            if (!verifyRoster.get().getOwnerID().equals(newOwnerId)) {
                Log.error("Failed to persist roster owner transfer. Roster ID: " + rosterId + 
                          ", Expected owner: " + newOwnerId + ", Actual owner: " + verifyRoster.get().getOwnerID());
                return ApiResponse.error("INTERNAL_ERROR", "Failed to persist roster ownership transfer", null, "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
            }
            
            Log.info("Successfully transferred roster " + rosterId + " to new owner " + newOwnerId);
            
            // Use the verified roster for Discord update
            roster = verifyRoster.get();
            
            // Update Discord message in background thread
            RosterDiscordMessageSync.updateDiscordMessageAsync(roster, guild);
            
            // Send DM notification to new owner in background thread
            sendTransferNotificationAsync(newOwnerMember, member, roster);
            
            return ApiResponse.success("Roster ownership transferred successfully", "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to transfer roster: " + e.getMessage(), null, "/rosters/transfer/:rosterid/:oldOwnerId/:newOwnerId", req);
        }
    }

    private Object handleGetChangelog(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String rosterId = req.params(":rosterid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/changelog/:rosterid", req);
            }
            
            // Fetch roster to get guild ID
            Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                // Try archived rosters
                rosterOpt = DBUtils.findArchiveRosterByID(rosterId);
                if (rosterOpt.isEmpty()) {
                    return ApiResponse.error("NOT_FOUND", "Roster not found", "rosterid", "/rosters/changelog/:rosterid", req);
                }
            }
            
            Roster roster = rosterOpt.get();
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/changelog/:rosterid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/changelog/:rosterid", req);
            }
            
            // Check view permission
            if (!canViewRoster(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view rosters", "user", "/rosters/changelog/:rosterid", req);
            }
            
            // Get changelog
            java.util.List<dev.coolbot.bot.db.objects.RosterChangelog> changelog = 
                dev.coolbot.bot.db.dbutils.RosterChangelogUtils.getChangelog(rosterId);
            
            return ApiResponse.success(changelog, "/rosters/changelog/:rosterid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve changelog: " + e.getMessage(), null, "/rosters/changelog/:rosterid", req);
        }
    }

    /**
     * Sends a DM notification to the new roster owner about the transfer.
     * This is a fire-and-forget operation that doesn't wait for completion.
     */
    private void sendTransferNotificationAsync(Member newOwner, Member transferrer, Roster roster) {
        try {
            newOwner.getUser().openPrivateChannel().queue(
                channel -> {
                    String message = String.format(
                        "**Roster Ownership Transferred**\n\n" +
                        "The roster **%s** has been transferred to you by %s.\n\n" +
                        "You are now the owner of this roster.",
                        roster.getName(),
                        transferrer.getEffectiveName()
                    );
                    channel.sendMessage(message).queue(
                        success -> Log.info("Sent roster transfer notification to " + newOwner.getId()),
                        failure -> Log.info("Failed to send roster transfer notification to " + newOwner.getId() + ": " + failure.getMessage())
                    );
                },
                failure -> Log.info("Could not open DM channel for " + newOwner.getId() + ": " + failure.getMessage())
            );
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
    }

    private Object handleGetFeedback(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String rosterId = req.params(":rosterid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult rosterCheck = ParamValidator.require(rosterId, "Roster ID");
            
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/feedback/:rosterid", req);
            }
            if (!rosterCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", rosterCheck.getError(), "rosterid", "/rosters/feedback/:rosterid", req);
            }
            
            // Fetch roster (check archive only since feedback is for ended rosters)
            Optional<Roster> rosterOpt = DBUtils.findArchiveRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                // Also check active rosters in case they have feedback
                rosterOpt = DBUtils.findRosterByID(rosterId);
            }
            
            if (rosterOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Roster not found", "rosterid", "/rosters/feedback/:rosterid", req);
            }
            
            Roster roster = rosterOpt.get();
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/feedback/:rosterid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/feedback/:rosterid", req);
            }
            
            // Check if user is owner or has manage permission
            boolean canSeeFeedback = roster.getOwnerID().equals(uId) || hasManageRole(req, member, roster, guild);
            
            if (!canSeeFeedback) {
                return ApiResponse.error("FORBIDDEN", "Only roster owners and managers can view feedback", "user", "/rosters/feedback/:rosterid", req);
            }
            
            // Get feedback
            java.util.List<dev.coolbot.bot.db.objects.RosterFeedback> feedback = 
                dev.coolbot.bot.db.dbutils.RosterFeedbackUtils.getFeedbackForRoster(rosterId);
            
            double avgRating = dev.coolbot.bot.db.dbutils.RosterFeedbackUtils.getAverageRating(rosterId);
            
            // Build response with feedback and average rating
            java.util.Map<String, Object> responseData = new java.util.HashMap<>();
            responseData.put("feedback", feedback);
            responseData.put("averageRating", avgRating);
            responseData.put("totalFeedback", feedback.size());
            
            return ApiResponse.success(responseData, "/rosters/feedback/:rosterid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve feedback: " + e.getMessage(), null, "/rosters/feedback/:rosterid", req);
        }
    }

    private Object handleDeleteFeedback(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String rosterId = req.params(":rosterid");
            String feedbackId = req.params(":feedbackid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult rosterCheck = ParamValidator.require(rosterId, "Roster ID");
            ParamValidationResult feedbackCheck = ParamValidator.require(feedbackId, "Feedback ID");
            
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/feedback/:rosterid/:feedbackid", req);
            }
            if (!rosterCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", rosterCheck.getError(), "rosterid", "/rosters/feedback/:rosterid/:feedbackid", req);
            }
            if (!feedbackCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", feedbackCheck.getError(), "feedbackid", "/rosters/feedback/:rosterid/:feedbackid", req);
            }
            
            // Fetch roster (check archive only since feedback is for ended rosters)
            Optional<Roster> rosterOpt = DBUtils.findArchiveRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                // Also check active rosters in case they have feedback
                rosterOpt = DBUtils.findRosterByID(rosterId);
            }
            
            if (rosterOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Roster not found", "rosterid", "/rosters/feedback/:rosterid/:feedbackid", req);
            }
            
            Roster roster = rosterOpt.get();
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/feedback/:rosterid/:feedbackid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/feedback/:rosterid/:feedbackid", req);
            }
            
            // Check if user has manage permission (owners cannot delete feedback, only managers)
            boolean canManageFeedback = RosterChecks.canManage(roster, member);
            
            if (!canManageFeedback) {
                return ApiResponse.error("FORBIDDEN", "Only roster managers can delete feedback", "user", "/rosters/feedback/:rosterid/:feedbackid", req);
            }
            
            // Verify feedback exists and belongs to this roster
            List<RosterFeedback> feedbackList = RosterFeedbackUtils.getFeedbackForRoster(rosterId);
            boolean feedbackExists = feedbackList.stream()
                    .anyMatch(f -> f.getSnowflakeID().equals(feedbackId));
            
            if (!feedbackExists) {
                return ApiResponse.error("NOT_FOUND", "Feedback not found", "feedbackid", "/rosters/feedback/:rosterid/:feedbackid", req);
            }
            
            // Delete feedback
            boolean deleted = RosterFeedbackUtils.deleteFeedback(feedbackId);
            if (!deleted) {
                return ApiResponse.error("INTERNAL_ERROR", "Failed to delete feedback", null, "/rosters/feedback/:rosterid/:feedbackid", req);
            }
            
            return ApiResponse.success("Feedback deleted successfully", "/rosters/feedback/:rosterid/:feedbackid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to delete feedback: " + e.getMessage(), null, "/rosters/feedback/:rosterid/:feedbackid", req);
        }
    }

    private Object handlePublishRoster(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String rosterId = req.params(":rosterid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/publish/:rosterid", req);
            }
            
            // Fetch roster
            Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Roster not found", "rosterid", "/rosters/publish/:rosterid", req);
            }
            
            Roster roster = rosterOpt.get();
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/rosters/publish/:rosterid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/rosters/publish/:rosterid", req);
            }
            
            // Check manage permission
            if (!canManageRoster(req, member, roster, guild)) {
                return ApiResponse.error("FORBIDDEN", "No permission to publish this roster", "user", "/rosters/publish/:rosterid", req);
            }
            
            // Get default_channel from guild config
            GuildManager guildManager = Bot.guildManagers.get(guild.getId());
            if (guildManager == null) {
                return ApiResponse.error("INTERNAL_ERROR", "Guild manager not found", "guild", "/rosters/publish/:rosterid", req);
            }
            
            GuildConfig guildConfig = guildManager.getConfig();
            String defaultChannelId = guildConfig.getFeature(GuildFeatureType.ROSTER)
                .getOption("default_channel")
                .getValue();
            
            if (defaultChannelId == null || defaultChannelId.equals("DEFAULT_VALUE") || defaultChannelId.equals("unknown")) {
                return ApiResponse.error("VALIDATION_ERROR", "No default roster channel configured for this guild", "channel", "/rosters/publish/:rosterid", req);
            }
            
            net.dv8tion.jda.api.entities.channel.concrete.TextChannel channel = guild.getTextChannelById(defaultChannelId);
            if (channel == null) {
                return ApiResponse.error("NOT_FOUND", "Default roster channel not found", "channel", "/rosters/publish/:rosterid", req);
            }
            
            // Set roster as not draft and set channel
            roster.setDraft(false);
            roster.setChannelID(defaultChannelId);
            roster.bumpRosterStructureRevision();
            
            // Post the roster message
            try {
                channel.sendMessage("").useComponentsV2().setComponents(roster.asContainer()).queue(message -> {
                    roster.setMessageID(message.getId());
                    roster.bumpRosterStructureRevision();
                    roster.updateSelf();
                    RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "published", uId, roster);
                    Log.info("Published roster " + rosterId + " to channel " + defaultChannelId);
                }, failure -> {
                    Log.error("Failed to publish roster " + rosterId + ": " + failure.getMessage());
                });
                
                // Update roster immediately (messageID will be set async)
                roster.updateSelf();
                
                return ApiResponse.success("Roster published successfully", "/rosters/publish/:rosterid", req);
            } catch (Exception e) {
                Log.logStackTrace(e);
                return ApiResponse.error("INTERNAL_ERROR", "Failed to post roster message: " + e.getMessage(), null, "/rosters/publish/:rosterid", req);
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to publish roster: " + e.getMessage(), null, "/rosters/publish/:rosterid", req);
        }
    }

    private Object handleGetFeedbackSummary(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/rosters/feedback-summary", req);
            }
            
            String rosterIdsParam = req.queryParams("rosterIds");
            if (rosterIdsParam == null || rosterIdsParam.trim().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Missing rosterIds parameter", "rosterIds", "/rosters/feedback-summary", req);
            }

            String[] rosterIds = rosterIdsParam.split(",");
            java.util.Map<String, java.util.Map<String, Object>> summaries = new java.util.HashMap<>();

            for (String rosterId : rosterIds) {
                rosterId = rosterId.trim();
                if (rosterId.isEmpty()) continue;

                try {
                    java.util.List<dev.coolbot.bot.db.objects.RosterFeedback> feedbackList = 
                        dev.coolbot.bot.db.dbutils.RosterFeedbackUtils.getFeedbackForRoster(rosterId);
                    
                    java.util.Map<String, Object> summary = new java.util.HashMap<>();
                    if (feedbackList.isEmpty()) {
                        summary.put("count", 0);
                        summary.put("averageRating", null);
                    } else {
                        int totalRating = 0;
                        for (dev.coolbot.bot.db.objects.RosterFeedback feedback : feedbackList) {
                            totalRating += feedback.getRating();
                        }
                        double avgRating = (double) totalRating / feedbackList.size();
                        
                        summary.put("count", feedbackList.size());
                        summary.put("averageRating", Math.round(avgRating * 10.0) / 10.0); // Round to 1 decimal
                    }
                    
                    summaries.put(rosterId, summary);
                } catch (Exception e) {
                    // If feedback fetch fails for one roster, continue with others
                    Log.logStackTrace(e);
                }
            }

            return ApiResponse.success(summaries, "/rosters/feedback-summary", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve feedback summaries: " + e.getMessage(), null, "/rosters/feedback-summary", req);
        }
    }

    private String path(String endpoint) {
        return URL_SLUG + endpoint;
    }
}
