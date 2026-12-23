package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.LocalizationUtils;
import dev.coolbot.bot.db.objects.LocalizationSuggestion;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.EmbedBuilder;

import java.awt.Color;
import java.util.Date;

/**
 * Button handler for denying localization suggestions.
 */
public class LocalizationDenyButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        try {
            // Parse button ID: "localization_deny:SNOWFLAKE_ID"
            String[] parts = ctx.getEvent().getButton().getCustomId().split(":");
            if (parts.length != 2) {
                ctx.respond("Invalid button configuration!", true);
                return;
            }
            
            String suggestionId = parts[1];
            LocalizationSuggestion suggestion = LocalizationUtils.findSuggestionById(suggestionId);
            
            if (suggestion == null) {
                ctx.respond("Suggestion not found!", true);
                return;
            }
            
            // Check if already processed
            if (!suggestion.getStatus().equals("pending")) {
                ctx.respond("This suggestion has already been " + suggestion.getStatus() + "!", true);
                return;
            }
            
            // Update suggestion status
            suggestion.setStatus("rejected")
                .setReviewedBy(ctx.getAuthorId())
                .setReviewedAt(new Date())
                .updateSelf();
            
            // Edit approval message
            EmbedBuilder deniedEmbed = EmbedUtils.getBuilder();
            deniedEmbed.setTitle("Localization Denied")
                .addField("Key", "`" + suggestion.getKey() + "`", false)
                .addField("Suggested Value", suggestion.getSuggestedValue(), false)
                .addField("Category", suggestion.getCategory().toUpperCase(), true)
                .addField("Denied by", ctx.getUser().getName(), false)
                .setColor(Color.RED)
                .setFooter("Denied • " + new Date().toString());
            
            ctx.getEvent().editMessageEmbeds(deniedEmbed.build())
                .setComponents() // Remove buttons
                .queue();
            
            // Notify submitter
            notifySubmitter(suggestion, false, ctx.getUser().getName());
            
            Log.info("Localization denied: " + suggestion.getKey() + " by " + ctx.getUser().getName());
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.respond("Failed to deny localization: " + e.getMessage(), true);
        }
    }
    
    /**
     * Notifies the submitter that their suggestion was denied
     */
    private void notifySubmitter(LocalizationSuggestion suggestion, boolean approved, String reviewerTag) {
        try {
            Bot.jda.retrieveUserById(suggestion.getSubmittedBy()).queue(submitter -> {
                submitter.openPrivateChannel().queue(dm -> {
                    EmbedBuilder embed = EmbedUtils.getBuilder();
                    
                    embed.setTitle("Localization Suggestion Denied")
                        .addField("Key", "`" + suggestion.getKey() + "`", false)
                        .addField("Suggested Value", suggestion.getSuggestedValue(), false)
                        .addField("Category", suggestion.getCategory().toUpperCase(), true)
                        .setDescription("Your localization suggestion was denied by " + reviewerTag + ".\n\n" +
                                      "If you believe this was an error, you may submit a new suggestion.")
                        .setColor(Color.RED);
                    
                    dm.sendMessageEmbeds(embed.build()).queue(
                        msg -> Log.info("Notified submitter of localization denial"),
                        error -> Log.error("Failed to notify submitter: " + error.getMessage())
                    );
                }, error -> Log.error("Failed to open DM with submitter: " + error.getMessage()));
            }, error -> Log.error("Failed to retrieve submitter user: " + error.getMessage()));
        } catch (Exception e) {
            Log.error("Error notifying submitter: " + e.getMessage());
        }
    }
    
    @Override
    public String getName() {
        return "localization_deny";
    }
    
    @Override
    public boolean canDefer() {
        return false;
    }
}

