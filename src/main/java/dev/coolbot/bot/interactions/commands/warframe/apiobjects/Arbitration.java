package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.awt.*;

public class Arbitration extends GenericMission {
    private String enemy;
    private String type;
    private boolean archwing;
    private boolean sharkwing;
    private String node;


    public EmbedBuilder getArbitration() {
        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.setTitle("Arbitration");
        eb.setThumbnail("https://raw.githubusercontent.com/WFCD/genesis-assets/master/img/arbitrations.png");
        eb.setColor(new Color(18, 18, 66));
        String description = "**" + type + "** against **" + enemy + "** at **" + node + "**" +
                "\nExpires " + "<t:" + getExpiryZoned().toEpochSecond() + ":R>";
        eb.setDescription(description);

        eb.setFooter(getId());
        return eb;
    }

    @Override
    public MessageEmbed asEmbed() {
        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.setTitle("Arbitration");
        eb.setThumbnail("https://raw.githubusercontent.com/WFCD/genesis-assets/master/img/arbitrations.png");
        eb.setColor(new Color(18, 18, 66));
        StringBuilder description = new StringBuilder();
        
        // Check if we have valid data (not placeholder data)
        boolean hasValidData = type != null && !type.isEmpty() && 
                              enemy != null && !enemy.isEmpty() && 
                              !enemy.equals("Tenno") && // "Tenno" appears to be a placeholder
                              node != null && !node.isEmpty() && 
                              !node.equals("SolNode000"); // "SolNode000" is a placeholder node
        
        if (!hasValidData) {
            description.append("No active Arbitration available");
        } else {
            description.append("**").append(type).append("** against **")
                    .append(enemy).append("** at **")
                    .append(node).append("**");
        }
        
        try {
            String expiryText = "\nExpires <t:" + getExpiryZoned().toEpochSecond() + ":R>";
            description.append(expiryText);
        } catch (Exception e) {
            // Only show expiry if we have valid data
            if (hasValidData) {
                description.append("\nExpires: Invalid date");
            }
        }
        
        eb.setDescription(description.toString());
        String footerId = getId();
        if (footerId != null && !footerId.isEmpty()) {
            eb.setFooter(footerId);
        }
        return eb.build();
    }


    @Override
    public String toString() {
        return "Arbitration{" +
                "enemy='" + enemy + '\'' +
                ", type='" + type + '\'' +
                ", archwing=" + archwing +
                ", sharkwing=" + sharkwing +
                ", node='" + node + '\'' +
                '}';
    }
}
