package dev.coolbot.bot.utils.audio;

import net.dv8tion.jda.api.audio.SpeakingMode;
import net.dv8tion.jda.api.entities.GuildVoiceState;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.middleman.AudioChannel;
import net.dv8tion.jda.api.managers.AudioManager;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class AudioUtils {

    public static void configureAudioManager(AudioManager audioManager, AudioPlayerSendHandler sendHandler) {
        audioManager.setSendingHandler(sendHandler);
        audioManager.setSelfMuted(false);
        audioManager.setSelfDeafened(true);
        audioManager.setSpeakingMode(SpeakingMode.VOICE);
    }

    @Nullable
    public static VoiceChannel getMemberVoiceChannel(@Nullable Member member) {
        if (member == null) {
            return null;
        }
        GuildVoiceState voiceState = member.getVoiceState();
        if (voiceState == null || !voiceState.inAudioChannel()) {
            return null;
        }
        return voiceState.getChannel().asVoiceChannel();
    }

    public static AudioChannel biggestChannel(List<VoiceChannel> vcs) {
        int large = 0;
        VoiceChannel biggest = null;

        for (VoiceChannel v : vcs) {
            //does current interation beat old biggest?
            if (voiceChannelSize(v) > large) {

                //we only want servers that beat the autojoin minimum (so we don't have to check later)
                if (voiceChannelSize(v) >= 1) {
                    biggest = v;
                    large = voiceChannelSize(v);
                }
            }
        }
        return biggest;
    }

    /**
     * returns the effective size of the voice channel (bots don't count)
     *
     * @param vc
     * @return int
     */
    public static int voiceChannelSize(AudioChannel vc) {
        if (vc == null) {
            return 0;
        }
        int i = 0;
        for (Member m : vc.getMembers()) {
            if (!m.getUser().isBot()) {
                i++;
            }
        }
        return i;
    }

}
