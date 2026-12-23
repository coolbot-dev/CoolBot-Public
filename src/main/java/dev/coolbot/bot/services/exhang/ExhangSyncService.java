package dev.coolbot.bot.services.exhang;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.BotVar;
import dev.coolbot.bot.services.exhang.ExhangSiteParser.ExhangSiteData;
import dev.coolbot.bot.utils.DashboardUrls;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.SharedHttp;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps the executive hangar open time / drift in sync with https://exec.xyxyll.com/ roughly once an hour
 * (60 minutes +/- 15 minutes of jitter so we never hit the site on a fixed beat).
 */
public final class ExhangSyncService {

    public static final String SITE_URL = "https://exec.xyxyll.com/";
    public static final String SITE_LABEL = "exec.xyxyll.com";

    static final long BASE_INTERVAL_MS = TimeUnit.MINUTES.toMillis(60);
    static final long JITTER_MS = TimeUnit.MINUTES.toMillis(15);
    /** If we synced more recently than this at startup, wait out the rest of the interval instead of fetching again. */
    static final long STARTUP_SKIP_WINDOW_MS = TimeUnit.MINUTES.toMillis(45);
    static final long MIN_STARTUP_DELAY_MS = TimeUnit.SECONDS.toMillis(20);
    static final long MAX_STARTUP_DELAY_MS = TimeUnit.SECONDS.toMillis(90);

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    private static final DateTimeFormatter CHECKED_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);
    private static final AtomicBoolean STARTED = new AtomicBoolean(false);

    private ExhangSyncService() {
    }

    // ---------------------------------------------------------------- scheduling

    /** Starts the self-rescheduling sync loop. Safe to call more than once. */
    public static void start() {
        if (!STARTED.compareAndSet(false, true)) {
            return;
        }
        long delay = computeInitialDelayMs(readLastSync(), Instant.now(), ThreadLocalRandom.current());
        Log.info("Exhang site sync scheduled; first run in " + TimeUnit.MILLISECONDS.toSeconds(delay) + "s");
        scheduleNext(delay);
    }

    private static void scheduleNext(long delayMs) {
        try {
            Bot.scheduler.schedule(() -> {
                try {
                    if (isAutoSyncEnabled()) {
                        syncNow();
                    }
                } catch (Throwable t) {
                    Log.error("Exhang site sync crashed: " + t.getMessage(), t);
                } finally {
                    scheduleNext(computeNextDelayMs(ThreadLocalRandom.current()));
                }
            }, delayMs, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            // Scheduler is shut down (process exiting); nothing more to do.
            Log.warn("Exhang site sync could not be rescheduled: " + e.getMessage());
        }
    }

    /** 60 minutes +/- 15 minutes. */
    static long computeNextDelayMs(Random random) {
        long offset = (long) ((random.nextDouble() * 2 - 1) * JITTER_MS);
        return BASE_INTERVAL_MS + offset;
    }

    static long computeInitialDelayMs(Instant lastSync, Instant now, Random random) {
        if (lastSync != null) {
            long age = Duration.between(lastSync, now).toMillis();
            if (age >= 0 && age < STARTUP_SKIP_WINDOW_MS) {
                return Math.max(MAX_STARTUP_DELAY_MS, computeNextDelayMs(random) - age);
            }
        }
        long span = MAX_STARTUP_DELAY_MS - MIN_STARTUP_DELAY_MS;
        return MIN_STARTUP_DELAY_MS + (long) (random.nextDouble() * span);
    }

    private static boolean isAutoSyncEnabled() {
        return Boolean.parseBoolean(Bot.config.getVar(BotVar.VarType.SC_HANGAR_AUTO_SYNC).asString().trim());
    }

    // ---------------------------------------------------------------- sync

    /**
     * Fetches the site and stores the result. Never throws; on any failure the previously stored values are kept.
     *
     * @return true if the site was fetched and parsed successfully
     */
    public static boolean syncNow() {
        try {
            ExhangSiteData data = fetch();
            boolean changed = apply(data);
            Log.info("Exhang site sync ok (" + (changed ? "schedule changed" : "no change") + "): open=" + data.initialOpenTime()
                    + " drift=" + data.cycleDriftMs() + "ms info=\"" + data.versionInfo() + "\"");
            return true;
        } catch (Exception e) {
            Log.warn("Exhang site sync failed, keeping stored schedule: " + e.getMessage());
            return false;
        }
    }

    private static ExhangSiteData fetch() throws Exception {
        URI base = URI.create(SITE_URL);
        String indexHtml = get(base);

        URI scriptUri = base.resolve(ExhangSiteParser.findScriptSrc(indexHtml));
        if (!base.getHost().equalsIgnoreCase(scriptUri.getHost())) {
            // Never follow the page off-site; fall back to the known script location.
            scriptUri = base.resolve("app.js");
        }
        String appJs = get(scriptUri);
        return ExhangSiteParser.parse(indexHtml, appJs);
    }

    private static String get(URI uri) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(REQUEST_TIMEOUT)
                .header("User-Agent", Bot.config.getBotDisplayName() + "/1.0 (+" + DashboardUrls.base() + ")")
                .GET()
                .build();
        HttpResponse<String> response = SharedHttp.redirectingClient().send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("HTTP " + response.statusCode() + " for " + uri);
        }
        return response.body();
    }

    /**
     * Writes the scraped values to the bot vars (only touching vars whose value changed) and stamps the sync time.
     *
     * @return true if the open time, drift, or patch info changed
     */
    static boolean apply(ExhangSiteData data) {
        boolean changed = false;
        changed |= setIfChanged(BotVar.VarType.SC_HANGAR_OPEN_TIME, data.initialOpenTime());
        changed |= setIfChanged(BotVar.VarType.SC_HANGAR_CYCLE_DRIFT_MS, String.valueOf(data.cycleDriftMs()));
        changed |= setIfChanged(BotVar.VarType.SC_HANGAR_PATCH_INFO, data.versionInfo());
        setIfChanged(BotVar.VarType.SC_HANGAR_LAST_SYNC, Instant.now().toString());
        return changed;
    }

    private static boolean setIfChanged(BotVar.VarType type, String value) {
        BotVar var = Bot.config.getVar(type);
        if (value.equals(var.asString())) {
            return false;
        }
        var.setValue(value);
        Bot.config.setVar(var);
        return true;
    }

    // ---------------------------------------------------------------- footer helpers

    private static Instant readLastSync() {
        try {
            String raw = Bot.config.getVar(BotVar.VarType.SC_HANGAR_LAST_SYNC).asString().trim();
            return raw.isEmpty() ? null : Instant.parse(raw);
        } catch (Exception e) {
            return null;
        }
    }

    /** Discord markdown footer line (Components V2 sub-text) or null if we have never synced. */
    public static String footerMarkdown() {
        Instant last = readLastSync();
        if (last == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder("-# Synced from ").append(SITE_LABEL)
                .append(" <t:").append(last.getEpochSecond()).append(":R>");
        String patch = Bot.config.getVar(BotVar.VarType.SC_HANGAR_PATCH_INFO).asString().trim();
        if (!patch.isEmpty()) {
            sb.append(" · ").append(patch);
        }
        return sb.toString();
    }

    /** Plain text footer for embeds (no Discord timestamp markdown allowed there) or null if we have never synced. */
    public static String footerPlain() {
        Instant last = readLastSync();
        if (last == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder("Synced from ").append(SITE_LABEL)
                .append(" ").append(CHECKED_FORMAT.format(last));
        String patch = Bot.config.getVar(BotVar.VarType.SC_HANGAR_PATCH_INFO).asString().trim();
        if (!patch.isEmpty()) {
            sb.append(" · ").append(patch);
        }
        return sb.toString();
    }
}
