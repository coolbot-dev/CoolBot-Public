package dev.coolbot.bot.utils.audio;

import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.track.playback.MutableAudioFrame;
import net.dv8tion.jda.api.audio.AudioSendHandler;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.function.BooleanSupplier;

/**
 * The AudioPlayerSendHandler class is responsible for providing audio frames to be sent to a voice channel.
 */
public class AudioPlayerSendHandler implements AudioSendHandler {
    private final AudioPlayer audioPlayer;
    private final ByteBuffer buffer;
    private final MutableAudioFrame frame;
    private final BooleanSupplier maySend;

    /**
     * The AudioPlayerSendHandler class is responsible for providing audio frames to be sent to a voice channel.
     *
     * @param audioPlayer The audio player used for playing audio tracks.
     */
    public AudioPlayerSendHandler(AudioPlayer audioPlayer, BooleanSupplier maySend) {
        this.audioPlayer = audioPlayer;
        this.maySend = maySend;
        this.buffer = ByteBuffer.allocate(1024);
        this.frame = new MutableAudioFrame();
        this.frame.setBuffer(buffer);
    }

    @Override
    public boolean isOpus() {
        return true;
    }

    @Override
    public boolean canProvide() {
        return maySend.getAsBoolean() && this.audioPlayer.provide(this.frame);
    }

    @Nullable
    @Override
    public ByteBuffer provide20MsAudio() {
        return maySend.getAsBoolean() ? this.buffer.flip() : null;
    }
}
