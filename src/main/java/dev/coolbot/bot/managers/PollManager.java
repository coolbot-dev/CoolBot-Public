package dev.coolbot.bot.managers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.dbutils.PollUtils;
import dev.coolbot.bot.db.objects.Poll;
import dev.coolbot.bot.services.ManagedSchedulerService;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static dev.coolbot.bot.utils.Log.logInfo;

public class PollManager {

    private static final int CHECK_INTERVAL_SECONDS = 60;

    public PollManager() {
        closeOverduePolls();

        ManagedSchedulerService.scheduleAtFixedRate(
            "poll_manager_close_overdue",
            "Poll overdue closer",
            "Closes overdue managed polls on a fixed interval",
            () -> {
                Thread.currentThread().setName("PollManager");
                closeOverduePolls();
            },
            CHECK_INTERVAL_SECONDS,
            CHECK_INTERVAL_SECONDS,
            TimeUnit.SECONDS
        );
        logInfo("PollManager initialized - checking every " + CHECK_INTERVAL_SECONDS + " seconds");
    }

    private void closeOverduePolls() {
        long nowSeconds = System.currentTimeMillis() / 1000;
        List<Poll> toClose = PollUtils.getPollsReadyToClose(nowSeconds);
        if (toClose.isEmpty()) return;

        logInfo("Closing " + toClose.size() + " overdue poll(s)");
        for (Poll poll : toClose) {
            try {
                closePoll(poll);
            } catch (Exception e) {
                Log.error("Failed to close poll " + poll.getSnowflakeID() + ": " + e.getMessage(), e);
            }
        }
    }

    private void closePoll(Poll poll) {
        poll.setState(Poll.State.CLOSED);
        poll.setClosedAt(System.currentTimeMillis() / 1000);
        poll.setClosedBy("timer");
        poll.updateSelf();

        RealtimeEvents.publishPollClosedScheduler(poll.getGuildID(), poll.getSnowflakeID(), "timer");

        if (poll.getChannelID() != null && poll.getMessageID() != null) {
            TextChannel channel = Bot.jda.getTextChannelById(poll.getChannelID());
            if (channel != null) {
                channel.retrieveMessageById(poll.getMessageID())
                        .queue(msg -> msg.editMessage("").useComponentsV2().setComponents(poll.asContainer()).queue(),
                                err -> Log.warn("Could not update poll message " + poll.getMessageID() + ": " + err.getMessage()));
            }
        }
    }
}
