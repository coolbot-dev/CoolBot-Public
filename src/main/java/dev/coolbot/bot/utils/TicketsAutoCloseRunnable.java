package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.services.TicketService;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

public class TicketsAutoCloseRunnable implements Runnable {
    private final TextChannel tc;
    private final String userId;
    private final String guildId;
    private final String categoryId;

    public TicketsAutoCloseRunnable(TextChannel channel, UserStorage userStorage) {
        this(channel, userStorage, channel.getGuild().getId(), null);
    }

    /** Use this when the ticket has a category (multi-category flow). */
    public TicketsAutoCloseRunnable(TextChannel channel, UserStorage userStorage, String guildId, String categoryId) {
        this.tc = channel;
        this.userId = userStorage.getSnowflakeID();
        this.guildId = guildId;
        this.categoryId = categoryId;
    }

    @Override
    public void run() {
        try {
            Ticket ticket = TicketsUtils.findTicketByID(tc.getId());
            if (ticket.getStatus().equals(Ticket.TicketStatus.WAITING_FIRST_RESPONSE)) {
                String reason = "Closed automatically due to no response in the first 5 minutes.";
                TicketService.markClosed(ticket, guildId, reason, Bot.jda.getSelfUser().getId(), Ticket.TicketActivitySide.SYSTEM, true);
                tc.delete().queue();
                ticket.getUsers().keySet().forEach(id -> Bot.jda.openPrivateChannelById(id).queue(channel ->
                        channel.sendMessage(String.format("Your ticket in %s has been closed due to no response in the first 5 minutes.", tc.getGuild().getName())).queue()));
                UsersUtils.getConfig(userId).getStorage().removeStartedTicket(guildId, categoryId).updateSelf();
            }
        } catch (Exception ignored) {
            // Ticket may already be deleted or not found
        }
    }
}
