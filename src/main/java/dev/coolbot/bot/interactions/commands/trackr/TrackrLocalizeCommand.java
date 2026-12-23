package dev.coolbot.bot.interactions.commands.trackr;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.BotConfig;
import dev.coolbot.bot.db.objects.LocalizationSuggestion;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.LocalizationService;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.actionrow.ActionRow;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Discord command for users to submit localization suggestions.
 * Usage: /trackr localize key:"item_Name20mm_Tungsten" value:"20mm Tungsten Round" category:"weapon"
 */
public class TrackrLocalizeCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) {
        String key = ctx.getOptions("key").getAsString().trim();
        String value = ctx.getOptions("value").getAsString().trim();
        String category = ctx.getOptions("category").getAsString();
        
        // Validate key format (alphanumeric and underscores only)
        if (!key.matches("^[A-Za-z0-9_]+$")) {
            ctx.respondE("Invalid key format! Keys must contain only letters, numbers, and underscores.");
            return;
        }
        
        // Validate value is not empty
        if (value.isEmpty() || value.length() > 200) {
            ctx.respondE("Invalid value! Must be 1-200 characters.");
            return;
        }
        
        // Get current localized value
        String currentValue = category.equals("weapon") 
            ? LocalizationService.getWeaponName(key)
            : LocalizationService.getVehicleName(key);
        
        // Create suggestion
        String snowflakeID = UUID.randomUUID().toString();
        LocalizationSuggestion suggestion = new LocalizationSuggestion(snowflakeID);
        suggestion.setKey(key)
            .setSuggestedValue(value)
            .setCategory(category)
            .setCurrentValue(currentValue)
            .setSubmittedBy(ctx.getUser().getId())
            .setStatus("pending");
        
        suggestion.updateSelf();
        
        // Notify admins
        notifyAdmins(suggestion, ctx.getUser());
        
        // Respond to user
        ctx.respond("Localization suggestion submitted for review!\n" +
                    "**Key:** `" + key + "`\n" +
                    "**Current:** " + currentValue + "\n" +
                    "**Suggested:** " + value + "\n\n" +
                    "Admins will be notified for approval.", true);
    }
    
    /**
     * Sends DMs to all bot owners/admins with approval buttons
     */
    private void notifyAdmins(LocalizationSuggestion suggestion, User submitter) {
        // Get bot owner IDs from config
        List<String> adminIds = new ArrayList<>();
        try {
            // Try to get owner IDs from BotConfig
            String ownerId = Bot.config.getOwnerID();
            if (ownerId != null && !ownerId.isEmpty()) {
                adminIds.add(ownerId);
            }
        } catch (Exception e) {
            Log.error("Failed to get owner ID from BotConfig: " + e.getMessage());
            return;
        }
        
        if (adminIds.isEmpty()) {
            Log.error("No admin IDs configured for localization approvals!");
            return;
        }
        
        // Create embed
        EmbedBuilder embed = EmbedUtils.getBuilder();
        embed.setTitle("New Localization Suggestion")
            .addField("Key", "`" + suggestion.getKey() + "`", false)
            .addField("Category", suggestion.getCategory().toUpperCase(), true)
            .addField("Current Value", suggestion.getCurrentValue(), false)
            .addField("Suggested Value", suggestion.getSuggestedValue(), false)
            .addField("Submitted by", submitter.getName() + " (" + submitter.getId() + ")", false)
            .setColor(Color.YELLOW)
            .setFooter("Suggestion ID: " + suggestion.getSnowflakeID());
        
        // Create buttons
        Button approve = Button.success("localization_approve:" + suggestion.getSnowflakeID(), "Approve");
        Button deny = Button.danger("localization_deny:" + suggestion.getSnowflakeID(), "Deny");
        
        // Send DM to each admin
        for (String adminId : adminIds) {
            try {
                Bot.jda.retrieveUserById(adminId).queue(admin -> {
                    admin.openPrivateChannel().queue(dm -> {
                        dm.sendMessageEmbeds(embed.build())
                            .setComponents(ActionRow.of(approve, deny))
                            .queue(
                                msg -> {
                                    // Store message ID for later editing
                                    suggestion.setDmMessageId(msg.getId()).updateSelf();
                                    Log.info("Sent localization approval DM to admin: " + admin.getName());
                                },
                                error -> {
                                    Log.error("Failed to send localization DM to admin: " + error.getMessage());
                                }
                            );
                    }, error -> {
                        Log.error("Failed to open DM channel with admin " + adminId + ": " + error.getMessage());
                    });
                }, error -> {
                    Log.error("Failed to retrieve admin user " + adminId + ": " + error.getMessage());
                });
            } catch (Exception e) {
                Log.error("Error notifying admin " + adminId + ": " + e.getMessage());
            }
        }
    }
    
    @Override
    public String getName() {
        return "trackr localize";
    }
    
    @Override
    public String category() {
        return "Trackr";
    }
    
    @Override
    public String getHelp() {
        return "Submit a localization suggestion for a weapon or vehicle name.\n" +
               "Usage: /trackr localize key:<internal_key> value:<display_name> category:<weapon|vehicle>";
    }
    
    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.STRING, "key", "Internal key (e.g., none_lmg_ballistic or behr_rifle_ballistic_01_contestedzonereward)", true),
            new OptionData(OptionType.STRING, "value", "Display name", true),
            new OptionData(OptionType.STRING, "category", "Category", true)
                .addChoice("Weapon", "weapon")
                .addChoice("Vehicle", "vehicle")
        );
    }
}

