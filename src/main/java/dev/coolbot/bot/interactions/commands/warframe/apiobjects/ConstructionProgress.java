package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.awt.*;

public class ConstructionProgress {
    private String id;
    private String fomorianProgress;
    private String razorbackProgress;

    public MessageEmbed asEmbed() {
        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.setTitle("Construction Progress");
        eb.setColor(new Color(59, 154, 67));
        eb.setDescription(new StringBuilder("> Fomorian at ").append(fomorianProgress).append("%\n> Razorback at ").append(razorbackProgress).append("%"));
        String footer = id != null ? id : "";
        if (id != null) {
            int dotIndex = id.indexOf(".");
            if (dotIndex > 0) {
                footer = id.substring(0, dotIndex);
            }
        }
        eb.setFooter(footer);
        return eb.build();
    }

    public String getId() {
        return id;
    }
}
