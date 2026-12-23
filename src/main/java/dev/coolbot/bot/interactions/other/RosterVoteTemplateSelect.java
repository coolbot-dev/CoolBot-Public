package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.api.realtime.RealtimeEventSchema;
import dev.coolbot.bot.interactions.other.handler.ISSMInteraction;
import dev.coolbot.bot.interactions.other.handler.SSMInteractionContext;
import dev.coolbot.bot.services.RosterVoteService;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

public class RosterVoteTemplateSelect implements ISSMInteraction {

    @Override
    public void handle(SSMInteractionContext ctx) {
        Guild guild = ctx.getGuild();
        Member member = ctx.getMember();
        if (guild == null || member == null) {
            ctx.respond("This menu only works in a server.", true);
            return;
        }

        String[] parts = ctx.getId().split(":", 4);
        if (parts.length < 3 || !guild.getId().equals(parts[1])) {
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

        String slotId = parts[2];
        String templateId = ctx.getEvent().getValues().isEmpty() ? null : ctx.getEvent().getValues().getFirst();
        if (templateId == null || templateId.isBlank()) {
            ctx.getMessage()
                .editMessage("")
                .useComponentsV2()
                .setComponents(RosterVoteService.buildVoteHubContainer(guild, ctx.getAuthorId(), slotId, "Pick a roster below."))
                .queue();
            return;
        }

        try {
            RosterVoteService.submitVote(
                guild,
                ctx.getAuthorId(),
                slotId,
                templateId,
                RealtimeEventSchema.Source.DISCORD,
                false
            );
            ctx.getMessage()
                .editMessage("")
                .useComponentsV2()
                .setComponents(RosterVoteService.buildVoteHubContainer(guild, ctx.getAuthorId(), slotId, "Vote recorded."))
                .queue();
        } catch (IllegalArgumentException e) {
            ctx.getMessage()
                .editMessage("")
                .useComponentsV2()
                .setComponents(RosterVoteService.buildVoteHubContainer(guild, ctx.getAuthorId(), slotId, e.getMessage()))
                .queue();
        }
    }

    @Override
    public String getName() {
        return "roster_vote_template_select";
    }
}
