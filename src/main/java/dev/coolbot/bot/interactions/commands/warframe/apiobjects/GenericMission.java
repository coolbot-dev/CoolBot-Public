package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

public class GenericMission {
    private String id;
    private String activation;
    private String expiry;

    public ZonedDateTime getExpiryZoned() {
        if (expiry == null || expiry.isEmpty()) {
            throw new IllegalStateException("Expiry is null or empty for mission: " + getId());
        }
        DateTimeFormatter f = DateTimeFormatter.ISO_DATE_TIME;
        return ZonedDateTime.parse(expiry, f);
    }

    public ZonedDateTime getStartZoned() {
        if (activation == null || activation.isEmpty()) {
            throw new IllegalStateException("Activation is null or empty for mission: " + getId());
        }
        DateTimeFormatter f = DateTimeFormatter.ISO_DATE_TIME;
        return ZonedDateTime.parse(activation, f);
    }

    public String getId() {
        if (id == null || id.isEmpty()) {
            return "";
        }
        if (id.length() > 32) {
            return id.substring(0, 32);
        }
        return id;
    }

    public String getName() {
        return getClass().getSimpleName().toLowerCase();
    }

    public MessageEmbed asEmbed() {
        return EmbedUtils.getBuilder().setTitle("default").setFooter(getId()).build();
    }
}
