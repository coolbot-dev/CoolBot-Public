package dev.coolbot.bot.services.rsi;

import dev.coolbot.bot.utils.Log;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Scrapes RSI profile pages to find verification code (CoolBot: XXXXX) in bio and
 * citizen "Enlisted" date from the sidebar.
 */
public class RsiProfileScraper {

    /** Use /en/ to avoid 301 redirect to language-specific URL. */
    private static final String BASE_URL = "https://robertsspaceindustries.com/en/citizens/";
    private static final Pattern COOLBOT_CODE_PATTERN = Pattern.compile("CoolBot\\s*:\\s*([A-Za-z0-9]{6})", Pattern.CASE_INSENSITIVE);
    private static final Pattern CITIZENS_HANDLE_PATTERN = Pattern.compile(
            "(?:/|^)citizens/([^/?#]+)", Pattern.CASE_INSENSITIVE);
    /** After "Enlisted" label block, capture date like "Jul 2, 2016" from strong.value */
    private static final Pattern ENLISTED_FALLBACK_PATTERN = Pattern.compile(
            "(?is)Enlisted\\s*</span>\\s*<strong[^>]*class=\"value\"[^>]*>\\s*([A-Za-z]{3}\\s+\\d{1,2},\\s*\\d{4})\\s*<",
            Pattern.CASE_INSENSITIVE);
    /** Use uuuu to avoid legacy year mapping edge cases with month names. */
    private static final DateTimeFormatter ENLISTED_FORMAT = DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.ENGLISH);
    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    /** Follow redirects so the final /citizens/{Handle} path reflects RSI's canonical casing. */
    private final HttpClient httpClient = dev.coolbot.bot.utils.SharedHttp.redirectingClient();

    /**
     * Normalizes a user-entered RSI handle for URLs, storage, and Discord nicknames.
     * Strips leading {@code @} and any characters outside {@code [a-zA-Z0-9_-]}.
     *
     * @return sanitized handle, or null if empty after sanitization
     */
    public static String sanitizeHandle(String rsiHandle) {
        if (rsiHandle == null) return null;
        String sanitized = rsiHandle.trim().replaceAll("[^a-zA-Z0-9_-]", "");
        return sanitized.isEmpty() ? null : sanitized;
    }

    /**
     * Legacy: verifies code only (same HTTP fetch as {@link #verifyCodeOnProfileFull}).
     */
    public boolean verifyCodeOnProfile(String rsiHandle, String expectedCode) {
        return verifyCodeOnProfileFull(rsiHandle, expectedCode).isCodeVerified();
    }

    /**
     * Fetches profile once: CoolBot code match + optional enlisted date from left column.
     */
    public RsiProfileScrapeResult verifyCodeOnProfileFull(String rsiHandle, String expectedCode) {
        if (rsiHandle == null || rsiHandle.isBlank() || expectedCode == null || expectedCode.isBlank()) {
            Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI verification: missing handle or code (handle=%s)", rsiHandle);
            return RsiProfileScrapeResult.failed();
        }
        String code = expectedCode.trim();
        if (code.length() != 6) {
            Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI verification: expected code length not 6 (handle=%s code=%s)", rsiHandle, code);
        }
        String url = null;
        try {
            String sanitizedHandle = sanitizeHandle(rsiHandle);
            if (sanitizedHandle == null) {
                Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI verification: sanitized handle empty (handle=%s)", rsiHandle);
                return RsiProfileScrapeResult.failed();
            }

            url = BASE_URL + sanitizedHandle;
            Log.format(dev.coolbot.bot.utils.LogLevel.INFO, "RSI verification: start handle=%s expectedCode=%s url=%s", rsiHandle, code, url);

            ProfileFetch fetch = httpGetProfile(url);
            if (fetch == null || fetch.body == null) {
                return RsiProfileScrapeResult.failed();
            }
            String body = fetch.body;

            Document doc = Jsoup.parse(body);
            String pageText = doc.body() != null ? doc.body().text() : "";
            if (pageText == null) pageText = "";

            boolean codeOk = codeMatches(pageText, code, rsiHandle, url);
            long enlistedMs = parseEnlistedFromDocument(doc);
            if (enlistedMs <= 0L) {
                enlistedMs = parseEnlistedFallbackFromHtml(body);
            }
            String canonicalHandle = resolveCanonicalHandle(sanitizedHandle, fetch.finalUri, doc);

            if (codeOk) {
                Log.format(dev.coolbot.bot.utils.LogLevel.INFO, "RSI verification: success handle=%s canonical=%s enlistedMs=%s",
                        rsiHandle, canonicalHandle, enlistedMs);
            }

            return new RsiProfileScrapeResult(true, codeOk, enlistedMs, canonicalHandle);
        } catch (java.net.http.HttpTimeoutException e) {
            Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI verification timed out handle=%s url=%s message=%s", rsiHandle, url, e.getMessage());
            return RsiProfileScrapeResult.failed();
        } catch (java.io.IOException e) {
            Throwable cause = e.getCause();
            if (cause instanceof java.net.SocketTimeoutException) {
                Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI verification socket timeout handle=%s message=%s", rsiHandle, e.getMessage());
            } else {
                Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI verification IO error handle=%s message=%s", rsiHandle, e.getMessage());
            }
            return RsiProfileScrapeResult.failed();
        } catch (Exception e) {
            Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI profile scrape failed handle=%s exception=%s message=%s", rsiHandle, e.getClass().getSimpleName(), e.getMessage());
            return RsiProfileScrapeResult.failed();
        }
    }

    /**
     * One GET for backfill: enlisted date only (no code check).
     *
     * @return enlisted day start UTC epoch millis, or 0 if not found / error
     */
    public long fetchEnlistedEpochMillis(String rsiHandle) {
        if (rsiHandle == null || rsiHandle.isBlank()) {
            return 0L;
        }
        String url = null;
        try {
            String sanitizedHandle = sanitizeHandle(rsiHandle);
            if (sanitizedHandle == null) {
                return 0L;
            }
            url = BASE_URL + sanitizedHandle;
            ProfileFetch fetch = httpGetProfile(url);
            if (fetch == null || fetch.body == null) {
                return 0L;
            }
            String body = fetch.body;
            Document doc = Jsoup.parse(body);
            long enlistedMs = parseEnlistedFromDocument(doc);
            if (enlistedMs <= 0L) {
                enlistedMs = parseEnlistedFallbackFromHtml(body);
            }
            return enlistedMs;
        } catch (Exception e) {
            Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI enlist fetch failed handle=%s url=%s %s", rsiHandle, url, e.getMessage());
            return 0L;
        }
    }

    private ProfileFetch httpGetProfile(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(TIMEOUT)
                .header("User-Agent", "CoolBot/1.0 (RSI Compare verification)")
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        int status = response.statusCode();
        String body = response.body();
        URI finalUri = response.uri();
        Log.format(dev.coolbot.bot.utils.LogLevel.INFO, "RSI profile fetch status=%d bodyLength=%d finalUri=%s",
                status, body != null ? body.length() : 0, finalUri);
        if (status != 200) {
            Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI profile fetch returned %d url=%s", status, url);
            return null;
        }
        return new ProfileFetch(body, finalUri);
    }

    /**
     * Prefer RSI's own handle from the final URL / page metadata; fall back to the sanitized user input.
     */
    static String resolveCanonicalHandle(String sanitizedInput, URI finalUri, Document doc) {
        String fromUri = extractHandleFromUri(finalUri);
        if (fromUri != null) return fromUri;

        if (doc != null) {
            Element ogUrl = doc.selectFirst("meta[property=og:url]");
            if (ogUrl != null) {
                String fromOg = extractHandleFromPath(ogUrl.attr("content"));
                if (fromOg != null) return fromOg;
            }
            Element canonical = doc.selectFirst("link[rel=canonical]");
            if (canonical != null) {
                String fromCanonical = extractHandleFromPath(canonical.attr("href"));
                if (fromCanonical != null) return fromCanonical;
            }
        }
        return sanitizedInput;
    }

    static String extractHandleFromUri(URI uri) {
        if (uri == null) return null;
        return extractHandleFromPath(uri.getPath());
    }

    static String extractHandleFromPath(String pathOrUrl) {
        if (pathOrUrl == null || pathOrUrl.isBlank()) return null;
        Matcher m = CITIZENS_HANDLE_PATTERN.matcher(pathOrUrl);
        if (!m.find()) return null;
        try {
            String decoded = java.net.URLDecoder.decode(m.group(1), java.nio.charset.StandardCharsets.UTF_8);
            return sanitizeHandle(decoded);
        } catch (Exception ignored) {
            return sanitizeHandle(m.group(1));
        }
    }

    private static final class ProfileFetch {
        final String body;
        final URI finalUri;

        ProfileFetch(String body, URI finalUri) {
            this.body = body;
            this.finalUri = finalUri;
        }
    }

    private boolean codeMatches(String pageText, String code, String rsiHandle, String url) {
        Matcher m = COOLBOT_CODE_PATTERN.matcher(pageText);
        if (m.find()) {
            String foundCode = m.group(1).trim();
            boolean matches = foundCode.equalsIgnoreCase(code);
            if (matches) {
                return true;
            }
            Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI verification code mismatch for %s: expected=%s found=%s url=%s", rsiHandle, code, foundCode, url);
            return false;
        }
        boolean hasCoolBot = pageText.toLowerCase().contains("coolbot");
        Pattern codeWordPattern = Pattern.compile("\\b" + Pattern.quote(code) + "\\b", Pattern.CASE_INSENSITIVE);
        boolean hasCodeWord = codeWordPattern.matcher(pageText).find();
        if (hasCoolBot && hasCodeWord) {
            return true;
        }
        String snippet = pageText.length() > 800 ? pageText.substring(0, 800) + "..." : pageText;
        int coolbotIdx = pageText.toLowerCase().indexOf("coolbot");
        if (coolbotIdx >= 0) {
            int from = Math.max(0, coolbotIdx - 100);
            int to = Math.min(pageText.length(), coolbotIdx + 200);
            snippet = "[around CoolBot] " + pageText.substring(from, to);
        }
        Log.format(dev.coolbot.bot.utils.LogLevel.WARN, "RSI verification: no CoolBot code found handle=%s url=%s pageTextLength=%d hasCoolBot=%s snippet=%s",
                rsiHandle, url, pageText.length(), hasCoolBot, snippet.replaceAll("\\s+", " ").trim());
        return false;
    }

    /**
     * Parses enlisted date from citizen profile HTML (package-visible for tests).
     */
    static long parseEnlistedFromDocument(Document doc) {
        if (doc == null) {
            return 0L;
        }
        for (Element entry : doc.select("p.entry")) {
            Element label = entry.selectFirst("span.label");
            if (label == null) {
                continue;
            }
            if (!"enlisted".equalsIgnoreCase(label.text().trim())) {
                continue;
            }
            Element value = entry.selectFirst("strong.value");
            if (value == null) {
                continue;
            }
            long ms = parseEnlistedValueToEpochMillis(value.text());
            if (ms > 0L) {
                return ms;
            }
        }
        return 0L;
    }

    static long parseEnlistedFallbackFromHtml(String html) {
        if (html == null || html.isBlank()) {
            return 0L;
        }
        Matcher m = ENLISTED_FALLBACK_PATTERN.matcher(html);
        if (m.find()) {
            return parseEnlistedValueToEpochMillis(m.group(1));
        }
        return 0L;
    }

    static long parseEnlistedValueToEpochMillis(String raw) {
        if (raw == null) {
            return 0L;
        }
        String s = raw.replace('\u00a0', ' ').trim();
        if (s.isEmpty()) {
            return 0L;
        }
        try {
            LocalDate d = LocalDate.parse(s, ENLISTED_FORMAT);
            return d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        } catch (DateTimeParseException ignored) {
            return 0L;
        }
    }
}
