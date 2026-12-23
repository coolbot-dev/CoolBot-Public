package dev.coolbot.bot.api.v1.dataobject;

import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.entities.channel.attribute.ICategorizableChannel;

public class APIChannel extends APIObject {
    ChannelType channel_type;
    String parent_category_id;

    public APIChannel(GuildChannel channel) {
        super(channel.getId(), channel.getName(), APIObjectType.CHANNEL);
        this.channel_type = channel.getType();
        if (channel instanceof ICategorizableChannel categorizableChannel) {
            this.parent_category_id = categorizableChannel.getParentCategoryId();
        }
    }

}
