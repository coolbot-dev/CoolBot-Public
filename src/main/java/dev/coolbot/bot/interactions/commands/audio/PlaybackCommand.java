package dev.coolbot.bot.interactions.commands.audio;

import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.audio.AudioUtils;
import dev.coolbot.bot.utils.audio.PlayerManager;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PlaybackCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        if (AudioUtils.getMemberVoiceChannel(ctx.getMember()) == null) {
            ctx.respond("You must be in a voice channel to use this command!");
            return;
        }

        String arg = ctx.getOptions("arg").getAsString().toLowerCase();
        Pattern pattern = Pattern.compile("([+\\-])(\\d.*)([ms])");
        Matcher matcher = pattern.matcher(arg);

        if (!matcher.matches()) {
            ctx.respondE("Your argument does not match the format! (+/-)1(s/m)");
            return;
        }

        PlayerManager playerManager = PlayerManager.getInstance();
        PlayerManager.AudioSession session = playerManager.findSessionForContextChannel(ctx);
        if (session == null) {
            ctx.respond("There is no audio session in your voice channel!");
            return;
        }

        AudioPlayer audioPlayer = session.getMusicManager().audioPlayer;
        AudioTrack playingTrack = audioPlayer.getPlayingTrack();
        if (playingTrack == null) {
            ctx.respond("There is no track playing!");
            return;
        }

        String action = matcher.group(1);
        long time = Long.parseLong(matcher.group(2));
        String duration = matcher.group(3);

        if (duration.equals("m")) {
            time = time * 60;
        }
        time = time * 1000;

        long trackDuration = playingTrack.getDuration();
        long newPosition = action.equals("+") ? playingTrack.getPosition() + time : playingTrack.getPosition() - time;
        if (newPosition >= trackDuration) {
            ctx.respondE("The new position is beyond the track duration!");
            return;
        }
        if (newPosition <= 0) {
            ctx.respondE("The new position is negative!");
            return;
        }

        AudioTrack newTrack = playingTrack.makeClone();
        newTrack.setPosition(newPosition);
        audioPlayer.playTrack(newTrack);
        playerManager.markSessionActive(session);
        ctx.respond("Adjusted playing track by " + arg + "\n`" + GeneralUtils.getUptime(newTrack.getPosition()) + "` of `" + GeneralUtils.getUptime(playingTrack.getDuration()) + "`");
    }

    @Override
    public String getName() {
        return "playback";
    }

    @Override
    public String getHelp() {
        return "Adjusts the currently playing track\nUsage: /playback ";
    }

    @Override
    public String category() {
        return "Audio";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "arg", "The argument, +20s, +1m, -5s, etc.", true));
    }
}
