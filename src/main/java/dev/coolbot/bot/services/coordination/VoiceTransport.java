package dev.coolbot.bot.services.coordination;

import net.dv8tion.jda.api.audio.*;
import net.dv8tion.jda.api.audio.hooks.ConnectionListener;

/** Media runtime boundary. Ownership and policy live in the control plane, not the adapter. */
public interface VoiceTransport extends AutoCloseable {
    void connect(AudioSendHandler send,AudioReceiveHandler receive,ConnectionListener listener);
    boolean ready();
    String channelId();
    void close();
}
