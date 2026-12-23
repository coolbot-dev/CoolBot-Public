package dev.coolbot.bot.api.realtime;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.ops.OpsService;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Debounced push of full ops console context to all dashboard subscribers for a guild.
 */
public final class OpsRealtimePublisher {

    private static final Map<String, ScheduledFuture<?>> PENDING = new ConcurrentHashMap<>();

    private OpsRealtimePublisher() {
    }

    public static void scheduleContextRefresh(String guildId) {
        if (guildId == null || guildId.isBlank() || Bot.jda == null) {
            return;
        }
        ScheduledFuture<?> previous = PENDING.remove(guildId);
        if (previous != null) {
            previous.cancel(false);
        }
        ScheduledFuture<?> future = Bot.scheduler.schedule(() -> {
            PENDING.remove(guildId);
            try {
                Guild guild = Bot.jda.getGuildById(guildId);
                if (guild == null) {
                    return;
                }
                Map<String, Object> context = OpsService.buildContextPayload(guild);
                Map<String, Object> payload = new HashMap<>();
                payload.put("context", context);
                RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.OPS_CONTEXT_UPDATED, payload);
            } catch (Exception e) {
                Log.error("[WS] ops context publish failed for guild " + guildId + ": " + e.getMessage());
                Log.logStackTrace(e);
            }
        }, 400, TimeUnit.MILLISECONDS);
        PENDING.put(guildId, future);
    }
}
