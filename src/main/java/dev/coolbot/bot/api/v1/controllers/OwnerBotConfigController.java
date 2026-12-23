package dev.coolbot.bot.api.v1.controllers;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.BotConfig;
import dev.coolbot.bot.S3Config;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.operator.OwnerAuth;
import dev.coolbot.bot.utils.ConfigUtils;
import dev.coolbot.bot.utils.GsonUtils;
import spark.Request;
import spark.Response;
import spark.Spark;

/**
 * Owner-only API for reading and updating the bot's main configuration (BotConfig).
 * Config is persisted to the coolbot.cfg file; some changes may require a bot restart to take effect.
 */
public class OwnerBotConfigController {

    private static final String URL_SLUG = "/api/v1";
    private static final String BOT_CONFIG_PATH = URL_SLUG + "/owner/bot-config";
    private final Gson gson = GsonUtils.getGson();

    public OwnerBotConfigController() {
        Spark.get(BOT_CONFIG_PATH, this::handleGet);
        Spark.put(BOT_CONFIG_PATH, this::handlePut);
    }

    private Object handleGet(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, BOT_CONFIG_PATH, req);
        }
        res.type("application/json");
        if (Bot.config == null) {
            res.status(503);
            return ApiResponse.error("SERVICE_UNAVAILABLE", "Bot config not loaded", null, BOT_CONFIG_PATH, req);
        }
        String json = gson.toJson(Bot.config);
        return ApiResponse.success(gson.fromJson(json, java.util.Map.class), BOT_CONFIG_PATH, req);
    }

    private Object handlePut(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, BOT_CONFIG_PATH, req);
        }
        res.type("application/json");
        String body = req.body();
        if (body == null || body.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "JSON body required", null, BOT_CONFIG_PATH, req);
        }
        try {
            BotConfig parsed = gson.fromJson(body, BotConfig.class);
            if (parsed == null) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Invalid config", null, BOT_CONFIG_PATH, req);
            }
            // Clients often send only S3_KEY/S3_SECRET; merge so region/endpoint/bucket are not wiped to null.
            S3Config existingS3 = Bot.config != null ? Bot.config.getS3Config() : null;
            parsed.setS3Config(S3Config.merge(existingS3, parsed.getS3Config()));
            Bot.config = parsed;
            ConfigUtils.saveConfig();
            return ApiResponse.success(gson.fromJson(gson.toJson(Bot.config), java.util.Map.class), BOT_CONFIG_PATH, req);
        } catch (JsonSyntaxException e) {
            res.status(400);
            return ApiResponse.error("INVALID_REQUEST", "Invalid JSON: " + e.getMessage(), null, BOT_CONFIG_PATH, req);
        }
    }
}
