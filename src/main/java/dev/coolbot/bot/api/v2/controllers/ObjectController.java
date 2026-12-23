package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.*;

import static com.mongodb.client.model.Filters.in;

/**
 * Controller for generic object operations across all collections
 */
public class ObjectController {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();
    
    // Map of collection type names to MongoDB collection names
    private static final Map<String, String> COLLECTION_MAP = Map.ofEntries(
        Map.entry("guilds", "guilds"),
        Map.entry("users", "users"),
        Map.entry("rosters", "roster"),
        Map.entry("rosters_archive", "roster_archive"),
        Map.entry("trackr", "trackr"),
        Map.entry("timeline", "timeline"),
        Map.entry("guildactivity", "guildactivity"),
        Map.entry("userstorage", "userstorage"),
        Map.entry("tickets", "tickets"),
        Map.entry("suggestions", "suggestions"),
        Map.entry("voicechannels", "voicechannels"),
        Map.entry("guildmessages", "guildmessages"),
        Map.entry("reactionroles", "reactionroles"),
        Map.entry("reminders", "reminders"),
        Map.entry("starboard", "starboard"),
        Map.entry("block_commands", "block_commands"),
        Map.entry("block_command_history", "block_command_history"),
        Map.entry("guild_ai_configs", "guild_ai_configs"),
        Map.entry("user_analytics", "user_analytics"),
        Map.entry("guild_analytics", "guild_analytics"),
        Map.entry("analytics_config", "analytics_config")
    );

    public ObjectController() {
        Spark.post(path("/objects/lastupdated"), this::handleLastUpdated);
    }

    /**
     * POST /api/v2/objects/lastupdated
     * 
     * Accepts a grouped list of object IDs by type and returns their lastUpdated timestamps.
     * 
     * Request body format:
     * {
     *   "guilds": ["123456789012345678", "987654321098765432"],
     *   "rosters": ["c596d8fe207a4a2c", "968f519bd71443da"],
     *   "users": ["65ee85f123"]
     * }
     * 
     * Response format:
     * {
     *   "success": true,
     *   "data": {
     *     "guilds": {
     *       "123456789012345678": 1740000000000,
     *       "987654321098765432": 1740000100000
     *     },
     *     "rosters": {
     *       "c596d8fe207a4a2c": 1740000400000,
     *       "968f519bd71443da": null
     *     },
     *     "users": {
     *       "65ee85f123": 1739999000000
     *     }
     *   },
     *   "meta": { ... }
     * }
     */
    private Object handleLastUpdated(Request req, Response res) {
        try {
            res.type("application/json");
            
            // Parse request body
            JsonObject requestBody;
            try {
                requestBody = gson.fromJson(req.body(), JsonObject.class);
            } catch (Exception e) {
                Log.error("Failed to parse request body: " + e.getMessage());
                return ApiResponse.error("INVALID_REQUEST", "Request body must be valid JSON", null, "/objects/lastupdated", req);
            }
            
            if (requestBody == null) {
                return ApiResponse.error("INVALID_REQUEST", "Request body is required", null, "/objects/lastupdated", req);
            }
            
            Map<String, Map<String, Long>> responseData = new HashMap<>();
            
            // Process each collection type
            for (Map.Entry<String, String> collectionEntry : COLLECTION_MAP.entrySet()) {
                String typeName = collectionEntry.getKey();
                String collectionName = collectionEntry.getValue();
                
                // Check if this type was requested
                if (!requestBody.has(typeName)) {
                    continue;
                }
                
                JsonElement typeElement = requestBody.get(typeName);
                if (!typeElement.isJsonArray()) {
                    Log.warn("Invalid format for type '" + typeName + "': expected array");
                    continue;
                }
                
                JsonArray objectIds = typeElement.getAsJsonArray();
                Map<String, Long> timestamps = new HashMap<>();
                
                // Batch fetch lastUpdated for all object IDs in this collection
                List<String> objectIdList = new ArrayList<>();
                for (JsonElement idElement : objectIds) {
                    if (idElement.isJsonPrimitive()) {
                        objectIdList.add(idElement.getAsString());
                    }
                }
                
                // Batch query all IDs at once
                if (!objectIdList.isEmpty()) {
                    timestamps = getObjectsLastUpdatedBatch(collectionName, objectIdList);
                }
                
                responseData.put(typeName, timestamps);
            }
            
            return ApiResponse.success(responseData, "/objects/lastupdated", req);
            
        } catch (Exception e) {
            Log.error("Error in handleLastUpdated: " + e.getMessage());
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to fetch last updated timestamps", null, "/objects/lastupdated", req);
        }
    }
    
    /**
     * Batch get the lastUpdated timestamps for multiple objects
     * @param collectionName MongoDB collection name
     * @param snowflakeIDs List of object IDs
     * @return Map of snowflakeID to lastUpdated timestamp, or null if object not found
     */
    private Map<String, Long> getObjectsLastUpdatedBatch(String collectionName, List<String> snowflakeIDs) {
        Map<String, Long> results = new HashMap<>();
        if (snowflakeIDs.isEmpty()) {
            return results;
        }
        
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(collectionName);
            
            // Use $in query to fetch all documents at once
            var documents = collection.find(in("snowflakeID", snowflakeIDs));
            
            for (Document doc : documents) {
                String snowflakeID = doc.getString("snowflakeID");
                if (snowflakeID == null) {
                    continue;
                }
                
                // Get lastUpdated field (can be Long or other numeric type)
                Object lastUpdatedObj = doc.get("lastUpdated");
                if (lastUpdatedObj == null) {
                    results.put(snowflakeID, null);
                    continue;
                }
                
                if (lastUpdatedObj instanceof Long) {
                    results.put(snowflakeID, (Long) lastUpdatedObj);
                } else if (lastUpdatedObj instanceof Number) {
                    results.put(snowflakeID, ((Number) lastUpdatedObj).longValue());
                } else {
                    Log.warn("Unexpected type for lastUpdated: " + lastUpdatedObj.getClass().getName());
                    results.put(snowflakeID, null);
                }
            }
            
            // Ensure all requested IDs are in the result map, even if not found
            for (String id : snowflakeIDs) {
                if (!results.containsKey(id)) {
                    results.put(id, null);
                }
            }
            
        } catch (Exception e) {
            Log.error("Error batch fetching lastUpdated for " + collectionName + ": " + e.getMessage());
            // Return null for all IDs on error
            for (String id : snowflakeIDs) {
                results.put(id, null);
            }
        }
        
        return results;
    }
    
    private String path(String endpoint) {
        return URL_SLUG + endpoint;
    }
}



