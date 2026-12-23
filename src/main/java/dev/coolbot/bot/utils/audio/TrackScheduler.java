package dev.coolbot.bot.utils.audio;

import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.player.event.AudioEventAdapter;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackEndReason;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

public class TrackScheduler extends AudioEventAdapter {
    public final AudioPlayer player;
    public final BlockingQueue<AudioTrack> queue;
    public boolean repeat = false;
    private final Runnable onActive;
    private final Runnable onIdle;

    public TrackScheduler(AudioPlayer player, Runnable onActive, Runnable onIdle) {
        this.player = player;
        this.queue = new LinkedBlockingQueue<>();
        this.onActive = onActive;
        this.onIdle = onIdle;
    }

    public void nextTrack() {
        AudioTrack next = this.queue.poll();
        if (next != null) {
            this.player.setPaused(false);
        }
        this.player.startTrack(next, false);
        if (next == null) {
            this.onIdle.run();
        }
    }

    public void queue(AudioTrack track) {
        this.player.setPaused(false);
        this.onActive.run();
        if (!this.player.startTrack(track, true)) {
            this.queue.offer(track);
        }
    }

    @Override
    public void onTrackStart(AudioPlayer player, AudioTrack track) {
        this.onActive.run();
    }

    @Override
    public void onTrackEnd(AudioPlayer player, AudioTrack track, AudioTrackEndReason endReason) {
        if (endReason.mayStartNext) {
            if (this.repeat) {
                this.player.startTrack(track.makeClone(), false);
                this.onActive.run();
                return;
            }
            nextTrack();
        } else if (player.getPlayingTrack() == null && this.queue.isEmpty()) {
            this.onIdle.run();
        }
    }
}
