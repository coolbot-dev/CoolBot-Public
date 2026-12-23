package dev.coolbot.bot.api.v1.controllers;

import com.google.gson.Gson;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.dataobject.APIGuild;
import dev.coolbot.bot.api.v1.dataobject.APIObject;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.TrackrKill;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.TicketService;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.internal.utils.Checks;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.*;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.model.Updates;
import org.bson.Document;

public class UserController {
    private static final String URL_SLUG = "/api/v1";
    private static final Gson gson = GsonUtils.getGson();

    public UserController() {
        Spark.get(path("/users/memberships/manage"), this::handleUserMembershipsManage);
        Spark.get(path("/users/memberships/rosters"), this::handleUserMembershipsRosters);
        Spark.get(path("/users/memberships/timelines"), this::handleUserMembershipsTimelines);
        Spark.get(path("/users/memberships/combinedpermissions"), this::handleUserMembershipsCombinedPermissions);
        Spark.get(path("/users/memberships/bulkpermissions"), this::handleUserMembershipsBulkPermissions);
        Spark.get(path("/users/compboards"), this::getUserCompboards);
        Spark.get(path("/users/config"), this::getUserConfig);
        Spark.get(path("/users/storage"), this::getUserStorage);
        Spark.put(path("/users/compboards"), this::putUserCompboards);
        Spark.get(path("/users/isowner"), this::isUserOwner);
        Spark.get(path("/users/trackr"), this::handleGetTrackr);
        Spark.get(path("/users/istrackr"), this::isTrackr);
    }


    private Object handleGetTrackr(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);

            ParamValidationResult rawCheck = ParamValidator.requireSnowflake(uIdRaw, "User ID");
            String uId;
            if(rawCheck.isOk()){
                uId = uIdRaw;
            } else {
               uId = ParamValidator.convertUserID(uIdRaw);
            }
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return getErrorJSON(userCheck.getError());

