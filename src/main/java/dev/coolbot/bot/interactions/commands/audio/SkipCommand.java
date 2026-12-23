package dev.coolbot.bot.interactions.commands.audio;

import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.audio.AudioUtils;
import dev.coolbot.bot.utils.audio.PlayerManager;

public class SkipCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        if (AudioUtils.getMemberVoiceChannel(ctx.getMember()) == null) {
            ctx.respond("You must be in a voice channel to use this command!");
            return;
        }

        PlayerManager.AudioSession session = PlayerManager.getInstance().findSessionForContextChannel(ctx);
        if (session == null) {
            ctx.respond("There is no audio session in your voice channel!");
            return;
        }

        AudioPlayer audioPlayer = session.getMusicManager().audioPlayer;
        if (audioPlayer.getPlayingTrack() == null) {
            ctx.respond("No track is playing, can not skip!");
            return;
        }

        session.getMusicManager().scheduler.nextTrack();
        ctx.respond("Skipped the current track!");
    }

    @Override
    public String getName() {
        return "skip";
    }

    @Override
    public String getHelp() {
        return "Skips the current audio track\nUsage: /skip";
    }

    @Override
    public String category() {
        return "Audio";
    }
}
