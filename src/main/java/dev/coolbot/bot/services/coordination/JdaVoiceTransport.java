package dev.coolbot.bot.services.coordination;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.audio.*;
import net.dv8tion.jda.api.audio.hooks.*;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.UserSnowflake;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.EnumSet;
import java.util.function.BooleanSupplier;

/** Pinned JDA/JDAVE performs encryption and supplies the 20 ms send clock. */
public final class JdaVoiceTransport implements VoiceTransport {
    private static final Logger LOG = LoggerFactory.getLogger(JdaVoiceTransport.class);
    private final JDA jda;
    private final String guild,channel;
    private final boolean source,talkback;
    private final BooleanSupplier owner;
    private EnumSet<SpeakingMode> previousSpeakingMode;
    public JdaVoiceTransport(JDA jda,String guild,String channel,boolean source,boolean talkback,BooleanSupplier owner){this.jda=jda;this.guild=guild;this.channel=channel;this.source=source;this.talkback=talkback;this.owner=owner;}
    public String channelId(){return channel;}
    public boolean ready(){
        var g=jda.getGuildById(guild);if(g==null||!owner.getAsBoolean())return false;
        var vc=g.getVoiceChannelById(channel);var vs=g.getSelfMember().getVoiceState();
        return vc!=null&&g.getSelfMember().hasPermission(vc,VoicePreflight.permissions(source,talkback))&&g.getAudioManager().getConnectionStatus()==ConnectionStatus.CONNECTED&&vs!=null&&vs.inAudioChannel()&&channel.equals(vs.getChannel().getId())&&(!vs.isGuildMuted()||(source&&!talkback));
    }
    public void connect(AudioSendHandler send,AudioReceiveHandler receive,ConnectionListener listener){
        if(!owner.getAsBoolean())throw new IllegalStateException("Voice reservation is no longer owned by this session.");
        var g=jda.getGuildById(guild);var vc=g==null?null:g.getVoiceChannelById(channel);
        if(vc==null)throw new IllegalStateException("Voice channel or identity unavailable.");
        if(!g.getSelfMember().hasPermission(vc,VoicePreflight.permissions(source,talkback)))throw new IllegalStateException("Voice identity is missing channel permissions.");
        var am = g.getAudioManager();
        if (!source || talkback) {
            previousSpeakingMode = am.getSpeakingMode();
            am.setSpeakingMode(SpeakingMode.VOICE, SpeakingMode.PRIORITY);
        }
        am.setSelfMuted(source && !talkback);
        am.setSelfDeafened(!source && !talkback);
        am.setSendingHandler(send);
        am.setReceivingHandler(receive);
        String bot = g.getSelfMember().getId();
        am.setConnectionListener(new ConnectionListener() {
            @Override
            public void onStatusChange(ConnectionStatus status) {
                LOG.info("Relay voice status: guild={} channel={} bot={} status={}", guild, channel, bot, status);
                if (listener != null) listener.onStatusChange(status);
            }

            @Override
            public void onPing(long ping) {
                if (listener != null) listener.onPing(ping);
            }

            @Override
            public void onUserSpeakingModeUpdate(User user, EnumSet<SpeakingMode> modes) {
                if (listener != null) listener.onUserSpeakingModeUpdate(user, modes);
            }

            @Override
            public void onUserSpeakingModeUpdate(UserSnowflake user, EnumSet<SpeakingMode> modes) {
                if (listener != null) listener.onUserSpeakingModeUpdate(user, modes);
            }
        });
        LOG.info("Relay voice join: guild={} channel={} bot={} source={} talkback={} speakingMode={}",
                guild, channel, bot, source, talkback, am.getSpeakingMode());
        try {
            am.openAudioConnection(vc);
        } catch (RuntimeException e) {
            LOG.warn("Relay voice join failed: guild={} channel={} bot={}", guild, channel, bot, e);
            throw e;
        }
    }
    public void close(){
        var g=jda.getGuildById(guild);if(g==null||!owner.getAsBoolean())return;
        var am=g.getAudioManager();am.setReceivingHandler(null);am.setSendingHandler(null);am.setConnectionListener(null);
        LOG.info("Relay voice close: guild={} channel={} bot={} status={}",
                guild, channel, g.getSelfMember().getId(), am.getConnectionStatus());
        try {
            am.closeAudioConnection();
        } finally {
            if (previousSpeakingMode != null) {
                am.setSpeakingMode(previousSpeakingMode);
                previousSpeakingMode = null;
            }
        }
    }
}
