package dev.coolbot.bot.utils;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Suppresses repeated identical log messages (e.g. a guild that never granted a permission)
 * so they are emitted at most once per interval per key.
 */
public final class LogThrottle {
    private static final long DEFAULT_INTERVAL_MS = 6L * 60 * 60 * 1000;
    private static final Map<String, Long> LAST_LOGGED = new ConcurrentHashMap<>();

    private LogThrottle() {
    }

    public static boolean shouldLog(String key) {
        return shouldLog(key, DEFAULT_INTERVAL_MS);
    }

    public static boolean shouldLog(String key, long intervalMs) {
        long now = System.currentTimeMillis();
        boolean[] allowed = {false};
        LAST_LOGGED.compute(key, (k, last) -> {
            if (last == null || now - last >= intervalMs) {
                allowed[0] = true;
                return now;
            }
            return last;
        });
        return allowed[0];
    }
}
