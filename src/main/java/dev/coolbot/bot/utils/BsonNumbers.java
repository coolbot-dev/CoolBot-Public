package dev.coolbot.bot.utils;

import org.bson.Document;

/**
 * BSON/JSON round-trips often store whole numbers as {@link Double}.
 * {@link Document#getInteger(String)} rejects those; use these helpers instead.
 */
public final class BsonNumbers {
    private BsonNumbers() {}

    public static int getInt(Document document, String key, int fallback) {
        if (document == null) return fallback;
        return asInt(document.get(key), fallback);
    }

    public static int asInt(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }
}
