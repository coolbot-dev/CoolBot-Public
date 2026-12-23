package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.services.RosterVoteService;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

public class RosterVoteHubButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        Guild guild = ctx.getGuild();
        Member member = ctx.getMember();
        if (guild == null || member == null) {
            ctx.respond("This button only works in a server.", true);
            return;
        }

        String[] parts = ctx.getId().split(":", 3);
        if (parts.length < 2 || !guild.getId().equals(parts[1])) {
            ctx.respond("This vote board belongs to a different server.", true);
            return;
        }

        if (!RosterVoteService.isRosterVotingEnabled(guild)) {
            ctx.respond("Roster voting is not enabled in this server.", true);
            return;
        }

        if (!RosterVoteService.canView(member, guild)) {
            ctx.respond("You don't have permission to vote on rosters here.", true);
            return;
        }

        String selectedSlotId = parts.length > 2 && !parts[2].isBlank() ? parts[2] : null;
        ctx.getEvent()
            .getHook()
            .sendMessage("")
            .useComponentsV2()
            .setComponents(RosterVoteService.buildVoteHubContainer(guild, ctx.getAuthorId(), selectedSlotId, null))
            .setEphemeral(true)
            .queue();
    }

    @Override
    public String getName() {
        return "roster_vote_hub";
    }
}
