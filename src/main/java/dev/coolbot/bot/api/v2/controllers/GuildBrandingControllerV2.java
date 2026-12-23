package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.services.GuildBrandingService;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.Map;

public class GuildBrandingControllerV2 {
    private static final String URL_SLUG = "/api/v2";
    private static final String BRANDING_PATH = "/guilds/:guildid/branding";
    private static final String APPLY_PATH = "/guilds/:guildid/branding/apply";
    private static final Gson gson = GsonUtils.getGson();

    private final GuildBrandingService brandingService = new GuildBrandingService();

    public GuildBrandingControllerV2() {
        Spark.get(path(BRANDING_PATH), this::handleGetBranding);
        Spark.put(path(BRANDING_PATH), this::handlePutBranding);
        Spark.post(path(APPLY_PATH), this::handleApplyBranding);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    private Object handleGetBranding(Request req, Response res) {
        GuildAccess access = validateGuildAccess(req, path(BRANDING_PATH));
        if (access.error != null) {
            return access.error;
        }

        if (!Authz.canManageServer(access.member)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "User does not have permission to manage this guild", "user", path(BRANDING_PATH), req);
        }

        try {
            return ApiResponse.success(brandingService.getBrandingView(access.guild), path(BRANDING_PATH), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to load branding settings: " + e.getMessage(), null, path(BRANDING_PATH), req);
        }
    }

    private Object handlePutBranding(Request req, Response res) {
        GuildAccess access = validateGuildAccess(req, path(BRANDING_PATH));
        if (access.error != null) {
            return access.error;
        }

        if (!Authz.canManageServer(access.member)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "User does not have permission to manage this guild", "user", path(BRANDING_PATH), req);
        }

        try {
            Map<String, Object> body = gson.fromJson(req.body(), Map.class);
            if (body == null) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Request body is required", null, path(BRANDING_PATH), req);
            }

            brandingService.saveProfile(access.guild.getId(), body);
            return ApiResponse.success(brandingService.getBrandingView(access.guild), path(BRANDING_PATH), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to save branding settings: " + e.getMessage(), null, path(BRANDING_PATH), req);
        }
    }

    private Object handleApplyBranding(Request req, Response res) {
        GuildAccess access = validateGuildAccess(req, path(APPLY_PATH));
        if (access.error != null) {
            return access.error;
        }

        if (!Authz.canManageServer(access.member)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "User does not have permission to manage this guild", "user", path(APPLY_PATH), req);
        }

        try {
            String actorUserId = access.member != null ? access.member.getId() : JwtUtils.extractDiscordUserId(req);
            return ApiResponse.success(brandingService.applyBranding(access.guild, actorUserId), path(APPLY_PATH), req);
        } catch (IllegalStateException e) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", e.getMessage(), null, path(APPLY_PATH), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to apply branding settings: " + e.getMessage(), null, path(APPLY_PATH), req);
        }
    }

    private GuildAccess validateGuildAccess(Request req, String endpoint) {
        String guildId = req.params(":guildid");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return GuildAccess.error(ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", endpoint, req));
        }

        String userId = JwtUtils.extractDiscordUserId(req);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(userId, "User ID");
        if (!userCheck.isOk()) {
            return GuildAccess.error(ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", endpoint, req));
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return GuildAccess.error(ApiResponse.error("NOT_FOUND", "Unable to find guild (" + guildId + ")", "guildid", endpoint, req));
        }

        Member member = guild.getMemberById(userId);
        if (member == null) {
            return GuildAccess.error(ApiResponse.error("FORBIDDEN", "User cannot be found or does not have access", "user", endpoint, req));
        }

        return new GuildAccess(guild, member, null);
    }

    private static class GuildAccess {
        private final Guild guild;
        private final Member member;
        private final Object error;

        private GuildAccess(Guild guild, Member member, Object error) {
            this.guild = guild;
            this.member = member;
            this.error = error;
        }

        private static GuildAccess error(Object error) {
            return new GuildAccess(null, null, error);
        }
    }
}
