package dev.coolbot.bot.api.v1.controllers;

import dev.coolbot.bot.services.DefaultFeatureLimits;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.coolbot.bot.services.AIRateLimitService;
import dev.coolbot.bot.services.AIUsageTrackingService;
import dev.coolbot.bot.services.GuildOpenRouterCredentials;
import dev.coolbot.bot.services.OpenRouterServiceManager;
import dev.coolbot.bot.utils.SharedHttp;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import com.google.gson.reflect.TypeToken;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.dto.RateLimitUpdateRequest;
import dev.coolbot.bot.operator.OwnerAuth;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.ForumChannel;
import net.dv8tion.jda.api.entities.channel.concrete.ThreadChannel;
import dev.coolbot.bot.db.dbutils.GuildAIConfigUtils;
import dev.coolbot.bot.db.dbutils.GuildEmbeddingUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.GlobalAiConfigUtils;
import dev.coolbot.bot.db.dbutils.OpenRouterModelUtils;
import dev.coolbot.bot.db.objects.GuildAIConfig;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.AIModelService;
import dev.coolbot.bot.services.EmbeddingService;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import spark.Request;
import spark.Response;
import spark.Spark;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Sorts;
import org.bson.Document;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.in;

public class GuildAIController {
    private static final String URL_SLUG = "/api/v1";
    private static final Gson gson = GsonUtils.getGson();
    private final AIModelService aiModelService;
    
    public GuildAIController() {
        this.aiModelService = new AIModelService();
        
        // Public endpoints (guild members can access)
        Spark.get(path("/guilds/ai/availability"), this::handleAiAvailability);
        Spark.put(path("/guilds/ai/openrouter-key"), this::handlePutOpenRouterKey);
        Spark.delete(path("/guilds/ai/openrouter-key"), this::handleDeleteOpenRouterKey);
        Spark.post(path("/guilds/ai/chat-completion"), this::handleChatCompletion);
        Spark.get(path("/guilds/ai/config"), this::handleGetAIConfig);
        Spark.get(path("/guilds/ai/state"), this::handleGetAIState);
        Spark.get(path("/guilds/ai/models"), this::handleGetModels);
        Spark.post(path("/guilds/ai/models"), this::handleAddModel);
        Spark.put(path("/guilds/ai/models/:id"), this::handleUpdateModel);
        Spark.delete(path("/guilds/ai/models/:id"), this::handleRemoveModel);
        Spark.get(path("/guilds/ai/prompts"), this::handleGetPrompts);
        Spark.put(path("/guilds/ai/prompts"), this::handleUpdatePrompts);
        Spark.get(path("/guilds/ai/usage"), this::handleGetUsageStats);
        
        // Owner-only endpoints for rate limiting
        Spark.get(path("/guilds/ai/rate-limit"), this::handleGetRateLimit);
        Spark.put(path("/guilds/ai/rate-limit"), this::handleUpdateRateLimit);
        Spark.post(path("/guilds/ai/rate-limit/reset"), this::handleResetRateLimit);
        
        // Guild access endpoints for default model and prompt
        Spark.put(path("/guilds/ai/default-model"), this::handleSetDefaultModel);
        Spark.put(path("/guilds/ai/default-prompt"), this::handleSetDefaultPrompt);
        Spark.put(path("/guilds/ai/scenario-default-model"), this::handleSetScenarioDefaultModel);

        // Embeddings / RAG
        Spark.put(path("/guilds/ai/embeddings"), this::handlePutEmbeddings);
        Spark.post(path("/guilds/ai/embeddings/backfill"), this::handleBackfillEmbeddings);
        Spark.get(path("/guilds/ai/embeddings/test-search"), this::handleTestSearchEmbeddings);
    }
    
    // Public: Get rate limits for a guild (anyone can view)
    private Object handleGetRateLimit(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (guildId == null) {
            response.status(400);
            return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
        }
        
        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild");
        }
        
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
        
        Map<String, Object> rateLimitInfo = new HashMap<>();
        rateLimitInfo.put("guildId", guildId);
        rateLimitInfo.put("requestsPerMinute", config.rateLimit.requestsPerMinute);
        rateLimitInfo.put("requestsPerHour", config.rateLimit.requestsPerHour);
        rateLimitInfo.put("requestsPerDay", config.rateLimit.requestsPerDay);
        rateLimitInfo.put("enabled", config.rateLimit.enabled);
        rateLimitInfo.put("usageStats", config.usageStats);
        
