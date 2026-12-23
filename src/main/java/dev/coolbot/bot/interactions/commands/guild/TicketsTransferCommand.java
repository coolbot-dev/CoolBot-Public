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
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class TicketsTransferCommand extends CommandBase {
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
        User user = ctx.getOptions("user").getAsUser();
        Member targetMember = guild.getMemberById(user.getId());
        if (targetMember == null) {
            ctx.respondE("Could not find that user in this server.");
            return;
        }
        if (!TicketService.canManageTicket(targetMember, ticket, guild)) {
            ctx.respondE("That user cannot manage tickets for this category.");
            return;
        }
        TextChannel channel = ctx.getChannel().asTextChannel();
        TicketCategory category = TicketService.requireCategory(ticket);
        TicketService.setHandler(ticket, channel, targetMember, category);
        ctx.respond(String.format("This ticket has been transferred to %s", user.getAsMention()));
    }

    @Override
    public String getName() {
        return "tickets transfer";
    }

    @Override
    public String getHelp() {
        return "Transfers a ticket\nUsage: /tickets transfer";
    }

    @Override
    public String category() {
        return "Tickets";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.USER, "user", "The user to transfer the ticket to", true));
    }
}
