package dev.coolbot.bot.services;

import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.objects.Ticket;
import net.dv8tion.jda.api.entities.Guild;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class TicketQuerySupport {
    public static final long ARCHIVE_DAYS_MS = 90L * 24 * 60 * 60 * 1000;

    private TicketQuerySupport() {}

    public static long getArchiveCutoffMillis(long nowMillis) {
        return nowMillis - ARCHIVE_DAYS_MS;
    }

    public static long getArchiveCutoffMillis(String guildId, long nowMillis) {
        int days = DefaultFeatureLimits.TICKET_ARCHIVE_RETENTION_DAYS;
        if (DefaultFeatureLimits.isUnlimitedInt(days)) {
            return 0L;
        }
        return nowMillis - (days * 24L * 60L * 60L * 1000L);
    }

    public static boolean belongsToGuild(Ticket ticket, String guildId) {
        if (ticket == null || guildId == null || guildId.isBlank()) {
            return false;
        }
        return ticket.getGuildId() == null || guildId.equals(ticket.getGuildId());
    }

    public static Optional<Ticket> findTicketInGuild(String guildId, String ticketId) {
        Optional<Ticket> opt = TicketsUtils.findTicketByIdOptional(ticketId);
        if (opt.isEmpty()) {
            return Optional.empty();
        }
        return belongsToGuild(opt.get(), guildId) ? opt : Optional.empty();
    }

    public static List<Ticket> filterActiveWithExistingChannels(Guild guild, List<Ticket> tickets) {
        List<Ticket> activeWithChannel = new ArrayList<>();
        if (guild == null || tickets == null) {
            return activeWithChannel;
        }
        for (Ticket ticket : tickets) {
            if (ticket == null) {
                continue;
            }
            if (guild.getTextChannelById(ticket.getSnowflakeID()) == null) {
                TicketService.markClosedWhenChannelDeleted(ticket);
            } else {
                activeWithChannel.add(ticket);
            }
        }
        return activeWithChannel;
    }
}
