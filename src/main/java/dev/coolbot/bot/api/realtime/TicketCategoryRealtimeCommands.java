package dev.coolbot.bot.api.realtime;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.TicketCategoryUtils;
import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.objects.TicketCategory;
import dev.coolbot.bot.messages.MessageTemplate;
import dev.coolbot.bot.messages.MessageTemplatePayloads;
import dev.coolbot.bot.services.TicketService;
import dev.coolbot.bot.services.lifecycle.LifecycleService;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class TicketCategoryRealtimeCommands {
    private static final Gson gson = GsonUtils.getGson();
    private static final LifecycleService lifecycleService = new LifecycleService();

    private TicketCategoryRealtimeCommands() {}

    private static String getString(JsonObject payload, String key) {
        return RealtimeCommandSupport.getString(payload, key);
    }

    private static void sendError(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String code, String message) {
        RealtimeCommandSupport.sendError(connection, requestId, action, code, message, new JsonObject());
    }

    private static void sendSuccess(RealtimeSocketHub.ClientConnection connection, String requestId, String action, Object data) {
        RealtimeCommandSupport.sendSuccess(connection, requestId, action, data);
    }

    private static Object[] requireGuildAndManage(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String guildId) {
        if (connection == null || !connection.isAuthenticated()) {
            sendError(connection, requestId, action, "NOT_AUTHENTICATED", "Send auth first");
            return null;
        }
        if (guildId == null || guildId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId is required");
            return null;
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            sendError(connection, requestId, action, "NOT_FOUND", "Guild not found");
            return null;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            sendError(connection, requestId, action, "FORBIDDEN", "Not a member of this guild");
            return null;
        }
        if (!member.hasPermission(Permission.MANAGE_SERVER)) {
            sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to manage ticket categories");
            return null;
        }
        return new Object[]{guild, member};
    }

    private static void applyTemplateField(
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

    private static void applyCategoryBody(TicketCategory category, JsonObject body) {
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

    public static void handle(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        if (connection == null || !connection.isAuthenticated()) {
            sendError(connection, requestId, action, "NOT_AUTHENTICATED", "Send auth first");
            return;
        }
        if (payload == null) payload = new JsonObject();
        String guildId = getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);

        switch (action) {
            case "ticket_categories.list" -> handleList(connection, requestId, action, guildId);
            case "ticket_categories.get" -> handleGet(connection, requestId, action, guildId, getString(payload, RealtimeEventSchema.PayloadKey.CATEGORY_ID));
            case "ticket_categories.create" -> handleCreate(connection, requestId, action, guildId, payload);
            case "ticket_categories.update" -> handleUpdate(connection, requestId, action, guildId, getString(payload, RealtimeEventSchema.PayloadKey.CATEGORY_ID), payload);
            case "ticket_categories.delete" -> handleDelete(connection, requestId, action, guildId, getString(payload, RealtimeEventSchema.PayloadKey.CATEGORY_ID));
            case "ticket_categories.send_panel" -> handleSendPanel(connection, requestId, action, guildId, getString(payload, RealtimeEventSchema.PayloadKey.CATEGORY_ID), getString(payload, "channelId"));
            default -> sendError(connection, requestId, action, "UNKNOWN_ACTION", "Unknown action: " + action);
        }
    }

    private static void handleList(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String guildId) {
        Object[] auth = requireGuildAndManage(connection, requestId, action, guildId);
        if (auth == null) return;
        List<TicketCategory> categories = TicketCategoryUtils.findByGuildId(guildId);
        JsonObject wrapper = new JsonObject();
        wrapper.add("items", JsonParser.parseString(gson.toJson(categories)).getAsJsonArray());
        RealtimeSocketHub.sendResponse(connection, requestId, action, true, wrapper, null);
    }

    private static void handleGet(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String guildId, String categoryId) {
        Object[] auth = requireGuildAndManage(connection, requestId, action, guildId);
        if (auth == null) return;
        if (categoryId == null || categoryId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "categoryId is required");
            return;
        }
        Optional<TicketCategory> opt = TicketCategoryUtils.findById(categoryId);
        if (opt.isEmpty()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Ticket category not found");
            return;
        }
        TicketCategory category = opt.get();
        if (!guildId.equals(category.getGuildId())) {
            sendError(connection, requestId, action, "NOT_FOUND", "Ticket category not found for this guild");
            return;
        }
        sendSuccess(connection, requestId, action, category);
    }

    private static void handleCreate(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String guildId, JsonObject body) {
        Object[] auth = requireGuildAndManage(connection, requestId, action, guildId);
        if (auth == null) return;
        Guild guild = (Guild) auth[0];
        if (!body.has("name")) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "Missing name");
            return;
        }
        try {
            String name = body.get("name").getAsString();
            String slug = body.has("slug") ? body.get("slug").getAsString() : TicketService.sanitizeChannelNameSegment(name, 30);
            if (slug == null || slug.isBlank()) slug = "ticket";
            else slug = TicketService.sanitizeChannelNameSegment(slug, 30);
            TicketCategory category = new TicketCategory(guildId, name, slug);
            applyCategoryBody(category, body);
            TicketService.validateCategoryConfiguration(guild, category);
            TicketCategoryUtils.save(category);
            RealtimeEvents.publishTicketCategoryUpdated(guildId, category.getSnowflakeID(), "created", connection.getUserId(), category);
            sendSuccess(connection, requestId, action, category);
        } catch (IllegalArgumentException e) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", e.getMessage());
        } catch (Exception e) {
            Log.logStackTrace(e);
            sendError(connection, requestId, action, "INTERNAL_ERROR", "Failed to create category");
        }
    }

    private static void handleUpdate(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String guildId, String categoryId, JsonObject body) {
        Object[] auth = requireGuildAndManage(connection, requestId, action, guildId);
        if (auth == null) return;
        if (categoryId == null || categoryId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "categoryId is required");
            return;
        }
        Optional<TicketCategory> opt = TicketCategoryUtils.findById(categoryId);
        if (opt.isEmpty()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Ticket category not found");
            return;
        }
        TicketCategory category = opt.get();
        if (!guildId.equals(category.getGuildId())) {
            sendError(connection, requestId, action, "NOT_FOUND", "Ticket category not found for this guild");
            return;
        }
        try {
            applyCategoryBody(category, body);
            TicketService.validateCategoryConfiguration((Guild) auth[0], category);
            TicketCategoryUtils.save(category);
            RealtimeEvents.publishTicketCategoryUpdated(guildId, categoryId, "updated", connection.getUserId(), category);
            sendSuccess(connection, requestId, action, category);
        } catch (IllegalArgumentException e) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", e.getMessage());
        } catch (Exception e) {
            Log.logStackTrace(e);
            sendError(connection, requestId, action, "INTERNAL_ERROR", "Failed to update category");
        }
    }

    private static void handleDelete(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String guildId, String categoryId) {
        Object[] auth = requireGuildAndManage(connection, requestId, action, guildId);
        if (auth == null) return;
        if (categoryId == null || categoryId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "categoryId is required");
            return;
        }
        Optional<TicketCategory> opt = TicketCategoryUtils.findById(categoryId);
        if (opt.isEmpty()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Ticket category not found");
            return;
        }
        TicketCategory category = opt.get();
        if (!guildId.equals(category.getGuildId())) {
            sendError(connection, requestId, action, "NOT_FOUND", "Ticket category not found for this guild");
            return;
        }
        if (lifecycleService.isProtectedApplicationCategory(guildId, categoryId)) {
            sendError(connection, requestId, action, "CONFLICT", "Cannot delete the active lifecycle applications category while applications are enabled");
            return;
        }
        if (TicketsUtils.hasAnyByCategoryId(categoryId)) {
            sendError(connection, requestId, action, "CONFLICT", "Cannot delete a ticket category that still has tickets referencing it");
            return;
        }
        TicketCategoryUtils.delete(categoryId);
        RealtimeEvents.publishTicketCategoryUpdated(guildId, categoryId, "deleted", connection.getUserId());
        sendSuccess(connection, requestId, action, Map.of("deleted", true));
    }

    private static void handleSendPanel(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String guildId, String categoryId, String channelId) {
        Object[] auth = requireGuildAndManage(connection, requestId, action, guildId);
        if (auth == null) return;
        Guild guild = (Guild) auth[0];
        if (categoryId == null || categoryId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "categoryId is required");
            return;
        }
        if (channelId == null || channelId.isBlank()) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "channelId is required");
            return;
        }
        Optional<TicketCategory> opt = TicketCategoryUtils.findById(categoryId);
        if (opt.isEmpty()) {
            sendError(connection, requestId, action, "NOT_FOUND", "Ticket category not found");
            return;
        }
        TicketCategory category = opt.get();
        if (!guildId.equals(category.getGuildId())) {
            sendError(connection, requestId, action, "NOT_FOUND", "Ticket category not found for this guild");
            return;
        }
        TextChannel channel = guild.getTextChannelById(channelId);
        if (channel == null) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", "Channel not found");
            return;
        }
        try {
            TicketService.PanelSyncResult result = TicketService.syncCategoryPanel(guild, category, channel);
            RealtimeEvents.publishTicketCategoryUpdated(guildId, categoryId, "updated", connection.getUserId(), category);
            sendSuccess(connection, requestId, action, Map.of(
                    "sent", true,
                    "channelId", channelId,
                    "messageId", result.messageId,
                    "mode", result.mode
            ));
        } catch (IllegalArgumentException e) {
            sendError(connection, requestId, action, "VALIDATION_ERROR", e.getMessage());
        } catch (Exception e) {
            Log.logStackTrace(e);
            sendError(connection, requestId, action, "INTERNAL_ERROR", "Failed to send panel");
        }
    }
}
