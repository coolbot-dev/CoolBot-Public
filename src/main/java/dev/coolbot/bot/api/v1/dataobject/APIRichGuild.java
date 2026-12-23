package dev.coolbot.bot.api.v1.dataobject;

import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;

import java.util.ArrayList;
import java.util.List;

public class APIRichGuild extends APIGuild {

    List<APIRole> roles;
    List<APIMember> members;
    List<APIChannel> channels;
    List<APIChannel> textChannels;
    List<APIChannel> voiceChannels;
    List<APIChannel> categoryChannels;
    List<APIChannel> forumChannels;

    public APIRichGuild(Guild guild, Member requestingMember) {
        super(guild, APIObjectType.RICH_GUILD);
        roles = new ArrayList<>();
        members = new ArrayList<>();
        channels = new ArrayList<>();
        textChannels = new ArrayList<>();
        voiceChannels = new ArrayList<>();
        categoryChannels = new ArrayList<>();
        forumChannels = new ArrayList<>();
        guild.getRoles().stream().forEach(role -> {
            if(role.isManaged() || role.isPublicRole()){
                return;
            }
            roles.add(new APIRole(role, false));
        });
        //guild.getMembers().forEach(member -> members.add(new APIMember(member)));
        for (GuildChannel channel : guild.getChannels()) {
            boolean canViewChannel = requestingMember != null && requestingMember.hasAccess(channel);
            if (!canViewChannel) {
                continue;
            }

            APIChannel apiChannel = new APIChannel(channel);
            channels.add(apiChannel);

            if(channel.getType() == ChannelType.TEXT){
                textChannels.add(apiChannel);
            }
            if(channel.getType() == ChannelType.VOICE){
                voiceChannels.add(apiChannel);
            }
            if(channel.getType() == ChannelType.CATEGORY){
                categoryChannels.add(apiChannel);
            }
            if(channel.getType() == ChannelType.FORUM){
                forumChannels.add(apiChannel);
            }
        }

    }
}

