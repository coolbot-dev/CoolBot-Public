package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;

public class VoidTrader {
    TraderItem[] inventory;
    private String id;
    private String activation;
    private String expiry;
    private boolean active;
    private String location;

    public String getId() {
        return id;
    }

    public boolean isActive() {
        return active;
    }

    public MessageEmbed asEmbed() {
        EmbedBuilder builder = EmbedUtils.getBuilder();
        builder.setTitle("Baro Ki'Teer");
        StringBuilder description = new StringBuilder();
        builder.setThumbnail("https://raw.githubusercontent.com/WFCD/genesis-assets/master/img/baro.png");
        if (isActive()) {
            description.append("Currently at **").append(getLocation()).append("**, leaving <t:").append(getExpiryZoned().toEpochSecond()).append(":R>\nItems:\n");
            for (VoidTrader.TraderItem traderItem : getInventory()) {
                description.append("- ").append(traderItem.getItem()).append(" for ").append(traderItem.getCredits()).append(" credits, ").append(traderItem.getDucats()).append(" ducats\n");
            }
        } else {
            description.append("Arrives at **").append(getLocation()).append("** <t:").append(getStartZoned().toEpochSecond()).append(":R>");
        }
        builder.setFooter(id);
        builder.setDescription(description);
        return builder.build();
    }

    public TraderItem[] getInventory() {
        return inventory;
    }

    public String getLocation() {
        return location;
    }

    public ZonedDateTime getExpiryZoned() {
        DateTimeFormatter f = DateTimeFormatter.ISO_DATE_TIME;
        return ZonedDateTime.parse(expiry, f);
    }

    public ZonedDateTime getStartZoned() {
        DateTimeFormatter f = DateTimeFormatter.ISO_DATE_TIME;
        return ZonedDateTime.parse(activation, f);
    }

    @Override
    public String toString() {
        return "VoidTrader{" +
                "id='" + id + '\'' +
                ", activation='" + activation + '\'' +
                ", expiry='" + expiry + '\'' +
                ", active=" + active +
                ", location='" + location + '\'' +
                ", inventory=" + Arrays.toString(inventory) +
                '}';
    }

    public static class TraderItem {
        private String item;
        private int ducats;
        private int credits;

        public String getItem() {
            return item;
        }

        public int getDucats() {
            return ducats;
        }

        public int getCredits() {
            return credits;
        }

        @Override
        public String toString() {
            return "TraderItem{" +
                    "item='" + item + '\'' +
                    ", ducats=" + ducats +
                    ", credits=" + credits +
                    '}';
        }
    }


}

