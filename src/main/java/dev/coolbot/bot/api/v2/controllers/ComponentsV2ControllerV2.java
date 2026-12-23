package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.CustomComponentsV2;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.List;
import java.util.Optional;

public class ComponentsV2ControllerV2 {
    private final Gson gson = new com.google.gson.GsonBuilder().setPrettyPrinting().create();

    public ComponentsV2ControllerV2() {
        // GET /componentsv2/:id - Get a specific ComponentsV2 message
        Spark.get("/api/v2/componentsv2/:id", this::handleGetComponentsV2);
        
        // GET /componentsv2/byguild/:guildId - Get all ComponentsV2 messages for a guild
        Spark.get("/api/v2/componentsv2/byguild/:guildId", this::handleGetComponentsV2ByGuild);
        
        // POST /componentsv2 - Create a new ComponentsV2 message
        Spark.post("/api/v2/componentsv2", this::handleCreateComponentsV2);
        
        // POST /componentsv2/:id - Update an existing ComponentsV2 message
        Spark.post("/api/v2/componentsv2/:id", this::handleUpdateComponentsV2);
        
        // DELETE /componentsv2/:id - Delete a ComponentsV2 message
        Spark.delete("/api/v2/componentsv2/:id", this::handleDeleteComponentsV2);
    }

    private Object handleGetComponentsV2(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String componentsV2Id = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/componentsv2/:id", req);
            }
            
