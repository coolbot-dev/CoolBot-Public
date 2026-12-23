package dev.coolbot.bot.services.exhang;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure parsing of the exec.xyxyll.com pages (no I/O). The site renders the countdown client side, so the
 * anchor open time and drift live in app.js while the patch line lives in index.html.
 */
public final class ExhangSiteParser {

    /** Largest drift we will accept; the real value is a few hundred ms. Guards against a mangled scrape. */
    static final long MAX_ABS_DRIFT_MS = 5_000;

    private static final Pattern OPEN_TIME = Pattern.compile("INITIAL_OPEN_TIME\\s*=\\s*new\\s+Date\\(\\s*['\"]([^'\"]+)['\"]\\s*\\)");
    private static final Pattern DRIFT = Pattern.compile("CYCLE_DRIFT_MS\\s*=\\s*(-?\\d+)\\s*;");

    private ExhangSiteParser() {
    }

    /**
     * @param initialOpenTime ISO-8601 string with offset, exactly as published by the site
     * @param cycleDriftMs    per-cycle drift in milliseconds
     * @param versionInfo     e.g. "Updated December 10, 2026 for Star Citizen Patch 4.10.3-LIVE (Server Version 1)", may be empty
     */
    public record ExhangSiteData(String initialOpenTime, long cycleDriftMs, String versionInfo) {
    }

    /** @throws IllegalArgumentException if the schedule values cannot be found or look invalid */
    public static ExhangSiteData parse(String indexHtml, String appJs) {
        if (appJs == null || appJs.isBlank()) {
            throw new IllegalArgumentException("app.js was empty");
        }

        Matcher openMatcher = OPEN_TIME.matcher(appJs);
        if (!openMatcher.find()) {
            throw new IllegalArgumentException("INITIAL_OPEN_TIME not found in app.js");
        }
        String openTime = openMatcher.group(1).trim();
        try {
            OffsetDateTime.parse(openTime);
            // Consumers read this var with Instant.parse, so it must be accepted there too.
            Instant.parse(openTime);
        } catch (Exception e) {
            throw new IllegalArgumentException("INITIAL_OPEN_TIME is not a valid ISO-8601 timestamp: " + openTime, e);
        }

        Matcher driftMatcher = DRIFT.matcher(appJs);
        if (!driftMatcher.find()) {
            throw new IllegalArgumentException("CYCLE_DRIFT_MS not found in app.js");
        }
        long drift = Long.parseLong(driftMatcher.group(1));
        if (Math.abs(drift) > MAX_ABS_DRIFT_MS) {
            throw new IllegalArgumentException("CYCLE_DRIFT_MS out of range: " + drift);
        }

        return new ExhangSiteData(openTime, drift, parseVersionInfo(indexHtml));
    }

    /** Returns the text of the {@code .version-info} element, or empty string if absent. */
    public static String parseVersionInfo(String indexHtml) {
        if (indexHtml == null || indexHtml.isBlank()) {
            return "";
        }
        Element el = Jsoup.parse(indexHtml).selectFirst(".version-info");
        return el == null ? "" : el.text().trim();
    }

    /** Returns the {@code src} of the app script, or {@code app.js} if the page does not declare one. */
    public static String findScriptSrc(String indexHtml) {
        if (indexHtml != null && !indexHtml.isBlank()) {
            Document doc = Jsoup.parse(indexHtml);
            for (Element script : doc.select("script[src]")) {
                String src = script.attr("src");
                if (src.endsWith("app.js") || src.contains("app.js?")) {
                    return src;
                }
            }
        }
        return "app.js";
    }
}
