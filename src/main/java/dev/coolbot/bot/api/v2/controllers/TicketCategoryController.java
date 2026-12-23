package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.services.DefaultFeatureLimits;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.db.dbutils.TicketCategoryUtils;
import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.objects.TicketCategory;
import dev.coolbot.bot.messages.MessageTemplate;
import dev.coolbot.bot.messages.MessageTemplatePayloads;
import dev.coolbot.bot.services.TicketService;
import dev.coolbot.bot.services.lifecycle.LifecycleService;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public class TicketCategoryController {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();
    private final LifecycleService lifecycleService = new LifecycleService();

    public TicketCategoryController() {
        Spark.get(path("/guilds/:guildid/tickets/categories"), this::handleList);
        Spark.post(path("/guilds/:guildid/tickets/categories"), this::handleCreate);
        Spark.get(path("/guilds/:guildid/tickets/categories/:categoryid"), this::handleGet);
        Spark.put(path("/guilds/:guildid/tickets/categories/:categoryid"), this::handleUpdate);
        Spark.delete(path("/guilds/:guildid/tickets/categories/:categoryid"), this::handleDelete);
        Spark.post(path("/guilds/:guildid/tickets/categories/:categoryid/send-panel"), this::handleSendPanel);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    private Object requireGuildAndManage(Request req, Response res, String guildId) {
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", path("/guilds/:guildid/tickets/categories"), req);
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Guild not found", "guildid", path("/guilds/:guildid/tickets/categories"), req);
        }
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) userId = JwtUtils.extractUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "User not identified", null, path("/guilds/:guildid/tickets/categories"), req);
        }
        Member member = guild.getMemberById(userId);
        if (member == null) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Not a member of this guild", null, path("/guilds/:guildid/tickets/categories"), req);
        }
        if (!Authz.canManageServer(member)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Insufficient permissions to manage ticket categories", null, path("/guilds/:guildid/tickets/categories"), req);
        }
        return new Object[]{guild, member};
    }

    private Optional<TicketCategory> findCategoryForGuild(String guildId, String categoryId) {
        if (categoryId == null || categoryId.isBlank()) {
            return Optional.empty();
        }
        Optional<TicketCategory> opt = TicketCategoryUtils.findById(categoryId);
        if (opt.isEmpty()) {
            return Optional.empty();
        }
        TicketCategory category = opt.get();
        return guildId.equals(category.getGuildId()) ? Optional.of(category) : Optional.empty();
    }

    private void applyTemplateField(
            TicketCategory category,
            JsonObject body,
            String templateKey,
            String legacyKey,
            java.util.function.Consumer<MessageTemplate> templateSetter,
            java.util.function.Consumer<String> legacySetter
    ) {
        MessageTemplate template = MessageTemplatePayloads.readTemplateField(body, templateKey, legacyKey);
        if (body.has(templateKey) || (legacyKey != null && body.has(legacyKey))) {
            templateSetter.accept(template);
            legacySetter.accept(template != null ? template.getContent() : null);
        }
    }

    private void applyCategoryBody(TicketCategory category, JsonObject body) {
        if (body == null) {
            return;
        }
        if (body.has("name")) category.setName(body.get("name").getAsString());
        if (body.has("slug")) category.setSlug(TicketService.sanitizeChannelNameSegment(body.get("slug").getAsString(), 30));
        if (body.has("discordCategoryId")) category.setDiscordCategoryId(body.get("discordCategoryId").getAsString());
        if (body.has("managerRoleId")) category.setManagerRoleId(body.get("managerRoleId").isJsonNull() ? null : body.get("managerRoleId").getAsString());
        if (body.has("transcriptChannelId")) category.setTranscriptChannelId(body.get("transcriptChannelId").isJsonNull() ? null : body.get("transcriptChannelId").getAsString());
        applyTemplateField(category, body, "openMessageTemplate", "openMessage", category::setOpenMessageTemplate, category::setOpenMessage);
        applyTemplateField(category, body, "firstResponseTemplate", "firstResponseMessage", category::setFirstResponseTemplate, category::setFirstResponseMessage);
        applyTemplateField(category, body, "panelMessageTemplate", "creationMessage", category::setPanelMessageTemplate, category::setCreationMessage);
        if (body.has("buttonLabel")) category.setButtonLabel(body.get("buttonLabel").isJsonNull() ? null : body.get("buttonLabel").getAsString());
        if (body.has("buttonEmoji")) category.setButtonEmoji(body.get("buttonEmoji").isJsonNull() ? null : body.get("buttonEmoji").getAsString());
        if (body.has("appendHandlerToName")) category.setAppendHandlerToName(body.get("appendHandlerToName").getAsBoolean());
    }

    private Object handleList(Request req, Response res) {
        Object auth = requireGuildAndManage(req, res, req.params(":guildid"));
        if (auth instanceof String) return auth;
        String guildId = req.params(":guildid");
        List<TicketCategory> categories = TicketCategoryUtils.findByGuildId(guildId);
        res.type("application/json");
        return ApiResponse.success(categories, path("/guilds/:guildid/tickets/categories"), req);
    }

    private Object handleCreate(Request req, Response res) {
        Object auth = requireGuildAndManage(req, res, req.params(":guildid"));
        if (auth instanceof String) return auth;
        Guild guild = (Guild) ((Object[]) auth)[0];
        Member member = (Member) ((Object[]) auth)[1];
        String guildId = req.params(":guildid");
        try {
            JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
            if (body == null || !body.has("name")) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Missing name", "name", path("/guilds/:guildid/tickets/categories"), req);
            }
            String name = body.get("name").getAsString();
            String slug = body.has("slug") ? body.get("slug").getAsString() : TicketService.sanitizeChannelNameSegment(name, 30);
            if (slug == null || slug.isBlank()) slug = "ticket";
            else slug = TicketService.sanitizeChannelNameSegment(slug, 30);
            int categoryLimit = DefaultFeatureLimits.TICKET_CATEGORIES;
            if (categoryLimit != Integer.MAX_VALUE && TicketCategoryUtils.findByGuildId(guildId).size() >= categoryLimit) {
                res.status(403);
                return ApiResponse.error("PLAN_UPGRADE_REQUIRED", "Your current plan has reached the ticket category limit.", "planTier", path("/guilds/:guildid/tickets/categories"), req);
            }
            TicketCategory category = new TicketCategory(guildId, name, slug);
            applyCategoryBody(category, body);
            TicketService.validateCategoryConfiguration(guild, category);
            TicketCategoryUtils.save(category);
            RealtimeEvents.publishTicketCategoryUpdated(guildId, category.getSnowflakeID(), "created", member.getId(), category);
            res.type("application/json");
            return ApiResponse.success(category, path("/guilds/:guildid/tickets/categories"), req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), null, path("/guilds/:guildid/tickets/categories"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create category", null, path("/guilds/:guildid/tickets/categories"), req);
        }
    }

    private Object handleGet(Request req, Response res) {
        Object auth = requireGuildAndManage(req, res, req.params(":guildid"));
        if (auth instanceof String) return auth;
        String guildId = req.params(":guildid");
        String categoryId = req.params(":categoryid");
        if (categoryId == null || categoryId.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing category id", "categoryid", path("/guilds/:guildid/tickets/categories/:categoryid"), req);
        }
        Optional<TicketCategory> opt = TicketCategoryUtils.findById(categoryId);
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket category not found", "categoryid", path("/guilds/:guildid/tickets/categories/:categoryid"), req);
        }
        TicketCategory category = opt.get();
        if (!guildId.equals(category.getGuildId())) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket category not found for this guild", "categoryid", path("/guilds/:guildid/tickets/categories/:categoryid"), req);
        }
        res.type("application/json");
        return ApiResponse.success(category, path("/guilds/:guildid/tickets/categories/:categoryid"), req);
    }

    private Object handleUpdate(Request req, Response res) {
        Object auth = requireGuildAndManage(req, res, req.params(":guildid"));
        if (auth instanceof String) return auth;
        Guild guild = (Guild) ((Object[]) auth)[0];
        Member member = (Member) ((Object[]) auth)[1];
        String guildId = req.params(":guildid");
        String categoryId = req.params(":categoryid");
        if (categoryId == null || categoryId.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing category id", "categoryid", path("/guilds/:guildid/tickets/categories/:categoryid"), req);
        }
        Optional<TicketCategory> opt = findCategoryForGuild(guildId, categoryId);
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket category not found", "categoryid", path("/guilds/:guildid/tickets/categories/:categoryid"), req);
        }
        TicketCategory category = opt.get();
        try {
            TicketCategory beforeCategory = gson.fromJson(gson.toJson(category), TicketCategory.class);
            JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
            applyCategoryBody(category, body);
            TicketService.validateCategoryConfiguration(guild, category);
            TicketCategoryUtils.save(category);
            RealtimeEvents.publishTicketCategoryUpdated(guildId, categoryId, "updated", member.getId(), beforeCategory, category);
            res.type("application/json");
            return ApiResponse.success(category, path("/guilds/:guildid/tickets/categories/:categoryid"), req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), null, path("/guilds/:guildid/tickets/categories/:categoryid"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update category", null, path("/guilds/:guildid/tickets/categories/:categoryid"), req);
        }
    }

    private Object handleDelete(Request req, Response res) {
        Object auth = requireGuildAndManage(req, res, req.params(":guildid"));
        if (auth instanceof String) return auth;
        Member member = (Member) ((Object[]) auth)[1];
        String guildId = req.params(":guildid");
        String categoryId = req.params(":categoryid");
        if (categoryId == null || categoryId.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing category id", "categoryid", path("/guilds/:guildid/tickets/categories/:categoryid"), req);
        }
        Optional<TicketCategory> opt = findCategoryForGuild(guildId, categoryId);
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket category not found", "categoryid", path("/guilds/:guildid/tickets/categories/:categoryid"), req);
        }
        if (lifecycleService.isProtectedApplicationCategory(guildId, categoryId)) {
            res.status(409);
            return ApiResponse.error(
                    "CONFLICT",
                    "Cannot delete the active lifecycle applications category while applications are enabled",
                    "categoryid",
                    path("/guilds/:guildid/tickets/categories/:categoryid"),
                    req
            );
        }
        if (TicketsUtils.hasAnyByCategoryId(categoryId)) {
            res.status(409);
            return ApiResponse.error("CONFLICT", "Cannot delete a ticket category that still has tickets referencing it", "categoryid", path("/guilds/:guildid/tickets/categories/:categoryid"), req);
        }
        TicketCategoryUtils.delete(categoryId);
        RealtimeEvents.publishTicketCategoryUpdated(guildId, categoryId, "deleted", member.getId());
        res.type("application/json");
        return ApiResponse.success(Map.of("deleted", true), path("/guilds/:guildid/tickets/categories/:categoryid"), req);
    }

    private Object handleSendPanel(Request req, Response res) {
        Object auth = requireGuildAndManage(req, res, req.params(":guildid"));
        if (auth instanceof String) return auth;
        Guild guild = (Guild) ((Object[]) auth)[0];
        Member member = (Member) ((Object[]) auth)[1];
        String guildId = req.params(":guildid");
        String categoryId = req.params(":categoryid");
        if (categoryId == null || categoryId.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing category id", "categoryid", path("/guilds/:guildid/tickets/categories/:categoryid/send-panel"), req);
        }
        Optional<TicketCategory> opt = findCategoryForGuild(guildId, categoryId);
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket category not found", "categoryid", path("/guilds/:guildid/tickets/categories/:categoryid/send-panel"), req);
        }
        TicketCategory category = opt.get();
        try {
            JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
            if (body == null || !body.has("channelId")) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Missing channelId in body", "channelId", path("/guilds/:guildid/tickets/categories/:categoryid/send-panel"), req);
            }
            String channelId = body.get("channelId").getAsString();
            TextChannel channel = guild.getTextChannelById(channelId);
            if (channel == null) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Channel not found", "channelId", path("/guilds/:guildid/tickets/categories/:categoryid/send-panel"), req);
            }
            TicketService.PanelSyncResult result = TicketService.syncCategoryPanel(guild, category, channel);
            RealtimeEvents.publishTicketCategoryUpdated(guildId, categoryId, "updated", member.getId(), category);
            res.type("application/json");
            return ApiResponse.success(Map.of(
                    "sent", true,
                    "channelId", channelId,
                    "messageId", result.messageId,
                    "mode", result.mode
            ), path("/guilds/:guildid/tickets/categories/:categoryid/send-panel"), req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), null, path("/guilds/:guildid/tickets/categories/:categoryid/send-panel"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to send panel", null, path("/guilds/:guildid/tickets/categories/:categoryid/send-panel"), req);
        }
    }
}