            Optional<CustomComponentsV2> componentsV2Opt = DBUtils.findComponentsV2ByID(componentsV2Id);
            if (componentsV2Opt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "ComponentsV2 message not found", "id", "/componentsv2/:id", req);
            }
            
            CustomComponentsV2 componentsV2 = componentsV2Opt.get();
            Guild guild = Bot.jda.getGuildById(componentsV2.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/componentsv2/:id", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/componentsv2/:id", req);
            }
            
            // Check manage permission
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view ComponentsV2 messages", "user", "/componentsv2/:id", req);
            }
            
            Log.info("API v2 - Get ComponentsV2: Retrieved - componentsV2Id=" + componentsV2Id + ", userId=" + uId);
            return ApiResponse.success(componentsV2, "/componentsv2/:id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to get ComponentsV2 message: " + e.getMessage(), null, "/componentsv2/:id", req);
        }
    }

    private Object handleGetComponentsV2ByGuild(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildId");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/componentsv2/byguild/:guildId", req);
            }
            
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildId", "/componentsv2/byguild/:guildId", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/componentsv2/byguild/:guildId", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/componentsv2/byguild/:guildId", req);
            }
            
            // Check manage permission
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view ComponentsV2 messages", "user", "/componentsv2/byguild/:guildId", req);
            }
            
            List<CustomComponentsV2> componentsV2List = DBUtils.findComponentsV2ByServer(guildId);
            
            // Create envelope similar to embeds
            java.util.Map<String, Object> envelope = new java.util.HashMap<>();
            envelope.put("items", componentsV2List);
            envelope.put("page", 1);
            envelope.put("pageSize", componentsV2List.size());
            envelope.put("total", componentsV2List.size());
            envelope.put("hasMore", false);
            
            Log.info("API v2 - Get ComponentsV2 By Guild: Retrieved " + componentsV2List.size() + " messages - guildId=" + guildId + ", userId=" + uId);
            return ApiResponse.success(envelope, "/componentsv2/byguild/:guildId", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to get ComponentsV2 messages: " + e.getMessage(), null, "/componentsv2/byguild/:guildId", req);
        }
    }

    private Object handleCreateComponentsV2(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/componentsv2", req);
            }
            
            // Parse ComponentsV2 from request body
            CustomComponentsV2 componentsV2 = gson.fromJson(req.body(), CustomComponentsV2.class);
            if (componentsV2 == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid ComponentsV2 JSON", "body", "/componentsv2", req);
            }
            
            // Validate guild ID
            if (componentsV2.getGuildID() == null || componentsV2.getGuildID().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Guild ID is required", "guildID", "/componentsv2", req);
            }
            
            Guild guild = Bot.jda.getGuildById(componentsV2.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/componentsv2", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/componentsv2", req);
            }
            
            // Check manage permission (MANAGE_SERVER)
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to create ComponentsV2 messages", "user", "/componentsv2", req);
            }
            
            // Set owner and create new ComponentsV2
            APIMember owner = new APIMember(member);
            CustomComponentsV2 newComponentsV2 = new CustomComponentsV2(componentsV2.getGuildID(), uId, owner);
            
            // Copy title, container, and actionRows from request
            newComponentsV2.setTitle(componentsV2.getTitle());
            if (componentsV2.getContainer() != null) {
                newComponentsV2.setContainer(componentsV2.getContainer());
            }
            if (componentsV2.getActionRows() != null) {
                newComponentsV2.setActionRows(componentsV2.getActionRows());
            }
            newComponentsV2.setDraft(true); // New ComponentsV2 messages start as drafts
            newComponentsV2.setCreatedAt(System.currentTimeMillis());
            newComponentsV2.setLastUpdated(System.currentTimeMillis());
            
            // Save ComponentsV2
            newComponentsV2.updateSelf();

            RealtimeEvents.publishComponentsV2Updated(newComponentsV2.getGuildID(), newComponentsV2.getSnowflakeID(), "created", uId);
            
            Log.info("API v2 - Create ComponentsV2: ComponentsV2 created - componentsV2Id=" + newComponentsV2.getSnowflakeID() + ", userId=" + uId);
            return ApiResponse.success(newComponentsV2, "/componentsv2", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create ComponentsV2 message: " + e.getMessage(), null, "/componentsv2", req);
        }
    }

    private Object handleUpdateComponentsV2(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String componentsV2Id = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/componentsv2/:id", req);
            }
            
            // Fetch existing ComponentsV2
            Optional<CustomComponentsV2> existingOpt = DBUtils.findComponentsV2ByID(componentsV2Id);
            if (existingOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "ComponentsV2 message not found", "id", "/componentsv2/:id", req);
            }
            
            CustomComponentsV2 existingComponentsV2 = existingOpt.get();
            Guild guild = Bot.jda.getGuildById(existingComponentsV2.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/componentsv2/:id", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/componentsv2/:id", req);
            }
            
            // Check manage permission
            if (!canManageComponentsV2(req, member, existingComponentsV2, guild)) {
                return ApiResponse.error("FORBIDDEN", "No permission to manage this ComponentsV2 message", "user", "/componentsv2/:id", req);
            }
            
            // Parse updated ComponentsV2
            CustomComponentsV2 updatedComponentsV2 = gson.fromJson(req.body(), CustomComponentsV2.class);
            
            // Security: Validate that ComponentsV2 ID and guild ID match
            if (!updatedComponentsV2.getSnowflakeID().equals(componentsV2Id)) {
                return ApiResponse.error("VALIDATION_ERROR", "ComponentsV2 ID mismatch", "id", "/componentsv2/:id", req);
            }
            
            if (!updatedComponentsV2.getGuildID().equals(existingComponentsV2.getGuildID())) {
                return ApiResponse.error("VALIDATION_ERROR", "Guild ID cannot be changed", "guildid", "/componentsv2/:id", req);
            }
            
            // Conflict check (skip for old ComponentsV2 without lastUpdated)
            if (updatedComponentsV2.getLastUpdated() > 0 && existingComponentsV2.getLastUpdated() > updatedComponentsV2.getLastUpdated()) {
                return ApiResponse.error("CONFLICT", "A newer version of this ComponentsV2 message exists", null, "/componentsv2/:id", req);
            }
            
            // Security: Prevent ownership changes - keep existing owner
            String existingOwnerId = existingComponentsV2.getOwnerID();
            updatedComponentsV2.setOwnerID(existingOwnerId);
            updatedComponentsV2.setOwner(existingComponentsV2.getOwner());
            
            // Preserve immutable fields
            updatedComponentsV2.setCreatedAt(existingComponentsV2.getCreatedAt());
            updatedComponentsV2.setLastUpdated(System.currentTimeMillis());
            
            // Preserve message linking fields (messageID, channelID) from existing ComponentsV2
            updatedComponentsV2.setMessageID(existingComponentsV2.getMessageID());
            updatedComponentsV2.setChannelID(existingComponentsV2.getChannelID());
            
            // Explicitly update title, container, and actionRows from request
            // (Gson deserialization should handle this, but we ensure it's set explicitly)
            updatedComponentsV2.setTitle(updatedComponentsV2.getTitle());
            updatedComponentsV2.setContainer(updatedComponentsV2.getContainer());
            updatedComponentsV2.setActionRows(updatedComponentsV2.getActionRows());
            
            // Update ComponentsV2
            updatedComponentsV2.updateSelf();

            RealtimeEvents.publishComponentsV2Updated(updatedComponentsV2.getGuildID(), updatedComponentsV2.getSnowflakeID(), "updated", uId, existingComponentsV2, updatedComponentsV2);
            
            // Update Discord message if linked (not draft)
            if (!updatedComponentsV2.isDraft() && updatedComponentsV2.getMessageID() != null && updatedComponentsV2.getChannelID() != null) {
                updateDiscordMessageAsync(updatedComponentsV2, guild);
            }
            
            Log.info("API v2 - Update ComponentsV2: ComponentsV2 updated - componentsV2Id=" + componentsV2Id + ", userId=" + uId);
            return ApiResponse.success(updatedComponentsV2, "/componentsv2/:id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update ComponentsV2 message: " + e.getMessage(), null, "/componentsv2/:id", req);
        }
    }

    private Object handleDeleteComponentsV2(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String componentsV2Id = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/componentsv2/:id", req);
            }
            
            Optional<CustomComponentsV2> componentsV2Opt = DBUtils.findComponentsV2ByID(componentsV2Id);
            if (componentsV2Opt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "ComponentsV2 message not found", "id", "/componentsv2/:id", req);
            }
            
            CustomComponentsV2 componentsV2 = componentsV2Opt.get();
            Guild guild = Bot.jda.getGuildById(componentsV2.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/componentsv2/:id", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/componentsv2/:id", req);
            }
            
            // Check manage permission
            if (!canManageComponentsV2(req, member, componentsV2, guild)) {
                return ApiResponse.error("FORBIDDEN", "No permission to delete this ComponentsV2 message", "user", "/componentsv2/:id", req);
            }
            
            // Delete from database
            DBUtils.deleteObject("componentsv2", componentsV2Id);

            RealtimeEvents.publishComponentsV2Updated(componentsV2.getGuildID(), componentsV2Id, "deleted", uId);
            
            // Delete Discord message if linked (async)
            deleteDiscordMessageAsync(componentsV2, guild);
            
            Log.info("API v2 - Delete ComponentsV2: ComponentsV2 deleted - componentsV2Id=" + componentsV2Id + ", userId=" + uId);
            return ApiResponse.success("ComponentsV2 message deleted successfully", "/componentsv2/:id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to delete ComponentsV2 message", null, "/componentsv2/:id", req);
        }
    }

    private boolean canManageComponentsV2(Request req, Member member, CustomComponentsV2 componentsV2, Guild guild) {
        // Check if user has MANAGE_SERVER permission
        return Authz.canManageServer(member);
    }

    /**
     * Updates the Discord message for a ComponentsV2 message in a background thread to avoid blocking the API response.
     */
    private void updateDiscordMessageAsync(CustomComponentsV2 componentsV2, Guild guild) {
        if (componentsV2.isDraft()) {
            return;
        }
        
        String messageId = componentsV2.getMessageID();
        String channelId = componentsV2.getChannelID();
        
        guild.getTextChannelById(channelId).retrieveMessageById(messageId).queue(
            message -> {
                net.dv8tion.jda.api.components.container.Container container = componentsV2.asComponentsV2(guild);
                // ComponentsV2 messages cannot have message content, only components
                // Action rows are now included in the container via asComponentsV2()
                message.editMessage("").useComponentsV2().setComponents(container).queue(
                    (success) -> {},
                    (error) -> Log.logStackTrace(error)
                );
            },
            (error) -> {
                // Try thread channel if text channel failed
                guild.getThreadChannelById(channelId).retrieveMessageById(messageId).queue(
                    message -> {
                        net.dv8tion.jda.api.components.container.Container container = componentsV2.asComponentsV2(guild);
                        // Action rows are now included in the container via asComponentsV2()
                        message.editMessage("").useComponentsV2().setComponents(container).queue(
                            (success) -> {},
                            (error2) -> Log.logStackTrace(error2)
                        );
                    },
                    (error2) -> {
                        // Try news channel as last resort
                        guild.getNewsChannelById(channelId).retrieveMessageById(messageId).queue(
                            message -> {
                            net.dv8tion.jda.api.components.container.Container container = componentsV2.asComponentsV2(guild);
                            // Action rows are now included in the container via asComponentsV2()
                            message.editMessage("").useComponentsV2().setComponents(container).queue(
                                    (success) -> {},
                                    (error3) -> Log.logStackTrace(error3)
                                );
                            },
                            (error3) -> Log.logStackTrace(error3)
                        );
                    }
                );
            }
        );
    }

    /**
     * Deletes the Discord message for a ComponentsV2 message in a background thread.
     */
    private void deleteDiscordMessageAsync(CustomComponentsV2 componentsV2, Guild guild) {
        if (componentsV2.isDraft()) {
            return;
        }
        
        String messageId = componentsV2.getMessageID();
        String channelId = componentsV2.getChannelID();
        
        guild.getTextChannelById(channelId).retrieveMessageById(messageId).queue(
            message -> message.delete().queue(
                (success) -> {},
                (error) -> Log.logStackTrace(error)
            ),
            (error) -> {
                // Try thread channel if text channel failed
                guild.getThreadChannelById(channelId).retrieveMessageById(messageId).queue(
                    message -> message.delete().queue(
                        (success) -> {},
                        (error2) -> Log.logStackTrace(error2)
                    ),
                    (error2) -> {
                        // Try news channel as last resort
                        guild.getNewsChannelById(channelId).retrieveMessageById(messageId).queue(
                            message -> message.delete().queue(
                                (success) -> {},
                                (error3) -> Log.logStackTrace(error3)
                            ),
                            (error3) -> Log.logStackTrace(error3)
                        );
                    }
                );
            }
        );
    }
}

