package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.services.DefaultFeatureLimits;
import com.google.gson.Gson;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.managers.workflow.ApiKeyService;
import dev.coolbot.bot.db.objects.ApiKey;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ApiKeyController {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();
    private final ApiKeyService apiKeyService = new ApiKeyService();
    
    public ApiKeyController() {
        // GET routes
        Spark.get(path("/apikeys/byguild/:guildid"), this::handleGetApiKeysByGuild);
        Spark.get(path("/apikeys/:id"), this::handleGetApiKey);
        
        // POST routes
        Spark.post(path("/apikeys"), this::handleCreateApiKey);
        Spark.post(path("/apikeys/:id/deactivate"), this::handleDeactivateApiKey);
        
        // DELETE routes
        Spark.delete(path("/apikeys/:id"), this::handleDeleteApiKey);
    }
    
    private String path(String route) {
        return URL_SLUG + route;
    }
    
    private Object handleGetApiKeysByGuild(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/apikeys/byguild/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/apikeys/byguild/:guildid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/apikeys/byguild/:guildid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/apikeys/byguild/:guildid", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view API keys", "user", "/apikeys/byguild/:guildid", req);
            }
            
            // Only return keys created by this user
            List<ApiKey> keys = apiKeyService.getApiKeysByUser(guildId, uId);
            
            // Remove sensitive data (keyHash) before returning
            for (ApiKey key : keys) {
                key.setKeyHash(null); // Don't expose the hash
            }
            
            return ApiResponse.success(keys, "/apikeys/byguild/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve API keys", null, "/apikeys/byguild/:guildid", req);
        }
    }
    
    private Object handleGetApiKey(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String keyId = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/apikeys/:id", req);
            }
            
            ApiKey key = apiKeyService.getApiKey(keyId);
            if (key == null) {
                return ApiResponse.error("NOT_FOUND", "API key not found", "id", "/apikeys/:id", req);
            }
            
            // Verify user owns this key
            if (!key.getUserId().equals(uId)) {
                return ApiResponse.error("FORBIDDEN", "You can only view your own API keys", "user", "/apikeys/:id", req);
            }
            
            Guild guild = Bot.jda.getGuildById(key.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/apikeys/:id", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/apikeys/:id", req);
            }
            
            // Remove sensitive data
            key.setKeyHash(null);
            
            return ApiResponse.success(key, "/apikeys/:id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve API key", null, "/apikeys/:id", req);
        }
    }
    
    private Object handleCreateApiKey(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/apikeys", req);
            }
            
            @SuppressWarnings("unchecked")
            Map<String, Object> body = gson.fromJson(req.body(), Map.class);
            if (body == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid request body", "body", "/apikeys", req);
            }
            
            String guildId = (String) body.get("guildId");
            String name = (String) body.get("name");
            
            if (guildId == null || guildId.isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Guild ID is required", "guildId", "/apikeys", req);
            }
            
            if (name == null || name.trim().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "API key name is required", "name", "/apikeys", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/apikeys", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/apikeys", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to create API keys", "user", "/apikeys", req);
            }

            long activeKeys = apiKeyService.getApiKeysByGuild(guildId).stream().filter(ApiKey::isActive).count();
            int maxKeys = DefaultFeatureLimits.API_KEYS;
            if (maxKeys != Integer.MAX_VALUE && activeKeys >= maxKeys) {
                return ApiResponse.error("PLAN_UPGRADE_REQUIRED", "Your current plan has reached the API key limit.", "planTier", "/apikeys", req);
            }
            
            // Generate the API key
            ApiKeyService.ApiKeyGenerationResult result = apiKeyService.generateApiKey(guildId, uId, name);
            
            // Prepare response (include full key only once)
            Map<String, Object> response = new HashMap<>();
            response.put("keyId", result.getApiKey().getKeyId());
            response.put("name", result.getApiKey().getName());
            response.put("keyPrefix", result.getApiKey().getKeyPrefix());
            response.put("fullKey", result.getFullKey()); // Only returned once
            response.put("createdAt", result.getApiKey().getCreatedAt());
            response.put("warning", "Save this key now! It will not be shown again.");

            RealtimeEvents.publishApiKeyUpdated(guildId, result.getApiKey().getKeyId(), "created", uId);
            
            Log.info("API v2 - Create API Key: API key created - keyId=" + result.getApiKey().getKeyId() + ", userId=" + uId);
            return ApiResponse.success(response, "/apikeys", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create API key: " + e.getMessage(), null, "/apikeys", req);
        }
    }
    
    private Object handleDeactivateApiKey(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String keyId = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/apikeys/:id/deactivate", req);
            }
            
            ApiKey key = apiKeyService.getApiKey(keyId);
            if (key == null) {
                return ApiResponse.error("NOT_FOUND", "API key not found", "id", "/apikeys/:id/deactivate", req);
            }
            
            // Verify user owns this key
            if (!key.getUserId().equals(uId)) {
                return ApiResponse.error("FORBIDDEN", "You can only deactivate your own API keys", "user", "/apikeys/:id/deactivate", req);
            }
            
            boolean deactivated = apiKeyService.deactivateApiKey(keyId);
            if (!deactivated) {
                return ApiResponse.error("INTERNAL_ERROR", "Failed to deactivate API key", null, "/apikeys/:id/deactivate", req);
            }

            RealtimeEvents.publishApiKeyUpdated(key.getGuildId(), keyId, "deactivated", uId);
            
            Log.info("API v2 - Deactivate API Key: API key deactivated - keyId=" + keyId + ", userId=" + uId);
            return ApiResponse.success(new HashMap<>(), "/apikeys/:id/deactivate", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to deactivate API key", null, "/apikeys/:id/deactivate", req);
        }
    }
    
    private Object handleDeleteApiKey(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String keyId = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/apikeys/:id", req);
            }
            
            ApiKey key = apiKeyService.getApiKey(keyId);
            if (key == null) {
                return ApiResponse.error("NOT_FOUND", "API key not found", "id", "/apikeys/:id", req);
            }
            
            // Verify user owns this key
            if (!key.getUserId().equals(uId)) {
                return ApiResponse.error("FORBIDDEN", "You can only delete your own API keys", "user", "/apikeys/:id", req);
            }
            
            boolean deleted = apiKeyService.deleteApiKey(keyId);
            if (!deleted) {
                return ApiResponse.error("INTERNAL_ERROR", "Failed to delete API key", null, "/apikeys/:id", req);
            }

            RealtimeEvents.publishApiKeyUpdated(key.getGuildId(), keyId, "deleted", uId);
            
            Log.info("API v2 - Delete API Key: API key deleted - keyId=" + keyId + ", userId=" + uId);
            return ApiResponse.success(new HashMap<>(), "/apikeys/:id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to delete API key", null, "/apikeys/:id", req);
        }
    }
}

