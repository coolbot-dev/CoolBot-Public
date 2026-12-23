package dev.coolbot.bot.services.analytics;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.AnalyticsConfig;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.List;
import java.util.Map;

/**
 * Periodically posts a concise analytics summary to a configured channel for guilds that opt in.
 * Uses rule-based {@link InsightsService#generateInsights(String)} (no LLM / credits).
 */
public class AnalyticsScheduledReportsRunnable implements Runnable {

    private final AnalyticsConfigService configService = new AnalyticsConfigService();
    private final InsightsService insightsService = new InsightsService();

    @Override
    public void run() {
        if (Bot.jda == null) {
            return;
        }
        for (Guild guild : Bot.jda.getGuilds()) {
            try {
                tickGuild(guild);
            } catch (Exception e) {
                Log.error("Scheduled analytics report failed for guild " + guild.getId() + ": " + e.getMessage(), e);
            }
        }
    }

    private void tickGuild(Guild guild) {
        String guildId = guild.getId();
        GuildConfig gc = GuildsUtils.findGuildByID(guildId);
        if (gc == null || !gc.getFeature(GuildFeatureType.ANALYTICS).isEnabled()) {
            return;
        }
        AnalyticsConfig cfg = configService.get(guildId);
        if (!cfg.isScheduledAnalyticsReportEnabled()) {
            return;
        }
        String channelId = cfg.getScheduledAnalyticsReportChannelId();
        if (channelId == null || channelId.isBlank()) {
            return;
        }
        long now = System.currentTimeMillis();
        long last = cfg.getLastScheduledAnalyticsReportAt();
        int days = cfg.getScheduledAnalyticsReportIntervalDays();
        long intervalMs = Math.max(1, days) * 24L * 60L * 60L * 1000L;
        if (last > 0 && now - last < intervalMs) {
            return;
        }

        TextChannel channel = guild.getTextChannelById(channelId);
        if (channel == null) {
            return;
        }
        if (!guild.getSelfMember().hasPermission(channel, Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND)) {
            return;
        }

        Map<String, Object> insights = insightsService.generateInsights(guildId);
        String message = formatDiscordSummary(guild.getName(), insights);
        if (message == null || message.isBlank()) {
            return;
        }

        channel.sendMessage(message).queue(
            ok -> persistLastRun(guildId, now),
            err -> Log.warn("Failed to send scheduled analytics for guild " + guildId + ": " + err.getMessage())
        );
    }

    private void persistLastRun(String guildId, long now) {
        try {
            Bot.database.getCollection("analytics_config").updateOne(
                com.mongodb.client.model.Filters.eq("snowflakeID", guildId),
                com.mongodb.client.model.Updates.combine(
                    com.mongodb.client.model.Updates.set("lastScheduledAnalyticsReportAt", now),
                    com.mongodb.client.model.Updates.set("updatedAt", java.time.Instant.now().toString())));
            configService.refresh(guildId);
        } catch (Exception e) {
            Log.warn("Could not persist lastScheduledAnalyticsReportAt for " + guildId + ": " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private static String formatDiscordSummary(String guildName, Map<String, Object> insights) {
        if (insights == null || insights.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("**Scheduled analytics - ").append(guildName).append("**\n\n");
        Object wow = insights.get("weekOverWeek");
        if (wow instanceof Map<?, ?> m && !m.isEmpty()) {
            sb.append("_Week over week:_ ").append(trimForDiscord(String.valueOf(m), 400)).append("\n\n");
        }
        Object health = insights.get("memberHealth");
        if (health instanceof Map<?, ?> hm && !hm.isEmpty()) {
            sb.append("_Member health:_ ").append(trimForDiscord(String.valueOf(hm), 400)).append("\n\n");
        }
        List<Map<String, Object>> recs = (List<Map<String, Object>>) insights.get("recommendations");
        if (recs != null && !recs.isEmpty()) {
            sb.append("**Highlights**\n");
            int n = Math.min(5, recs.size());
            for (int i = 0; i < n; i++) {
                Map<String, Object> r = recs.get(i);
                if (r == null) {
                    continue;
                }
                Object title = r.get("title");
                Object msg = r.get("message");
                if (title != null) {
                    sb.append("• **").append(title).append("**");
                }
                if (msg != null) {
                    sb.append(" - ").append(trimForDiscord(msg.toString(), 220));
                }
                sb.append("\n");
            }
        }
        String out = sb.toString().trim();
        if (out.length() > 1900) {
            out = out.substring(0, 1897) + "...";
        }
        return out;
    }

    private static String trimForDiscord(String s, int max) {
        if (s == null) {
            return "";
        }
        String t = s.replace("\n", " ").trim();
        if (t.length() <= max) {
            return t;
        }
        return t.substring(0, Math.max(0, max - 3)) + "...";
    }
}
