package dev.coolbot.bot.managers.guild.guildsync;

import net.dv8tion.jda.api.entities.Message;

import java.util.ArrayList;
import java.util.List;

public class GuildSyncMessage {

    String snowflakeID;
    String channelID;
    String guildID;
    String authorID;
    String authorName;
    String authorAvatarURL;
    String contentRaw;
    List<String> attachmentURLs;
    String guildName;

    public GuildSyncMessage(Message message) {
        this.snowflakeID = message.getId();
        this.guildID = message.getGuild().getId();
        this.authorID = message.getAuthor().getId();
        this.authorName = message.getAuthor().getName();
        this.authorAvatarURL = message.getAuthor().getAvatarUrl();
        this.contentRaw = message.getContentRaw();
        this.attachmentURLs = new ArrayList<>();
        this.channelID = message.getChannel().getId();
        message.getAttachments().forEach((e) -> attachmentURLs.add(e.getUrl()));
        this.guildName = message.getGuild().getName();
    }
}
