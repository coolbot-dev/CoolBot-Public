package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.services.TicketService;
import dev.coolbot.bot.services.lifecycle.LifecycleConfig;
import dev.coolbot.bot.services.lifecycle.LifecycleService;
import net.dv8tion.jda.api.entities.Member;

public class LifecycleApplicationApproveButton implements IButtonInteraction {
    private final LifecycleService lifecycleService = new LifecycleService();

    @Override
    public void handle(ButtonInteractionContext ctx) {
        String[] parts = ctx.getId().split(":", 2);
        if (parts.length < 2 || parts[1] == null || parts[1].isBlank()) {
            ctx.respond("This application action is no longer valid.");
            return;
        }

        Ticket ticket = TicketsUtils.findTicketByIdOptional(parts[1]).orElse(null);
        if (ticket == null) {
            ctx.respond("This application ticket no longer exists.");
            return;
        }
        if (ctx.getGuild() == null || !TicketService.canManageTicket(ctx.getMember(), ticket, ctx.getGuild())) {
            ctx.respond("You do not have permission to review this application.");
            return;
        }
        if (!lifecycleService.isApplicationTicket(ctx.getGuild(), ticket)) {
            ctx.respond("This ticket is not a lifecycle application.");
            return;
        }
        if (ticket.getStatus() == Ticket.TicketStatus.CLOSED) {
            ctx.respond("This ticket is already closed.");
            return;
        }

        Member target = ctx.getGuild().getMemberById(ticket.getInitatiorID());
        if (target == null) {
            ctx.respond("The applicant is no longer in the server.");
            return;
        }

        if (!lifecycleService.canDecideLifecycleApplicationTicket(ctx.getGuild(), target, ticket, "approve")) {
            ctx.respond("This application cannot be approved right now.");
            return;
        }

        LifecycleConfig config = lifecycleService.getConfig(ctx.getGuild());
        try {
            lifecycleService.applyManualAction(
                    ctx.getGuild(),
                    target,
                    "approve",
                    ctx.getAuthorId(),
                    "Application approved from ticket controls",
                    config.isAutoCloseOnApproveForCategory(ticket.getCategoryId()),
                    "Application approved",
                    ticket.getCategoryId()
            );
        } catch (IllegalArgumentException e) {
            ctx.respond(e.getMessage() != null && !e.getMessage().isBlank() ? e.getMessage() : "Could not approve this application.");
            return;
        }
        ctx.respond("Application approved.");
    }

    @Override
    public String getName() {
        return "lifecycle_application_approve";
    }
}