            try {
                List<TrackrKill> kills = DBUtils.findTrackrKillsByUserID(uId);

                if(kills.isEmpty()){
                    return getErrorJSON("This user has no TrackR kills");
                }
                return gson.toJson(kills);

            } catch (Exception e) {
                Log.logStackTrace(e);
            }
        } catch (Exception e){
            Log.logStackTrace(e);
        }
        res.status(500);
        return res;
    }

    private Object handleUserMembershipsManage(Request req, Response res) {
        List<APIObject> guilds = new ArrayList<>();
        String idRaw = JwtUtils.extractUserId(req);
        String id = ParamValidator.convertUserID(idRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(id, "User ID");
        if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/users/memberships/manage");

        try {
            for (Guild guild : Bot.jda.getUserById(id).getMutualGuilds()) {
                Member member = guild.getMemberById(id);
                if (member != null) {
                    if (Authz.canManageServer(member)) {
                        guilds.add(new APIGuild(guild));
                    }
                }
            }
        } catch (NullPointerException e) {
            return ApiResponse.error("INTERNAL_ERROR", "Error getting mutual guilds!", null, "/users/memberships/manage");
        }
        return ApiResponse.success(guilds, "/users/memberships/manage");
    }

    private Object isUserOwner(Request req, Response res) {
        String idRaw = JwtUtils.extractUserId(req);
        String id = ParamValidator.convertUserID(idRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(id, "User ID");
        if (!userCheck.isOk()) {
            Log.warn("OwnerCheck /users/isowner invalid user id: " + userCheck.getError());
            return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/users/isowner");
        }

        boolean isOwner = id.equals(Bot.config.getOwnerID());
        return ApiResponse.success(isOwner, "/users/isowner");
    }

    private Object getUserConfig(Request req, Response res) {
        String idRaw = JwtUtils.extractUserId(req);
        String id = ParamValidator.convertUserID(idRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(id, "User ID");
        if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/users/config");

        UserConfig userConfig = UsersUtils.findUserByID(id);
        if (userConfig == null) {
            return ApiResponse.error("NOT_FOUND", "User not found", "user", "/users/config");
        }

        userConfig.setSpotifyAccessCode(null);
        userConfig.setSpotifyRefreshCode(null);
        userConfig.setTOTPSecret(null);
        userConfig.setTrackrToken(null);

        return ApiResponse.success(userConfig, "/users/config");
    }

    private Object isTrackr(Request req, Response res) {
        String idRaw = JwtUtils.extractUserId(req);
        String id = ParamValidator.convertUserID(idRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(id, "User ID");
        if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/users/istrackr");

        UserConfig userConfig = UsersUtils.findUserByID(id);
        if (userConfig == null) {
            return ApiResponse.error("NOT_FOUND", "User not found", "user", "/users/istrackr");
        }

        boolean enabled = userConfig.getTrackrToken() != null;
        return ApiResponse.success(enabled, "/users/istrackr");
    }
    private Object getUserStorage(Request req, Response res) {
        String idRaw = JwtUtils.extractUserId(req);
        String id = ParamValidator.convertUserID(idRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(id, "User ID");
        if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/users/storage");

        UserConfig userConfig = UsersUtils.findUserByID(id);
        if (userConfig == null) {
            return ApiResponse.error("NOT_FOUND", "User not found", "user", "/users/storage");
        }

        UserStorage storage = userConfig.getStorage();
        storage.setSongs(null);
        storage.setTracks(null);

        return ApiResponse.success(storage, "/users/storage");
    }



    private Object handleUserMembershipsRosters(Request req, Response res) {
        String idRaw = JwtUtils.extractUserId(req);
        String id = ParamValidator.convertUserID(idRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(id, "User ID");
        if (!userCheck.isOk()) return getErrorJSON(userCheck.getError());
        List<APIObject> guilds = new ArrayList<>();
        try {
            for (Guild guild : Bot.jda.getUserById(id).getMutualGuilds()) {
                GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
                Member member = guild.getMemberById(id);
                if ((member != null) && guildConfig.getFeature(GuildFeatureType.ROSTER).isEnabled()) {
                    guilds.add(new APIGuild(guild));
                }
            }
        } catch (NullPointerException e) {
            return getErrorJSON("Error getting mutual guilds!");
        }
        return gson.toJson(guilds);
    }

    private Object handleUserMembershipsTimelines(Request req, Response res) {
        try {
            String idRaw = JwtUtils.extractUserId(req);
            String id = ParamValidator.convertUserID(idRaw);
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(id, "User ID");
            if (!userCheck.isOk()) return getErrorJSON(userCheck.getError());
            List<APIObject> guilds = new ArrayList<>();
            try {
                for (Guild guild : Bot.jda.getUserById(id).getMutualGuilds()) {
                    GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
                    Member member = guild.getMemberById(id);
                    String roleValue = guildConfig.getFeature(GuildFeatureType.VOICETIMELINE).getOption("role").getValue();
                    if (roleValue.equals("DEFAULT_VALUE") || roleValue.equals("unknown")) {
                        continue;
                    }
                    Log.debug(roleValue);
                    Role role = guild.getRoleById(roleValue);
                    if(role == null){
                        return getErrorJSON(String.format("The configured role could not be found, configured: %s", roleValue));
                    }
                    if ((member != null) && guildConfig.getFeature(GuildFeatureType.VOICETIMELINE).isEnabled()) {
                        if(Authz.hasRole(member, role)){
                            guilds.add(new APIGuild(guild));
                        }
                    }
                }
            } catch (NullPointerException e) {
                Log.logStackTrace(e);
                return getErrorJSON("Error getting mutual guilds!");
            }
            return gson.toJson(guilds);
        } catch (Exception e){
            Log.logStackTrace(e);
        }
        return "[]";
    }

    private Object handleUserMembershipsCombinedPermissions(Request req, Response res) {
        String idRaw = JwtUtils.extractUserId(req);
        String id = ParamValidator.convertUserID(idRaw);
        String guildId = req.queryParamOrDefault("guild", null);
        
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(id, "User ID");
        if (!userCheck.isOk()) return getErrorJSON(userCheck.getError());
        
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) return getErrorJSON(guildCheck.getError());
        
        try {
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) return getErrorJSON(String.format("Unable to find guild (%s)", guildId));
            
            Member member = guild.getMemberById(id);
            if (member == null) return getErrorJSON("User is not a member of this guild");
            
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
            
            Map<String, Object> permissions = UserController.calculateUserPermissions(guild, member, guildConfig, req);
            
            return ApiResponse.success(permissions, "/users/memberships/combinedpermissions");
            
        } catch (NullPointerException e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Error getting guild information!", null, "/users/memberships/combinedpermissions");
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Unexpected error occurred", null, "/users/memberships/combinedpermissions");
        }
    }

    private Object handleUserMembershipsBulkPermissions(Request req, Response res) {
        String idRaw = JwtUtils.extractUserId(req);
        String id = ParamValidator.convertUserID(idRaw);
        String guildIdsParam = req.queryParamOrDefault("guilds", null);
        
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(id, "User ID");
        if (!userCheck.isOk()) return getErrorJSON(userCheck.getError());
        
        if (guildIdsParam == null || guildIdsParam.trim().isEmpty()) {
            return getErrorJSON("Guild IDs parameter is required");
        }
        
        // Parse comma-separated guild IDs
        String[] guildIdArray = guildIdsParam.split(",");
        List<String> guildIds = new ArrayList<>();
        for (String guildId : guildIdArray) {
            String trimmed = guildId.trim();
            if (!trimmed.isEmpty()) {
                ParamValidationResult guildCheck = ParamValidator.requireSnowflake(trimmed, "Guild ID");
                if (guildCheck.isOk()) {
                    guildIds.add(trimmed);
                }
            }
        }
        
        if (guildIds.isEmpty()) {
            return getErrorJSON("No valid guild IDs provided");
        }
        
        try {
            Map<String, Object> results = new HashMap<>();
            
            for (String guildId : guildIds) {
                try {
                    Guild guild = Bot.jda.getGuildById(guildId);
                    if (guild == null) {
                        Map<String, Object> errorMap = new HashMap<>();
                        errorMap.put("error", true);
                        errorMap.put("message", "Guild not found");
                        results.put(guildId, errorMap);
                        continue;
                    }
                    
                    Member member = guild.getMemberById(id);
                    if (member == null) {
                        Map<String, Object> errorMap = new HashMap<>();
                        errorMap.put("error", true);
                        errorMap.put("message", "User is not a member of this guild");
                        results.put(guildId, errorMap);
                        continue;
                    }
                    
                    GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
                    if (guildConfig == null) {
                        Map<String, Object> errorMap = new HashMap<>();
                        errorMap.put("error", true);
                        errorMap.put("message", "Guild configuration not found");
                        results.put(guildId, errorMap);
                        continue;
                    }
                    
                    // Use extracted method to calculate permissions
                    Map<String, Object> permissions = UserController.calculateUserPermissions(guild, member, guildConfig, req);
                    results.put(guildId, permissions);
                    
                } catch (Exception e) {
                    Map<String, Object> errorMap = new HashMap<>();
                    errorMap.put("error", true);
                    errorMap.put("message", "Error checking permissions: " + e.getMessage());
                    results.put(guildId, errorMap);
                }
            }
            
            return ApiResponse.success(results, "/users/memberships/bulkpermissions");
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Unexpected error occurred", null, "/users/memberships/bulkpermissions");
        }
    }

    private Object getUserCompboards(Request req, Response res) {
        String idRaw = JwtUtils.extractUserId(req);
        String id = ParamValidator.convertUserID(idRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(id, "User ID");
        if (!userCheck.isOk()) return getErrorJSON(userCheck.getError());
        UserConfig userConfig = UsersUtils.findUserByID(id);
        UserStorage storage = userConfig.getStorage();

        return gson.toJson(storage.getCompBoards());
    }

    private Object putUserCompboards(Request req, Response res) {
        String idRaw = JwtUtils.extractUserId(req);
        String id = ParamValidator.convertUserID(idRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(id, "User ID");
        if (!userCheck.isOk()) return getErrorJSON(userCheck.getError());

        try {
            Map<Integer, Integer> map = gson.fromJson(req.body(), Map.class);
            Log.debug(map);
            
            // Use targeted MongoDB update instead of replacing entire document
            // This is much faster when UserStorage contains large data like Spotify songs
            MongoCollection<Document> collection = Bot.database.getCollection("userstorage");
            collection.updateOne(
                Filters.eq("snowflakeID", id),
                Updates.combine(
                    Updates.set("compBoards", map),
                    Updates.set("lastUpdated", new Date().getTime())
                ),
                new UpdateOptions().upsert(true)
            );
            
            return 200;
        } catch (Exception e){
            Log.logStackTrace(e);
            return getErrorJSON("Body does not parse to map");
        }

    }



    /**
     * Calculate all user permissions for a guild.
     * Shared between combinedpermissions, bulkpermissions, and V2 guild context endpoint.
     */
    public static Map<String, Object> calculateUserPermissions(Guild guild, Member member, GuildConfig guildConfig, Request req) {
        // Check manage permission
        boolean hasManagePermission = Authz.canManageServer(member);
        
        // Check roster permissions (feature toggle + role checks)
        boolean hasRosterCreatePermission = false;
        boolean hasRosterManagePermission = false;
        boolean hasRosterViewPermission = false;
        GuildFeature roster = guildConfig.getFeature(GuildFeatureType.ROSTER);
        if(roster.isEnabled()){
            List<String> createRoles = new ArrayList<>(roster.getOption("create_role").getValues());
            List<String> manageRoles = new ArrayList<>(roster.getOption("manage_role").getValues());
            List<String> viewRoles = new ArrayList<>(roster.getOption("view_role").getValues());

            if (createRoles.isEmpty()) {
                hasRosterCreatePermission = true;
            }
            if (manageRoles.isEmpty()) {
                hasRosterManagePermission = true;
            }
            if (viewRoles.isEmpty()) {
                hasRosterViewPermission = true;
            }

            for (String roleId : createRoles) {
                if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) continue;
                Role role = guild.getRoleById(roleId);
                if (Authz.hasRole(member, role)) {
                    hasRosterCreatePermission = true;
                    break;
                }
            }

            for (String roleId : manageRoles) {
                if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) continue;
                Role role = guild.getRoleById(roleId);
                if (Authz.hasRole(member, role)) {
                    hasRosterManagePermission = true;
                    break;
                }
            }

            for (String roleId : viewRoles) {
                if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) continue;
                Role role = guild.getRoleById(roleId);
                if (Authz.hasRole(member, role)) {
                    hasRosterViewPermission = true;
                    break;
                }
            }

            if (!hasRosterViewPermission) {
                // Create/manage implicitly grant view access.
                for (String roleId : createRoles) {
                    if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                        continue;
                    }
                    Role role = guild.getRoleById(roleId);
                    if (Authz.hasRole(member, role)) {
                        hasRosterViewPermission = true;
                        break;
                    }
                }

                if (!hasRosterViewPermission) {
                    for (String roleId : manageRoles) {
                        if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                            continue;
                        }
                        Role role = guild.getRoleById(roleId);
                        if (Authz.hasRole(member, role)) {
                            hasRosterViewPermission = true;
                            break;
                        }
                    }
                }
            }
        }
        boolean hasRosterPermission = hasRosterCreatePermission || hasRosterManagePermission || hasRosterViewPermission;

        boolean hasTrackrPermission = guildConfig.getFeature(GuildFeatureType.TRACKR).isEnabled();
        boolean hasActivityPermission = guildConfig.getFeature(GuildFeatureType.ACTIVITYMONITOR).isEnabled() && Authz.canManageServer(member);
        boolean hasLifecyclePermission = hasActivityPermission;
        boolean hasAIPermission = guildConfig.getFeature(GuildFeatureType.AI).isEnabled() && Authz.canManageServer(member);
        boolean hasEconomyPermission = guildConfig.getFeature(GuildFeatureType.ECONOMY).isEnabled();
        
        // Check analytics permission (view_role or MANAGE_SERVER)
        boolean hasAnalyticsPermission = false;
        GuildFeature analyticsFeature = guildConfig.getFeature(GuildFeatureType.ANALYTICS);
        boolean analyticsEnabled = analyticsFeature.isEnabled();
        List<String> viewRoleIds = analyticsFeature.getOption("view_role").getValues();
        if (viewRoleIds.isEmpty()) {
            // If view_role is not configured, fall back to MANAGE_SERVER (backward compatibility)
            hasAnalyticsPermission = Authz.canManageServer(member);
        } else {
            // Check if member has any of the view_role roles
            for (String roleId : viewRoleIds) {
                if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                    continue;
                }
                Role role = guild.getRoleById(roleId);
                if (Authz.hasRole(member, role)) {
                    hasAnalyticsPermission = true;
                    break;
                }
            }
        }
        
        // Check RSI Compare permission (view_role or MANAGE_SERVER when empty)
        boolean hasRsiComparePermission = false;
        GuildFeature rsiCompareFeature = guildConfig.getFeature(GuildFeatureType.RSICOMPARE);
        if (rsiCompareFeature.isEnabled()) {
            List<String> rsiViewRoleIds = rsiCompareFeature.getOption("view_role").getValues();
            if (rsiViewRoleIds.isEmpty() || rsiViewRoleIds.stream().allMatch(id -> id == null || id.equals("DEFAULT_VALUE") || id.equals("unknown"))) {
                hasRsiComparePermission = hasManagePermission;
            } else {
                for (String roleId : rsiViewRoleIds) {
                    if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) continue;
                    Role role = guild.getRoleById(roleId);
                    if (Authz.hasRole(member, role)) {
                        hasRsiComparePermission = true;
                        break;
                    }
                }
            }
        }
        
        // Check poll permissions (feature + role checks)
        boolean hasPollCreatePermission = false;
        boolean hasPollManagePermission = false;
        boolean hasPollViewPermission = false;
        try {
            GuildFeature pollFeature = guildConfig.getFeature(GuildFeatureType.POLL);
            if (pollFeature != null && pollFeature.isEnabled()) {
                List<String> pollCreateRoles = new ArrayList<>(pollFeature.getOption("create_role").getValues());
                List<String> pollManageRoles = new ArrayList<>(pollFeature.getOption("manage_role").getValues());
                List<String> pollViewRoles = new ArrayList<>(pollFeature.getOption("view_role").getValues());

                if (pollCreateRoles.isEmpty()) hasPollCreatePermission = true;
                if (pollManageRoles.isEmpty()) hasPollManagePermission = true;
                if (pollViewRoles.isEmpty()) hasPollViewPermission = true;

                for (String roleId : pollCreateRoles) {
                    if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) continue;
                    Role role = guild.getRoleById(roleId);
                    if (Authz.hasRole(member, role)) {
                        hasPollCreatePermission = true;
                        break;
                    }
                }

                for (String roleId : pollManageRoles) {
                    if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) continue;
                    Role role = guild.getRoleById(roleId);
                    if (Authz.hasRole(member, role)) {
                        hasPollManagePermission = true;
                        break;
                    }
                }

                for (String roleId : pollViewRoles) {
                    if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) continue;
                    Role role = guild.getRoleById(roleId);
                    if (Authz.hasRole(member, role)) {
                        hasPollViewPermission = true;
                        break;
                    }
                }

                if (!hasPollViewPermission) {
                    // Create/manage implicitly grant view access.
                    List<String> createAndManageRoles = new ArrayList<>(pollCreateRoles);
                    createAndManageRoles.addAll(pollManageRoles);
                    for (String roleId : createAndManageRoles) {
                        if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) continue;
                        Role role = guild.getRoleById(roleId);
                        if (Authz.hasRole(member, role)) {
                            hasPollViewPermission = true;
                            break;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        boolean hasPollPermission = hasPollCreatePermission || hasPollManagePermission || hasPollViewPermission;

        boolean ticketsFeatureEnabled = guildConfig.getFeature(GuildFeatureType.TICKETS).isEnabled();
        boolean hasTicketConfigurePermission = ticketsFeatureEnabled && hasManagePermission;
        boolean hasTicketRolePermission = ticketsFeatureEnabled && TicketService.hasAnyTicketManagerRole(member, guild);
        boolean hasTicketViewPermission = ticketsFeatureEnabled && (hasManagePermission || hasTicketRolePermission);
        boolean hasTicketManagePermission = ticketsFeatureEnabled && (hasManagePermission || hasTicketRolePermission);
        boolean hasTicketPermission = ticketsFeatureEnabled && (hasTicketViewPermission || hasTicketManagePermission || hasTicketConfigurePermission);

        // Check timeline permission (feature + role)
        boolean hasTimelinePermission = false;
        if (guildConfig.getFeature(GuildFeatureType.VOICETIMELINE).isEnabled()) {
            List<String> roleIds = guildConfig.getFeature(GuildFeatureType.VOICETIMELINE).getOption("role").getValues();
            for (String roleId : roleIds) {
                if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                    continue;
                }
                Role role = guild.getRoleById(roleId);
                if (Authz.hasRole(member, role)) {
                    hasTimelinePermission = true;
                    break;
                }
            }
        }

        // Check Guild KB permission (view: feature enabled + view_role empty or user has view/edit role; edit: edit_role or MANAGE_SERVER)
        boolean hasGuildKbView = false;
        boolean hasGuildKbEdit = false;
        GuildFeature guildKbFeature = guildConfig.getFeature(GuildFeatureType.GUILD_KB);
        if (guildKbFeature.isEnabled()) {
            List<String> editRoleIds = guildKbFeature.getOption("edit_role").getValues();
            List<String> kbViewRoleIds = guildKbFeature.getOption("view_role").getValues();
            boolean hasEditRole = Authz.canManageServer(member);
            for (String roleId : editRoleIds) {
                if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) continue;
                Role role = guild.getRoleById(roleId);
                if (Authz.hasRole(member, role)) {
                    hasEditRole = true;
                    break;
                }
            }
            hasGuildKbEdit = hasEditRole;
            if (kbViewRoleIds.isEmpty() || kbViewRoleIds.stream().allMatch(id -> id == null || id.equals("DEFAULT_VALUE") || id.equals("unknown"))) {
                hasGuildKbView = true; // all members can view when view_role not set
            } else {
                if (hasEditRole) hasGuildKbView = true;
                else {
                    for (String roleId : kbViewRoleIds) {
                        if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) continue;
                        Role role = guild.getRoleById(roleId);
                        if (Authz.hasRole(member, role)) {
                            hasGuildKbView = true;
                            break;
                        }
                    }
                }
            }
        }
        return Map.ofEntries(
            Map.entry("manage", hasManagePermission),
            Map.entry("rosters", hasRosterPermission),
            Map.entry("rosterPermissions", Map.of(
                "create", hasRosterCreatePermission,
                "manage", hasRosterManagePermission,
                "view", hasRosterViewPermission
            )),
            Map.entry("polls", hasPollPermission),
            Map.entry("pollPermissions", Map.of(
                "create", hasPollCreatePermission,
                "manage", hasPollManagePermission,
                "view", hasPollViewPermission
            )),
            Map.entry("tickets", hasTicketPermission),
            Map.entry("ticketPermissions", Map.of(
                "view", hasTicketViewPermission,
                "manage", hasTicketManagePermission,
                "configure", hasTicketConfigurePermission
            )),
            Map.entry("timelines", hasTimelinePermission),
            Map.entry("activity", hasActivityPermission),
            Map.entry("lifecycle", hasLifecyclePermission),
            Map.entry("trackr", hasTrackrPermission),
            Map.entry("ai", hasAIPermission),
            Map.entry("analytics", hasAnalyticsPermission),
            Map.entry("analyticsEnabled", analyticsEnabled),
            Map.entry("economy", hasEconomyPermission),
            Map.entry("rsiCompare", hasRsiComparePermission),
            Map.entry("guildKb", hasGuildKbView),
            Map.entry("guildKbEdit", hasGuildKbEdit)
        );
    }

    private static boolean hasAnyConfiguredRole(Request req, Member member, Guild guild, List<String> roleIds) {
        for (String roleId : roleIds) {
            if (!isConfiguredRoleValue(roleId)) {
                continue;
            }
            Role role = guild.getRoleById(roleId);
            if (Authz.hasRole(member, role)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isConfiguredRoleValue(String roleId) {
        return roleId != null && !roleId.equals("DEFAULT_VALUE") && !roleId.equals("unknown");
    }

    // --- Utility Methods (copied from API_V1 for now) ---
    private boolean invalidParam(String param) {
        return param == null || param.equals("invalid") || param.equals("INVALID");
    }
    private boolean isValidSnowflake(String id) {
        try {
            Checks.isSnowflake(id);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
    private String getErrorJSON(String cause) {
        return String.format("{ \"error\" : \"%s\", \"info\" : \"bot_v=%s time=%s api_v=%s\" }", cause, dev.coolbot.bot.utils.VersionUtils.getDisplayVersion(), new Date().getTime(), "1");
    }
    private String path(String path) {
        return URL_SLUG + path;
    }
} 
