package dev.coolbot.bot.interactions.commands.guild;

import com.google.gson.Gson;
import dev.coolbot.bot.db.dbutils.TicketCategoryUtils;
import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.TicketService;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class TicketsRemoveCommand extends CommandBase {
    private static final Gson gson = GsonUtils.getGson();

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Guild guild = ctx.getGuild();
        TextChannel channel = ctx.getChannel().asTextChannel();
        String ticketID = channel.getId();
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
        if (user.getId().equals(ticket.getInitatiorID())) {
            ctx.respondE("You cannot remove the ticket requester from their own ticket.");
            return;
        }
        channel.getManager().putMemberPermissionOverride(user.getIdLong(), List.of(), List.of(Permission.MESSAGE_SEND, Permission.MESSAGE_HISTORY,
                Permission.MESSAGE_ADD_REACTION, Permission.MESSAGE_ATTACH_FILES, Permission.MESSAGE_EMBED_LINKS, Permission.VIEW_CHANNEL)).queue();
        Ticket beforeTicket = cloneTicket(ticket);
        ticket.removeUser(user.getId());
        ticket.touchActivity(ctx.getAuthorId(), Ticket.TicketActivitySide.STAFF);
        ticket.updateSelf();
        TicketService.publishTicketUpdated(ticket, "users_updated", ctx.getAuthorId(), false, beforeTicket);
        ctx.respond(String.format("%s was removed from this ticket", user.getAsMention()));
    }

    private Ticket cloneTicket(Ticket ticket) {
        if (ticket == null) {
            return null;
        }
        return gson.fromJson(gson.toJson(ticket), Ticket.class);
    }

    @Override
    public String getName() {
        return "tickets remove";
    }

    @Override
    public String getHelp() {
        return "Remove a user from a ticket\nUsage: /tickets remove";
    }

    @Override
    public String category() {
        return "Tickets";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.USER, "user", "The user to remove from the ticket", true));
    }

}
