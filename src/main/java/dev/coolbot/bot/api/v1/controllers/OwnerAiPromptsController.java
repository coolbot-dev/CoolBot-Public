package dev.coolbot.bot.api.v1.controllers;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.operator.OwnerAuth;
import dev.coolbot.bot.db.GlobalAiPromptDefaults;
import dev.coolbot.bot.db.dbutils.GlobalAiPromptsUtils;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.Map;

/**
 * Owner-only API to read and update global AI system prompts (stored in global_ai_prompts).
 * Allows adjusting prompts at runtime without recompile.
 */
public class OwnerAiPromptsController {

    private static final String URL_SLUG = "/api/v1";
    private final Gson gson = new Gson();

    public OwnerAiPromptsController() {
        Spark.get(path("/owner/ai-prompts"), this::handleGetAll);
        Spark.get(path("/owner/ai-prompts/:key"), this::handleGetOne);
        Spark.put(path("/owner/ai-prompts/:key"), this::handlePut);
        Spark.delete(path("/owner/ai-prompts/:key"), this::handleReset);
    }

    private String path(String p) {
        return URL_SLUG + p;
    }

    private Object handleGetAll(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, path("/owner/ai-prompts"), req);
        }
        res.type("application/json");
        Map<String, String> prompts = GlobalAiPromptsUtils.getAll();
        return ApiResponse.success(Map.of("prompts", prompts), path("/owner/ai-prompts"), req);
    }

    private Object handleGetOne(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, path("/owner/ai-prompts/:key"), req);
        }
        res.type("application/json");
        String key = req.params(":key");
        if (key == null || key.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Prompt key required", "key", path("/owner/ai-prompts/:key"), req);
        }
        String content = GlobalAiPromptsUtils.get(key);
        if (content == null && !GlobalAiPromptDefaults.isKnownKey(key)) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Unknown prompt key: " + key, "key", path("/owner/ai-prompts/:key"), req);
        }
        return ApiResponse.success(Map.of("key", key, "content", content != null ? content : ""), path("/owner/ai-prompts/:key"), req);
    }

    private Object handlePut(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, path("/owner/ai-prompts/:key"), req);
        }
        res.type("application/json");
        String key = req.params(":key");
        if (key == null || key.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Prompt key required", "key", path("/owner/ai-prompts/:key"), req);
        }
        Map<?, ?> body = null;
        try {
            String raw = req.body();
            body = (raw != null && !raw.isBlank()) ? gson.fromJson(raw, Map.class) : null;
        } catch (JsonSyntaxException e) {
            res.status(400);
            return ApiResponse.error("INVALID_REQUEST", "Invalid JSON body", null, path("/owner/ai-prompts/:key"), req);
        }
        String content = body != null && body.containsKey("content") ? String.valueOf(body.get("content")) : null;
        GlobalAiPromptsUtils.put(key, content);
        return ApiResponse.success(Map.of("key", key, "updated", true), path("/owner/ai-prompts/:key"), req);
    }

    private Object handleReset(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, path("/owner/ai-prompts/:key"), req);
        }
        res.type("application/json");
        String key = req.params(":key");
        if (key == null || key.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Prompt key required", "key", path("/owner/ai-prompts/:key"), req);
        }
        if (!GlobalAiPromptDefaults.isKnownKey(key)) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Cannot reset unknown key; use PUT to set custom keys", "key", path("/owner/ai-prompts/:key"), req);
        }
        GlobalAiPromptsUtils.resetToDefault(key);
        return ApiResponse.success(Map.of("key", key, "reset", true), path("/owner/ai-prompts/:key"), req);
    }
}
