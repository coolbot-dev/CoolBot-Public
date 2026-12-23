package dev.coolbot.bot.api.v1;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import spark.Request;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * Utility class for JWT token validation and extraction
 */
public class JwtUtils {

    public enum JwtValidationStatus {
        VALID,
        EXPIRED,
        INVALID
    }

    public static final class JwtValidationResult {
        private final JwtValidationStatus status;
        private final Claims claims;
        private final Long expirationEpochMs;

        public JwtValidationResult(JwtValidationStatus status, Claims claims, Long expirationEpochMs) {
            this.status = status;
            this.claims = claims;
            this.expirationEpochMs = expirationEpochMs;
        }

        public JwtValidationStatus getStatus() {
            return status;
        }

        public Claims getClaims() {
            return claims;
        }

        public Long getExpirationEpochMs() {
            return expirationEpochMs;
        }

        public boolean isValid() {
            return status == JwtValidationStatus.VALID;
        }

        public boolean isExpired() {
            return status == JwtValidationStatus.EXPIRED;
        }
    }
    
    /**
     * Get the JWT secret key from config
     */
    private static SecretKey getSecretKey() {
        String secret = Bot.config.getJWTSecret();
        if (secret == null || secret.trim().isEmpty()) {
            throw new IllegalStateException("JWT secret is not configured");
        }
        return Keys.hmacShaKeyFor(secret.trim().getBytes(StandardCharsets.UTF_8));
    }
    
    /**
     * Validate and parse a JWT token
     * @param token The JWT token string
     * @return Claims object if valid, null otherwise
     */
    public static Claims validateJWT(String token) {
        JwtValidationResult result = validateJWTDetailed(token);
        if (result.isValid()) {
            return result.getClaims();
        }
        return null;
    }

    /**
     * Validate and parse a JWT token with explicit validation status.
     * @param token The JWT token string
     * @return Validation result containing status, claims (when available), and expiration timestamp
     */
    public static JwtValidationResult validateJWTDetailed(String token) {
        if (token == null || token.isEmpty()) {
            return new JwtValidationResult(JwtValidationStatus.INVALID, null, null);
        }

        try {
            Claims claims = Jwts.parser()
                    .verifyWith(getSecretKey())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return new JwtValidationResult(
                    JwtValidationStatus.VALID,
                    claims,
                    extractExpirationEpochMs(claims)
            );
        } catch (ExpiredJwtException expiredJwtException) {
            Claims claims = expiredJwtException.getClaims();
            return new JwtValidationResult(
                    JwtValidationStatus.EXPIRED,
                    claims,
                    extractExpirationEpochMs(claims)
            );
        } catch (Exception e) {
            // Only log validation failures for debugging
            return new JwtValidationResult(JwtValidationStatus.INVALID, null, null);
        }
    }

    private static Long extractExpirationEpochMs(Claims claims) {
        if (claims == null) {
            return null;
        }

        Date expiration = claims.getExpiration();
        if (expiration == null) {
            return null;
        }

        return expiration.getTime();
    }
    
    /**
     * Extract user ID from JWT token in request (returns dashboard ID for backwards compatibility)
     * JWT is required - no fallback to query parameters
     * @param request The Spark request
     * @return Dashboard user ID string or null if not found
     */
    public static String extractUserId(Request request) {
        // First, check if user ID was already extracted by middleware
        String userId = (String) request.attribute("_userId");
        if (userId != null) {
            return userId;
        }
        
        // Try to extract from JWT in Authorization header
        String authHeader = request.headers("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            Claims claims = validateJWT(token);
            if (claims != null) {
                Object userIdObj = claims.get("userId");
                if (userIdObj != null) {
                    String dashboardUserId = userIdObj.toString();
                    // Cache it
                    request.attribute("_userId", dashboardUserId);
                    return dashboardUserId;
                }
            }
        }
        
        // No JWT found - return null (JWT is required)
        return null;
    }
    
    /**
     * Extract Discord user ID from JWT token in request
     * Converts dashboard user ID to Discord user ID
     * JWT is required - no fallback to query parameters
     * @param request The Spark request
     * @return Discord user ID string or null if not found or conversion failed
     */
    public static String extractDiscordUserId(Request request) {
        // First, check if Discord user ID was already extracted by middleware
        String discordUserId = (String) request.attribute("_discordUserId");
        if (discordUserId != null) {
            return discordUserId;
        }
        
        // Get dashboard user ID first
        String dashboardUserId = extractUserId(request);
        if (dashboardUserId == null) {
            return null;
        }
        
        // Convert dashboard user ID to Discord user ID
        discordUserId = ParamValidator.convertUserID(dashboardUserId);
        if (discordUserId != null && !discordUserId.equals("invalid")) {
            // Cache the converted ID
            request.attribute("_discordUserId", discordUserId);
            return discordUserId;
        }
        
        return null;
    }
}

