package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.services.BotNotificationsChannelResolver;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Manage {@link GuildConfig#getBotNotificationsChannelId()} (Manage Server).
 */
public class GuildBotNotificationsControllerV2 {
    private static final String URL_SLUG = "/api/v2";
    private static final String ROUTE = "/guilds/:guildid/bot-notifications";
    private static final Gson gson = GsonUtils.getGson();

    public GuildBotNotificationsControllerV2() {
        Spark.get(path(ROUTE), this::handleGet);
        Spark.patch(path(ROUTE), this::handlePatch);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    private Object[] requireManage(Request req, Response res, String guildId, String endpoint) {
        ParamValidationResult g = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!g.isOk()) {
            res.status(400);
            return new Object[]{ApiResponse.error("VALIDATION_ERROR", g.getError(), "guildid", endpoint, req)};
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            res.status(404);
            return new Object[]{ApiResponse.error("NOT_FOUND", "Guild not found", "guildid", endpoint, req)};
        }
        String userId = ParamValidator.convertUserID(JwtUtils.extractUserId(req));
        ParamValidationResult u = ParamValidator.requireSnowflake(userId, "User ID");
        if (!u.isOk()) {
            res.status(401);
            return new Object[]{ApiResponse.error("UNAUTHORIZED", "User could not be resolved", null, endpoint, req)};
        }
        Member member = guild.getMemberById(userId);
        if (member == null) {
            res.status(403);
            return new Object[]{ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", endpoint, req)};
        }
        if (!Authz.canManageServer(member)) {
            res.status(403);
            return new Object[]{ApiResponse.error("FORBIDDEN", "Manage Server is required", null, endpoint, req)};
        }
        return new Object[]{guild, GuildsUtils.findGuildByID(guildId)};
    }

    private Object handleGet(Request req, Response res) {
        String guildId = req.params(":guildid");
        String ep = path(ROUTE);
        Object[] auth = requireManage(req, res, guildId, ep);
        if (auth.length == 1) {
            return auth[0];
        }
        Guild guild = (Guild) auth[0];
        GuildConfig cfg = (GuildConfig) auth[1];
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("botNotificationsChannelId", cfg.getBotNotificationsChannelId());
        body.put("resolvedBotNotificationsChannelId", BotNotificationsChannelResolver.resolve(guild, cfg));
        return ApiResponse.success(body, ep, req);
    }

    private Object handlePatch(Request req, Response res) {
        String guildId = req.params(":guildid");
        String ep = path(ROUTE);
        Object[] auth = requireManage(req, res, guildId, ep);
        if (auth.length == 1) {
            return auth[0];
        }
        Guild guild = (Guild) auth[0];
        GuildConfig cfg = (GuildConfig) auth[1];
        JsonObject body = req.body() != null && !req.body().isBlank()
            ? gson.fromJson(req.body(), JsonObject.class)
            : new JsonObject();
        if (!body.has("botNotificationsChannelId")) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "botNotificationsChannelId is required (or null to clear)", "body", ep, req);
        }
        if (body.get("botNotificationsChannelId").isJsonNull()) {
            cfg.setBotNotificationsChannelId(null);
        } else {
            String id = body.get("botNotificationsChannelId").getAsString();
            ParamValidationResult ch = ParamValidator.requireSnowflake(id, "Channel ID");
            if (!ch.isOk()) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", ch.getError(), "botNotificationsChannelId", ep, req);
            }
            GuildMessageChannel channel = guild.getChannelById(GuildMessageChannel.class, id);
            if (channel == null || guild.getSelfMember() == null || !guild.getSelfMember().hasAccess(channel)) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Bot cannot access that channel", "botNotificationsChannelId", ep, req);
            }
            cfg.setBotNotificationsChannelId(id);
        }
        cfg.updateSelf();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("botNotificationsChannelId", cfg.getBotNotificationsChannelId());
        out.put("resolvedBotNotificationsChannelId", BotNotificationsChannelResolver.resolve(guild, cfg));
        return ApiResponse.success(out, ep, req);
    }
}
