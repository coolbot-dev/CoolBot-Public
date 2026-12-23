package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.awt.*;
import java.util.Arrays;

public class ArchonHunt extends GenericMission {
    private String boss;
    private ArchonMission[] missions;

    @Override
    public MessageEmbed asEmbed() {
        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.setTitle("Archon Hunt");
        eb.setColor(new Color(137, 35, 35));

        eb.setThumbnail("https://raw.githubusercontent.com/WFCD/genesis-assets/master/img/narmer.png");
        StringBuilder description = new StringBuilder();
        description.append("> Boss: **").append(boss).append("**\n");
        for (ArchonMission mission : missions) {
            description.append(mission.toString()).append("\n");
        }
        description.append("Expires ").append("<t:").append(getExpiryZoned().toEpochSecond()).append(":R>");
        eb.setDescription(description.toString());
        eb.setFooter(getId());
        return eb.build();
    }

    @Override
    public String toString() {
        return "ArchonHunt{" +
                "boss='" + boss + '\'' +
                ", missions=" + Arrays.toString(missions) +
                '}';
    }

    public static class ArchonMission {
        String node;
        String type;
        boolean nightmare;

        @Override
        public String toString() {
            return "**" + type + "** at **" + node + "** " + (nightmare ? "(Nightmare)" : "");
        }
    }
}
