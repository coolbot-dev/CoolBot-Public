package dev.coolbot.bot.utils;

import java.time.ZoneId;
import java.util.stream.StreamSupport;

/**
 * Shared list of IANA timezone IDs for commands like /time at and /timezone.
 * Used for autocomplete and validation.
 */
public final class TimezoneList {

    private static final String[] TZ_IDS = ZoneId.getAvailableZoneIds().stream()
            .sorted()
            .toArray(String[]::new);

    /** Value sent when user selects "Clear timezone" in autocomplete. */
    public static final String CLEAR_VALUE = "- Clear timezone -";

    public static String[] getTimezoneIds() {
        return TZ_IDS;
    }

    /** Returns true if the value means "clear" the user's timezone. */
    public static boolean isClearValue(String value) {
        return value != null && (value.isBlank() || CLEAR_VALUE.equals(value.trim()));
    }

    private TimezoneList() {}
}
