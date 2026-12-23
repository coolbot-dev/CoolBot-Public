package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.awt.*;

public class CambionCycle extends GenericCycle {
    // Note: 'active' field is deprecated in API - use getState() instead
    // Keeping field for backward compatibility with old JSON, but never accessing it directly

    @Override
    public MessageEmbed asEmbed() {
        EmbedBuilder embedBuilder = asEmbedBuilder();
        embedBuilder.setTitle("Cambion Drift");
        StringBuilder description = new StringBuilder();
        
        // Use state field from GenericCycle (from API response)
        // The API provides "state": "vome" or "fass", not "active"
        String currentState = getState();
        
        // Fallback to default if state is null or empty
        if (currentState == null || currentState.isEmpty()) {
            currentState = "vome"; // Default fallback
        }
        
        // Determine if current state is vome (opposite is fass)
        boolean isVome = "vome".equalsIgnoreCase(currentState);
        
        try {
            description.append("It is currently **").append(currentState).append("**\nIt will be **")
                    .append(isVome ? "fass" : "vome").append("** <t:").append(getExpiryZoned().toEpochSecond()).append(":R>\n").append(getDescription());
        } catch (Exception e) {
            // Handle expiry parsing errors
            description.append("It is currently **").append(currentState).append("**\n");
        }
        embedBuilder.setDescription(description);
        embedBuilder.setColor(new Color(150, 50, 80));

        return embedBuilder.build();
    }

    @Override
    public String getMessageName() {
        return "cambion-message";
    }
}
