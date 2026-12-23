package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.TicketCategory;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.db.dbutils.TicketCategoryUtils;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.services.TicketService;
import dev.coolbot.bot.services.lifecycle.LifecycleConfig;
import dev.coolbot.bot.services.lifecycle.LifecycleService;
import dev.coolbot.bot.utils.TicketsAutoCloseRunnable;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class TicketCreate implements IButtonInteraction {
    private final LifecycleService lifecycleService = new LifecycleService();

    @Override
    public void handle(ButtonInteractionContext ctx) {
        String componentId = ctx.getEvent().getComponentId();
        String[] parts = componentId.split(":", 3);
        if (parts.length < 3 || parts[2] == null || parts[2].isBlank()) {
            ctx.respond("This ticket panel uses a removed legacy format. Please ask an admin to sync the panel again from the dashboard.");
            return;
        }

        Guild guild = ctx.getGuild();
        if (!TicketService.isTicketsFeatureEnabled(guild)) {
            ctx.respond("Tickets are currently disabled in this server.");
            return;
        }
        UserStorage userStorage = ctx.getUserStorage();
        handleCategoryFlow(ctx, guild, userStorage, parts[2]);
    }

    private void handleCategoryFlow(ButtonInteractionContext ctx, Guild guild, UserStorage userStorage, String categoryId) {
        Optional<TicketCategory> categoryOpt = TicketCategoryUtils.findById(categoryId);
        if (categoryOpt.isEmpty()) {
            ctx.respond("This ticket category no longer exists. Please ask an admin to update the panel.");
            return;
        }
        TicketCategory category = categoryOpt.get();
        if (!guild.getId().equals(category.getGuildId())) {
            ctx.respond("This panel is not for this server.");
            return;
        }
        LifecycleConfig lifecycleConfig = lifecycleService.getConfig(guild);
        if (lifecycleConfig.isApplicationCategory(categoryId) && !lifecycleConfig.isApplicationPanelEnabledForCategory(categoryId)) {
            ctx.respond("Applications are not accepting panel submissions for this track right now. Use another intake path or contact staff.");
            return;
        }
        Optional<String> panelGate = lifecycleService.explainApplicationPanelGateBlocker(guild, ctx.getMember(), categoryId);
        if (panelGate.isPresent()) {
            ctx.respond(panelGate.get());
            return;
        }
        if (userStorage.hasStartedTicket(guild.getId(), categoryId)) {
            ctx.respond("You already have a waiting ticket open in this category!");
            return;
        }
        String discordCategoryId = category.getDiscordCategoryId();
        if (discordCategoryId == null || discordCategoryId.isBlank()) {
            ctx.respond("Ticket category is misconfigured: no Discord category set. Please update it in the dashboard.");
            return;
        }
        Category discordCategory = guild.getCategoryById(discordCategoryId);
        if (discordCategory == null) {
            ctx.respond("Ticket category is misconfigured: Discord category was deleted. Please update it in the dashboard.");
            return;
        }
        try {
            TicketService.CreatedTicketResult result = TicketService.createForCategory(
                    guild,
                    category,
                    new TicketService.TicketCreateRequest()
                            .setRequesterUserId(ctx.getAuthorId())
                            .setRequesterDisplayName(ctx.getMember().getEffectiveName())
            );
            ctx.respond("Ticket created! " + result.channel.getAsMention());
            Bot.scheduler.schedule(new TicketsAutoCloseRunnable(result.channel, userStorage, guild.getId(), categoryId), 5, TimeUnit.MINUTES);
        } catch (Exception e) {
            ctx.respond("Failed to create the ticket channel. Please try again or contact an admin.");
        }
    }

    @Override
    public String getName() {
        return "tickets_create_button";
    }
}
