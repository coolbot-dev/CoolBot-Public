package dev.coolbot.bot.api.v1.middleware;

import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import io.jsonwebtoken.Claims;
import spark.Request;
import spark.Response;

import java.util.Locale;

/**
 * Middleware to extract and validate JWT tokens from Authorization header
 * Sets user ID as request attribute for downstream use
 * JWT is required - returns 401 if not present or invalid
 * Excludes public endpoints like /health from JWT validation, GET ship catalog, GET CCU community/profile.
 */
public class JwtAuthMiddleware implements Middleware {
    
    @Override
    public Object handle(Request request, Response response) {
        String method = request.requestMethod();
        String path = request.pathInfo();
        if (EndpointPolicy.open(method, path)) return null;
        // Extract user ID from JWT
        String authHeader = request.headers("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            response.status(401);
            response.type("application/json");
            return "{\"success\": false, \"error\": \"UNAUTHORIZED\", \"message\": \"JWT token required in Authorization header\"}";
        }
        
        String token = authHeader.substring(7);
        // Check if token is empty after "Bearer "
        if (token == null || token.trim().isEmpty()) {
            response.status(401);
            response.type("application/json");
            return "{\"success\": false, \"error\": \"UNAUTHORIZED\", \"message\": \"JWT token is empty\"}";
        }
        
        Claims claims = JwtUtils.validateJWT(token);
        
        if (claims == null) {
            boolean allowSystemBearer = EndpointPolicy.system(method, path);
            boolean allowApiKey = EndpointPolicy.variables(method, path);

            String configuredBearerToken = dev.coolbot.bot.Bot.config.getAPIBearer();
            if (allowSystemBearer && configuredBearerToken != null && !configuredBearerToken.isEmpty()
                    && token.equals(configuredBearerToken)) {
                request.attribute("_userId", "system");
                request.attribute("_systemAuth", true);
                dev.coolbot.bot.utils.Log.info("System bearer token validated for endpoint: " + path);
                return null;
            }

            if (allowApiKey) {
                dev.coolbot.bot.managers.workflow.ApiKeyService apiKeyService = new dev.coolbot.bot.managers.workflow.ApiKeyService();
                dev.coolbot.bot.db.objects.ApiKey apiKey = apiKeyService.validateApiKey(token);

                if (apiKey == null) {
                    response.status(401);
                    response.type("application/json");
                    return "{\"success\": false, \"error\": \"UNAUTHORIZED\", \"message\": \"Invalid or expired JWT token, API key, or bearer token\"}";
                }

                String userId = apiKey.getUserId();
                if (userId != null && !userId.isEmpty()) {
                    try {
                        net.dv8tion.jda.api.utils.MiscUtil.parseSnowflake(userId);
                        request.attribute("_discordUserId", userId);
                    } catch (Exception e) {
                        try {
                            String discordUserId = ParamValidator.convertUserID(userId);
                            if (discordUserId != null && !discordUserId.equals("invalid")) {
                                request.attribute("_discordUserId", discordUserId);
                            }
                        } catch (Exception e2) {
                            // Conversion failed - this is okay, we can still use the API key
                        }
                    }
                }

                request.attribute("_userId", apiKey.getUserId());
                request.attribute("_guildId", apiKey.getGuildId());
                request.attribute("_apiKey", apiKey);

                return null;
            }

            if (allowSystemBearer) {
                // e.g. plan billing: only the configured bearer is accepted, not API keys
                response.status(401);
                response.type("application/json");
                return "{\"success\": false, \"error\": \"UNAUTHORIZED\", \"message\": \"Invalid or expired JWT token or API bearer token\"}";
            }

            response.status(401);
            response.type("application/json");
            return "{\"success\": false, \"error\": \"UNAUTHORIZED\", \"message\": \"JWT token required for this endpoint. API keys and the API bearer are only valid for specific endpoints.\"}";
        }
        
        Object userIdObj = claims.get("userId");
        if (userIdObj == null) {
            response.status(401);
            response.type("application/json");
            return "{\"success\": false, \"error\": \"UNAUTHORIZED\", \"message\": \"JWT token missing user ID claim\"}";
        }
        
        String dashboardUserId = userIdObj.toString();
        // Store dashboard user ID (for backwards compatibility)
        request.attribute("_userId", dashboardUserId);
        
        // Convert dashboard user ID to Discord user ID and store separately
        String discordUserId = ParamValidator.convertUserID(dashboardUserId);
        if (discordUserId != null && !discordUserId.equals("invalid")) {
            request.attribute("_discordUserId", discordUserId);
        }
        
        if (EndpointPolicy.operator(request) && (discordUserId == null
                || !dev.coolbot.bot.api.v1.Authz.isOwnerUser(discordUserId))) {
            response.status(403);
            response.type("application/json");
            return "{\"error\":\"Forbidden\"}";
        }
        return null; // Continue processing
    }
}
