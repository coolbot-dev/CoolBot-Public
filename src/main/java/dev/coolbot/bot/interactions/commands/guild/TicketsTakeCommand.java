package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.db.dbutils.TicketCategoryUtils;
import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.db.objects.TicketCategory;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.TicketService;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.List;

public class TicketsTakeCommand extends CommandBase {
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
        TextChannel channel = ctx.getChannel().asTextChannel();
        TicketCategory category = TicketService.requireCategory(ticket);
        TicketService.setHandler(ticket, channel, ctx.getMember(), category);
        ctx.respond(String.format("%s has taken this ticket!", ctx.getMember().getAsMention()));
        channel.getManager().putMemberPermissionOverride(Long.parseLong(ticket.getInitatiorID()), List.of(Permission.MESSAGE_SEND, Permission.MESSAGE_HISTORY,
                Permission.MESSAGE_ADD_REACTION, Permission.MESSAGE_ATTACH_FILES, Permission.MESSAGE_EMBED_LINKS, Permission.VIEW_CHANNEL), List.of()).queue();
    }

    @Override
    public String getName() {
        return "tickets take";
    }

    @Override
    public String getHelp() {
        return "Takes a ticket\nUsage: /tickets take";
    }

    @Override
    public String category() {
        return "Tickets";
    }

}
