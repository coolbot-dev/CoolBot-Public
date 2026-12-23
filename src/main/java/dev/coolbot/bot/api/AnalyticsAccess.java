package dev.coolbot.bot.api;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import net.dv8tion.jda.api.Permission;
import spark.Request;
import spark.Route;
import java.util.Set;

public final class AnalyticsAccess {
    private AnalyticsAccess() {}

    public static final Set<String> SETTINGS = Set.of(
            "weightBasicMessage",
            "weightMessage",
            "weightRichMessage",
            "weightReactionAdd",
            "weightVoicePerMinute",
            "rosterVoiceMinute",
            "weightVoiceDeafMutedPerMinute",
            "weightVoiceAlonePerMinute",
            "rosterVoiceDeafMutedPerMinute",
            "rosterVoiceAlonePerMinute",
            "retentionRawEventHours",
            "retentionWindowDays",
            "hourlyResolutionDays",
            "dailyResolutionDays",
            "activitySessionRetentionDays",
            "scoreHistoryDays",
            "guildMetricsHistoryDays",
            "channelMetricsHistoryDays",
            "roleMetricsHistoryDays",
            "rosterAttendanceBonusPoints",
            "rosterAttendanceThresholdPercent");

    public static boolean allowed(Request req, String guildId, String selfId) {
        String actor = req.attribute("_discordUserId");
        if (actor == null || !actor.matches("[0-9]{1,20}") || guildId == null
                || !guildId.matches("[0-9]{1,20}") || Bot.jda == null) return false;
        var guild = Bot.jda.getGuildById(guildId);
        var member = guild == null ? null : guild.getMemberById(actor);
        return member != null && (actor.equals(selfId) || member.hasPermission(Permission.MANAGE_SERVER));
    }

    public static Route guard(boolean individual, Route handler) {
        return (req, res) -> {
            if (!allowed(req, req.params(":guildid"), individual ? req.params(":userid") : null)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }
            return handler.handle(req, res);
        };
    }

    public static boolean valid(String key, Object value) {
        if (!SETTINGS.contains(key) || !(value instanceof Number n)) return false;
        double v = n.doubleValue();
        if (!Double.isFinite(v)) return false;
        if (key.endsWith("Days") || key.endsWith("Hours"))
            return v == Math.rint(v) && v >= 1 && v <= (key.endsWith("Hours") ? 8760 : 365);
        return Math.abs(v) <= 1_000_000;
    }
}
