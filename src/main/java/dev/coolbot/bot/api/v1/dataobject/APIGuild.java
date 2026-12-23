package dev.coolbot.bot.api.v1.dataobject;

import net.dv8tion.jda.api.entities.Guild;

public class APIGuild extends APIObject {
    String icon_url;
    String banner_url;
    APIMember owner;
    String member_count;
    String channel_count;
    String role_count;


    public APIGuild(Guild guild) {
        this(guild, APIObjectType.GUILD);
    }

    public APIGuild(Guild guild, APIObjectType type) {
        super(guild.getId(), guild.getName(), type);
        this.icon_url = guild.getIconUrl();
        owner = new APIMember(guild.getOwner());
        banner_url = guild.getBannerUrl();
        member_count = String.valueOf(guild.getMemberCount());
        channel_count = String.valueOf(guild.getChannels().size());
        role_count = String.valueOf(guild.getRoles().size());

    }
}
