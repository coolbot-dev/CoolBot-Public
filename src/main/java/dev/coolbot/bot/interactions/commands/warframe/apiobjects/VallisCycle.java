package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.awt.*;
import java.time.ZonedDateTime;

public class VallisCycle extends GenericCycle {

    boolean isWarm;

    @Override
    public ZonedDateTime getStartZoned() {
        // VallisCycle API doesn't include activation, so calculate it from expiry
        // Vallis cycles are approximately 20 minutes each (warm/cold cycle)
        try {
            return getExpiryZoned().minusMinutes(20);
        } catch (Exception e) {
            // If expiry parsing fails, return current time as fallback
            return ZonedDateTime.now();
        }
    }

    @Override
    public String getDescription() {
        // VallisCycle doesn't have activation in API, so only show end time
        try {
            return "> End time: <t:" + getExpiryZoned().toEpochSecond() + ":R>\n";
        } catch (Exception e) {
            return "";
        }
    }

    @Override
    public MessageEmbed asEmbed() {
        EmbedBuilder embedBuilder = asEmbedBuilder();
        embedBuilder.setTitle("Orb Vallis");
        StringBuilder description = new StringBuilder();
        try {
            description.append("It is currently **").append(isWarm ? "warm" : "cold").append("**\nIt will be **")
                    .append(isWarm ? "cold" : "warm").append("** <t:").append(getExpiryZoned().toEpochSecond()).append(":R>\n").append(getDescription());
        } catch (Exception e) {
            description.append("It is currently **").append(isWarm ? "warm" : "cold").append("**\n");
        }
        embedBuilder.setDescription(description);
        embedBuilder.setColor(new Color(50, 120, 180));

        return embedBuilder.build();
    }

    @Override
    public String getMessageName() {
        return "vallis-message";
    }
}
