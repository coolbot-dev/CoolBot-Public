package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.awt.*;

public class CetusCycle extends GenericCycle {
    boolean isDay;
    String isCetus;
    String shortString;

    @Override
    public MessageEmbed asEmbed() {
        EmbedBuilder embedBuilder = asEmbedBuilder();
        embedBuilder.setTitle("Plains of Eidolon");
        StringBuilder description = new StringBuilder();
        description.append("It is currently **").append(isDay ? "day" : "night").append("**\nIt will be **")
                .append(isDay ? "night" : "day").append("** ").append("<t:").append(getExpiryZoned().toEpochSecond()).append(":R>\n").append(getDescription());
        embedBuilder.setDescription(description);
        embedBuilder.setDescription(description);
        embedBuilder.setColor(new Color(120, 120, 90));

        return embedBuilder.build();
    }

    @Override
    public String getMessageName() {
        return "cetus-message";
    }
}