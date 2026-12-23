package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.services.DefaultFeatureLimits;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.db.objects.TicketCategory;
import dev.coolbot.bot.services.TicketQuerySupport;
import dev.coolbot.bot.services.TicketService;
import dev.coolbot.bot.services.lifecycle.LifecycleConfig;
import dev.coolbot.bot.services.lifecycle.LifecycleService;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class TicketController {
    private static final String URL_SLUG = "/api/v2";

    private static final Gson gson = GsonUtils.getGson();
    private final LifecycleService lifecycleService = new LifecycleService();

    public TicketController() {
        Spark.get(path("/guilds/:guildid/tickets"), this::handleList);
        Spark.get(path("/guilds/:guildid/tickets/context"), this::handleContext);
        Spark.get(path("/guilds/:guildid/tickets/:ticketid"), this::handleGet);
        Spark.post(path("/guilds/:guildid/tickets/:ticketid/take"), this::handleTake);
        Spark.post(path("/guilds/:guildid/tickets/:ticketid/transfer"), this::handleTransfer);
        Spark.post(path("/guilds/:guildid/tickets/:ticketid/involve"), this::handleInvolve);
        Spark.post(path("/guilds/:guildid/tickets/:ticketid/remove-user"), this::handleRemoveUser);
        Spark.post(path("/guilds/:guildid/tickets/:ticketid/close"), this::handleClose);
        Spark.post(path("/guilds/:guildid/tickets/:ticketid/approve-application"), this::handleApproveApplication);
        Spark.post(path("/guilds/:guildid/tickets/:ticketid/reject-application"), this::handleRejectApplication);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    private String pathBase() {
        return path("/guilds/:guildid/tickets");
    }

    private String extractUserId(Request req) {
        String discordUserId = JwtUtils.extractDiscordUserId(req);
        if (discordUserId != null) {
            return discordUserId;
        }
        String dashboardUserId = JwtUtils.extractUserId(req);
        if (dashboardUserId == null) {
            return null;
        }
        String converted = ParamValidator.convertUserID(dashboardUserId);
        return "invalid".equalsIgnoreCase(converted) ? null : converted;
    }

    private Object[] requireGuildAndView(Request req, Response res, String guildId, String route) {
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            res.status(400);
            return new Object[]{ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", route, req)};
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            res.status(404);
            return new Object[]{ApiResponse.error("NOT_FOUND", "Guild not found", "guildid", route, req)};
        }

        String userId = extractUserId(req);
        if (userId == null) {
            res.status(401);
            return new Object[]{ApiResponse.error("UNAUTHORIZED", "User not identified", null, route, req)};
        }
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(userId, "User ID");
        if (!userCheck.isOk()) {
            res.status(401);
            return new Object[]{ApiResponse.error("UNAUTHORIZED", "User could not be resolved to a Discord account", null, route, req)};
        }

        Member member = guild.getMemberById(userId);
        if (member == null) {
            res.status(403);
            return new Object[]{ApiResponse.error("FORBIDDEN", "Not a member of this guild", null, route, req)};
        }

        boolean canView = TicketService.canViewTickets(member, guild);
        if (!canView) {
            res.status(403);
            return new Object[]{ApiResponse.error("FORBIDDEN", "Insufficient permissions to view tickets", null, route, req)};
        }

        return new Object[]{guild, member, userId};
    }

    private Optional<Ticket> findTicketInGuild(String guildId, String ticketId) {
        return TicketQuerySupport.findTicketInGuild(guildId, ticketId);
    }

    private Object handleList(Request req, Response res) {
        String guildId = req.params(":guildid");
        try {
            Object[] auth = requireGuildAndView(req, res, guildId, pathBase());
            if (auth.length == 1) {
                return auth[0];
            }

            Guild guild = (Guild) auth[0];
            List<Ticket> active = TicketsUtils.findActiveByGuildId(guildId);
            List<Ticket> activeWithChannel = TicketQuerySupport.filterActiveWithExistingChannels(guild, active);

            long closedAfter = TicketQuerySupport.getArchiveCutoffMillis(guildId, System.currentTimeMillis());
            List<Ticket> archived = TicketsUtils.findArchivedByGuildId(guildId, closedAfter);

            Map<String, Object> payload = new HashMap<>();
            payload.put("active", mapTicketsForList(activeWithChannel));
            payload.put("archived", mapTicketsForList(archived));
            payload.put("archiveRetentionDays", DefaultFeatureLimits.TICKET_ARCHIVE_RETENTION_DAYS);
            return ApiResponse.success(payload, pathBase(), req);
        } catch (Exception error) {
            Log.error("API v2 - List tickets failed for guild " + guildId + ": " + error.getMessage(), error);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to load tickets: " + error.getMessage(), null, pathBase(), req);
        }
    }

    private List<Map<String, Object>> mapTicketsForList(List<Ticket> tickets) {
        List<Map<String, Object>> mapped = new ArrayList<>();
        if (tickets == null) {
            return mapped;
        }
        for (Ticket ticket : tickets) {
            if (ticket == null) {
                continue;
            }
            try {
                mapped.add(TicketService.toTicketMap(ticket));
            } catch (Exception error) {
                Log.error("API v2 - Failed to serialize ticket " + ticket.getSnowflakeID() + " for tickets list", error);
            }
        }
        return mapped;
    }

    private Object handleContext(Request req, Response res) {
        String guildId = req.params(":guildid");
        Object[] auth = requireGuildAndView(req, res, guildId, path("/guilds/:guildid/tickets/context"));
        if (auth.length == 1) {
            return auth[0];
        }

        Guild guild = (Guild) auth[0];
        String userId = (String) auth[2];
        List<APIMember> managers = new ArrayList<>();
        for (Member guildMember : guild.getMembers()) {
            if (TicketService.canViewTickets(guildMember, guild)) {
                managers.add(new APIMember(guildMember, true));
            }
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("discordId", userId);
        payload.put("managers", managers);
        return ApiResponse.success(payload, path("/guilds/:guildid/tickets/context"), req);
    }

    private Object handleGet(Request req, Response res) {
        String guildId = req.params(":guildid");
        String ticketId = req.params(":ticketid");
        Object[] auth = requireGuildAndView(req, res, guildId, path("/guilds/:guildid/tickets/:ticketid"));
        if (auth.length == 1) {
            return auth[0];
        }

        Optional<Ticket> opt = findTicketInGuild(guildId, ticketId);
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket not found", "ticketid", path("/guilds/:guildid/tickets/:ticketid"), req);
        }

        return ApiResponse.success(TicketService.toTicketMap(opt.get(), true), path("/guilds/:guildid/tickets/:ticketid"), req);
    }

    private Object handleTake(Request req, Response res) {
        String guildId = req.params(":guildid");
        String ticketId = req.params(":ticketid");
        Object[] auth = requireGuildAndView(req, res, guildId, path("/guilds/:guildid/tickets/:ticketid/take"));
        if (auth.length == 1) {
            return auth[0];
        }

        Guild guild = (Guild) auth[0];
        Member member = (Member) auth[1];
        Optional<Ticket> opt = findTicketInGuild(guildId, ticketId);
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket not found", "ticketid", path("/guilds/:guildid/tickets/:ticketid/take"), req);
        }

        Ticket ticket = opt.get();
        if (!TicketService.canManageTicket(member, ticket, guild)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You cannot manage this ticket category", null, path("/guilds/:guildid/tickets/:ticketid/take"), req);
        }

        TextChannel channel = guild.getTextChannelById(ticket.getSnowflakeID());
        if (channel == null) {
            TicketService.markClosedWhenChannelDeleted(ticket);
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket channel no longer exists", "ticketid", path("/guilds/:guildid/tickets/:ticketid/take"), req);
        }

        TicketCategory category = TicketService.requireCategory(ticket);
        TicketService.setHandler(ticket, channel, member, category);
        channel.getManager().putMemberPermissionOverride(Long.parseLong(ticket.getInitatiorID()),
                List.of(Permission.MESSAGE_SEND, Permission.MESSAGE_HISTORY, Permission.MESSAGE_ADD_REACTION,
                        Permission.MESSAGE_ATTACH_FILES, Permission.MESSAGE_EMBED_LINKS, Permission.VIEW_CHANNEL),
                List.of()).queue();
        return ApiResponse.success(TicketService.toTicketMap(ticket, true), path("/guilds/:guildid/tickets/:ticketid/take"), req);
    }

    private Object handleTransfer(Request req, Response res) {
        String guildId = req.params(":guildid");
        String ticketId = req.params(":ticketid");
        Object[] auth = requireGuildAndView(req, res, guildId, path("/guilds/:guildid/tickets/:ticketid/transfer"));
        if (auth.length == 1) {
            return auth[0];
        }

        Guild guild = (Guild) auth[0];
        Member member = (Member) auth[1];
        JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
        if (body == null || !body.has("userId")) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "userId is required", "userId", path("/guilds/:guildid/tickets/:ticketid/transfer"), req);
        }

        Optional<Ticket> opt = findTicketInGuild(guildId, ticketId);
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket not found", "ticketid", path("/guilds/:guildid/tickets/:ticketid/transfer"), req);
        }

        Ticket ticket = opt.get();
        if (!TicketService.canManageTicket(member, ticket, guild)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You cannot manage this ticket category", null, path("/guilds/:guildid/tickets/:ticketid/transfer"), req);
        }

        Member targetMember = guild.getMemberById(body.get("userId").getAsString());
        if (targetMember == null) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Target user not found", "userId", path("/guilds/:guildid/tickets/:ticketid/transfer"), req);
        }
        if (!TicketService.canManageTicket(targetMember, ticket, guild)) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Target user cannot manage this ticket category", "userId", path("/guilds/:guildid/tickets/:ticketid/transfer"), req);
        }

        TextChannel channel = guild.getTextChannelById(ticket.getSnowflakeID());
        if (channel == null) {
            TicketService.markClosedWhenChannelDeleted(ticket);
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket channel no longer exists", "ticketid", path("/guilds/:guildid/tickets/:ticketid/transfer"), req);
        }

        TicketCategory category = TicketService.requireCategory(ticket);
        TicketService.setHandler(ticket, channel, targetMember, category);
        return ApiResponse.success(TicketService.toTicketMap(ticket, true), path("/guilds/:guildid/tickets/:ticketid/transfer"), req);
    }

    private Object handleInvolve(Request req, Response res) {
        String guildId = req.params(":guildid");
        String ticketId = req.params(":ticketid");
        Object[] auth = requireGuildAndView(req, res, guildId, path("/guilds/:guildid/tickets/:ticketid/involve"));
        if (auth.length == 1) {
            return auth[0];
        }

        Guild guild = (Guild) auth[0];
        Member member = (Member) auth[1];
        String actorUserId = (String) auth[2];
        JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
        if (body == null || !body.has("userId")) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "userId is required", "userId", path("/guilds/:guildid/tickets/:ticketid/involve"), req);
        }

        Optional<Ticket> opt = findTicketInGuild(guildId, ticketId);
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket not found", "ticketid", path("/guilds/:guildid/tickets/:ticketid/involve"), req);
        }

        Ticket ticket = opt.get();
        if (!TicketService.canManageTicket(member, ticket, guild)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You cannot manage this ticket category", null, path("/guilds/:guildid/tickets/:ticketid/involve"), req);
        }

        Member targetMember = guild.getMemberById(body.get("userId").getAsString());
        if (targetMember == null) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Target user not found", "userId", path("/guilds/:guildid/tickets/:ticketid/involve"), req);
        }

        TextChannel channel = guild.getTextChannelById(ticket.getSnowflakeID());
        if (channel == null) {
            TicketService.markClosedWhenChannelDeleted(ticket);
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket channel no longer exists", "ticketid", path("/guilds/:guildid/tickets/:ticketid/involve"), req);
        }

        channel.getManager().putMemberPermissionOverride(targetMember.getIdLong(),
                List.of(Permission.MESSAGE_SEND, Permission.MESSAGE_HISTORY, Permission.MESSAGE_ADD_REACTION,
                        Permission.MESSAGE_ATTACH_FILES, Permission.MESSAGE_EMBED_LINKS, Permission.VIEW_CHANNEL),
                List.of()).queue();
        Ticket beforeTicket = cloneTicket(ticket);
        ticket.addUser(targetMember.getId(), targetMember.getEffectiveName());
        ticket.touchActivity(actorUserId, Ticket.TicketActivitySide.STAFF);
        ticket.updateSelf();
        TicketService.publishTicketUpdated(ticket, "users_updated", actorUserId, false, beforeTicket);
        return ApiResponse.success(TicketService.toTicketMap(ticket, true), path("/guilds/:guildid/tickets/:ticketid/involve"), req);
    }

    private Object handleRemoveUser(Request req, Response res) {
        String guildId = req.params(":guildid");
        String ticketId = req.params(":ticketid");
        Object[] auth = requireGuildAndView(req, res, guildId, path("/guilds/:guildid/tickets/:ticketid/remove-user"));
        if (auth.length == 1) {
            return auth[0];
        }

        Guild guild = (Guild) auth[0];
        Member member = (Member) auth[1];
        String actorUserId = (String) auth[2];
        JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
        if (body == null || !body.has("userId")) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "userId is required", "userId", path("/guilds/:guildid/tickets/:ticketid/remove-user"), req);
        }

        Optional<Ticket> opt = findTicketInGuild(guildId, ticketId);
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket not found", "ticketid", path("/guilds/:guildid/tickets/:ticketid/remove-user"), req);
        }

        Ticket ticket = opt.get();
        if (!TicketService.canManageTicket(member, ticket, guild)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You cannot manage this ticket category", null, path("/guilds/:guildid/tickets/:ticketid/remove-user"), req);
        }

        String targetUserId = body.get("userId").getAsString();
        if (targetUserId.equals(ticket.getInitatiorID())) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "You cannot remove the ticket requester", "userId", path("/guilds/:guildid/tickets/:ticketid/remove-user"), req);
        }

        TextChannel channel = guild.getTextChannelById(ticket.getSnowflakeID());
        if (channel == null) {
            TicketService.markClosedWhenChannelDeleted(ticket);
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket channel no longer exists", "ticketid", path("/guilds/:guildid/tickets/:ticketid/remove-user"), req);
        }

        channel.getManager().putMemberPermissionOverride(Long.parseLong(targetUserId), List.of(),
                List.of(Permission.MESSAGE_SEND, Permission.MESSAGE_HISTORY, Permission.MESSAGE_ADD_REACTION,
                        Permission.MESSAGE_ATTACH_FILES, Permission.MESSAGE_EMBED_LINKS, Permission.VIEW_CHANNEL)).queue();
        Ticket beforeTicket = cloneTicket(ticket);
        ticket.removeUser(targetUserId);
        ticket.touchActivity(actorUserId, Ticket.TicketActivitySide.STAFF);
        ticket.updateSelf();
        TicketService.publishTicketUpdated(ticket, "users_updated", actorUserId, false, beforeTicket);
        return ApiResponse.success(TicketService.toTicketMap(ticket, true), path("/guilds/:guildid/tickets/:ticketid/remove-user"), req);
    }

    private Object handleClose(Request req, Response res) {
        String guildId = req.params(":guildid");
        String ticketId = req.params(":ticketid");
        Object[] auth = requireGuildAndView(req, res, guildId, path("/guilds/:guildid/tickets/:ticketid/close"));
        if (auth.length == 1) {
            return auth[0];
        }

        Guild guild = (Guild) auth[0];
        Member member = (Member) auth[1];
        String actorUserId = (String) auth[2];
        JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
        if (body == null || !body.has("reason")) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "reason is required", "reason", path("/guilds/:guildid/tickets/:ticketid/close"), req);
        }

        Optional<Ticket> opt = findTicketInGuild(guildId, ticketId);
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket not found", "ticketid", path("/guilds/:guildid/tickets/:ticketid/close"), req);
        }

        Ticket ticket = opt.get();
        if (!TicketService.canManageTicket(member, ticket, guild)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You cannot manage this ticket category", null, path("/guilds/:guildid/tickets/:ticketid/close"), req);
        }
        if (lifecycleService.isApplicationTicket(guild, ticket)) {
            res.status(409);
            return ApiResponse.error("CONFLICT", "Application tickets must be approved or rejected instead of closed directly", "ticketid", path("/guilds/:guildid/tickets/:ticketid/close"), req);
        }
        if (ticket.getStatus() == Ticket.TicketStatus.CLOSED) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Ticket is already closed", "ticketid", path("/guilds/:guildid/tickets/:ticketid/close"), req);
        }

        String reason = body.get("reason").getAsString();
        String transcriptChannelId = TicketService.resolveTranscriptChannelId(ticket, guild);

        net.dv8tion.jda.api.EmbedBuilder embed = EmbedUtils.getBuilder();
        embed.setAuthor(member != null ? member.getEffectiveName() : "Staff", null, member != null && member.getUser() != null ? member.getUser().getAvatarUrl() : null);
        embed.setTitle("Ticket Closed!");
        embed.setDescription(String.format("Your ticket in %s has been closed.\nReason: %s", guild.getName(), reason));
        TicketService.close(ticket, guild, transcriptChannelId, reason, embed, actorUserId, Ticket.TicketActivitySide.STAFF);
        return ApiResponse.success(TicketService.toTicketMap(ticket, true), path("/guilds/:guildid/tickets/:ticketid/close"), req);
    }

    private Object handleApproveApplication(Request req, Response res) {
        return handleApplicationDecision(req, res, "approve", path("/guilds/:guildid/tickets/:ticketid/approve-application"));
    }

    private Object handleRejectApplication(Request req, Response res) {
        return handleApplicationDecision(req, res, "reject", path("/guilds/:guildid/tickets/:ticketid/reject-application"));
    }

    private Object handleApplicationDecision(Request req, Response res, String action, String route) {
        String guildId = req.params(":guildid");
        String ticketId = req.params(":ticketid");
        Object[] auth = requireGuildAndView(req, res, guildId, route);
        if (auth.length == 1) {
            return auth[0];
        }

        Guild guild = (Guild) auth[0];
        Member member = (Member) auth[1];
        String actorUserId = (String) auth[2];
        JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
        String reason = body != null && body.has("reason") && !body.get("reason").isJsonNull()
                ? body.get("reason").getAsString()
                : null;

        Optional<Ticket> opt = findTicketInGuild(guildId, ticketId);
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Ticket not found", "ticketid", route, req);
        }

        Ticket ticket = opt.get();
        if (!TicketService.canManageTicket(member, ticket, guild)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You cannot manage this ticket category", null, route, req);
        }
        if (ticket.getStatus() == Ticket.TicketStatus.CLOSED) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Ticket is already closed", "ticketid", route, req);
        }
        if (!lifecycleService.isApplicationTicket(guild, ticket)) {
            res.status(409);
            return ApiResponse.error("CONFLICT", "This ticket is not a lifecycle application ticket", "ticketid", route, req);
        }

        Member target = guild.getMemberById(ticket.getInitatiorID());
        if (target == null) {
            res.status(409);
            return ApiResponse.error("CONFLICT", "Application requester is no longer in the guild", "ticketid", route, req);
        }

        if (!lifecycleService.canDecideLifecycleApplicationTicket(guild, target, ticket, action)) {
            res.status(409);
            return ApiResponse.error("CONFLICT", "This application cannot be decided right now (not a lifecycle application ticket, wrong requester, or ticket already closed).", "ticketid", route, req);
        }

        LifecycleConfig config = lifecycleService.getConfig(guild);
        String appCatId = ticket.getCategoryId();
        boolean closeLinkedTicket = "approve".equals(action)
                ? config.isAutoCloseOnApproveForCategory(appCatId)
                : config.isAutoCloseOnRejectForCategory(appCatId);
        String defaultReason = "approve".equals(action) ? "Application approved" : "Application rejected";
        try {
            lifecycleService.applyManualAction(
                    guild,
                    target,
                    action,
                    actorUserId,
                    reason != null && !reason.isBlank() ? reason : defaultReason,
                    closeLinkedTicket,
                    reason != null && !reason.isBlank() ? reason : defaultReason,
                    ticket.getCategoryId()
            );
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), "ticketid", route, req);
        }

        Ticket refreshed = findTicketInGuild(guildId, ticketId).orElse(ticket);
        return ApiResponse.success(TicketService.toTicketMap(refreshed, true), route, req);
    }

    private Ticket cloneTicket(Ticket ticket) {
        if (ticket == null) {
            return null;
        }
        return gson.fromJson(gson.toJson(ticket), Ticket.class);
    }
}






