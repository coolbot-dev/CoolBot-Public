package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

public class GenericCycle {
    private String id;
    private String expiry;
    private String activation;
    private String timeLeft;
    private String state;


    public ZonedDateTime getExpiryZoned() {
        if (expiry == null || expiry.isEmpty()) {
            throw new IllegalStateException("Expiry is null or empty for cycle: " + getId());
        }
        DateTimeFormatter f = DateTimeFormatter.ISO_DATE_TIME;
        return ZonedDateTime.parse(expiry, f);
    }

    public ZonedDateTime getStartZoned() {
        if (activation == null || activation.isEmpty()) {
            // If activation is missing (like for VallisCycle), calculate from expiry
            // This is a fallback - subclasses should override this method
            if (expiry != null && !expiry.isEmpty()) {
                // Assume 20 minute cycles as default
                return getExpiryZoned().minusMinutes(20);
            }
            throw new IllegalStateException("Activation is null and cannot be calculated for cycle: " + getId());
        }
        DateTimeFormatter f = DateTimeFormatter.ISO_DATE_TIME;
        return ZonedDateTime.parse(activation, f);
    }

    public String getId() {
        return id;
    }

    public String getState() {
        return state;
    }

    public String getTimeLeft() {
        return timeLeft;
    }

    @Override
    public String toString() {
        return "GenericCycle{" +
                "id='" + id + '\'' +
                ", expiry=" + expiry +
                ", activation=" + activation +
                ", timeLeft='" + timeLeft + '\'' +
                ", state='" + state + '\'' +
                '}';
    }

    public String getMessageName() {
        return "generic-message";
    }

    public EmbedBuilder asEmbedBuilder() {
        EmbedBuilder builder = EmbedUtils.getBuilder();
        String className = this.getClass().getSimpleName();
        builder.setTitle(className.substring(0, className.indexOf("Cycle")));

        builder.setFooter(id);
        return builder;
    }

    public MessageEmbed asEmbed() {
        return asEmbedBuilder().build();
    }

    public String getDescription() {
        return "> Start time: <t:" + getStartZoned().toEpochSecond() + ":R>\n" +
                "> End time: <t:" + getExpiryZoned().toEpochSecond() + ":R>\n";
    }


}

