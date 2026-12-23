package dev.coolbot.bot.managers.workflow;

import com.google.gson.Gson;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.ApiKey;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Service for managing API keys.
 */
public class ApiKeyService {
    
    private static final String API_KEYS_COLLECTION = "api_keys";
    private static final Gson gson = GsonUtils.getGson();
    private static final SecureRandom secureRandom = new SecureRandom();
    
    /**
     * Generates a new API key.
     * Returns both the full key (to show to user once) and the ApiKey object.
     */
    public static class ApiKeyGenerationResult {
        private final String fullKey; // Full key to show to user (only returned once)
        private final ApiKey apiKey; // Database object
        
        public ApiKeyGenerationResult(String fullKey, ApiKey apiKey) {
            this.fullKey = fullKey;
            this.apiKey = apiKey;
        }
        
        public String getFullKey() { return fullKey; }
        public ApiKey getApiKey() { return apiKey; }
    }
    
    /**
     * Generates a new API key for a user.
     * @param guildId The guild ID
     * @param userId The user ID who is creating the key
     * @param name User-friendly name for the key
     * @return ApiKeyGenerationResult containing the full key and ApiKey object
     */
    public ApiKeyGenerationResult generateApiKey(String guildId, String userId, String name) {
        // Generate a secure random API key (32 bytes = 256 bits)
        byte[] keyBytes = new byte[32];
        secureRandom.nextBytes(keyBytes);
        String fullKey = Base64.getUrlEncoder().withoutPadding().encodeToString(keyBytes);
        
        // Hash the key for storage (using SHA-256)
        String keyHash = hashKey(fullKey);
        
        // Store first 8 characters as prefix for display
        String keyPrefix = fullKey.substring(0, Math.min(8, fullKey.length()));
        
        // Create ApiKey object
        ApiKey apiKey = new ApiKey(guildId, userId, name, keyHash, keyPrefix);
        apiKey.updateSelf();
        
        return new ApiKeyGenerationResult(fullKey, apiKey);
    }
    
    /**
     * Hashes an API key using SHA-256.
     */
    private String hashKey(String key) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(key.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(hash);
        } catch (Exception e) {
            throw new RuntimeException("Failed to hash API key", e);
        }
    }
    
    /**
     * Validates an API key and returns the ApiKey object if valid.
     * @param apiKey The API key string from the request
     * @return ApiKey object if valid, null otherwise
     */
    public ApiKey validateApiKey(String apiKey) {
        if (apiKey == null || apiKey.isEmpty()) {
            return null;
        }
        
        // Hash the provided key
        String keyHash = hashKey(apiKey);
        
        // Find matching key in database
        MongoCollection<Document> collection = Bot.database.getCollection(API_KEYS_COLLECTION);
        List<Document> docs = collection.find(Filters.eq("keyHash", keyHash))
                .into(new ArrayList<>());
        
        for (Document doc : docs) {
            ApiKey key = gson.fromJson(doc.toJson(), ApiKey.class);
            
            // Check if key is active
            if (!key.isActive()) {
                continue;
            }
            
            // Update last used timestamp
            key.updateLastUsed();
            key.updateSelf();
            
            return key;
        }
        
        return null;
    }
    
    /**
     * Gets all API keys for a guild.
     */
    public List<ApiKey> getApiKeysByGuild(String guildId) {
        MongoCollection<Document> collection = Bot.database.getCollection(API_KEYS_COLLECTION);
        List<Document> docs = collection.find(Filters.eq("guildId", guildId))
                .into(new ArrayList<>());
        
        List<ApiKey> keys = new ArrayList<>();
        for (Document doc : docs) {
            keys.add(gson.fromJson(doc.toJson(), ApiKey.class));
        }
        
        return keys;
    }
    
    /**
     * Gets all API keys created by a specific user in a guild.
     */
    public List<ApiKey> getApiKeysByUser(String guildId, String userId) {
        MongoCollection<Document> collection = Bot.database.getCollection(API_KEYS_COLLECTION);
        List<Document> docs = collection.find(
                Filters.and(
                    Filters.eq("guildId", guildId),
                    Filters.eq("userId", userId)
                )
        ).into(new ArrayList<>());
        
        List<ApiKey> keys = new ArrayList<>();
        for (Document doc : docs) {
            keys.add(gson.fromJson(doc.toJson(), ApiKey.class));
        }
        
        return keys;
    }
    
    /**
     * Gets an API key by its ID.
     */
    public ApiKey getApiKey(String keyId) {
        MongoCollection<Document> collection = Bot.database.getCollection(API_KEYS_COLLECTION);
        Document doc = collection.find(Filters.eq("keyId", keyId)).first();
        
        if (doc == null) {
            return null;
        }
        
        return gson.fromJson(doc.toJson(), ApiKey.class);
    }
    
    /**
     * Deletes an API key.
     */
    public boolean deleteApiKey(String keyId) {
        MongoCollection<Document> collection = Bot.database.getCollection(API_KEYS_COLLECTION);
        return collection.deleteOne(Filters.eq("keyId", keyId)).getDeletedCount() > 0;
    }
    
    /**
     * Deactivates an API key (soft delete).
     */
    public boolean deactivateApiKey(String keyId) {
        ApiKey key = getApiKey(keyId);
        if (key == null) {
            return false;
        }
        
        key.setActive(false);
        key.updateSelf();
        return true;
    }
}

