package dev.coolbot.bot.interactions.commands.audio;

import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.audio.AudioUtils;
import dev.coolbot.bot.utils.audio.PlayerManager;
import net.dv8tion.jda.api.EmbedBuilder;

public class PlayingCommand extends CommandBase {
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
        AudioTrack playingTrack = audioPlayer.getPlayingTrack();
        if (playingTrack == null) {
            ctx.respond("There is no track playing!");
            return;
        }

        EmbedBuilder eb = EmbedUtils.getBuilder()
                .setTitle(playingTrack.getInfo().title, playingTrack.getInfo().uri)
                .setDescription("By: `" + playingTrack.getInfo().author + "` is currently playing in <#" + session.getVoiceChannelId()
                        + "> and has played for `" + GeneralUtils.getUptime(playingTrack.getPosition())
                        + "` of `" + GeneralUtils.getUptime(playingTrack.getInfo().length) + "`");
        if (playingTrack.getSourceManager().getSourceName().equalsIgnoreCase("youtube")) {
            eb.setThumbnail("https://i.ytimg.com/vi/" + playingTrack.getIdentifier() + "/hq720.jpg");
        }

        ctx.respondEmbed(eb.build());
    }

    @Override
    public String getName() {
        return "playing";
    }

    @Override
    public String getHelp() {
        return "Returns the currently playing track\nUsage: /playing";
    }

    @Override
    public String category() {
        return "Audio";
    }
}
