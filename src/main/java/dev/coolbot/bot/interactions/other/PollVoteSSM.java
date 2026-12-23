package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.dbutils.PollUtils;
import dev.coolbot.bot.db.objects.Poll;
import dev.coolbot.bot.interactions.other.handler.ISSMInteraction;
import dev.coolbot.bot.interactions.other.handler.SSMInteractionContext;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.Role;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public class PollVoteSSM implements ISSMInteraction {

    @Override
    public void handle(SSMInteractionContext ctx) {
        String pollId = ctx.getArg(1);
        Optional<Poll> pollOpt = PollUtils.findPollByID(pollId);
        if (pollOpt.isEmpty()) {
            ctx.respond("Poll not found.", true);
            return;
        }
        Poll poll = pollOpt.get();

        if (poll.getState() != Poll.State.INSTANCE) {
            ctx.respond("This poll is closed.", true);
            return;
        }

        if (ctx.getEvent().getGuild() == null) {
            ctx.respond("Polls can only be used in a server.", true);
            return;
        }
        if (!ctx.getEvent().getGuild().getId().equals(poll.getGuildID())) {
            ctx.respond("You can only vote in polls from this server.", true);
            return;
        }

        if (poll.hasVoterRoleRestriction()) {
            Member voter = ctx.getMember();
            if (voter == null) {
                ctx.respond("Could not resolve your member profile.", true);
                return;
            }
            Set<String> allowed = Set.copyOf(poll.getVoterRoleIds());
            boolean match = false;
            for (Role r : voter.getRoles()) {
                if (allowed.contains(r.getId())) {
                    match = true;
                    break;
                }
            }
            if (!match) {
                ctx.respond("You do not have a role required to vote in this poll.", true);
                return;
            }
        }

        List<String> selectedIds = ctx.getEvent().getValues();
        poll.applyVote(ctx.getAuthorId(), selectedIds);
        poll.updateSelf();

        RealtimeEvents.publishPollVote(poll.getGuildID(), ctx.getAuthorId(), poll.getSnowflakeID(), selectedIds);

        Message message = ctx.getMessage();
        if (poll.getMessageID() != null && message.getId().equals(poll.getMessageID())) {
            message.editMessage("").useComponentsV2().setComponents(poll.asContainer()).queue();
        }

        ctx.respond("Vote recorded!", true);
    }

    @Override
    public String getName() {
        return "poll_vote";
    }

    @Override
    public boolean canDefer() {
        return true;
    }
}
