package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.api.realtime.RealtimeEventSchema;
import dev.coolbot.bot.db.objects.RosterVoteSlot;
import dev.coolbot.bot.interactions.other.handler.ISSMInteraction;
import dev.coolbot.bot.interactions.other.handler.SSMInteractionContext;
import dev.coolbot.bot.services.RosterVoteService;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

import java.util.Optional;

public class RosterVoteSlotSelect implements ISSMInteraction {

    @Override
    public void handle(SSMInteractionContext ctx) {
        Guild guild = ctx.getGuild();
        Member member = ctx.getMember();
        if (guild == null || member == null) {
            ctx.respond("This menu only works in a server.", true);
            return;
        }

        String[] parts = ctx.getId().split(":", 3);
        if (parts.length < 2 || !guild.getId().equals(parts[1])) {
            ctx.respond("This vote menu belongs to a different server.", true);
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

        String slotId = ctx.getEvent().getValues().isEmpty() ? null : ctx.getEvent().getValues().getFirst();
        if (slotId == null || slotId.isBlank()) {
            ctx.getMessage()
                .editMessage("")
                .useComponentsV2()
                .setComponents(RosterVoteService.buildVoteHubContainer(guild, ctx.getAuthorId(), null, null))
                .queue();
            return;
        }

        Optional<RosterVoteSlot> slotOpt = RosterVoteService.getSlot(guild, slotId, RealtimeEventSchema.Source.DISCORD);
        boolean isOpen = slotOpt.isPresent()
            && RosterVoteSlot.STATUS_OPEN.equals(slotOpt.get().getStatus())
            && (slotOpt.get().getVoteClosesAtMs() == null || slotOpt.get().getVoteClosesAtMs() > System.currentTimeMillis());
        String notice = isOpen ? null : "That slot is no longer open for voting.";

        ctx.getMessage()
            .editMessage("")
            .useComponentsV2()
            .setComponents(RosterVoteService.buildVoteHubContainer(guild, ctx.getAuthorId(), isOpen ? slotId : null, notice))
            .queue();
    }

    @Override
    public String getName() {
        return "roster_vote_slot_select";
    }
}
