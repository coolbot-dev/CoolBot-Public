package dev.coolbot.bot.services;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.Log;
import org.jsoup.Jsoup;

import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Web search via Brave Search API (config: braveSearchAPIKey) and URL fetch.
 * Brave Search API: https://api.search.brave.com/res/v1/web/search - requires API key in bot config.
 * URL fetch uses Accept: text/markdown for Cloudflare's on-the-fly HTML-to-markdown where available.
 */
public class WebSearchService {

    private static final String BRAVE_WEB_SEARCH_URL = "https://api.search.brave.com/res/v1/web/search";
    private static final String HEADER_SUBSCRIPTION_TOKEN = "X-Subscription-Token";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration FETCH_TIMEOUT = Duration.ofSeconds(25);
    private static final int MAX_FETCH_BODY_CHARS = 120_000; // ~30k tokens rough cap
    private static final String USER_AGENT = "CoolBot/1.0 (Accept: text/markdown)";
    private static final int DEFAULT_RESULT_COUNT = 10;

    private final java.net.http.HttpClient httpClient;

    public WebSearchService() {
        this.httpClient = dev.coolbot.bot.utils.SharedHttp.redirectingClient();
    }

    public static final class SearchResult {
        public final String title;
        public final String url;
        public final String snippet;

        public SearchResult(String title, String url, String snippet) {
            this.title = title != null ? title : "";
            this.url = url != null ? url : "";
            this.snippet = snippet != null ? snippet : "";
        }
    }

    /**
     * Search the web via Brave Search API. Requires braveSearchAPIKey to be set in bot config.
     * Returns a list of (title, url, snippet); empty if key is missing or API errors.
     */
    public List<SearchResult> search(String query) {
        List<SearchResult> out = new ArrayList<>();
        if (query == null || query.trim().isEmpty()) return out;
        String q = query.trim();

        String apiKey = Bot.config != null ? Bot.config.getBraveSearchAPIKey() : null;
        if (apiKey == null || apiKey.isBlank()) {
            Log.info("WebSearchService: Brave Search API key not configured. Set braveSearchAPIKey in bot config.");
            return out;
        }

        try {
            out = searchBrave(q, apiKey.trim());
        } catch (Exception e) {
            Log.warn("WebSearchService Brave search failed: " + e.getMessage());
        }
        return out;
    }

    /**
     * Brave Search Web API: GET with q and count, auth via X-Subscription-Token.
     * Response: { "web": { "results": [ { "title", "url", "description" } ] } }
     */
    private List<SearchResult> searchBrave(String query, String apiKey) throws Exception {
        List<SearchResult> out = new ArrayList<>();
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
        String url = BRAVE_WEB_SEARCH_URL + "?q=" + encoded + "&count=" + DEFAULT_RESULT_COUNT;
        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header(HEADER_SUBSCRIPTION_TOKEN, apiKey)
                .header("Accept", "application/json")
                .GET()
                .build();
        java.net.http.HttpResponse<String> response = httpClient.send(request, java.net.http.HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            Log.warn("WebSearchService Brave API HTTP " + response.statusCode());
            return out;
        }
        JsonObject root = JsonParser.parseString(response.body()).getAsJsonObject();
        if (!root.has("web") || !root.get("web").isJsonObject()) return out;
        JsonObject web = root.getAsJsonObject("web");
        if (!web.has("results") || !web.get("results").isJsonArray()) return out;
        JsonArray results = web.getAsJsonArray("results");
        for (JsonElement el : results) {
            if (!el.isJsonObject()) continue;
            JsonObject r = el.getAsJsonObject();
            String title = getString(r, "title");
            String urlStr = getString(r, "url");
            String description = getString(r, "description");
            out.add(new SearchResult(title, urlStr, description));
        }
        return out;
    }

    private static String getString(JsonObject o, String key) {
        if (!o.has(key) || o.get(key).isJsonNull()) return "";
        try {
            return o.get(key).getAsString();
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Fetch a URL and return body as markdown when possible. Uses Accept: text/markdown
     * so that Cloudflare (and other services that support it) return markdown on the fly.
     * If the response is HTML, strips tags to plain text and truncates.
     */
    public String fetchAsMarkdown(String urlString) {
        if (urlString == null || urlString.trim().isEmpty()) return "(empty url)";
        urlString = urlString.trim();
        if (!urlString.startsWith("http://") && !urlString.startsWith("https://")) {
            urlString = "https://" + urlString;
        }
        try {
            var response = dev.coolbot.bot.utils.GuardedHttp.send(urlString, "GET",
                    java.util.Map.of("Accept", "text/markdown, text/html;q=0.9, text/plain;q=0.8", "User-Agent", USER_AGENT),
                    null, 25);
            if (response.statusCode() != 200) {
                return "[Fetch failed: HTTP " + response.statusCode() + "]";
            }
            String body = response.body();
            if (body == null) return "[Empty response]";
            String contentType = response.contentType().toLowerCase(Locale.ROOT);
            if (contentType.contains("text/markdown")) {
                return truncate(body, MAX_FETCH_BODY_CHARS);
            }
            if (contentType.contains("text/html")) {
                // Fallback: strip HTML to readable text (no full markdown conversion)
                String text = Jsoup.parse(body).body().text().replaceAll("\\s+", " ").trim();
                return truncate(text, MAX_FETCH_BODY_CHARS);
            }
            return truncate(body, MAX_FETCH_BODY_CHARS);
        } catch (java.net.http.HttpTimeoutException e) {
            Log.warn("WebSearchService fetch timeout for " + urlString);
            return "[Fetch timeout]";
        } catch (Exception e) {
            Log.warn("WebSearchService fetch failed for " + urlString + ": " + e.getMessage());
            return "[Fetch error: " + e.getMessage() + "]";
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return s.substring(0, max) + "\n\n[... truncated]";
    }
}
