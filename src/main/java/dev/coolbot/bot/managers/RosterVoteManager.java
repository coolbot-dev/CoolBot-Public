package dev.coolbot.bot.managers;

import dev.coolbot.bot.api.realtime.RealtimeEventSchema;
import dev.coolbot.bot.services.RosterVoteService;
import dev.coolbot.bot.utils.Log;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class RosterVoteManager {

    private static final int CHECK_INTERVAL_SECONDS = 60;

    public RosterVoteManager() {
        closeOverdueSlots();

        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "RosterVoteManager");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleAtFixedRate(
            () -> {
                try {
                    Thread.currentThread().setName("RosterVoteManager");
                    closeOverdueSlots();
                } catch (Exception e) {
                    Log.error("RosterVoteManager: Error finalizing slots", e);
                }
            },
            CHECK_INTERVAL_SECONDS,
            CHECK_INTERVAL_SECONDS,
            TimeUnit.SECONDS
        );
        Log.info("RosterVoteManager initialized - checking every " + CHECK_INTERVAL_SECONDS + " seconds");
    }

    private void closeOverdueSlots() {
        String source = RealtimeEventSchema.Source.SCHEDULER;
        int finalized = RosterVoteService.finalizeOverdueSlots(source);
        if (finalized > 0) {
            Log.info("RosterVoteManager finalized " + finalized + " overdue roster vote slot(s)");
        }

        int purged = RosterVoteService.purgeStaleVoteBallots(source);
        if (purged > 0) {
            Log.info("RosterVoteManager purged " + purged + " stale roster vote ballot row(s)");
        }

        int repaired = RosterVoteService.repairPostedVoteSlotsMissingRosters(source);
        if (repaired > 0) {
            Log.info("RosterVoteManager repaired " + repaired + " roster vote slot(s) with missing posted roster");
        }
    }
}
