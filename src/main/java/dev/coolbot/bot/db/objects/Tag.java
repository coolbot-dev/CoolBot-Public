package dev.coolbot.bot.db.objects;

import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.time.ZonedDateTime;
import java.util.Random;

public class Tag {
    public String ownerID;
    public String name;
    public String content;
    public int usages;
    public String title;

    public Tag(String ownerID, String name, String title, String content) {
        this.ownerID = ownerID;
        this.name = name;
        this.content = content;
        this.title = title;
        this.usages = 1;
    }

    @Override
    public String toString() {
        return "**" + name + "**\n" + content;
    }

    public MessageEmbed toEmbed(String name) {
        EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
        embedBuilder.setColor(new Random().nextInt() * Integer.MAX_VALUE);
        embedBuilder.setFooter("Requested by " + name);
        embedBuilder.setTimestamp(ZonedDateTime.now());
        embedBuilder.setTitle(title);
        embedBuilder.setDescription(content);
        return embedBuilder.build();
    }

    public boolean isEmbed() {
        return title != null;
    }
}
