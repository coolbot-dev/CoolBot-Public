package dev.coolbot.bot.api.v1.controllers;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.operator.OwnerAuth;
import dev.coolbot.bot.db.dbutils.GlobalAiConfigUtils;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.Map;

/**
 * Owner-only API for global AI config (e.g. RAG rewrite model).
 * Complements OwnerAiPromptsController (prompts vs config values).
 */
public class OwnerAiConfigController {

    private static final String URL_SLUG = "/api/v1";
    private static final String RAG_REWRITE_MODEL_PATH = URL_SLUG + "/owner/ai-config/rag-rewrite-model";
    private final Gson gson = new Gson();

    public OwnerAiConfigController() {
        Spark.get(RAG_REWRITE_MODEL_PATH, this::handleGetRagRewriteModel);
        Spark.put(RAG_REWRITE_MODEL_PATH, this::handlePutRagRewriteModel);
    }

    private Object handleGetRagRewriteModel(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, RAG_REWRITE_MODEL_PATH, req);
        }
        res.type("application/json");
        String modelId = GlobalAiConfigUtils.getRagRewriteModel();
        return ApiResponse.success(Map.of("modelId", modelId != null ? modelId : ""), RAG_REWRITE_MODEL_PATH, req);
    }

    private Object handlePutRagRewriteModel(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, RAG_REWRITE_MODEL_PATH, req);
        }
        res.type("application/json");
        Map<?, ?> body = null;
        try {
            String raw = req.body();
            body = (raw != null && !raw.isBlank()) ? gson.fromJson(raw, Map.class) : null;
        } catch (JsonSyntaxException e) {
            res.status(400);
            return ApiResponse.error("INVALID_REQUEST", "Invalid JSON body", null, RAG_REWRITE_MODEL_PATH, req);
        }
        String modelId = body != null && body.containsKey("modelId") ? String.valueOf(body.get("modelId")).trim() : null;
        GlobalAiConfigUtils.putRagRewriteModel(modelId);
        return ApiResponse.success(Map.of("modelId", modelId != null ? modelId : "", "updated", true), RAG_REWRITE_MODEL_PATH, req);
    }
}
