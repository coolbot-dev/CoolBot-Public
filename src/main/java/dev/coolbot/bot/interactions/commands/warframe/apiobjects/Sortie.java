package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.awt.*;
import java.util.Arrays;

import static dev.coolbot.bot.utils.GeneralUtils.getTime;

public class Sortie extends GenericMission {
    private SortieMission[] variants;
    private String faction;
    private String boss;


    public EmbedBuilder getSortie() {
        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.setTitle("Current Sortie");
        eb.setColor(Color.RED);
        eb.addField("End Time", "<t:" + getExpiryZoned().toEpochSecond() + ":R>", false);
        eb.setThumbnail("https://cdn.warframestat.us/genesis/img/sortie.png");

        for (SortieMission m : variants) {
            for (MessageEmbed.Field field : m.getMission().getFields()) {
                eb.addField(field);
            }
        }
        eb.setFooter("Requested at: " + getTime());
        return eb;
    }

    @Override
    public MessageEmbed asEmbed() {
        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.setTitle("Sortie");
        eb.setColor(new Color(137, 35, 35));

        eb.setThumbnail("https://raw.githubusercontent.com/WFCD/genesis-assets/master/img/sortie.png");
        StringBuilder description = new StringBuilder();
        description.append("> Faction: **").append(faction).append("**\n> Boss: **").append(boss).append("**\n");
        for (SortieMission mission : variants) {
            description.append(mission.toString()).append("\n");
        }
        description.append("Expires ").append("<t:").append(getExpiryZoned().toEpochSecond()).append(":R>");
        eb.setDescription(description.toString());
        eb.setFooter(getId());
        return eb.build();
    }

    @Override
    public String toString() {
        return "Sortie{" +
                "variants=" + Arrays.toString(variants) +
                ", faction='" + faction + '\'' +
                ", boss='" + boss + '\'' +
                '}';
    }

    public static class SortieMission {
        private String missionType;
        private String modifier;
        private String modifierDescription;
        private String node;


        public EmbedBuilder getMission() {
            EmbedBuilder eb = EmbedUtils.getBuilder();
            eb.addField("Mission", node + ", " + missionType, false);
            eb.addField("Modifier", modifier + " : " + modifierDescription, false);
            return eb;
        }

        @Override
        public String toString() {
            return "**" + missionType + "** at **" + node + "** \n> " + modifier + "\n> " + modifierDescription;
        }
    }
}
