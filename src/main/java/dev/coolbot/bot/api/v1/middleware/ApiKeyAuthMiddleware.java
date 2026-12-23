package dev.coolbot.bot.api.v1.middleware;

import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.managers.workflow.ApiKeyService;
import dev.coolbot.bot.db.objects.ApiKey;
import spark.Request;
import spark.Response;

/**
 * Middleware to extract and validate API keys from Authorization header.
 * This runs after JwtAuthMiddleware and only processes requests that don't have a valid JWT.
 * Sets user ID and guild ID as request attributes for downstream use.
 */
public class ApiKeyAuthMiddleware implements Middleware {
    
    private final ApiKeyService apiKeyService = new ApiKeyService();
    
    @Override
    public Object handle(Request request, Response response) {
        // If JWT authentication already succeeded, skip API key auth
        String existingUserId = (String) request.attribute("_userId");
        if (existingUserId != null) {
            return null; // JWT auth already succeeded, continue
        }
        
        // Extract API key from Authorization header
        String authHeader = request.headers("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return null; // No auth header, let JWT middleware handle it
        }
        
        String token = authHeader.substring(7);
        if (token == null || token.trim().isEmpty()) {
            return null; // Empty token, let JWT middleware handle it
        }
        
        // Validate API key
        ApiKey apiKey = apiKeyService.validateApiKey(token);
        
        if (apiKey == null) {
            // Invalid API key - but don't return error here, let JWT middleware try first
            // If JWT also fails, JWT middleware will return 401
            return null;
        }
        
        // API key is valid - set request attributes
        String discordUserId = ParamValidator.convertUserID(apiKey.getUserId());
        if (discordUserId != null && !discordUserId.equals("invalid")) {
            request.attribute("_discordUserId", discordUserId);
        }
        
        // Store dashboard user ID (for backwards compatibility)
        request.attribute("_userId", apiKey.getUserId());
        
        // Store guild ID for API key scoping
        request.attribute("_guildId", apiKey.getGuildId());
        
        // Store API key object for endpoint-specific checks
        request.attribute("_apiKey", apiKey);
        
        return null; // Continue processing
    }
}

