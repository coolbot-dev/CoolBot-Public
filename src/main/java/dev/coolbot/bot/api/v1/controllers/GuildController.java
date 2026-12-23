package dev.coolbot.bot.api.v1.controllers;

import com.google.gson.Gson;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.dataobject.*;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.VoiceTimelineTagUtils;
import dev.coolbot.bot.db.objects.*;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.CommandExportData;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.HttpUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.VCManagerRouteSupport;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import net.dv8tion.jda.api.audit.AuditLogEntry;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.attribute.IPositionableChannel;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import me.xdrop.fuzzywuzzy.FuzzySearch;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;
import net.dv8tion.jda.api.requests.restaction.pagination.AuditLogPaginationAction;
import net.dv8tion.jda.internal.utils.Checks;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class GuildController {
    private static final String URL_SLUG = "/api/v1";
    private static final Gson gson = GsonUtils.getGson();

    public GuildController() {
        Spark.get(path("/guilds/guild"), this::handleGetGuild);
        Spark.get(path("/guilds/bootstrap"), this::handleGuildBootstrap);
        Spark.get(path("/guilds/member"), this::handleGetMember);
        Spark.get(path("/guilds/config"), this::handleGetGuildConfig);
        Spark.post(path("/guilds/config"), this::handlePostGuildConfig);
        Spark.get(path("/guilds/create_rosters"), (req, res) -> handleRosterRoleCheck(req, "create_role"));
        Spark.get(path("/guilds/manage_rosters"), (req, res) -> handleRosterRoleCheck(req, "manage_role"));
        Spark.get(path("/guilds/view_rosters"), (req, res) -> handleRosterRoleCheck(req, "view_role"));
        Spark.get(path("/guilds/create_polls"), (req, res) -> handlePollRoleCheck(req, "create_role"));
        Spark.get(path("/guilds/manage_polls"), (req, res) -> handlePollRoleCheck(req, "manage_role"));
        Spark.get(path("/guilds/view_polls"), (req, res) -> handlePollRoleCheck(req, "view_role"));
        Spark.get(path("/guilds/view_timelines"), (req, res) -> handleTimelineRoleCheck(req, "role"));
        Spark.get(path("/guilds/rosters"), this::handleGetGuildRosters);
        Spark.get(path("/guilds/rosters-archive"), this::handleGetGuildArchiveRosters);
        Spark.get(path("/guilds/channels"), this::handleGetGuildChannels);
        Spark.post(path("/guilds/user_ids_to_names"), this::handleUserIdsToNames);
        Spark.get(path("/guilds/timelines"), this::handleGetTimelines);
        Spark.get(path("/guilds/timeline"), this::handleGetTimeline);
        Spark.get(path("/guilds/activity"), this::handleGetGuildActivity);
        Spark.get(path("/guilds/trackr"), this::handleGetTrackr);
        Spark.get(path("/guilds/reversetrackr"), this::handleGetReverseTrackr);
        Spark.delete(path("/guilds/timeline"), this::handleDeleteTimeline);
        Spark.post(path("/guilds/members"), this::handleBulkMembers);
        Spark.post(path("/guilds/roles"), this::handleBulkRoles);
        Spark.post(path("/guilds/members/nicknames"), this::handleBulkNicknames);
        Spark.get(path("/guilds/members/search"), this::handleSearchMembers);
        Spark.get(path("/guilds/mutual"), this::handleMutualGuilds);
        Spark.get(path("/guilds/commands"), this::handleGetCommands);

        // Block command endpoints
        Spark.post(path("/guilds/commands/blocks/test-api-call"), this::handleTestApiCall);
        Spark.post(path("/guilds/commands/blocks/test-json-parse"), this::handleTestJsonParse);
    }

    private Object handleGetMember(Request req, Response res) {
        try {
            String guildID = req.queryParamOrDefault("guild", null);
            String memberID = req.queryParamOrDefault("member", null);
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildID, "Guild ID");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(memberID, "Member ID");
            if (!userCheck.isOk()) return getErrorJSON(userCheck.getError());
            if (!guildCheck.isOk()) return getErrorJSON(guildCheck.getError());

            try {
                Guild guild = Bot.jda.getGuildById(guildID);
                if(guild == null){
                    return getErrorJSON("Could not find guild");
                }
                Member member = guild.getMemberById(memberID);
                if(member == null){
                    return getErrorJSON("User is not a member of this guild");
                }
                return gson.toJson(new APIMember(member));

            } catch (Exception e) {
                Log.logStackTrace(e);
            }
        } catch (Exception e){
            Log.logStackTrace(e);
        }
        res.status(500);
        return res;
    }

    private Object handleGetCommands(Request req, Response res) {
        try {
            String guildID = req.queryParamOrDefault("guild", null);
            String memberID = req.queryParamOrDefault("member", null);

            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildID, "Guild ID");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(memberID, "Member ID");
            if (!userCheck.isOk()) return getErrorJSON(userCheck.getError());
            if (!guildCheck.isOk()) return getErrorJSON(guildCheck.getError());

            try {
                Guild guild = Bot.jda.getGuildById(guildID);
                if(guild == null){
                    return ApiResponse.error("GUILD_NOT_EXIST", "Could not find the guild");
                }
                Member member = guild.getMemberById(memberID);
                if(member == null){
                    return ApiResponse.error("USER_NOT_MEMBER", "The provided user is not a member of this guild");
                }
                try {
                    Map<String, CommandExportData.CategoryExportData> map = new HashMap<>();
                    GuildManager guildManager = Bot.guildManagers.get(guild.getId());
                    if(guildManager == null){
                        return ApiResponse.error("NULL_GUILD_MANAGER", "Could not find the guild manager for this guild!");
                    }
                    guildManager.getCommands().forEach(command -> {
                        map.computeIfAbsent(command.category(), k -> new CommandExportData.CategoryExportData(command.category()));
                        map.put(command.category(), map.get(command.category()).addCommand(new CommandExportData(command)));
                    });
                    return gson.toJson(map.values());
                } catch (Exception e) {
                    Log.logStackTrace(e);
                }

            } catch (Exception e) {
                Log.logStackTrace(e);
            }
        } catch (Exception e){
            Log.logStackTrace(e);
        }
        res.status(500);
        return res;
    }


    private Object handleGetTrackr(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);

            ParamValidationResult idResult = ParamValidator.requireSnowflake(uIdRaw, "user id");
            String uId;
            if(idResult.isOk()){
                uId = uIdRaw;
            } else {
                uId = ParamValidator.convertUserID(uIdRaw);
            }


            String guildID = req.queryParamOrDefault("guild", null);
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildID, "Guild ID");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return getErrorJSON(userCheck.getError());
            if (!guildCheck.isOk()) return getErrorJSON(guildCheck.getError());

            // Get optional excludeOrg parameter
            String excludeOrgParam = req.queryParamOrDefault("excludeOrg", null);
            List<String> excludedOrgs = null;
            if (excludeOrgParam != null && !excludeOrgParam.trim().isEmpty()) {
                excludedOrgs = Arrays.asList(excludeOrgParam.split(","));
                // Trim whitespace from each org name
                excludedOrgs = excludedOrgs.stream()
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.toList());
            }

            try {
                Guild guild = Bot.jda.getGuildById(guildID);
                if(guild == null){
                    return getErrorJSON("Could not find guild");
                }
                if(guild.getMemberById(uId) == null){
                    return getErrorJSON("User is not a member of this guild");
                }
                if(GuildsUtils.findGuildByID(guildID).getFeature(GuildFeatureType.TRACKR).isEnabled()){
                    Map<APIMember, SimpleTrackr> killMap = new HashMap<>();
                    for (Member member : guild.getMembers()) {
                        List<TrackrKill> userKills = DBUtils.findTrackrKillsByUserID(member.getId());
                        if(userKills.isEmpty()){
                            continue;
                        }
                        killMap.put(new APIMember(member), new SimpleTrackr(userKills, excludedOrgs));
                    }
                    return gson.toJson(killMap);
                } else {
                    return getErrorJSON("This guild does not have TrackR enabled");
                }
            } catch (Exception e) {
                Log.logStackTrace(e);
            }
        } catch (Exception e){
            Log.logStackTrace(e);
        }
        res.status(500);
        return res;
    }

    private Object handleGetReverseTrackr(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);

            ParamValidationResult idResult = ParamValidator.requireSnowflake(uIdRaw, "user id");
            String uId;
            if(idResult.isOk()){
                uId = uIdRaw;
            } else {
                uId = ParamValidator.convertUserID(uIdRaw);
            }


            String guildID = req.queryParamOrDefault("guild", null);
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildID, "Guild ID");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");

            if (!userCheck.isOk()) return getErrorJSON(userCheck.getError());
            if (!guildCheck.isOk()) return getErrorJSON(guildCheck.getError());

            try {
                Guild guild = Bot.jda.getGuildById(guildID);
                if(guild == null){
                    return getErrorJSON("Could not find guild");
                }
                if(guild.getMemberById(uId) == null){
                    return getErrorJSON("User is not a member of this guild");
                }



                if(GuildsUtils.findGuildByID(guildID).getFeature(GuildFeatureType.TRACKR).isEnabled()){

                    String requestedVictim = req.queryParamOrDefault("victim", null);
                    ParamValidationResult victimCheck = ParamValidator.require(requestedVictim, "victim");
                    if(victimCheck.isOk()){
                        List<TrackrKill> trackrKillsByVictim = DBUtils.findTrackrKillsByVictim(requestedVictim);
                        SimpleVictim simpleVictim = new SimpleVictim();
                        for (TrackrKill kill : trackrKillsByVictim) {
                            simpleVictim.add(kill);
                        }

                        return gson.toJson(simpleVictim.enriched(guild));

                    }

                    List<TrackrKill> guildKills = new ArrayList<>();
                    for (Member member : guild.getMembers()) {
                        List<TrackrKill> userKills = DBUtils.findTrackrKillsByUserID(member.getId());
                        if(userKills.isEmpty()){
                            continue;
                        }
                        guildKills.addAll(userKills);
                    }

                    Map<String, SimpleVictim> killMap = new HashMap<>();
                    for (TrackrKill kill : guildKills) {
                        String victim = kill.getVictim();
                        killMap.putIfAbsent(victim, new SimpleVictim());
                        killMap.put(victim, killMap.get(victim).add(kill));
                    }
                    List<SimpleVictim> victims = new ArrayList<>();
                    for (SimpleVictim value : killMap.values()) {
                        victims.add(value.withNullDeaths());
                    }


                    return gson.toJson(victims);
                } else {
                    return getErrorJSON("This guild does not have TrackR enabled");
                }
            } catch (Exception e) {
                Log.logStackTrace(e);
            }
        } catch (Exception e){
            Log.logStackTrace(e);
        }
        res.status(500);
        return res;
    }


    private Object handleGetGuildActivity(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildID = req.queryParamOrDefault("guild", null);
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildID, "Guild ID");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return getErrorJSON(userCheck.getError());
            if (!guildCheck.isOk()) return getErrorJSON(guildCheck.getError());

            try {
                Guild guild = Bot.jda.getGuildById(guildID);
                if(guild == null){
                    return getErrorJSON("Could not find guild");
                }
                List<APIMember> members = new ArrayList<>();
                for (Member member : guild.getMembers()) {
                    Optional<GuildActivity> guildActvityByID = DBUtils.findGuildActvityByID(guildID + ":" + member.getId());
                    if(guildActvityByID.isEmpty()){
                        continue;
                    }
                    members.add(new APIMember(member, guildActvityByID.get()));
                }

                GuildFeature activityMonitor = GuildsUtils.findGuildByID(guildID).getFeature(GuildFeatureType.ACTIVITYMONITOR);
                Map<String, String> map = new HashMap<>(Map.of("cutoff_days", activityMonitor.getOption("cutoff").getValue()));
                map.put("members", gson.toJson(members));
                return gson.toJson(map);


            } catch (Exception e) {
                Log.logStackTrace(e);
                return getErrorJSON("The timeline is not valid!");
            }
        } catch (Exception e){
            Log.logStackTrace(e);
            res.status(500);
            return res;
        }

    }


    private Object handleDeleteTimeline(Request req, Response res) {
        try {
            Log.debug("TIMELINE ID REQUEST");
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String timelineID = req.queryParamOrDefault("timeline", null);
            ParamValidationResult timelineCheck = ParamValidator.requireSnowflake(timelineID, "Timeline ID");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            Log.debug("Timeline ID" + timelineID);
            if (!userCheck.isOk()) return getErrorJSON(userCheck.getError());
            if (!timelineCheck.isOk()) return getErrorJSON(timelineCheck.getError());

            try {
                Optional<VCTimelineChannel> timelineByID = DBUtils.findTimelineByID(timelineID);
                if (timelineByID.isEmpty()) return 404;
                VCTimelineChannel timeline = timelineByID.get();
                Guild guild = Bot.jda.getGuildById(timeline.getGuildID());
                if (guild == null) return 404;
                Member member = guild.getMemberById(uId);
                if(member == null) return getErrorJSON("The requester is not a member of the guild");
                if(!Authz.canManageServer(member)) return 401;
                DBUtils.deleteObject("timeline", timeline.getSnowflakeID());
                return 200;
            } catch (Exception e) {
                Log.logStackTrace(e);
                return getErrorJSON("The timeline is not valid!");
            }
        } catch (Exception e){
            Log.logStackTrace(e);
        }

        return 401;

    }

    private Object handleGetGuild(Request req, Response res) {
        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        String id = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(id, "Guild ID");
        if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/guilds/guild");
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/guilds/guild");

        Guild guild = Bot.jda.getGuildById(id);
        if (guild == null) return ApiResponse.error("NOT_FOUND", String.format("Unable to find guild (%s)", id), "guild", "/guilds/guild");
        Member member = guild.getMemberById(uId);
        if (member == null) {
            return ApiResponse.error("FORBIDDEN", String.format("User %s cannot be found or does not have access", uId), "user", "/guilds/guild");
        }

        try {
            return ApiResponse.success(new APIRichGuild(guild, member), "/guilds/guild");
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", String.format("An unknown error occurred: %s", e.getCause()), null, "/guilds/guild");
        }
    }

    private Object handleGuildBootstrap(Request req, Response res) {
        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        String id = req.queryParamOrDefault("guild", null);

        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(id, "Guild ID");
        if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/guilds/bootstrap");
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/guilds/bootstrap");

        Guild guild = Bot.jda.getGuildById(id);
        if (guild == null) return ApiResponse.error("NOT_FOUND", String.format("Unable to find guild (%s)", id), "guild", "/guilds/bootstrap");

        Member member = guild.getMemberById(uId);
        if (member == null) {
            return ApiResponse.error("FORBIDDEN", String.format("User %s cannot be found or does not have access", uId), "user", "/guilds/bootstrap");
        }

        List<APIMember> members = new ArrayList<>();
        for (Member guildMember : guild.getMembers()) {
            members.add(new APIMember(guildMember, true));
        }

        List<APIRole> roles = new ArrayList<>();
        for (Role role : guild.getRoles()) {
            roles.add(new APIRole(role, false));
        }

        APIMember botMember = null;
        Member internalBotMember = guild.getMemberById(Bot.jda.getSelfUser().getId());
        if (internalBotMember != null) {
            botMember = new APIMember(internalBotMember, true);
        }

        Map<String, Object> response = new HashMap<>();
        response.put("members", members);
        response.put("roles", roles);
        response.put("botMember", botMember);
        response.put("guildId", id);

        return ApiResponse.success(response, "/guilds/bootstrap");
    }

    private Object handleGetGuildConfig(Request req, Response res) {
        try {
            String uId = extractRequesterDiscordId(req);
            String id = req.queryParamOrDefault("guild", null);
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(id, "Guild ID");
            if (!guildCheck.isOk()) { req.attribute("paramValidationResult", guildCheck.getError()); res.status(400); return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/guilds/config"); }
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) { req.attribute("paramValidationResult", userCheck.getError()); res.status(401); return ApiResponse.error("UNAUTHORIZED", userCheck.getError(), "user", "/guilds/config"); }
            req.attribute("paramValidationResult", "OK");
            Guild guild = Bot.jda.getGuildById(id);
            if (guild == null) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", String.format("Unable to find guild (%s)", id), "guild", "/guilds/config");
            }
            Member member = guild.getMemberById(uId);
            if (!Authz.canManageServer(member)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", String.format("User %s cannot be found or does not have correct permissions", uId), "user", "/guilds/config");
            }
            return ApiResponse.success(GuildsUtils.findGuildByID(guild.getId()).initFeatures(), "/guilds/config");
        } catch (Exception e){
            Log.logStackTrace(e);
        }
        res.status(500);
        return ApiResponse.error("INTERNAL_ERROR", "Failed to load guild config", null, "/guilds/config");
    }

    private Object handlePostGuildConfig(Request req, Response res) {
        String uId = extractRequesterDiscordId(req);
        String id = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(id, "Guild ID");
        if (!guildCheck.isOk()) { req.attribute("paramValidationResult", guildCheck.getError()); res.status(400); return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/guilds/config"); }
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) { req.attribute("paramValidationResult", userCheck.getError()); res.status(401); return ApiResponse.error("UNAUTHORIZED", userCheck.getError(), "user", "/guilds/config"); }
        req.attribute("paramValidationResult", "OK");
        Guild guild = Bot.jda.getGuildById(id);
        if (guild == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", String.format("Unable to find guild (%s)", id), "guild", "/guilds/config");
        }
        Member member = guild.getMemberById(uId);
        if (!Authz.canManageServer(member)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", String.format("User %s cannot be found or does not have correct permissions", uId), "user", "/guilds/config");
        }
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        Log.debug("Got post request for Config - guild: " + guild.getId());
        try {
            GuildConfig resConfig = gson.fromJson(req.body(), GuildConfig.class);
            if (resConfig == null) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "The guild config is not valid!", null, "/guilds/config");
            }
            com.google.gson.JsonObject submitted = com.google.gson.JsonParser.parseString(req.body()).getAsJsonObject();
            if (submitted.has("features")) resConfig.setFeatures(dev.coolbot.bot.services.GuildAdminSettings.normalizeFeatures(guild, resConfig.getFeatures()));

            Map<GuildFeatureType, Boolean> oldFeatureStates = new HashMap<>();
            if (guildConfig.getFeatures() != null) {
                for (GuildFeature oldFeature : guildConfig.getFeatures()) {
                    if (oldFeature.getType() != null) {
                        oldFeatureStates.put(oldFeature.getType(), oldFeature.enabled);
                    }
                }
            }

            if (submitted.has("features")) guildConfig.setFeatures(resConfig.getFeatures());
            Log.debug(resConfig.getFeatures());

            if (resConfig.getFeatures() != null) {
                for (GuildFeature newFeature : resConfig.getFeatures()) {
                    if (newFeature.getType() == null) continue;

                    GuildFeatureType featureType = newFeature.getType();
                    Boolean oldEnabled = oldFeatureStates.get(featureType);
                    boolean newEnabled = newFeature.enabled;

                    if ((oldEnabled == null || !oldEnabled) && newEnabled) {
                        Consumer<Guild> onEnable = featureType.getOnEnable();
                        if (onEnable != null) {
                            onEnable.accept(guild);
                        }
                    }
                    else if (oldEnabled != null && oldEnabled && !newEnabled) {
                        Consumer<Guild> onDisable = featureType.getOnDisable();
                        if (onDisable != null) {
                            onDisable.accept(guild);
                        }
                    }
                }
            }

            if (submitted.has("tagMap")) guildConfig.setTagMap(resConfig.getTagMap());
            Log.debug(resConfig.getTagMap());
            if (submitted.has("prefix")) guildConfig.setPrefix(resConfig.getPrefix());
            Log.debug(resConfig.getPrefix());
            if (submitted.has("vcManagerRoutes")) VCManagerRouteSupport.saveRoutes(guildConfig, resConfig.getStoredVCManagerRoutes());
            guildConfig.updateSelf();
            Bot.guildManagers.get(guild.getId()).addGuildSpecificCommands();

            RealtimeEvents.publishGuildConfigSaved(guild.getId(), uId);
            return ApiResponse.success(guildConfig.initFeatures(), "/guilds/config");
        } catch (IllegalArgumentException e) {
            Log.warn("Guild config save validation failed guild=" + id + " user=" + uId + " message=" + e.getMessage() + " body=" + req.body());
            Log.logStackTrace(e);
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", configSaveErrorMessage(e), null, "/guilds/config");
        } catch (Exception e) {
            Log.warn("Guild config save failed guild=" + id + " user=" + uId + " message=" + e.getMessage() + " body=" + req.body());
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", configSaveErrorMessage(e), null, "/guilds/config");
        }
    }

    /** Prefer the most specific actionable message from a save failure chain. */
    private static String configSaveErrorMessage(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof IllegalArgumentException) {
                String validation = current.getMessage();
                if (validation != null && !validation.isBlank()) return validation;
            }
        }
        String top = error.getMessage();
        if (top != null && !top.isBlank() && !"Guild configuration was not saved".equals(top)) return top;
        Throwable cause = error.getCause();
        if (cause != null && cause.getMessage() != null && !cause.getMessage().isBlank()) return cause.getMessage();
        return top != null && !top.isBlank() ? top : "The guild config could not be saved";
    }

    private Object handleRosterRoleCheck(Request req, String optionKey) {
        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        String id = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(id, "Guild ID");
        if (!guildCheck.isOk()) { req.attribute("paramValidationResult", guildCheck.getError()); return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/guilds/" + optionKey.replace("_role", "_rosters")); }
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) { req.attribute("paramValidationResult", userCheck.getError()); return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/guilds/" + optionKey.replace("_role", "_rosters")); }
        req.attribute("paramValidationResult", "OK");
        Guild guild = Bot.jda.getGuildById(id);
        if (guild == null) return ApiResponse.error("NOT_FOUND", String.format("Unable to find guild (%s)", id), "guild", "/guilds/" + optionKey.replace("_role", "_rosters"));
        Member member = guild.getMemberById(uId);
        GuildConfig guildConfig = Bot.guildManagers.get(id).getConfig();
        FeatureOption roleOption = guildConfig.getFeature(GuildFeatureType.ROSTER).getOption(optionKey);
        
        // Check if member has any of the configured roles
        boolean hasRole = false;
        List<String> roleIds = roleOption.getValues();
        for (String roleId : roleIds) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                continue;
            }
            Role role = guild.getRoleById(roleId);
            if (Authz.hasRole(member, role)) {
                hasRole = true;
                break;
            }
        }
        
        return ApiResponse.success(hasRole, "/guilds/" + optionKey.replace("_role", "_rosters"));
    }

    private Object handlePollRoleCheck(Request req, String optionKey) {
        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        String id = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(id, "Guild ID");
        if (!guildCheck.isOk()) { req.attribute("paramValidationResult", guildCheck.getError()); return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/guilds/" + optionKey.replace("_role", "_polls")); }
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) { req.attribute("paramValidationResult", userCheck.getError()); return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/guilds/" + optionKey.replace("_role", "_polls")); }
        req.attribute("paramValidationResult", "OK");
        Guild guild = Bot.jda.getGuildById(id);
        if (guild == null) return ApiResponse.error("NOT_FOUND", String.format("Unable to find guild (%s)", id), "guild", "/guilds/" + optionKey.replace("_role", "_polls"));
        Member member = guild.getMemberById(uId);
        if (member == null) return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/guilds/" + optionKey.replace("_role", "_polls"));
        GuildManager gm = Bot.guildManagers.get(id);
        if (gm == null) return ApiResponse.error("NOT_FOUND", "Guild manager not found", "guild", "/guilds/" + optionKey.replace("_role", "_polls"));
        GuildConfig guildConfig = gm.getConfig();
        try {
            if (guildConfig.getFeature(GuildFeatureType.POLL) == null || !guildConfig.getFeature(GuildFeatureType.POLL).isEnabled())
                return ApiResponse.success(false, "/guilds/" + optionKey.replace("_role", "_polls"));
        } catch (Exception e) {
            return ApiResponse.success(false, "/guilds/" + optionKey.replace("_role", "_polls"));
        }
        FeatureOption roleOption = guildConfig.getFeature(GuildFeatureType.POLL).getOption(optionKey);
        boolean hasRole = false;
        List<String> roleIds = roleOption.getValues();
        for (String roleId : roleIds) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) continue;
            Role role = guild.getRoleById(roleId);
            if (Authz.hasRole(member, role)) { hasRole = true; break; }
        }
        return ApiResponse.success(hasRole, "/guilds/" + optionKey.replace("_role", "_polls"));
    }

    private Object handleTimelineRoleCheck(Request req, String optionKey) {
        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        String id = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(id, "Guild ID");
        if (!guildCheck.isOk()) { req.attribute("paramValidationResult", guildCheck.getError()); return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/guilds/view_timelines"); }
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) { req.attribute("paramValidationResult", userCheck.getError()); return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/guilds/view_timelines"); }
        req.attribute("paramValidationResult", "OK");
        Guild guild = Bot.jda.getGuildById(id);
        if (guild == null) return ApiResponse.error("NOT_FOUND", String.format("Unable to find guild (%s)", id), "guild", "/guilds/view_timelines");
        Member member = guild.getMemberById(uId);
        GuildConfig guildConfig = Bot.guildManagers.get(id).getConfig();
        FeatureOption roleOption = guildConfig.getFeature(GuildFeatureType.VOICETIMELINE).getOption(optionKey);
        
        // Check if member has any of the configured roles
        boolean hasRole = false;
        List<String> roleIds = roleOption.getValues();
        for (String roleId : roleIds) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                continue;
            }
            Role role = guild.getRoleById(roleId);
            if (Authz.hasRole(member, role)) {
                hasRole = true;
                Log.info(String.format("Timeline role check for %s on guild %s: hasRole=%s, roleId=%s, member=%s",
                        optionKey, id, hasRole, role.getId(),
                        member != null ? member.getId() : "null"));
                break;
            }
        }
        
        return ApiResponse.success(hasRole, "/guilds/view_timelines");
    }

    private Object handleGetGuildRosters(Request req, Response res) {
        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        String id = req.queryParamOrDefault("guild", null);
        boolean templatesOnly = Boolean.parseBoolean(req.queryParamOrDefault("templatesOnly", "false"));
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(id, "Guild ID");
        if (!guildCheck.isOk()) { req.attribute("paramValidationResult", guildCheck.getError()); return getErrorJSON(guildCheck.getError()); }
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) { req.attribute("paramValidationResult", userCheck.getError()); return getErrorJSON(userCheck.getError()); }
        req.attribute("paramValidationResult", "OK");
        Guild guild = Bot.jda.getGuildById(id);
        if (guild == null) return getErrorJSON(String.format("Unable to find guild (%s)", id));
        Member member = guild.getMemberById(uId);
        if (member == null) return getErrorJSON(String.format("User %s cannot be found", uId));
        List<Roster> rosters = DBUtils.findRostersByServer(id);

        if(templatesOnly){
            List<Roster> templates = new ArrayList<>();
            for (Roster roster : rosters) {
                if(roster.isTemplate()){
                    templates.add(roster);
                }
            }
            return gson.toJson(templates);
        }

        return gson.toJson(rosters);

    }

    private Object handleGetGuildArchiveRosters(Request req, Response res) {
        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        String id = req.queryParamOrDefault("guild", null);
        boolean templatesOnly = Boolean.parseBoolean(req.queryParamOrDefault("templatesOnly", "false"));
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(id, "Guild ID");
        if (!guildCheck.isOk()) { req.attribute("paramValidationResult", guildCheck.getError()); return getErrorJSON(guildCheck.getError()); }
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) { req.attribute("paramValidationResult", userCheck.getError()); return getErrorJSON(userCheck.getError()); }
        req.attribute("paramValidationResult", "OK");
        Guild guild = Bot.jda.getGuildById(id);
        if (guild == null) return getErrorJSON(String.format("Unable to find guild (%s)", id));
        Member member = guild.getMemberById(uId);
        if (member == null) return getErrorJSON(String.format("User %s cannot be found", uId));
        List<Roster> rosters = DBUtils.findArchiveRostersByServer(id);

        if(templatesOnly){
            List<Roster> templates = new ArrayList<>();
            for (Roster roster : rosters) {
                if(roster.isTemplate()){
                    templates.add(roster);
                }
            }
            return gson.toJson(templates);
        }

        return gson.toJson(rosters);

    }

    private Object handleGetGuildChannels(Request req, Response res) {
        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        String id = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(id, "Guild ID");
        if (!guildCheck.isOk()) { req.attribute("paramValidationResult", guildCheck.getError()); return getErrorJSON(guildCheck.getError()); }
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) { req.attribute("paramValidationResult", userCheck.getError()); return getErrorJSON(userCheck.getError()); }
        req.attribute("paramValidationResult", "OK");
        Guild guild = Bot.jda.getGuildById(id);
        if (guild == null) return getErrorJSON(String.format("Unable to find guild (%s)", id));

        Member member = guild.getMemberById(uId);
        if (member == null) {
            return getErrorJSON(String.format("User %s cannot be found or does not have access", uId));
        }

        List<APIChannel> channels = new ArrayList<>();
        for (GuildChannel channel : getVisibleGuildChannels(guild, member)) {
            channels.add(new APIChannel(channel));
        }
        return ApiResponse.success(withName("channels", channels), "/guilds/channels");
    }

    private List<GuildChannel> getVisibleGuildChannels(Guild guild, Member requestingMember) {
        List<GuildChannel> visibleChannels = new ArrayList<>();
        if (requestingMember == null) {
            return visibleChannels;
        }

        for (GuildChannel channel : guild.getChannels()) {
            if (requestingMember.hasAccess(channel)) {
                visibleChannels.add(channel);
            }
        }
        return visibleChannels;
    }

    private Object handleGetTimelines(Request req, Response res) {
        String id = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(id, "Guild ID");
        if (!guildCheck.isOk()) { req.attribute("paramValidationResult", guildCheck.getError()); return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/guilds/timelines", req); }
        req.attribute("paramValidationResult", "OK");
        Guild guild = Bot.jda.getGuildById(id);
        if (guild == null) return ApiResponse.error("NOT_FOUND", String.format("Unable to find guild (%s)", id), "guild", "/guilds/timelines", req);
        List<VCTimelineChannel> timelines = DBUtils.findTimelinesByGuild(guild.getId());
        timelines.forEach(VCTimelineChannel::nullEvents);
        return ApiResponse.success(timelines, "/guilds/timelines", req);
    }

    private Object handleGetTimeline(Request req, Response res) {
        String id = req.queryParamOrDefault("guild", null);
        String timelineID = req.queryParamOrDefault("timeline", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(id, "Guild ID");
        ParamValidationResult timelineCheck = ParamValidator.requireSnowflake(timelineID, "Timeline ID");
        if (!guildCheck.isOk()) { req.attribute("paramValidationResult", guildCheck.getError()); return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/guilds/timeline", req); }
        if (!timelineCheck.isOk()) { req.attribute("paramValidationResult", timelineCheck.getError()); return ApiResponse.error("VALIDATION_ERROR", timelineCheck.getError(), "timeline", "/guilds/timeline", req); }
        req.attribute("paramValidationResult", "OK");
        Guild guild = Bot.jda.getGuildById(id);
        if (guild == null) return ApiResponse.error("NOT_FOUND", String.format("Unable to find guild (%s)", id), "guild", "/guilds/timeline", req);
        Optional<VCTimelineChannel> timelineByID = DBUtils.findTimelineByID(timelineID);
        if(timelineByID.isEmpty()){
            return ApiResponse.error("NOT_FOUND", String.format("Cannot find timeline %s", timelineID), "timeline", "/guilds/timeline", req);
        }
        Map<String, Object> payload = new HashMap<>();
        payload.put("timeline", timelineByID.get());
        payload.put("tags", VoiceTimelineTagUtils.findByTimeline(id, timelineID));
        return ApiResponse.success(payload, "/guilds/timeline", req);
    }

    private Object handleUserIdsToNames(Request req, Response res) {
        try {
            String id = req.queryParamOrDefault("guild", null);
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(id, "Guild ID");
            if (!guildCheck.isOk()) { req.attribute("paramValidationResult", guildCheck.getError()); return getErrorJSON(guildCheck.getError()); }
            req.attribute("paramValidationResult", "OK");
            Guild guild = Bot.jda.getGuildById(id);
            if (guild == null) return getErrorJSON("Could not find guild");
            String[] userIDs = GsonUtils.fromJson(req.body(), String[].class);
            Map<String, String> userMap = new HashMap<>();
            for (String userID : userIDs) {
                userMap.put(userID, guild.getMemberById(userID).getEffectiveName());
            }
            return gson.toJson(userMap);
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
        return 500;
    }


    private Object handleTestApiCall(Request req, Response res) {
        try {
            // Parse the request body to get API call parameters
            Map<String, Object> requestData = gson.fromJson(req.body(), Map.class);
            
            if (requestData == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid JSON body", null, "/guilds/commands/blocks/test-api-call");
            }
            
            if (!dev.coolbot.bot.api.AnalyticsAccess.allowed(req, (String) requestData.get("guildId"), null)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Manage Server required", "guildId", req.pathInfo(), req);
            }
            String url = (String) requestData.get("url");
            String method = (String) requestData.getOrDefault("method", "GET");
            String headers = (String) requestData.get("headers");
            String body = (String) requestData.get("body");
            Integer timeout = requestData.containsKey("timeout") ? 
                ((Number) requestData.get("timeout")).intValue() : 30;
            
            if (url == null || url.trim().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "URL is required", "url", "/guilds/commands/blocks/test-api-call");
            }
            
            // Make the API call using HttpUtils
            HttpUtils.ApiResponse apiResponse = HttpUtils.makeRequest(url, method, headers, body, timeout);
            
            // Return the response
            Map<String, Object> response = new HashMap<>();
            response.put("success", apiResponse.isSuccess());
            response.put("status_code", apiResponse.getStatusCode());
            response.put("response_body", apiResponse.getResponseBody());
            response.put("error", apiResponse.getErrorMessage());
            response.put("request_url", url);
            response.put("request_method", method);
            
            return ApiResponse.success(response, "/guilds/commands/blocks/test-api-call");
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to test API call: " + e.getMessage(), null, "/guilds/commands/blocks/test-api-call");
        }
    }

    private Object handleTestJsonParse(Request req, Response res) {
        try {
            // Parse the request body
            Map<String, Object> requestData = gson.fromJson(req.body(), Map.class);
            
            if (requestData == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid JSON body", null, "/guilds/commands/blocks/test-json-parse");
            }
            
            // Extract parameters
            String jsonInput = (String) requestData.get("json_input");
            String jsonPath = (String) requestData.get("jsonpath_1");
            
            if (jsonInput == null || jsonInput.trim().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "JSON input is required", "json_input", "/guilds/commands/blocks/test-json-parse");
            }
            
            if (jsonPath == null || jsonPath.trim().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "JSONPath expression is required", "jsonpath_1", "/guilds/commands/blocks/test-json-parse");
            }
            
            // Parse JSON
            Object document;
            try {
                document = com.jayway.jsonpath.Configuration.defaultConfiguration()
                    .jsonProvider().parse(jsonInput);
            } catch (Exception e) {
                Map<String, Object> errorResponse = new HashMap<>();
                errorResponse.put("is_valid", false);
                errorResponse.put("error", "Invalid JSON: " + e.getMessage());
                errorResponse.put("result_1", null);
                return ApiResponse.success(errorResponse, "/guilds/commands/blocks/test-json-parse");
            }
            
            // Evaluate JSONPath
            Object result = null;
            String error = null;
            boolean isValid = true;
            
            try {
                result = com.jayway.jsonpath.JsonPath.read(document, jsonPath);
            } catch (com.jayway.jsonpath.JsonPathException e) {
                isValid = false;
                error = "JSONPath error: " + e.getMessage();
            }
            
            // Build response
            Map<String, Object> response = new HashMap<>();
            response.put("is_valid", isValid);
            response.put("error", error);
            response.put("result_1", result != null ? result.toString() : null);
            
            return ApiResponse.success(response, "/guilds/commands/blocks/test-json-parse");
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to test JSON parse: " + e.getMessage(), null, "/guilds/commands/blocks/test-json-parse");
        }
    }


    private Object handleSearchMembers(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.queryParamOrDefault("guild", null);
            String query = req.queryParamOrDefault("q", null);
            String limitStr = req.queryParamOrDefault("limit", "10");
            String minScoreStr = req.queryParamOrDefault("minScore", "60");

            // Standard validation pattern
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/guilds/members/search");
            if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/guilds/members/search");

            if (query == null || query.trim().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Query parameter 'q' is required", "q", "/guilds/members/search");
            }

            // Parse parameters
            int limit;
            int minScore;
            try {
                limit = Math.max(1, Math.min(Integer.parseInt(limitStr), 50));
                minScore = Math.max(0, Math.min(Integer.parseInt(minScoreStr), 100));
            } catch (NumberFormatException e) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid numeric parameter", null, "/guilds/members/search");
            }

            // Standard guild/member lookup pattern
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/guilds/members/search");
            }

            Member requestingMember = guild.getMemberById(uId);
            if (requestingMember == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/guilds/members/search");
            }

            // Perform fuzzy search using FuzzyWuzzy
            List<APIMember> results = performFuzzySearch(guild, query, limit, minScore);

            Map<String, Object> response = Map.of(
                "members", results,
                "total", results.size(),
                "query", query,
                "guildId", guildId,
                "minScore", minScore
            );

            res.type("application/json");
            return ApiResponse.success(response, "/guilds/members/search");

        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to search members: " + e.getMessage(), null, "/guilds/members/search");
        }
    }

    private List<APIMember> performFuzzySearch(Guild guild, String query, int limit, int minScore) {
        String searchQuery = query.toLowerCase();
        List<Member> members = guild.getMembers();
        
        return members.stream()
            .map(member -> {
                String username = member.getUser().getName().toLowerCase();
                String nickname = member.getNickname();
                String displayName = nickname != null ? nickname.toLowerCase() : username;
                
                // Use FuzzyWuzzy to calculate similarity scores
                int usernameScore = FuzzySearch.ratio(searchQuery, username);
                int displayNameScore = FuzzySearch.ratio(searchQuery, displayName);
                
                // Also check partial matches for better results
                int usernamePartialScore = FuzzySearch.partialRatio(searchQuery, username);
                int displayNamePartialScore = FuzzySearch.partialRatio(searchQuery, displayName);
                
                // Take the highest score
                int maxScore = Math.max(
                    Math.max(usernameScore, displayNameScore),
                    Math.max(usernamePartialScore, displayNamePartialScore)
                );
                
                return new MemberScore(member, maxScore);
            })
            .filter(score -> score.score >= minScore)
            .sorted((a, b) -> Integer.compare(b.score, a.score))
            .limit(limit)
            .map(score -> new APIMember(score.member))
            .collect(Collectors.toList());
    }

    private static class MemberScore {
        final Member member;
        final int score;
        
        MemberScore(Member member, int score) {
            this.member = member;
            this.score = score;
        }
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
    private String extractRequesterDiscordId(Request req) {
        String discordUserId = JwtUtils.extractDiscordUserId(req);
        if (discordUserId != null && !discordUserId.equals("invalid")) {
            return discordUserId;
        }
        return ParamValidator.convertUserID(JwtUtils.extractUserId(req));
    }

    private String getErrorJSON(String cause) {
        return String.format("{ \"error\" : \"%s\", \"info\" : \"bot_v=%s time=%s api_v=%s\" }", cause, dev.coolbot.bot.utils.VersionUtils.getDisplayVersion(), new Date().getTime(), "1");
    }
    private String withName(String name, Object list) {
        return String.format("{\"%s\": %s}", name, gson.toJson(list));
    }
    private String path(String path) {
        return URL_SLUG + path;
    }

    private Object handleBulkMembers(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.queryParamOrDefault("guild", null);

            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/guilds/members");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/guilds/members");

            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/guilds/members");
            }

            Member requestingMember = guild.getMemberById(uId);
            if (requestingMember == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/guilds/members");
            }

            // Parse request body for member IDs filter (optional)
            List<String> requestedMemberIds = null;
            String requestBody = req.body();
            if (requestBody != null && !requestBody.trim().isEmpty()) {
                try {
                    Map<String, Object> body = gson.fromJson(requestBody, Map.class);
                    if (body.containsKey("memberIds") && body.get("memberIds") instanceof List) {
                        requestedMemberIds = (List<String>) body.get("memberIds");
                    }
                } catch (Exception e) {
                    return ApiResponse.error("VALIDATION_ERROR", "Invalid JSON format in request body", null, "/guilds/members");
                }
            }

            List<Member> allMembers = guild.getMembers();
            List<Member> filteredMembers;

            if (requestedMemberIds != null && !requestedMemberIds.isEmpty()) {
                // Filter to only requested member IDs
                Set<String> requestedIdsSet = new HashSet<>(requestedMemberIds);
                filteredMembers = allMembers.stream()
                    .filter(member -> requestedIdsSet.contains(member.getId()))
                    .collect(java.util.stream.Collectors.toList());
            } else {
                // Return all members
                filteredMembers = allMembers;
            }

            // Convert to APIMember objects
            List<APIMember> apiMembers = new ArrayList<>();
            for (Member member : filteredMembers) {
                apiMembers.add(new APIMember(member, true));
            }

            Map<String, Object> response = Map.of(
                "members", apiMembers,
                "total", apiMembers.size(),
                "guildId", guildId
            );

            res.type("application/json");
            return ApiResponse.success(response, "/guilds/members");

        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve guild members: " + e.getMessage(), null, "/guilds/members");
        }
    }

    private Object handleBulkRoles(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.queryParamOrDefault("guild", null);

            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/guilds/members");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/guilds/members");

            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/guilds/members");
            }

            Member requestingMember = guild.getMemberById(uId);
            if (requestingMember == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/guilds/members");
            }

            // Parse request body for member IDs filter (optional)
            List<String> requestedRoleIds = null;
            String requestBody = req.body();
            if (requestBody != null && !requestBody.trim().isEmpty()) {
                try {
                    Map<String, Object> body = gson.fromJson(requestBody, Map.class);
                    if (body.containsKey("memberIds") && body.get("roleIds") instanceof List) {
                        requestedRoleIds = (List<String>) body.get("roleIds");
                    }
                } catch (Exception e) {
                    return ApiResponse.error("VALIDATION_ERROR", "Invalid JSON format in request body", null, "/guilds/members");
                }
            }

            List<Role> allRoles = guild.getRoles();
            List<Role> filteredRoles;

            if (requestedRoleIds != null && !requestedRoleIds.isEmpty()) {
                // Filter to only requested member IDs
                Set<String> requestedIdsSet = new HashSet<>(requestedRoleIds);
                filteredRoles = allRoles.stream()
                        .filter(role -> requestedIdsSet.contains(role.getId()))
                        .collect(java.util.stream.Collectors.toList());
            } else {
                // Return all members
                filteredRoles = allRoles;
            }

            // Convert to APIMember objects
            List<APIRole> apiMembers = new ArrayList<>();
            for (Role role : filteredRoles) {
                apiMembers.add(new APIRole(role, false));
            }

            Map<String, Object> response = Map.of(
                    "members", apiMembers,
                    "total", apiMembers.size(),
                    "guildId", guildId
            );

            res.type("application/json");
            return ApiResponse.success(response, "/guilds/members");

        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve guild members: " + e.getMessage(), null, "/guilds/members");
        }
    }

    private Object handleBulkNicknames(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.queryParamOrDefault("guild", null);

            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/guilds/members/nicknames");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/guilds/members/nicknames");

            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/guilds/members/nicknames");
            }

            Member requestingMember = guild.getMemberById(uId);
            if (requestingMember == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/guilds/members/nicknames");
            }

            // Check if user has permission to manage nicknames
            if (!Authz.canManageServer(requestingMember)) {
                return ApiResponse.error("FORBIDDEN", "User does not have permission to manage nicknames", "user", "/guilds/members/nicknames");
            }

            // Parse request body - expecting Map<String, String> of memberId -> nickname
            String requestBody = req.body();
            if (requestBody == null || requestBody.trim().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Request body is empty", null, "/guilds/members/nicknames");
            }

            Map<String, String> nicknameUpdates;
            try {
                nicknameUpdates = gson.fromJson(requestBody, new com.google.gson.reflect.TypeToken<Map<String, String>>(){}.getType());
            } catch (Exception e) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid JSON format in request body", null, "/guilds/members/nicknames");
            }

            if (nicknameUpdates == null || nicknameUpdates.isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "No nickname updates provided", null, "/guilds/members/nicknames");
            }

            // Process nickname updates
            Map<String, Object> results = new HashMap<>();
            List<Map<String, String>> successful = new ArrayList<>();
            List<Map<String, String>> failed = new ArrayList<>();

            for (Map.Entry<String, String> entry : nicknameUpdates.entrySet()) {
                String memberId = entry.getKey();
                String nickname = entry.getValue();

                try {
                    // Validate member ID
                    if (!isValidSnowflake(memberId)) {
                        failed.add(Map.of(
                            "memberId", memberId,
                            "error", "Invalid member ID format"
                        ));
                        continue;
                    }

                    Member member = guild.getMemberById(memberId);
                    if (member == null) {
                        failed.add(Map.of(
                            "memberId", memberId,
                            "error", "Member not found in guild"
                        ));
                        continue;
                    }

                    // Update nickname
                    member.modifyNickname(nickname).queue(
                        success -> {
                            Log.info(String.format("Updated nickname for %s (%s) to '%s'", 
                                member.getEffectiveName(), memberId, nickname));
                        },
                        error -> {
                            Log.error(String.format("Failed to update nickname for %s: %s", 
                                memberId, error.getMessage()));
                        }
                    );

                    successful.add(Map.of(
                        "memberId", memberId,
                        "nickname", nickname != null ? nickname : "null",
                        "memberName", member.getEffectiveName()
                    ));

                } catch (Exception e) {
                    Log.error("Error updating nickname for member " + memberId, e);
                    failed.add(Map.of(
                        "memberId", memberId,
                        "error", e.getMessage() != null ? e.getMessage() : "Unknown error"
                    ));
                }
            }

            results.put("successful", successful);
            results.put("failed", failed);
            results.put("totalRequested", nicknameUpdates.size());
            results.put("successCount", successful.size());
            results.put("failureCount", failed.size());

            for (Map<String, String> s : successful) {
                String memberId = s.get("memberId");
                if (memberId != null && !memberId.isBlank()) {
                    RealtimeEvents.publishRsiCompareMemberUpdated(guildId, "set_nickname", "", memberId, null, null, uId);
                }
            }

            res.type("application/json");
            return ApiResponse.success(results, "/guilds/members/nicknames");

        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update nicknames: " + e.getMessage(), null, "/guilds/members/nicknames");
        }
    }

    private Object handleMutualGuilds(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/guilds/mutual");

            // Get the User object first
            User user = Bot.jda.retrieveUserById(uId).complete();
            if (user == null) {
                return ApiResponse.error("NOT_FOUND", "User not found", "user", "/guilds/mutual");
            }
            
            // Get mutual guilds between bot and user
            List<Guild> mutualGuilds = Bot.jda.getMutualGuilds(user);
            
            // Convert to APIGuild objects
            List<APIGuild> apiGuilds = new ArrayList<>();
            for (Guild guild : mutualGuilds) {
                apiGuilds.add(new APIGuild(guild));
            }

            Map<String, Object> response = Map.of(
                "guilds", apiGuilds,
                "total", apiGuilds.size(),
                "userId", uId
            );

            res.type("application/json");
            return ApiResponse.success(response, "/guilds/mutual");

        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve mutual guilds: " + e.getMessage(), null, "/guilds/mutual");
        }
    }
} 
