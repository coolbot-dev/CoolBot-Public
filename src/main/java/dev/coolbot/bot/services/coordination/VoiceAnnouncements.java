package dev.coolbot.bot.services.coordination;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import java.util.Collections;

/** Notices stay in the participating channel's own text chat; no private channel names leak into public logs. */
public final class VoiceAnnouncements {
    private VoiceAnnouncements(){}
    public static void send(Guild guild,String channelId,String text){
        try {
        if(guild==null)return;var channel=guild.getVoiceChannelById(channelId);
        if(channel==null||!guild.getSelfMember().hasPermission(channel,Permission.VIEW_CHANNEL,Permission.MESSAGE_SEND))return;
        channel.sendMessage(text).setAllowedMentions(Collections.emptyList()).queue(ignored->{},failure->{});
        }catch(RuntimeException unavailable){/* A notice must never block media shutdown or ownership release. */}
    }
}
