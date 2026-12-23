package dev.coolbot.bot.services.rsi;

/**
 * Result of fetching a single RSI citizen profile page (verification + optional enlisted date).
 */
public final class RsiProfileScrapeResult {

    private final boolean httpOk;
    private final boolean codeVerified;
    /** Epoch millis at start of enlisted day (UTC), or 0 if unknown / not parsed */
    private final long enlistedAtEpochMillis;
    /** Canonical RSI handle from the profile URL/page when available; otherwise null. */
    private final String canonicalHandle;

    public RsiProfileScrapeResult(boolean httpOk, boolean codeVerified, long enlistedAtEpochMillis) {
        this(httpOk, codeVerified, enlistedAtEpochMillis, null);
    }

    public RsiProfileScrapeResult(boolean httpOk, boolean codeVerified, long enlistedAtEpochMillis, String canonicalHandle) {
        this.httpOk = httpOk;
        this.codeVerified = codeVerified;
        this.enlistedAtEpochMillis = enlistedAtEpochMillis;
        this.canonicalHandle = canonicalHandle;
    }

    public static RsiProfileScrapeResult failed() {
        return new RsiProfileScrapeResult(false, false, 0L, null);
    }

    public boolean isHttpOk() {
        return httpOk;
    }

    public boolean isCodeVerified() {
        return codeVerified;
    }

    public long getEnlistedAtEpochMillis() {
        return enlistedAtEpochMillis;
    }

    public String getCanonicalHandle() {
        return canonicalHandle;
    }
}
