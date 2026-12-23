package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.RsiLink;
import dev.coolbot.bot.services.rsi.RsiLinkRepository;
import dev.coolbot.bot.services.rsi.RsiProfileScraper;
import java.util.List;

/**
 * Fetches RSI "Enlisted" dates for verified links missing {@link RsiLink#getRsiEnlistedAt()}.
 * Owner-triggered; rate-limited between HTTP calls.
 */
public class RsiEnlistedDateBackfillRunnable implements Runnable {

    private static final int HARD_CAP = 20_000;

    private final RsiLinkRepository linkRepo = new RsiLinkRepository();
    private final RsiProfileScraper scraper = new RsiProfileScraper();

    private static int resolveCap() {
        String raw = System.getenv("RSI_ENLIST_BACKFILL_CAP");
        if (raw == null || raw.isBlank()) {
            return 500;
        }
        try {
            int n = Integer.parseInt(raw.trim(), 10);
            return Math.max(1, Math.min(HARD_CAP, n));
        } catch (NumberFormatException e) {
            return 500;
        }
    }

    private static long resolveDelayMs() {
        String raw = System.getenv("RSI_ENLIST_BACKFILL_DELAY_MS");
        if (raw == null || raw.isBlank()) {
            return 1500L;
        }
        try {
            long ms = Long.parseLong(raw.trim(), 10);
            return Math.max(200L, Math.min(60_000L, ms));
        } catch (NumberFormatException e) {
            return 1500L;
        }
    }

    @Override
    public void run() {
        if (Bot.database == null) {
            Log.warn("RSI enlist backfill: database unavailable, skipping");
            return;
        }
        int cap = resolveCap();
        long delayMs = resolveDelayMs();
        List<RsiLink> batch = linkRepo.listVerifiedMissingEnlisted(cap);
        int updated = 0;
        for (RsiLink link : batch) {
            try {
                long enlisted = scraper.fetchEnlistedEpochMillis(link.getRsiHandle());
                if (enlisted > 0L) {
                    link.setRsiEnlistedAt(enlisted);
                    linkRepo.save(link);
                    updated++;
                }
            } catch (Exception e) {
                Log.warn("RSI enlist backfill: row failed snowflake="
                        + link.getSnowflakeID()
                        + " err="
                        + e.getMessage());
            }
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                Log.warn("RSI enlist backfill interrupted after " + updated + " updates");
                break;
            }
        }
        Log.info("RSI enlist date backfill: fetched "
                + updated
                + " enlisted dates (batch size "
                + batch.size()
                + ", cap "
                + cap
                + ", delayMs "
                + delayMs
                + ")");
    }
}
