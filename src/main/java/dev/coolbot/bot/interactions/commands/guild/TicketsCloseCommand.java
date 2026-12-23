package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.db.dbutils.TicketCategoryUtils;
import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.db.objects.TicketCategory;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.TicketService;
import dev.coolbot.bot.services.lifecycle.LifecycleService;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class TicketsCloseCommand extends CommandBase {
    private final LifecycleService lifecycleService = new LifecycleService();

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Guild guild = ctx.getGuild();
        String ticketID = ctx.getChannel().getId();
        Ticket ticket;
        try {
            ticket = TicketsUtils.findTicketByID(ticketID);
        } catch (Exception e) {
            ctx.respondEmbed(EmbedUtils.error(e), true);
            return;
        }
        if (ticket.getCategoryId() != null && !ticket.getCategoryId().isBlank() && TicketCategoryUtils.findById(ticket.getCategoryId()).isEmpty()) {
            ctx.respondE("This ticket's category is no longer configured. Please ask an admin to re-add it or close the ticket manually.");
            return;
        }
        if (!TicketService.canManageTicket(ctx.getMember(), ticket, guild)) {
            ctx.respondE("You do not have the manager role for this ticket category.");
            return;
        }
        if (lifecycleService.isApplicationTicket(guild, ticket)) {
            ctx.respondE("Application tickets must be approved or rejected instead of closed directly.");
            return;
        }
        if (ticket.getStatus().equals(Ticket.TicketStatus.CLOSED)) {
            ctx.respondE("Ticket is already closed");
            return;
        }
        String reason = ctx.getOptions("reason").getAsString();
        String transcriptChannelId = TicketService.resolveTranscriptChannelId(ticket, guild);

        net.dv8tion.jda.api.EmbedBuilder embed = EmbedUtils.getBuilder();
        embed.setAuthor(ctx.getAuthor().getName(), null, ctx.getAuthor().getAvatarUrl());
        embed.setTitle("Ticket Closed!");
        embed.setDescription(String.format("Your ticket in %s has been closed.\nReason: %s", ctx.getGuild().getName(), reason));
        TicketService.close(ticket, guild, transcriptChannelId, reason, embed, ctx.getAuthorId(), Ticket.TicketActivitySide.STAFF);
        ctx.respond("This ticket is now closed, the channel will be deleted in 10 seconds");
    }

    @Override
    public String getName() {
        return "tickets close";
    }

    @Override
    public String getHelp() {
        return "Closes a ticket\nUsage: /tickets close";
    }

    @Override
    public String category() {
        return "Tickets";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "reason", "The reason for closing the ticket", true));
    }
}
