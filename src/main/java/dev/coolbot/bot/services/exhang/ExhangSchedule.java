package dev.coolbot.bot.services.exhang;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.BotVar;

import java.time.Instant;

/**
 * Executive hangar cycle timing. The cycle is 65 minutes open + 120 minutes closed (185 minutes designed)
 * plus a small per-cycle drift, split proportionally between open and closed. This mirrors the maths in
 * the reference site's app.js so the bot and the site agree to the millisecond.
 */
public record ExhangSchedule(long initialOpenTimeMillis, long openDuration, long closeDuration) {

    public static final long DESIGN_ONLINE_MS = 65L * 60 * 1000;
    public static final long DESIGN_OFFLINE_MS = 120L * 60 * 1000;
    public static final long DESIGN_CYCLE_MS = DESIGN_ONLINE_MS + DESIGN_OFFLINE_MS;

    public long cycleDuration() {
        return openDuration + closeDuration;
    }

    public static ExhangSchedule of(long initialOpenTimeMillis, long cycleDriftMs) {
        long cycle = DESIGN_CYCLE_MS + cycleDriftMs;
        long open = Math.round((double) cycle * DESIGN_ONLINE_MS / DESIGN_CYCLE_MS);
        return new ExhangSchedule(initialOpenTimeMillis, open, cycle - open);
    }

    /** Builds the schedule from the currently stored bot vars. */
    public static ExhangSchedule fromConfig() {
        long initialOpen = Instant.parse(Bot.config.getVar(BotVar.VarType.SC_HANGAR_OPEN_TIME).asString()).toEpochMilli();
        long drift = ((Number) BotVar.VarType.SC_HANGAR_CYCLE_DRIFT_MS.getDefaultValue()).longValue();
        try {
            drift = Long.parseLong(Bot.config.getVar(BotVar.VarType.SC_HANGAR_CYCLE_DRIFT_MS).asString().trim());
        } catch (NumberFormatException ignored) {
            // keep default
        }
        return of(initialOpen, drift);
    }
}
