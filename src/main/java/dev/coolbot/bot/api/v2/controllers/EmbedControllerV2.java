package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.CustomEmbed;
import dev.coolbot.bot.messages.MessageTemplate;
import dev.coolbot.bot.messages.MessageTemplatePayloads;
import dev.coolbot.bot.messages.MessageTemplateRenderer;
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
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

public class EmbedControllerV2 {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();

    private boolean canManageEmbed(Request req, Member member, CustomEmbed embed, Guild guild) {
        return Authz.canManageServer(member);
    }

    public EmbedControllerV2() {
        Spark.get(path("/embeds/byguild/:guildid"), this::handleGetEmbedsByGuild);
        Spark.get(path("/embeds/:embedid"), this::handleGetEmbed);
        Spark.post(path("/embeds"), this::handleCreateEmbed);
        Spark.post(path("/embeds/:embedid"), this::handleUpdateEmbed);
        Spark.delete(path("/embeds/:embedid"), this::handleDeleteEmbed);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    private Object handleGetEmbed(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String embedId = req.params(":embedid");

            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/embeds/:embedid", req);
            }

            Optional<CustomEmbed> embedOpt = DBUtils.findEmbedByID(embedId);
            if (embedOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Embed not found", "embedid", "/embeds/:embedid", req);
            }

            CustomEmbed embed = embedOpt.get();
            Guild guild = Bot.jda.getGuildById(embed.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/embeds/:embedid", req);
            }

            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/embeds/:embedid", req);
            }

