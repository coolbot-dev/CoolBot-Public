package dev.coolbot.bot.services.rsi;

import dev.coolbot.bot.utils.Log;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Fetches RSI organization member roster from multiple pages.
 */
public class RsiOrgFetcher {

    /** Use /en/ path to avoid 301 redirect from robertsspaceindustries.com/orgs/... */
    private static final String BASE_URL = "https://robertsspaceindustries.com/en/orgs/%s/members";
    private static final int MAX_PAGES = 50;
    private static final int RATE_LIMIT_MS = 150;
    private static final int TIMEOUT_SECONDS = 30;

    private final RsiOrgHtmlParser parser = new RsiOrgHtmlParser();
    private final HttpClient httpClient = dev.coolbot.bot.utils.SharedHttp.client();

    /**
     * Fetches pages until empty or up to maxPages (capped at {@value #MAX_PAGES}), returns merged list (keyed by handle).
     */
    public List<RsiMember> fetch(String orgSlug, int maxPages) {
        Map<String, RsiMember> byHandle = new LinkedHashMap<>();
        int limit = Math.min(maxPages <= 0 ? MAX_PAGES : maxPages, MAX_PAGES);

        for (int page = 1; page <= limit; page++) {
            try {
                String url = String.format(BASE_URL, orgSlug);
                if (url.contains("?")) {
                    url += "&page=" + page;
                } else {
                    url += "?page=" + page;
                }

                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(TIMEOUT_SECONDS))
                        .header("User-Agent", dev.coolbot.bot.Bot.config.getBotDisplayName() + "/1.0 (+" + dev.coolbot.bot.utils.DashboardUrls.base() + ")")
                        .GET()
                        .build();

                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

                if (response.statusCode() != 200) {
                    Log.warn("RSI fetch returned status " + response.statusCode() + " for " + url);
                    break;
                }

                List<RsiMember> pageMembers = parser.parse(response.body());
                for (RsiMember m : pageMembers) {
                    byHandle.put(m.getHandle().toLowerCase(), m);
                }

                if (pageMembers.isEmpty()) break;

                if (page < limit) {
                    Thread.sleep(RATE_LIMIT_MS);
                }
            } catch (Exception e) {
                Log.error("RSI fetch failed for page " + page + ": " + e.getMessage(), e);
                break;
            }
        }

        return byHandle.values().stream().collect(Collectors.toList());
    }
}
