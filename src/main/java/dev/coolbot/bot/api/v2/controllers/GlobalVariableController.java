package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEventSchema;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.db.objects.GlobalVariable;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import org.bson.Document;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class GlobalVariableController {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();
    private static final String VARIABLES_COLLECTION = "global_variables";
    
    public GlobalVariableController() {
        // GET routes
        Spark.get(path("/variables/byguild/:guildid"), this::handleGetVariablesByGuild);
        Spark.get(path("/variables/:id"), this::handleGetVariable);
        
        // POST routes
        Spark.post(path("/variables"), this::handleCreateVariable);
        Spark.post(path("/variables/:id"), this::handleUpdateVariable);
        
        // DELETE routes
        Spark.delete(path("/variables/:id"), this::handleDeleteVariable);
    }
    
    private String path(String route) {
        return URL_SLUG + route;
    }
    
    private GlobalVariable getVariable(String variableId) {
        MongoCollection<Document> collection = Bot.database.getCollection(VARIABLES_COLLECTION);
        Document doc = collection.find(Filters.eq("variableId", variableId)).first();
        
        if (doc == null) {
            return null;
        }
        
        return gson.fromJson(doc.toJson(), GlobalVariable.class);
    }
    
    private List<GlobalVariable> getVariablesByGuild(String guildId) {
        MongoCollection<Document> collection = Bot.database.getCollection(VARIABLES_COLLECTION);
        List<Document> docs = collection.find(Filters.eq("guildId", guildId))
                .into(new ArrayList<>());
        
        List<GlobalVariable> variables = new ArrayList<>();
        for (Document doc : docs) {
            variables.add(gson.fromJson(doc.toJson(), GlobalVariable.class));
        }
        
        return variables;
    }
    
    private Object handleGetVariable(Request req, Response res) {
        try {
            String variableId = req.params(":id");
            
            GlobalVariable variable = getVariable(variableId);
            if (variable == null) {
                return ApiResponse.error("NOT_FOUND", "Variable not found", "id", "/variables/:id", req);
            }
            
            // Check if this is an API key request
            dev.coolbot.bot.db.objects.ApiKey apiKey = (dev.coolbot.bot.db.objects.ApiKey) req.attribute("_apiKey");
            if (apiKey != null) {
                // API key authentication - verify guild matches
                if (!apiKey.getGuildId().equals(variable.getGuildId())) {
                    return ApiResponse.error("FORBIDDEN", "API key is not valid for this guild", "guild", "/variables/:id", req);
                }
                
                // API keys have read-only access
                return ApiResponse.success(variable, "/variables/:id", req);
            }
            
            // JWT authentication - require Manage Server permissions
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/variables/:id", req);
            }
            
            Guild guild = Bot.jda.getGuildById(variable.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/variables/:id", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/variables/:id", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view variables", "user", "/variables/:id", req);
            }
            
            return ApiResponse.success(variable, "/variables/:id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve variable", null, "/variables/:id", req);
        }
    }
    
    private Object handleGetVariablesByGuild(Request req, Response res) {
        try {
            String guildId = req.params(":guildid");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/variables/byguild/:guildid", req);
            }
            
            // Check if this is an API key request
            dev.coolbot.bot.db.objects.ApiKey apiKey = (dev.coolbot.bot.db.objects.ApiKey) req.attribute("_apiKey");
            if (apiKey != null) {
                // API key authentication - verify guild matches
                if (!apiKey.getGuildId().equals(guildId)) {
                    return ApiResponse.error("FORBIDDEN", "API key is not valid for this guild", "guild", "/variables/byguild/:guildid", req);
                }
                
                // API keys have read-only access
                List<GlobalVariable> variables = getVariablesByGuild(guildId);
                return ApiResponse.success(variables, "/variables/byguild/:guildid", req);
            }
            
            // JWT authentication - require Manage Server permissions
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/variables/byguild/:guildid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/variables/byguild/:guildid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/variables/byguild/:guildid", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view variables", "user", "/variables/byguild/:guildid", req);
            }
            
            List<GlobalVariable> variables = getVariablesByGuild(guildId);
            return ApiResponse.success(variables, "/variables/byguild/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve variables", null, "/variables/byguild/:guildid", req);
        }
    }
    
    private Object handleCreateVariable(Request req, Response res) {
        try {
            GlobalVariable variable = gson.fromJson(req.body(), GlobalVariable.class);
            if (variable == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid variable JSON", "body", "/variables", req);
            }
            
            if (variable.getGuildId() == null || variable.getGuildId().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Guild ID is required", "guildId", "/variables", req);
            }
            
            if (variable.getName() == null || variable.getName().trim().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Variable name is required", "name", "/variables", req);
            }
            
            // Check if this is an API key request
            dev.coolbot.bot.db.objects.ApiKey apiKey = (dev.coolbot.bot.db.objects.ApiKey) req.attribute("_apiKey");
            if (apiKey != null) {
                // API key authentication - verify guild matches
                if (!apiKey.getGuildId().equals(variable.getGuildId())) {
                    return ApiResponse.error("FORBIDDEN", "API key is not valid for this guild", "guild", "/variables", req);
                }
                
                // API keys have full access
                variable.setCreatedBy(apiKey.getUserId());
                variable.updateSelf();
                RealtimeEvents.publishVariableUpdated(variable.getGuildId(), variable.getVariableId(), "created", apiKey.getUserId(), "api_key");
                
                Log.info("API v2 - Create Variable (API Key): Variable created - variableId=" + variable.getVariableId() + ", apiKeyId=" + apiKey.getKeyId());
                return ApiResponse.success(variable, "/variables", req);
            }
            
            // JWT authentication - require Manage Server permissions
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/variables", req);
            }
            
            Guild guild = Bot.jda.getGuildById(variable.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/variables", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/variables", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to create variables", "user", "/variables", req);
            }
            
            variable.setCreatedBy(uId);
            variable.updateSelf();
            RealtimeEvents.publishVariableUpdated(variable.getGuildId(), variable.getVariableId(), "created", uId, RealtimeEventSchema.Source.DASHBOARD_API);
            
            Log.info("API v2 - Create Variable: Variable created - variableId=" + variable.getVariableId() + ", userId=" + uId);
            return ApiResponse.success(variable, "/variables", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create variable: " + e.getMessage(), null, "/variables", req);
        }
    }
    
    private Object handleUpdateVariable(Request req, Response res) {
        try {
            String variableId = req.params(":id");
            
            GlobalVariable existingVariable = getVariable(variableId);
            if (existingVariable == null) {
                return ApiResponse.error("NOT_FOUND", "Variable not found", "id", "/variables/:id", req);
            }
            
            // Check if this is an API key request
            dev.coolbot.bot.db.objects.ApiKey apiKey = (dev.coolbot.bot.db.objects.ApiKey) req.attribute("_apiKey");
            if (apiKey != null) {
                // API key authentication - verify guild matches
                if (!apiKey.getGuildId().equals(existingVariable.getGuildId())) {
                    return ApiResponse.error("FORBIDDEN", "API key is not valid for this guild", "guild", "/variables/:id", req);
                }
                
                // API keys have full access
                GlobalVariable updatedVariable = gson.fromJson(req.body(), GlobalVariable.class);
                if (updatedVariable == null) {
                    return ApiResponse.error("VALIDATION_ERROR", "Invalid variable JSON", "body", "/variables/:id", req);
                }
                
                updatedVariable.setVariableId(variableId);
                updatedVariable.setGuildId(existingVariable.getGuildId()); // Preserve guild ID
                updatedVariable.setCreatedBy(existingVariable.getCreatedBy()); // Preserve creator
                updatedVariable.setCreatedAt(existingVariable.getCreatedAt()); // Preserve creation time
                updatedVariable.updateTimestamp();
                updatedVariable.updateSelf();
                RealtimeEvents.publishVariableUpdated(updatedVariable.getGuildId(), updatedVariable.getVariableId(), "updated", apiKey.getUserId(), "api_key", existingVariable, updatedVariable);
                
                Log.info("API v2 - Update Variable (API Key): Variable updated - variableId=" + variableId + ", apiKeyId=" + apiKey.getKeyId());
                return ApiResponse.success(updatedVariable, "/variables/:id", req);
            }
            
            // JWT authentication - require Manage Server permissions
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/variables/:id", req);
            }
            
            Guild guild = Bot.jda.getGuildById(existingVariable.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/variables/:id", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/variables/:id", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to update variables", "user", "/variables/:id", req);
            }
            
            GlobalVariable updatedVariable = gson.fromJson(req.body(), GlobalVariable.class);
            if (updatedVariable == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid variable JSON", "body", "/variables/:id", req);
            }
            
            updatedVariable.setVariableId(variableId);
            updatedVariable.setGuildId(existingVariable.getGuildId()); // Preserve guild ID
            updatedVariable.setCreatedBy(existingVariable.getCreatedBy()); // Preserve creator
            updatedVariable.setCreatedAt(existingVariable.getCreatedAt()); // Preserve creation time
            updatedVariable.updateTimestamp();
            updatedVariable.updateSelf();
            RealtimeEvents.publishVariableUpdated(updatedVariable.getGuildId(), updatedVariable.getVariableId(), "updated", uId, RealtimeEventSchema.Source.DASHBOARD_API, existingVariable, updatedVariable);
            
            Log.info("API v2 - Update Variable: Variable updated - variableId=" + variableId + ", userId=" + uId);
            return ApiResponse.success(updatedVariable, "/variables/:id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update variable: " + e.getMessage(), null, "/variables/:id", req);
        }
    }
    
    private Object handleDeleteVariable(Request req, Response res) {
        try {
            String variableId = req.params(":id");
            
            GlobalVariable variable = getVariable(variableId);
            if (variable == null) {
                return ApiResponse.error("NOT_FOUND", "Variable not found", "id", "/variables/:id", req);
            }
            
            // Check if this is an API key request
            dev.coolbot.bot.db.objects.ApiKey apiKey = (dev.coolbot.bot.db.objects.ApiKey) req.attribute("_apiKey");
            if (apiKey != null) {
                // API key authentication - verify guild matches
                if (!apiKey.getGuildId().equals(variable.getGuildId())) {
                    return ApiResponse.error("FORBIDDEN", "API key is not valid for this guild", "guild", "/variables/:id", req);
                }
                
                // API keys have full access
                MongoCollection<Document> collection = Bot.database.getCollection(VARIABLES_COLLECTION);
                collection.deleteOne(Filters.eq("variableId", variableId));
                RealtimeEvents.publishVariableUpdated(variable.getGuildId(), variableId, "deleted", apiKey.getUserId(), "api_key");
                
                Log.info("API v2 - Delete Variable (API Key): Variable deleted - variableId=" + variableId + ", apiKeyId=" + apiKey.getKeyId());
                return ApiResponse.success(new HashMap<>(), "/variables/:id", req);
            }
            
            // JWT authentication - require Manage Server permissions
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/variables/:id", req);
            }
            
            Guild guild = Bot.jda.getGuildById(variable.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/variables/:id", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/variables/:id", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to delete variables", "user", "/variables/:id", req);
            }
            
            MongoCollection<Document> collection = Bot.database.getCollection(VARIABLES_COLLECTION);
            collection.deleteOne(Filters.eq("variableId", variableId));
            RealtimeEvents.publishVariableUpdated(variable.getGuildId(), variableId, "deleted", uId, RealtimeEventSchema.Source.DASHBOARD_API);
            
            Log.info("API v2 - Delete Variable: Variable deleted - variableId=" + variableId + ", userId=" + uId);
            return ApiResponse.success(new HashMap<>(), "/variables/:id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to delete variable", null, "/variables/:id", req);
        }
    }
}