            if (!canManageEmbed(req, member, embed, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view embeds", "user", "/embeds/:embedid", req);
            }

            return ApiResponse.success(MessageTemplatePayloads.toApiPayload(embed), "/embeds/:embedid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve embed", null, "/embeds/:embedid", req);
        }
    }

    private Object handleGetEmbedsByGuild(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");

            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/embeds/byguild/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/embeds/byguild/:guildid", req);
            }

            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/embeds/byguild/:guildid", req);
            }

            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/embeds/byguild/:guildid", req);
            }

            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view embeds", "user", "/embeds/byguild/:guildid", req);
            }

            int page = ParamValidator.getInt(req, "page", 1, 1, Integer.MAX_VALUE);
            int pageSize = ParamValidator.getInt(req, "pageSize", 50, 1, 200);

            List<CustomEmbed> allEmbeds = DBUtils.findEmbedsByServer(guildId);
            int start = (page - 1) * pageSize;
            int end = Math.min(start + pageSize, allEmbeds.size());
            List<Map<String, Object>> embeds = allEmbeds.subList(Math.min(start, allEmbeds.size()), end)
                    .stream()
                    .map(MessageTemplatePayloads::toApiPayload)
                    .toList();
            long total = allEmbeds.size();

            Map<String, Object> envelope = new HashMap<>();
            envelope.put("items", embeds);
            envelope.put("page", page);
            envelope.put("pageSize", pageSize);
            envelope.put("total", total);
            envelope.put("hasMore", (page * pageSize) < total);

            return ApiResponse.success(envelope, "/embeds/byguild/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve embeds", null, "/embeds/byguild/:guildid", req);
        }
    }

    private Object handleCreateEmbed(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);

            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/embeds", req);
            }

            JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
            if (body == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid embed JSON", "body", "/embeds", req);
            }

            String guildId = body.has("guildID") && !body.get("guildID").isJsonNull() ? body.get("guildID").getAsString() : null;
            if (guildId == null || guildId.isBlank()) {
                return ApiResponse.error("VALIDATION_ERROR", "Guild ID is required", "guildID", "/embeds", req);
            }

            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/embeds", req);
            }

            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/embeds", req);
            }

            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to create embeds", "user", "/embeds", req);
            }

            APIMember owner = new APIMember(member);
            CustomEmbed newEmbed = new CustomEmbed(guildId, uId, owner);
            applyEmbedBody(newEmbed, body);
            newEmbed.setDraft(true);
            newEmbed.setCreatedAt(System.currentTimeMillis());
            newEmbed.setLastUpdated(System.currentTimeMillis());
            newEmbed.updateSelf();

            Log.info("API v2 - Create Embed: Embed created - embedId=" + newEmbed.getSnowflakeID() + ", userId=" + uId);
            return ApiResponse.success(MessageTemplatePayloads.toApiPayload(newEmbed), "/embeds", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create embed: " + e.getMessage(), null, "/embeds", req);
        }
    }

    private Object handleUpdateEmbed(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String embedId = req.params(":embedid");

            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/embeds/:embedid", req);
            }

            Optional<CustomEmbed> existingOpt = DBUtils.findEmbedByID(embedId);
            if (existingOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Embed not found", "embedid", "/embeds/:embedid", req);
            }

            CustomEmbed existingEmbed = existingOpt.get();
            Guild guild = Bot.jda.getGuildById(existingEmbed.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/embeds/:embedid", req);
            }

            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/embeds/:embedid", req);
            }

            if (!canManageEmbed(req, member, existingEmbed, guild)) {
                return ApiResponse.error("FORBIDDEN", "No permission to manage this embed", "user", "/embeds/:embedid", req);
            }

            JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
            if (body == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid embed JSON", "body", "/embeds/:embedid", req);
            }

            String bodyEmbedId = body.has("snowflakeID") && !body.get("snowflakeID").isJsonNull() ? body.get("snowflakeID").getAsString() : embedId;
            if (!embedId.equals(bodyEmbedId)) {
                return ApiResponse.error("VALIDATION_ERROR", "Embed ID mismatch", "embedid", "/embeds/:embedid", req);
            }

            String bodyGuildId = body.has("guildID") && !body.get("guildID").isJsonNull() ? body.get("guildID").getAsString() : existingEmbed.getGuildID();
            if (!existingEmbed.getGuildID().equals(bodyGuildId)) {
                return ApiResponse.error("VALIDATION_ERROR", "Guild ID cannot be changed", "guildid", "/embeds/:embedid", req);
            }

            long incomingLastUpdated = body.has("lastUpdated") && !body.get("lastUpdated").isJsonNull() ? body.get("lastUpdated").getAsLong() : 0L;
            if (incomingLastUpdated > 0 && existingEmbed.getLastUpdated() > incomingLastUpdated) {
                return ApiResponse.error("CONFLICT", "A newer version of this embed exists", null, "/embeds/:embedid", req);
            }

            applyEmbedBody(existingEmbed, body);
            existingEmbed.setOwnerID(existingEmbed.getOwnerID());
            existingEmbed.setOwner(existingEmbed.getOwner());
            existingEmbed.setCreatedAt(existingEmbed.getCreatedAt());
            existingEmbed.setLastUpdated(System.currentTimeMillis());
            existingEmbed.updateSelf();

            if (!existingEmbed.isDraft() && existingEmbed.getMessageID() != null && existingEmbed.getChannelID() != null) {
                updateDiscordMessageAsync(existingEmbed, guild);
            }

            Log.info("API v2 - Update Embed: Embed updated - embedId=" + embedId + ", userId=" + uId);
            return ApiResponse.success(MessageTemplatePayloads.toApiPayload(existingEmbed), "/embeds/:embedid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update embed: " + e.getMessage(), null, "/embeds/:embedid", req);
        }
    }

    private void applyEmbedBody(CustomEmbed embed, JsonObject body) {
        MessageTemplate template = MessageTemplatePayloads.readEmbedRequestTemplate(body);
        embed.applyMessageTemplate(template);

        if (body.has("draft") && !body.get("draft").isJsonNull()) {
            embed.setDraft(body.get("draft").getAsBoolean());
        }
        if (body.has("channelID") && !body.get("channelID").isJsonNull()) {
            embed.setChannelID(body.get("channelID").getAsString());
        }
        if (body.has("messageID") && !body.get("messageID").isJsonNull()) {
            embed.setMessageID(body.get("messageID").getAsString());
        }
        if (body.has("snowflakeID") && !body.get("snowflakeID").isJsonNull()) {
            embed.setSnowflakeID(body.get("snowflakeID").getAsString());
        }
    }

    private Object handleDeleteEmbed(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String embedId = req.params(":embedid");

            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/embeds/:embedid", req);
            }

            Optional<CustomEmbed> embedOpt = DBUtils.findEmbedByID(embedId);
            if (embedOpt.isEmpty()) {
                return ApiResponse.error("NOT_FOUND", "Embed not found", "embedid", "/embeds/:embedid", req);
            }

            CustomEmbed embed = embedOpt.get();
            Guild guild = Bot.jda.getGuildById(embed.getGuildID());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/embeds/:embedid", req);
            }

            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/embeds/:embedid", req);
            }

            if (!canManageEmbed(req, member, embed, guild)) {
                return ApiResponse.error("FORBIDDEN", "No permission to delete this embed", "user", "/embeds/:embedid", req);
            }

            DBUtils.deleteObject("embeds", embedId);
            deleteDiscordMessageAsync(embed, guild);

            Log.info("API v2 - Delete Embed: Embed deleted - embedId=" + embedId + ", userId=" + uId);
            return ApiResponse.success("Embed deleted successfully", "/embeds/:embedid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to delete embed", null, "/embeds/:embedid", req);
        }
    }

    private void updateDiscordMessageAsync(CustomEmbed embed, Guild guild) {
        if (embed.isDraft()) {
            return;
        }

        String messageId = embed.getMessageID();
        String channelId = embed.getChannelID();
        if (messageId == null || channelId == null) {
            Log.debug("EmbedControllerV2: Cannot update Discord message - messageID or channelID is null");
            return;
        }

        CompletableFuture.runAsync(() -> {
            try {
                MessageTemplate template = embed.toMessageTemplate();
                net.dv8tion.jda.api.entities.MessageEmbed messageEmbed = MessageTemplateRenderer.buildEmbed(template);
                List<net.dv8tion.jda.api.components.actionrow.ActionRow> actionRows = MessageTemplateRenderer.buildLinkButtonRows(template);
                String content = template.getContent();

                java.util.function.Consumer<net.dv8tion.jda.api.entities.Message> updater = message -> {
                    if (messageEmbed != null && content != null && !content.isBlank()) {
                        var action = message.editMessage(content).setEmbeds(messageEmbed);
                        if (!actionRows.isEmpty()) {
                            action.setComponents(actionRows);
                        }
                        action.queue(success -> {}, Log::logStackTrace);
                    } else if (messageEmbed != null) {
                        var action = message.editMessageEmbeds(messageEmbed);
                        if (!actionRows.isEmpty()) {
                            action.setComponents(actionRows);
                        }
                        action.queue(success -> {}, Log::logStackTrace);
                    } else if (content != null && !content.isBlank()) {
                        var action = message.editMessage(content);
                        if (!actionRows.isEmpty()) {
                            action.setComponents(actionRows);
                        }
                        action.queue(success -> {}, Log::logStackTrace);
                    }
                };

                if (guild.getTextChannelById(channelId) != null) {
                    guild.getTextChannelById(channelId).retrieveMessageById(messageId).queue(
                            updater,
                            error -> {
                                if (guild.getThreadChannelById(channelId) != null) {
                                    guild.getThreadChannelById(channelId).retrieveMessageById(messageId).queue(
                                            updater,
                                            error2 -> {
                                                if (guild.getNewsChannelById(channelId) != null) {
                                                    guild.getNewsChannelById(channelId).retrieveMessageById(messageId).queue(updater, Log::logStackTrace);
                                                } else {
                                                    Log.logStackTrace(error2);
                                                }
                                            }
                                    );
                                } else {
                                    Log.logStackTrace(error);
                                }
                            }
                    );
                } else if (guild.getThreadChannelById(channelId) != null) {
                    guild.getThreadChannelById(channelId).retrieveMessageById(messageId).queue(updater, Log::logStackTrace);
                } else if (guild.getNewsChannelById(channelId) != null) {
                    guild.getNewsChannelById(channelId).retrieveMessageById(messageId).queue(updater, Log::logStackTrace);
                } else {
                    Log.error("EmbedControllerV2: Could not find channel with ID: " + channelId);
                }
            } catch (Exception e) {
                Log.logStackTrace(e);
            }
        });
    }

    private void deleteDiscordMessageAsync(CustomEmbed embed, Guild guild) {
        if (embed.isDraft()) {
            return;
        }

        String messageId = embed.getMessageID();
        String channelId = embed.getChannelID();
        guild.getTextChannelById(channelId).retrieveMessageById(messageId).queue(
                message -> message.delete().queue(success -> {}, Log::logStackTrace),
                error -> guild.getThreadChannelById(channelId).retrieveMessageById(messageId).queue(
                        message -> message.delete().queue(success -> {}, Log::logStackTrace),
                        error2 -> guild.getNewsChannelById(channelId).retrieveMessageById(messageId).queue(
                                message -> message.delete().queue(success -> {}, Log::logStackTrace),
                                Log::logStackTrace
                        )
                )
        );
    }
}

