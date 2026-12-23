package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.audio.PlayerManager;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.jetbrains.annotations.NotNull;

public class AudioSessionVoiceListener extends ListenerAdapter {
    @Override
    public void onGuildVoiceUpdate(@NotNull GuildVoiceUpdateEvent event) {
        if (!Bot.isReady) {
            return;
        }
        PlayerManager.getInstance().handleVoiceUpdate(event);
    }
}
