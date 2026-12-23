package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.OpsRealtimePublisher;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.jetbrains.annotations.NotNull;

/**
 * Keeps ops console voice participants in sync over the dashboard WebSocket.
 */
public class OpsRealtimeVoiceHookListener extends ListenerAdapter {

    @Override
    public void onGuildVoiceUpdate(@NotNull GuildVoiceUpdateEvent event) {
        if (!Bot.isReady) {
            return;
        }
        OpsRealtimePublisher.scheduleContextRefresh(event.getGuild().getId());
    }
}