        return ApiResponse.success(rateLimitInfo);
    }
    
    // Owner-only: Update rate limits for a guild
    private Object handleUpdateRateLimit(Request request, Response response) {
        if (!OwnerAuth.isBotOwner(request)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "Bot owner access required");
        }
        
        try {
            RateLimitUpdateRequest updateRequest = gson.fromJson(request.body(), RateLimitUpdateRequest.class);
            String guildId = updateRequest.getGuildId();
            
            if (guildId == null || guildId.isEmpty()) {
                response.status(400);
                return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
            }
            
            GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            
            // Update rate limit configuration with validation
            config.rateLimit.requestsPerMinute = Math.max(1, Math.min(100, updateRequest.getRequestsPerMinute()));
            config.rateLimit.requestsPerHour = Math.max(1, Math.min(1000, updateRequest.getRequestsPerHour()));
            config.rateLimit.requestsPerDay = Math.max(1, Math.min(10000, updateRequest.getRequestsPerDay()));
            config.rateLimit.enabled = updateRequest.isEnabled();
            
            GuildAIConfigUtils.updateGuildAIConfig(config);
            
            return ApiResponse.success("Rate limits updated successfully");
        } catch (Exception e) {
            response.status(400);
            return ApiResponse.error("INVALID_REQUEST", "Invalid request format: " + e.getMessage());
        }
    }
    
    // Owner-only: Reset usage stats for a guild
    private Object handleResetRateLimit(Request request, Response response) {
        if (!OwnerAuth.isBotOwner(request)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "Bot owner access required");
        }
        
        try {
            String guildId = request.queryParams("guild");
            if (guildId == null || guildId.isEmpty()) {
                response.status(400);
                return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
            }
            
            GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            
            // Reset usage stats
            config.usageStats.requestsToday = 0;
            config.usageStats.requestsThisHour = 0;
            config.usageStats.requestsThisMinute = 0;
            config.usageStats.lastReset = System.currentTimeMillis();
            config.usageStats.modelUsage.clear();
            
            GuildAIConfigUtils.updateGuildAIConfig(config);
            
            return ApiResponse.success("Usage stats reset successfully");
        } catch (Exception e) {
            response.status(400);
            return ApiResponse.error("INVALID_REQUEST", "Invalid request format: " + e.getMessage());
        }
    }
    
    
    private void resetUsageStats(GuildAIConfig config) {
        config.usageStats.requestsToday = 0;
        config.usageStats.requestsThisHour = 0;
        config.usageStats.requestsThisMinute = 0;
        config.usageStats.lastReset = System.currentTimeMillis();
        config.usageStats.modelUsage.clear();
        GuildAIConfigUtils.updateGuildAIConfig(config);
    }

    private void putGlobalAiStatus(Map<String, Object> config, String guildId) {
        boolean byokEnabled = GuildOpenRouterCredentials.isConfigured(guildId);
        boolean globalAiEnabled = byokEnabled || GlobalAiConfigUtils.isAiEnabled();
        config.put("byokEnabled", byokEnabled);
        config.put("globalAiEnabled", globalAiEnabled);
        config.put("globalAiDisabled", !globalAiEnabled);
        config.put("disabledReason", globalAiEnabled ? "" : GlobalAiConfigUtils.AI_DISABLED_MESSAGE);
    }
    
    private Object handleAiAvailability(Request request, Response response) {
        String guildId = request.queryParams("guild");
        String actor = JwtUtils.extractUserId(request);
        Guild guild = guildId != null && guildId.matches("[0-9]{17,20}") ? Bot.jda.getGuildById(guildId) : null;
        if (guild == null || actor == null || guild.getMemberById(ParamValidator.convertUserID(actor)) == null) {
            return aiError(response, 403, "ACCESS_DENIED", "No access to guild");
        }
        Map<String, Object> status = new HashMap<>();
        putGlobalAiStatus(status, guildId);
        return ApiResponse.success(status);
    }

    private Object handlePutOpenRouterKey(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (guildId == null || !hasGuildAccess(request, guildId)) {
            return aiError(response, 403, "ACCESS_DENIED", "No access to guild");
        }
        try {
            String key = JsonParser.parseString(request.body()).getAsJsonObject().get("apiKey").getAsString().trim();
            if (!key.matches("sk-or-[A-Za-z0-9_-]{16,250}")) {
                return aiError(response, 400, "INVALID_KEY", "Enter a valid OpenRouter API key.");
            }
            if (!GuildOpenRouterCredentials.save(guildId, ParamValidator.convertUserID(JwtUtils.extractUserId(request)), key)) {
                return aiError(response, 400, "INVALID_KEY", "OpenRouter could not verify this API key.");
            }
            return ApiResponse.success(Map.of("byokEnabled", true));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return aiError(response, 503, "KEY_SETUP_FAILED", "OpenRouter key verification was interrupted.");
        } catch (Exception e) {
            return aiError(response, 503, "KEY_SETUP_FAILED", "Could not save the OpenRouter key. Check the server's key storage configuration.");
        }
    }

    private Object handleDeleteOpenRouterKey(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (guildId == null || !hasGuildAccess(request, guildId)) {
            return aiError(response, 403, "ACCESS_DENIED", "No access to guild");
        }
        GuildOpenRouterCredentials.remove(guildId);
        return ApiResponse.success(Map.of("byokEnabled", false));
    }

    private Object handleChatCompletion(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (guildId == null || !hasGuildAccess(request, guildId)) {
            return aiError(response, 403, "ACCESS_DENIED", "No access to guild");
        }
        if (GlobalAiConfigUtils.isAiDisabled(guildId)) {
            return aiError(response, 503, "AI_DISABLED", GlobalAiConfigUtils.AI_DISABLED_MESSAGE);
        }
        GuildConfig guild = GuildsUtils.findGuildByID(guildId);
        if (guild == null || !guild.getFeature(GuildFeatureType.AI).isEnabled()) {
            return aiError(response, 403, "AI_NOT_ENABLED", "AI is not enabled for this server.");
        }
        String feature = request.queryParams("feature");
        boolean workflow = "workflow_ai".equals(feature);
        if (!workflow && !"rag_chat".equals(feature)) {
            return aiError(response, 400, "INVALID_FEATURE", "Invalid AI feature.");
        }
        if (request.body().length() > 512_000) {
            return aiError(response, 413, "REQUEST_TOO_LARGE", "AI request is too large.");
        }
        String userId = ParamValidator.convertUserID(JwtUtils.extractUserId(request));
        try {
            JsonObject input = JsonParser.parseString(request.body()).getAsJsonObject();
            if (!input.has("messages") || !input.get("messages").isJsonArray()) {
                return aiError(response, 400, "INVALID_REQUEST", "Messages are required.");
            }
            OpenRouterServiceManager.Credential credential = new OpenRouterServiceManager().resolve(guildId);
            if (!credential.guildOwned() && "true".equals(request.queryParams("guildKeyOnly"))) {
                return aiError(response, 503, "AI_DISABLED", GlobalAiConfigUtils.AI_DISABLED_MESSAGE);
            }
            if (credential.key() == null || credential.key().isBlank()) {
                return aiError(response, 503, "PROVIDER_NOT_CONFIGURED", "OpenRouter is not configured.");
            }
            var rate = new AIRateLimitService().checkRateLimit(guildId, userId, feature, credential.guildOwned());
            if (rate == AIRateLimitService.RateLimitResult.INSUFFICIENT_CREDITS) {
                return aiError(response, 402, "INSUFFICIENT_CREDITS", "Insufficient AI credits.");
            }
            if (rate != AIRateLimitService.RateLimitResult.ALLOWED) {
                return aiError(response, 429, "AI_RATE_LIMIT", "AI rate limit reached.");
            }

            String model = "google/gemini-3-flash-preview";
            if (!workflow) {
                GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
                if (config.defaultModel != null && config.availableModels != null) {
                    for (GuildAIConfig.AIModel entry : config.availableModels.values()) {
                        if (config.defaultModel.equals(entry.id) && entry.openRouterId != null && !entry.openRouterId.isBlank()) {
                            model = entry.openRouterId;
                            break;
                        }
                    }
                }
            }
            boolean stream = workflow && input.has("stream") && input.get("stream").getAsBoolean();
            JsonObject body = new JsonObject();
            body.addProperty("model", model);
            body.add("messages", input.get("messages"));
            body.addProperty("max_tokens", workflow ? 4000 : 2000);
            body.addProperty("temperature", workflow ? 0.3 : 0.5);
            body.addProperty("stream", stream);
            if (stream) {
                JsonObject options = new JsonObject();
                options.addProperty("include_usage", true);
                body.add("stream_options", options);
            }
            if (workflow && input.has("tools")) {
                var tools = input.getAsJsonArray("tools");
                for (var tool : tools) {
                    if (!tool.isJsonObject() || !tool.getAsJsonObject().has("type")
                            || !"function".equals(tool.getAsJsonObject().get("type").getAsString())) {
                        return aiError(response, 400, "INVALID_TOOL", "Only workflow function tools are supported.");
                    }
                }
                body.add("tools", tools);
            }
            HttpRequest upstream = HttpRequest.newBuilder(URI.create(OpenRouterServiceManager.BASE_URL + "chat/completions"))
                    .header("Authorization", "Bearer " + credential.key())
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(120))
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
            var result = SharedHttp.client().send(upstream, HttpResponse.BodyHandlers.ofInputStream());
            try (var providerBody = result.body()) {
                if (result.statusCode() != 200) {
                    int status = result.statusCode();
                    return aiError(response, status >= 400 && status < 500 ? status : 502,
                            "PROVIDER_ERROR", "OpenRouter rejected the request. Check the key, balance, and model access.");
                }
                if (!stream) {
                    String payload = new String(providerBody.readAllBytes(), StandardCharsets.UTF_8);
                    if (!trackChatRound(JsonParser.parseString(payload).getAsJsonObject(), guildId, userId, feature, model, credential.guildOwned())) {
                        return aiError(response, 402, "INSUFFICIENT_CREDITS", "Insufficient AI credits.");
                    }
                    response.type("application/json");
                    return payload;
                }

                response.type("text/event-stream");
                response.header("Cache-Control", "no-cache");
                var output = response.raw().getOutputStream();
                var reader = new BufferedReader(new InputStreamReader(providerBody, StandardCharsets.UTF_8));
                boolean settled = false;
                boolean finished = false;
                for (String line; (line = reader.readLine()) != null;) {
                    if ("data: [DONE]".equals(line)) finished = true;
                    if (!settled && line.startsWith("data: {")) {
                        JsonObject event = JsonParser.parseString(line.substring(6)).getAsJsonObject();
                        if (event.has("usage") && event.get("usage").isJsonObject()) {
                            settled = true;
                            if (!trackChatRound(event, guildId, userId, feature, model, credential.guildOwned())) {
                                writeStreamError(response, 402, "Insufficient AI credits.");
                                return "";
                            }
                        }
                    }
                    output.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                    if (line.isEmpty()) output.flush();
                }
                if (!finished) writeStreamError(response, 502, "OpenRouter closed the stream before completing the request.");
                return "";
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (response.raw().isCommitted()) return "";
            return aiError(response, 503, "PROVIDER_ERROR", "OpenRouter request interrupted.");
        } catch (Exception e) {
            if (response.raw().isCommitted()) {
                writeStreamError(response, 502, "OpenRouter could not complete the request.");
                return "";
            }
            return aiError(response, 502, "PROVIDER_ERROR", "OpenRouter could not complete the request.");
        }
    }

    private void writeStreamError(Response response, int code, String message) {
        String error = gson.toJson(Map.of("error", Map.of("message", message, "code", code)));
        try {
            var output = response.raw().getOutputStream();
            output.write(("data: " + error + "\n\n").getBytes(StandardCharsets.UTF_8));
            output.flush();
        } catch (java.io.IOException ignored) {
            // The client has disconnected.
        }
    }

    private boolean trackChatRound(JsonObject result, String guildId, String userId, String feature,
                                   String model, boolean guildOwned) {
        if (!result.has("usage") || !result.get("usage").isJsonObject()) return true;
        JsonObject usage = result.getAsJsonObject("usage");
        int inputTokens = usage.has("prompt_tokens") ? usage.get("prompt_tokens").getAsInt() : 0;
        int outputTokens = usage.has("completion_tokens") ? usage.get("completion_tokens").getAsInt() : 0;
        String id = result.has("id") && !result.get("id").isJsonNull() ? result.get("id").getAsString() : null;
        return new AIUsageTrackingService().trackUsage(guildId, userId, feature, model,
                inputTokens, outputTokens, id, guildOwned);
    }

    private Object aiError(Response response, int status, String code, String message) {
        response.status(status);
        return ApiResponse.error(code, message);
    }

    // Public endpoint: Get AI config (without rate limits)
    private Object handleGetAIConfig(Request request, Response response) {
        try {
            String guildId = request.queryParams("guild");
            if (guildId == null) {
                response.status(400);
                return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
            }
            
            if (!hasGuildAccess(request, guildId)) {
                response.status(403);
                return ApiResponse.error("ACCESS_DENIED", "No access to guild");
            }
            
            GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
            boolean aiFeatureEnabled = guildConfig != null && guildConfig.getFeature(GuildFeatureType.AI).isEnabled();

            // Create response without sensitive data
            Map<String, Object> publicConfig = new HashMap<>();
            publicConfig.put("defaultModel", config.defaultModel);
            publicConfig.put("defaultSystemPrompt", config.defaultSystemPrompt);
            publicConfig.put("scenarioDefaultModel", config.scenarioDefaultModel != null ? config.scenarioDefaultModel : new HashMap<>());
            publicConfig.put("guildId", config.guildID);
            publicConfig.put("availableModels", config.availableModels);
            publicConfig.put("customPrompts", config.customPrompts);
            publicConfig.put("enabled", config.enabled);
            putGlobalAiStatus(publicConfig, guildId);
            publicConfig.put("aiFeatureEnabled", aiFeatureEnabled);
            publicConfig.put("rateLimits", config.rateLimit);
            publicConfig.put("embeddingsEnabled", GuildAIConfigUtils.isEmbeddingsEnabled(guildId));
            publicConfig.put("monthlyFreeTokenCap", DefaultFeatureLimits.AI_MONTHLY_FREE_TOKENS);
            publicConfig.put("conversationHistoryLimit", DefaultFeatureLimits.AI_CONVERSATION_HISTORY_MESSAGES);
            // Don't include API key in public response
            
            return ApiResponse.success(publicConfig);
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "An error occurred while fetching AI config");
        }
    }

    // Public endpoint: Batched AI state for dashboard hydration/refresh
    private Object handleGetAIState(Request request, Response response) {
        try {
            String guildId = request.queryParams("guild");
            if (guildId == null) {
                response.status(400);
                return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
            }

            if (!hasGuildAccess(request, guildId)) {
                response.status(403);
                return ApiResponse.error("ACCESS_DENIED", "No access to guild");
            }

            GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
            boolean aiFeatureEnabled = guildConfig != null && guildConfig.getFeature(GuildFeatureType.AI).isEnabled();

            Map<String, Object> aiConfig = new HashMap<>();
            aiConfig.put("defaultModel", config.defaultModel);
            aiConfig.put("defaultSystemPrompt", config.defaultSystemPrompt);
            aiConfig.put("scenarioDefaultModel", config.scenarioDefaultModel != null ? config.scenarioDefaultModel : new HashMap<>());
            aiConfig.put("guildId", config.guildID);
            aiConfig.put("availableModels", config.availableModels);
            aiConfig.put("customPrompts", config.customPrompts);
            aiConfig.put("enabled", config.enabled);
            putGlobalAiStatus(aiConfig, guildId);
            aiConfig.put("aiFeatureEnabled", aiFeatureEnabled);
            aiConfig.put("rateLimits", config.rateLimit);
            aiConfig.put("embeddingsEnabled", GuildAIConfigUtils.isEmbeddingsEnabled(guildId));
            aiConfig.put("monthlyFreeTokenCap", DefaultFeatureLimits.AI_MONTHLY_FREE_TOKENS);
            aiConfig.put("conversationHistoryLimit", DefaultFeatureLimits.AI_CONVERSATION_HISTORY_MESSAGES);

            List<GuildAIConfig.AIModel> models = aiModelService.getAvailableModels(guildId);
            List<Map<String, Object>> enhancedModels = new ArrayList<>();
            for (GuildAIConfig.AIModel model : models) {
                Map<String, Object> enhancedModel = new HashMap<>();
                enhancedModel.put("id", model.id);
                enhancedModel.put("displayName", model.displayName);
                enhancedModel.put("openRouterId", model.openRouterId);
                enhancedModel.put("enabled", model.enabled);
                enhancedModel.put("maxTokens", model.maxTokens);
                enhancedModel.put("temperature", model.temperature);
                enhancedModel.put("parameters", model.parameters);

                dev.coolbot.bot.db.objects.OpenRouterModel globalModel =
                    OpenRouterModelUtils.getModelById(model.openRouterId);

                if (globalModel != null) {
                    enhancedModel.put("description", globalModel.description);
                    enhancedModel.put("contextLength", globalModel.contextLength);
                    enhancedModel.put("created", globalModel.created);
                    enhancedModel.put("lastUpdated", globalModel.lastUpdated);
                    enhancedModel.put("multiplier", globalModel.calculatedMultiplier);

                    if (globalModel.pricing != null) {
                        Map<String, Object> pricing = new HashMap<>();
                        pricing.put("prompt", globalModel.pricing.prompt);
                        pricing.put("completion", globalModel.pricing.completion);
                        pricing.put("costPer1MTokens", globalModel.pricing.getCostPer1MTokens());
                        enhancedModel.put("pricing", pricing);
                    }

                    if (globalModel.architecture != null) {
                        Map<String, Object> architecture = new HashMap<>();
                        architecture.put("modality", globalModel.architecture.modality);
                        architecture.put("inputModalities", globalModel.architecture.inputModalities);
                        architecture.put("outputModalities", globalModel.architecture.outputModalities);
                        enhancedModel.put("architecture", architecture);
                    }
                }

                enhancedModels.add(enhancedModel);
            }

            Map<String, String> prompts = aiModelService.getAllPrompts(guildId);

            Map<String, Object> state = new HashMap<>();
            state.put("guildId", guildId);
            state.put("aiConfig", aiConfig);
            state.put("aiScenarios", getAiScenarios());
            state.put("models", enhancedModels);
            state.put("prompts", prompts);
            state.put("imageModels", new ArrayList<>());

            return ApiResponse.success(state);
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "An error occurred while fetching AI state");
        }
    }
    
    // Get Models
    private Object handleGetModels(Request request, Response response) {
        try {
            String guildId = request.queryParams("guild");
            if (guildId == null) {
                response.status(400);
                return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
            }

            if (!hasGuildAccess(request, guildId)) {
                response.status(403);
                return ApiResponse.error("ACCESS_DENIED", "No access to guild");
            }

            List<GuildAIConfig.AIModel> models = aiModelService.getAvailableModels(guildId);

            // Enhance models with global OpenRouter data
            List<Map<String, Object>> enhancedModels = new ArrayList<>();
            for (GuildAIConfig.AIModel model : models) {
                Map<String, Object> enhancedModel = new HashMap<>();

                // Copy basic guild model data
                enhancedModel.put("id", model.id);
                enhancedModel.put("displayName", model.displayName);
                enhancedModel.put("openRouterId", model.openRouterId);
                enhancedModel.put("enabled", model.enabled);
                enhancedModel.put("maxTokens", model.maxTokens);
                enhancedModel.put("temperature", model.temperature);
                enhancedModel.put("parameters", model.parameters);

                // Enhance with global OpenRouter data if available
                dev.coolbot.bot.db.objects.OpenRouterModel globalModel =
                    OpenRouterModelUtils.getModelById(model.openRouterId);

                if (globalModel != null) {
                    // Add global model metadata
                    enhancedModel.put("description", globalModel.description);
                    enhancedModel.put("contextLength", globalModel.contextLength);
                    enhancedModel.put("created", globalModel.created);
                    enhancedModel.put("lastUpdated", globalModel.lastUpdated);
                    enhancedModel.put("multiplier", globalModel.calculatedMultiplier);

                    // Add pricing info
                    if (globalModel.pricing != null) {
                        Map<String, Object> pricing = new HashMap<>();
                        pricing.put("prompt", globalModel.pricing.prompt);
                        pricing.put("completion", globalModel.pricing.completion);
                        pricing.put("costPer1MTokens", globalModel.pricing.getCostPer1MTokens());
                        enhancedModel.put("pricing", pricing);
                    }

                    // Add architecture info
                    if (globalModel.architecture != null) {
                        Map<String, Object> architecture = new HashMap<>();
                        architecture.put("modality", globalModel.architecture.modality);
                        architecture.put("inputModalities", globalModel.architecture.inputModalities);
                        architecture.put("outputModalities", globalModel.architecture.outputModalities);
                        enhancedModel.put("architecture", architecture);
                    }
                }

                enhancedModels.add(enhancedModel);
            }

            return ApiResponse.success(Map.of("models", enhancedModels));
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "An error occurred while fetching models");
        }
    }
    
    // Add Model
    private Object handleAddModel(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild");
        }

        try {
            // Parse the minimal model data
            Map<String, Object> requestData = gson.fromJson(request.body(), Map.class);
            String openRouterId = (String) requestData.get("openRouterId");

            if (openRouterId == null || openRouterId.isEmpty()) {
                response.status(400);
                return ApiResponse.error("INVALID_REQUEST", "OpenRouter ID is required");
            }

            // Look up the model in the global OpenRouter table
            dev.coolbot.bot.db.objects.OpenRouterModel globalModel =
                dev.coolbot.bot.db.dbutils.OpenRouterModelUtils.getModelById(openRouterId);

            if (globalModel == null) {
                response.status(400);
                return ApiResponse.error("INVALID_REQUEST", "Model not found in OpenRouter catalog");
            }

            // Max context: do not allow higher than the model's actual context length
            int requestedMax = requestData.containsKey("maxTokens") ?
                ((Number) requestData.get("maxTokens")).intValue() :
                (globalModel.contextLength != 0 ? globalModel.contextLength : 4096);
            int cappedMax = (globalModel.contextLength > 0 && requestedMax > globalModel.contextLength)
                ? globalModel.contextLength
                : requestedMax;

            // Create a minimal guild model that references the global model
            GuildAIConfig.AIModel guildModel = new GuildAIConfig.AIModel(
                openRouterId.replace("/", "-").replaceAll("[^a-zA-Z0-9-_]", ""), // Sanitize ID
                globalModel.name != null ? globalModel.name : openRouterId,
                openRouterId,
                true, // enabled
                cappedMax,
                0.7 // Default temperature (not used by most modern models)
            );

            aiModelService.addCustomModel(guildId, guildModel);
            return ApiResponse.success("Model added successfully");
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
            response.status(400);
            return ApiResponse.error("INVALID_REQUEST", "Invalid model format: " + e.getMessage());
        }
    }
    
    // Update Model
    private Object handleUpdateModel(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild");
        }
        
        try {
            String modelId = request.params(":id");
            GuildAIConfig.AIModel model = gson.fromJson(request.body(), GuildAIConfig.AIModel.class);
            // Cap maxTokens to the model's actual context length
            dev.coolbot.bot.db.objects.OpenRouterModel globalModel =
                OpenRouterModelUtils.getModelById(model.openRouterId);
            if (globalModel != null && globalModel.contextLength > 0 && model.maxTokens > globalModel.contextLength) {
                model.maxTokens = globalModel.contextLength;
            }
            aiModelService.updateModel(guildId, modelId, model);
            return ApiResponse.success("Model updated successfully");
        } catch (Exception e) {
            response.status(400);
            return ApiResponse.error("INVALID_REQUEST", "Invalid model format");
        }
    }
    
    // Remove Model
    private Object handleRemoveModel(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild");
        }
        
        String modelId = request.params(":id");
        aiModelService.removeModel(guildId, modelId);
        return ApiResponse.success("Model removed successfully");
    }
    
    
    // Get Prompts
    private Object handleGetPrompts(Request request, Response response) {
        try {
            String guildId = request.queryParams("guild");
            if (guildId == null) {
                response.status(400);
                return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
            }
            
            if (!hasGuildAccess(request, guildId)) {
                response.status(403);
                return ApiResponse.error("ACCESS_DENIED", "No access to guild");
            }
            
            Map<String, String> prompts = aiModelService.getAllPrompts(guildId);
            return ApiResponse.success(prompts);
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "An error occurred while fetching prompts");
        }
    }
    
    // Update Prompts
    private Object handleUpdatePrompts(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild");
        }
        
        try {
            Map<String, String> prompts = gson.fromJson(request.body(), 
                new TypeToken<Map<String, String>>(){}.getType());
            
            for (Map.Entry<String, String> entry : prompts.entrySet()) {
                aiModelService.updateSystemPrompt(guildId, entry.getKey(), entry.getValue());
            }
            
            return ApiResponse.success("Prompts updated successfully");
        } catch (Exception e) {
            response.status(400);
            return ApiResponse.error("INVALID_REQUEST", "Invalid prompts format");
        }
    }
    
    // Get Usage Stats
    private Object handleGetUsageStats(Request request, Response response) {
        try {
            String guildId = request.queryParams("guild");
            if (guildId == null) {
                response.status(400);
                return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
            }
            
            if (!hasGuildAccess(request, guildId)) {
                response.status(403);
                return ApiResponse.error("ACCESS_DENIED", "No access to guild");
            }
            
            GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            return ApiResponse.success(config.usageStats);
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "An error occurred while fetching usage stats");
        }
    }
    
    // PUT /guilds/ai/embeddings - legacy endpoint; embeddings are controlled by AI feature option "embeddings_enabled"
    private Object handlePutEmbeddings(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (guildId == null) {
            response.status(400);
            return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
        }
        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild");
        }
        Map<String, Object> result = new HashMap<>();
        result.put("embeddingsEnabled", GuildAIConfigUtils.isEmbeddingsEnabled(guildId));
        return ApiResponse.success(result);
    }

    // POST /guilds/ai/embeddings/backfill - start embeddings backfill in background (returns immediately)
    private static final int BACKFILL_CAP = 100_000;
    private static final int BACKFILL_BATCH = 50;
    private static final Set<String> backfillInProgress = ConcurrentHashMap.newKeySet();

    private Object handleBackfillEmbeddings(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (guildId == null) {
            response.status(400);
            return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
        }
        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild");
        }
        if (!GuildAIConfigUtils.isEmbeddingsEnabled(guildId)) {
            response.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Message context is not enabled for this guild. Enable it in Server Settings → Edit → AI feature.");
        }
        GuildConfig gConfig = GuildsUtils.findGuildByID(guildId);
        if (gConfig == null) {
            response.status(400);
            return ApiResponse.error("NOT_FOUND", "Guild config not found");
        }
        GuildFeature aiFeature = gConfig.getFeature(GuildFeatureType.AI);
        if (aiFeature == null) {
            response.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "AI feature not found");
        }
        List<String> channelIds = aiFeature.getOption("embedding_channels") != null ? aiFeature.getOption("embedding_channels").getValues() : null;
        if (channelIds == null || channelIds.isEmpty()) {
            response.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "No embedding channels configured. Add channels to index first.");
        }
        if (!backfillInProgress.add(guildId)) {
            response.status(409);
            return ApiResponse.error("CONFLICT", "Backfill already in progress for this guild. Wait for it to finish.");
        }
        Thread t = new Thread(() -> {
            try {
                runBackfillInBackground(guildId, channelIds);
            } finally {
                backfillInProgress.remove(guildId);
            }
        }, "backfill-embeddings-" + guildId);
        t.start();
        Map<String, Object> resultMap = new HashMap<>();
        resultMap.put("started", true);
        resultMap.put("message", "Backfill started. All messages will be processed in the background. This may take a while - you can leave this page.");
        return ApiResponse.success(resultMap);
    }

    /**
     * Expands channel IDs for backfill: when a channel is a forum, adds all its thread IDs so we can query guildmessages (which stores thread ID as channelID for forum posts).
     * Returns map from thread ID to parent forum ID for use when storing parentChannelId on embeddings.
     */
    private static Map<String, String> expandChannelIdsForBackfill(String guildId, List<String> channelIds, Set<String> outExpandedIds) {
        Map<String, String> parentByChannelId = new HashMap<>();
        if (channelIds == null || channelIds.isEmpty()) return parentByChannelId;
        outExpandedIds.addAll(channelIds);
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return parentByChannelId;
        for (String id : channelIds) {
            ForumChannel forum = guild.getForumChannelById(id);
            if (forum != null) {
                try {
                    for (ThreadChannel thread : forum.getThreadChannels()) {
                        outExpandedIds.add(thread.getId());
                        parentByChannelId.put(thread.getId(), id);
                    }
                } catch (Exception ignored) {
                    // getThreadChannels may only return cached threads; archived threads are not included
                }
            }
        }
        return parentByChannelId;
    }

    private void runBackfillInBackground(String guildId, List<String> channelIds) {
        Set<String> alreadyIndexed = GuildEmbeddingUtils.getIndexedMessageIdsForGuild(guildId);
        String guildPrefix = GuildsUtils.getGuildPrefixByID(guildId);
        Set<String> expandedIds = new HashSet<>();
        Map<String, String> parentByChannelId = expandChannelIdsForBackfill(guildId, channelIds, expandedIds);
        List<String> idsForQuery = new ArrayList<>(expandedIds);
        MongoCollection<Document> coll = Bot.database.getCollection("guildmessages");
        List<Document> toProcess = new ArrayList<>();
        // Sort by timeCreated ascending so we process oldest messages first (multiple backfill runs make chronological progress)
        for (Document doc : coll.find(and(eq("guildID", guildId), in("channelID", idsForQuery))).sort(Sorts.ascending("timeCreated"))) {
            if (toProcess.size() >= BACKFILL_CAP) break;
            String mid = doc.getString("snowflakeID");
            String c = doc.getString("contentRaw");
            boolean isCommand = c != null && (c.startsWith("/") || (guildPrefix != null && !guildPrefix.isEmpty() && c.startsWith(guildPrefix)));
            if (mid != null && !alreadyIndexed.contains(mid) && !isCommand) {
                toProcess.add(doc);
            }
        }
        String model = EmbeddingService.getEmbeddingModelForGuild(guildId);
        EmbeddingService embSvc = new EmbeddingService();
        for (int i = 0; i < toProcess.size(); i += BACKFILL_BATCH) {
            int end = Math.min(i + BACKFILL_BATCH, toProcess.size());
            List<Document> batch = toProcess.subList(i, end);
            List<String> contents = new ArrayList<>();
            List<String> messageIds = new ArrayList<>();
            List<String> channelIdsForBatch = new ArrayList<>();
            List<Long> createdAts = new ArrayList<>();
            for (Document d : batch) {
                String c = d.getString("contentRaw");
                if (c != null && c.length() >= 10 && !c.trim().isEmpty()) {
                    contents.add(c);
                    messageIds.add(d.getString("snowflakeID"));
                    channelIdsForBatch.add(d.getString("channelID"));
                    createdAts.add(getMessageCreatedAtMs(d));
                }
            }
            if (contents.isEmpty()) continue;
            EmbeddingService.EmbeddingResult result = embSvc.embed(guildId, model, contents);
            if (result == null || result.getEmbeddings() == null) continue;
            List<double[]> embeddings = result.getEmbeddings();
            for (int j = 0; j < contents.size() && j < embeddings.size(); j++) {
                String messageId = messageIds.get(j);
                String chId = channelIdsForBatch.get(j);
                String content = contents.get(j);
                long createdAt = j < createdAts.size() ? createdAts.get(j) : System.currentTimeMillis();
                if (messageId != null && chId != null && content != null && !GuildEmbeddingUtils.isIndexed(messageId)) {
                    String parentId = parentByChannelId.get(chId);
                    GuildEmbeddingUtils.upsert(guildId, chId, parentId, messageId, content, embeddings.get(j), createdAt);
                    alreadyIndexed.add(messageId);
                }
            }
            if (result.getTotalTokens() > 0) {
                new dev.coolbot.bot.services.AIUsageTrackingService().trackEmbeddingUsage(guildId, "system", model, result.getTotalTokens(), null, result.isGuildOwned());
            }
        }
    }

    /** Extract message timestamp (epoch ms) from a guildmessages document for use as embedding createdAt. */
    private static long getMessageCreatedAtMs(Document doc) {
        Object raw = doc.get("timeCreated");
        if (raw instanceof Number) return ((Number) raw).longValue();
        if (raw instanceof Date) return ((Date) raw).getTime();
        return System.currentTimeMillis();
    }

    /**
     * GET /guilds/ai/embeddings/test-search?guild=xxx&query=yyy
     * Test RAG/vector search without Discord: embed the query and return top-k matching message contents.
     */
    private Object handleTestSearchEmbeddings(Request request, Response response) {
        String guildId = request.queryParams("guild");
        String query = request.queryParams("query");
        if (guildId == null) {
            response.status(400);
            return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
        }
        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild");
        }
        if (!GuildAIConfigUtils.isEmbeddingsEnabled(guildId)) {
            response.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Message context is not enabled for this guild. Enable it in Server Settings → Edit → AI feature.");
        }
        GuildConfig gConfig = GuildsUtils.findGuildByID(guildId);
        if (gConfig == null) {
            response.status(400);
            return ApiResponse.error("NOT_FOUND", "Guild config not found");
        }
        GuildFeature aiFeature = gConfig.getFeature(GuildFeatureType.AI);
        if (aiFeature == null) {
            response.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "AI feature not found");
        }
        List<String> channelIds = aiFeature.getOption("embedding_channels") != null ? aiFeature.getOption("embedding_channels").getValues() : null;
        if (channelIds == null || channelIds.isEmpty()) {
            response.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "No embedding channels configured. Add channels to index first.");
        }

        List<String> accessibleChannelIds = getAccessibleEmbeddingChannels(request, guildId, channelIds);
        if (accessibleChannelIds.isEmpty()) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to configured embedding channels");
        }

        if (query == null || query.trim().isEmpty()) {
            response.status(400);
            return ApiResponse.error("MISSING_PARAMETER", "Query parameter required");
        }
        try {
            String model = EmbeddingService.getEmbeddingModelForGuild(guildId);
            EmbeddingService embSvc = new EmbeddingService();
            EmbeddingService.EmbeddingResult embResult = embSvc.embed(guildId, model, query.trim());
            if (embResult == null || embResult.getFirstEmbedding() == null) {
                return ApiResponse.success(Map.of("results", List.of(), "message", "Embedding failed or returned no vector"));
            }
            List<String> hits = GuildEmbeddingUtils.vectorSearch(guildId, embResult.getFirstEmbedding(), accessibleChannelIds, 50);
            Map<String, Object> body = new HashMap<>();
            body.put("results", hits);
            body.put("count", hits.size());
            return ApiResponse.success(body);
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Test search failed: " + e.getMessage());
        }
    }

    private List<String> getAccessibleEmbeddingChannels(Request request, String guildId, List<String> configuredChannelIds) {
        if (configuredChannelIds == null || configuredChannelIds.isEmpty()) {
            return List.of();
        }

        if (Boolean.TRUE.equals(request.attribute("_systemAuth"))) {
            return configuredChannelIds;
        }

        String userIdRaw = JwtUtils.extractUserId(request);
        if (userIdRaw == null) {
            return List.of();
        }

        String userId = ParamValidator.convertUserID(userIdRaw);
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return List.of();
        }

        Member member = guild.getMemberById(userId);
        if (member == null) {
            return List.of();
        }

        List<String> accessibleChannelIds = new ArrayList<>();
        for (String channelId : configuredChannelIds) {
            GuildChannel channel = guild.getGuildChannelById(channelId);
            if (channel != null && member.hasAccess(channel)) {
                accessibleChannelIds.add(channelId);
            }
        }
        return accessibleChannelIds;
    }

    private boolean hasGuildAccess(Request request, String guildId) {
        try {
            String userIdRaw = JwtUtils.extractUserId(request);
            
            if (userIdRaw == null) {
                dev.coolbot.bot.utils.Log.warn("hasGuildAccess: No user ID provided in request");
                return false;
            }
            
            // Convert user ID to Discord ID
            String userId = ParamValidator.convertUserID(userIdRaw);
            
            // Get guild and member
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                dev.coolbot.bot.utils.Log.warn("hasGuildAccess: Guild not found: " + guildId);
                return false;
            }
            
            Member member = guild.getMemberById(userId);
            if (member == null) {
                dev.coolbot.bot.utils.Log.warn("hasGuildAccess: User not found in guild: " + userId + " in guild " + guildId);
                return false;
            }
            
            // Check if user has MANAGE_SERVER permission
            boolean hasPermission = member.hasPermission(net.dv8tion.jda.api.Permission.MANAGE_SERVER);
            dev.coolbot.bot.utils.Log.info("hasGuildAccess: User " + userId + " has MANAGE_SERVER permission: " + hasPermission);
            
            return hasPermission;
        } catch (Exception e) {
            // Log the error and return false
            dev.coolbot.bot.utils.Log.logStackTrace(e);
            return false;
        }
    }
    
    // Guild access: Set default AI model for a guild
    private Object handleSetDefaultModel(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (guildId == null) {
            response.status(400);
            return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
        }
        
        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild");
        }
        
        try {
            String modelId = request.queryParams("model");
            if (modelId == null || modelId.isEmpty()) {
                response.status(400);
                return ApiResponse.error("MISSING_PARAMETER", "Model ID required");
            }
            
            GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            
            // Validate that the model exists and is enabled
            GuildAIConfig.AIModel model = config.availableModels.get(modelId);
            if (model == null || !model.enabled) {
                response.status(400);
                return ApiResponse.error("INVALID_MODEL", "Model not found or not enabled");
            }
            
            // Atomic update: only set defaultModel, never replace whole document (avoids overwriting add/remove model)
            GuildAIConfigUtils.updateDefaultModel(guildId, modelId);
            
            response.status(200);
            return ApiResponse.success(Map.of(
                "defaultModel", modelId,
                "model", Map.of(
                    "id", model.id,
                    "displayName", model.displayName,
                    "openRouterId", model.openRouterId
                )
            ));
            
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to set default model");
        }
    }
    
    // Guild access: Set default system prompt for a guild
    private Object handleSetDefaultPrompt(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (guildId == null) {
            response.status(400);
            return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
        }
        
        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild");
        }
        
        try {
            String promptId = request.queryParams("prompt");
            if (promptId == null || promptId.isEmpty()) {
                response.status(400);
                return ApiResponse.error("MISSING_PARAMETER", "Prompt ID required");
            }
            
            GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            
            // Validate that the prompt exists
            if (!config.customPrompts.containsKey(promptId)) {
                response.status(400);
                return ApiResponse.error("INVALID_PROMPT", "Prompt not found");
            }
            
            // Atomic update: only set defaultSystemPrompt, never replace whole document
            GuildAIConfigUtils.updateDefaultSystemPrompt(guildId, promptId);
            
            response.status(200);
            return ApiResponse.success(Map.of(
                "defaultPrompt", promptId,
                "prompt", Map.of(
                    "id", promptId,
                    "content", config.customPrompts.get(promptId)
                )
            ));
            
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to set default prompt");
        }
    }

    /** Known AI scenarios that can have a per-scenario default model. Add new scenarios here when they are used in code. */
    private static List<Map<String, String>> getAiScenarios() {
        List<Map<String, String>> list = new ArrayList<>();
        list.add(Map.of("id", "mention", "label", "Mention (when bot is @mentioned)"));
        list.add(Map.of("id", "analytics", "label", "Analytics chat"));
        list.add(Map.of("id", "workflow_ai", "label", "Workflow AI"));
        list.add(Map.of("id", "kb_draft", "label", "Knowledge base draft"));
        list.add(Map.of("id", "gpt", "label", "GPT command"));
        list.add(Map.of("id", "summarize", "label", "Summarize"));
        return list;
    }

    // Guild access: Set default model for a specific scenario (body: { "scenario": "mention", "modelId": "gpt-5.2" } or modelId null/empty to use global default)
    private Object handleSetScenarioDefaultModel(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (guildId == null) {
            response.status(400);
            return ApiResponse.error("MISSING_PARAMETER", "Guild ID required");
        }

        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild");
        }

        try {
            Map<String, Object> body = gson.fromJson(request.body(), new TypeToken<Map<String, Object>>(){}.getType());
            if (body == null) {
                response.status(400);
                return ApiResponse.error("INVALID_REQUEST", "Request body required");
            }
            String scenario = body.get("scenario") != null ? body.get("scenario").toString().trim() : null;
            if (scenario == null || scenario.isEmpty()) {
                response.status(400);
                return ApiResponse.error("MISSING_PARAMETER", "scenario required");
            }
            boolean validScenario = getAiScenarios().stream()
                .anyMatch(m -> scenario.equals(m.get("id")));
            if (!validScenario) {
                response.status(400);
                return ApiResponse.error("INVALID_SCENARIO", "Unknown scenario: " + scenario);
            }

            GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            if (config.scenarioDefaultModel == null) {
                config.scenarioDefaultModel = new HashMap<>();
            }

            Object modelIdObj = body.get("modelId");
            String modelId = (modelIdObj == null || (modelIdObj instanceof String && ((String) modelIdObj).isBlank()))
                ? null : modelIdObj.toString().trim();

            if (modelId == null || modelId.isEmpty()) {
                config.scenarioDefaultModel.remove(scenario);
            } else {
                GuildAIConfig.AIModel model = config.availableModels.get(modelId);
                if (model == null || !model.enabled) {
                    response.status(400);
                    return ApiResponse.error("INVALID_MODEL", "Model not found or not enabled");
                }
                config.scenarioDefaultModel.put(scenario, modelId);
            }

            GuildAIConfigUtils.updateGuildAIConfig(config);
            response.status(200);
            return ApiResponse.success(Map.of(
                "scenario", scenario,
                "modelId", modelId != null ? modelId : config.defaultModel,
                "scenarioDefaultModel", config.scenarioDefaultModel
            ));
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to set scenario default model");
        }
    }
    
    private String path(String endpoint) {
        return URL_SLUG + endpoint;
    }
}
