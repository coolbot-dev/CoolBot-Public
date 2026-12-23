package dev.coolbot.bot.api.realtime;

import com.google.gson.JsonObject;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.services.TicketQuerySupport;
import dev.coolbot.bot.services.TicketService;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class TicketRealtimeCommands {

    private TicketRealtimeCommands() {}

    private static Object[] requireGuildAndView(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String guildId) {
        if (connection == null || !connection.isAuthenticated()) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "NOT_AUTHENTICATED", "Send auth first", new JsonObject());
            return null;
        }
        if (guildId == null || guildId.isBlank()) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "VALIDATION_ERROR", "guildId is required", new JsonObject());
            return null;
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "NOT_FOUND", "Guild not found", new JsonObject());
            return null;
        }
        Member member = guild.getMemberById(connection.getUserId());
        if (member == null) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "FORBIDDEN", "Not a member of this guild", new JsonObject());
            return null;
        }
        if (!TicketService.canViewTickets(member, guild)) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "FORBIDDEN", "Insufficient permissions to view tickets", new JsonObject());
            return null;
        }
        return new Object[]{guild, member};
    }

    public static void handle(RealtimeSocketHub.ClientConnection connection, String requestId, String action, JsonObject payload) {
        if (connection == null || !connection.isAuthenticated()) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "NOT_AUTHENTICATED", "Send auth first", new JsonObject());
            return;
        }
        if (payload == null) payload = new JsonObject();
        String guildId = RealtimeCommandSupport.getString(payload, RealtimeEventSchema.PayloadKey.GUILD_ID);

        if ("tickets.list".equals(action)) {
            handleList(connection, requestId, action, guildId);
            return;
        }
        if ("tickets.get".equals(action)) {
            String ticketId = RealtimeCommandSupport.getString(payload, "ticketId");
            handleGet(connection, requestId, action, guildId, ticketId);
            return;
        }

        RealtimeCommandSupport.sendError(connection, requestId, action, "UNKNOWN_ACTION", "Unknown action: " + action, new JsonObject());
    }

    private static void handleList(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String guildId) {
        Object[] auth = requireGuildAndView(connection, requestId, action, guildId);
        if (auth == null) return;
        Guild guild = (Guild) auth[0];

        List<Ticket> active = TicketsUtils.findActiveByGuildId(guildId);
        List<Ticket> activeWithChannel = TicketQuerySupport.filterActiveWithExistingChannels(guild, active);
        long closedAfter = TicketQuerySupport.getArchiveCutoffMillis(System.currentTimeMillis());
        List<Ticket> archived = TicketsUtils.findArchivedByGuildId(guildId, closedAfter);

        Map<String, Object> data = new HashMap<>();
        data.put("active", activeWithChannel.stream().map(TicketService::toTicketMap).toList());
        data.put("archived", archived.stream().map(TicketService::toTicketMap).toList());

        RealtimeCommandSupport.sendSuccess(connection, requestId, action, data);
    }

    private static void handleGet(RealtimeSocketHub.ClientConnection connection, String requestId, String action, String guildId, String ticketId) {
        Object[] auth = requireGuildAndView(connection, requestId, action, guildId);
        if (auth == null) return;
        if (ticketId == null || ticketId.isBlank()) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "VALIDATION_ERROR", "ticketId is required", new JsonObject());
            return;
        }
        Optional<Ticket> opt = TicketQuerySupport.findTicketInGuild(guildId, ticketId);
        if (opt.isEmpty()) {
            RealtimeCommandSupport.sendError(connection, requestId, action, "NOT_FOUND", "Ticket not found", new JsonObject());
            return;
        }
        Map<String, Object> data = TicketService.toTicketMap(opt.get(), true);
        RealtimeCommandSupport.sendSuccess(connection, requestId, action, data);
    }
}
