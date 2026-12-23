package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.dbutils.PollUtils;
import dev.coolbot.bot.db.objects.Poll;
import dev.coolbot.bot.interactions.commands.poll.PollChecks;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.Optional;

public class PollCloseButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        String pollId = ctx.getArg(1);
        Optional<Poll> pollOpt = PollUtils.findPollByID(pollId);
        if (pollOpt.isEmpty()) {
            ctx.respond("Poll not found.", true);
            return;
        }
        Poll poll = pollOpt.get();

        if (poll.getState() != Poll.State.INSTANCE) {
            ctx.respond("This poll is already closed.", true);
            return;
        }

        if (!PollChecks.canManage(poll, ctx)) {
            ctx.respond("Only the poll owner or managers can close this poll.", true);
            return;
        }

        poll.setState(Poll.State.CLOSED);
        poll.setClosedAt(System.currentTimeMillis() / 1000);
        poll.setClosedBy(ctx.getAuthorId());
        poll.updateSelf();

        RealtimeEvents.publishPollClosedDiscord(poll.getGuildID(), poll.getSnowflakeID(), ctx.getAuthorId());

        if (poll.getChannelID() != null && poll.getMessageID() != null) {
            TextChannel channel = Bot.jda.getTextChannelById(poll.getChannelID());
            if (channel != null) {
                channel.retrieveMessageById(poll.getMessageID())
                        .queue(msg -> msg.editMessage("").useComponentsV2().setComponents(poll.asContainer()).queue(null, err ->
                                        Log.warn("Failed to update closed poll message | guildId=" + poll.getGuildID()
                                                + " channelId=" + poll.getChannelID()
                                                + " messageId=" + poll.getMessageID()
                                                + " pollId=" + poll.getSnowflakeID()
                                                + " error=" + err.getMessage())),
                                err -> Log.warn("Failed to retrieve closed poll message | guildId=" + poll.getGuildID()
                                        + " channelId=" + poll.getChannelID()
                                        + " messageId=" + poll.getMessageID()
                                        + " pollId=" + poll.getSnowflakeID()
                                        + " error=" + err.getMessage()));
            }
        }

        ctx.respond("Poll closed!", true);
    }

    @Override
    public String getName() {
        return "poll_close";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}
