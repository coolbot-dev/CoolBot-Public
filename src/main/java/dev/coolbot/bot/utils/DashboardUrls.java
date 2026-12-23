package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;

/**
 * Builds dashboard deep links from {@link dev.coolbot.bot.BotConfig#getDashboardURL()}.
 */
public final class DashboardUrls {

    private DashboardUrls() {
    }

    public static String base() {
        if (Bot.config == null) {
            return "https://coolbot.dev";
        }
        return Bot.config.getDashboardURL();
    }

    public static String path(String path) {
        String normalized = path.startsWith("/") ? path : "/" + path;
        return base() + normalized;
    }

    public static String guild(String guildId, String subpath) {
        String normalized = subpath.startsWith("/") ? subpath : "/" + subpath;
        return path("/u/" + guildId + normalized);
    }

    public static String compareReport(String guildId, String reportId) {
        return guild(guildId, "/compare/reports/" + reportId);
    }

    public static String kbArticle(String guildId, String slug) {
        return guild(guildId, "/kb/" + slug);
    }

    public static String commands() {
        return path("/commands");
    }
}
