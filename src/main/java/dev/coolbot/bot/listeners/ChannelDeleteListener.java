package dev.coolbot.bot.listeners;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.db.objects.VCTimelineChannel;
import dev.coolbot.bot.services.TicketService;
import net.dv8tion.jda.api.events.channel.ChannelDeleteEvent;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

public class ChannelDeleteListener extends CBGenericListener{

    @Override
    public void onChannelDelete(@NotNull ChannelDeleteEvent event) {
        String channelId = event.getChannel().getId();

        Optional<VCTimelineChannel> timelineByID = DBUtils.findTimelineByID(channelId);
        timelineByID.ifPresent(vcTimelineChannel -> vcTimelineChannel.setDeleted().updateSelf());

        Optional<Ticket> ticketOpt = TicketsUtils.findTicketByIdOptional(channelId);
        ticketOpt.ifPresent(TicketService::markClosedWhenChannelDeleted);
    }
}
