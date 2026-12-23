package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.LocalizationUtils;
import dev.coolbot.bot.db.objects.LocalizationEntry;
import dev.coolbot.bot.db.objects.LocalizationSuggestion;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.EmbedBuilder;

import java.awt.Color;
import java.util.Date;
import java.util.UUID;

/**
 * Button handler for approving localization suggestions.
 */
public class LocalizationApproveButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        try {
            // Parse button ID: "localization_approve:SNOWFLAKE_ID"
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
            
            // Create or update approved entry
            String entrySnowflake = UUID.randomUUID().toString();
            LocalizationEntry entry = new LocalizationEntry(entrySnowflake);
            entry.setKey(suggestion.getKey())
                .setValue(suggestion.getSuggestedValue())
                .setCategory(suggestion.getCategory())
                .setSource("user_submission")
                .setSubmittedBy(suggestion.getSubmittedBy())
                .setApprovedBy(ctx.getAuthorId());
            entry.updateSelf();
            
            // Update suggestion status
            suggestion.setStatus("approved")
                .setReviewedBy(ctx.getAuthorId())
                .setReviewedAt(new Date())
                .updateSelf();
            
            // Edit approval message
            EmbedBuilder approvedEmbed = EmbedUtils.getBuilder();
            approvedEmbed.setTitle("Localization Approved")
                .addField("Key", "`" + suggestion.getKey() + "`", false)
                .addField("Value", suggestion.getSuggestedValue(), false)
                .addField("Category", suggestion.getCategory().toUpperCase(), true)
                .addField("Approved by", ctx.getUser().getName(), false)
                .setColor(Color.GREEN)
                .setFooter("Approved • " + new Date().toString());
            
            ctx.getEvent().editMessageEmbeds(approvedEmbed.build())
                .setComponents() // Remove buttons
                .queue();
            
            // Notify submitter
            notifySubmitter(suggestion, true, ctx.getUser().getName());
            
            Log.info("Localization approved: " + suggestion.getKey() + " -> " + suggestion.getSuggestedValue() + " by " + ctx.getUser().getName());
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.respond("Failed to approve localization: " + e.getMessage(), true);
        }
    }
    
    /**
     * Notifies the submitter that their suggestion was approved/denied
     */
    private void notifySubmitter(LocalizationSuggestion suggestion, boolean approved, String reviewerTag) {
        try {
            Bot.jda.retrieveUserById(suggestion.getSubmittedBy()).queue(submitter -> {
                submitter.openPrivateChannel().queue(dm -> {
                    EmbedBuilder embed = EmbedUtils.getBuilder();
                    
                    if (approved) {
                        embed.setTitle("Localization Suggestion Approved")
                            .addField("Key", "`" + suggestion.getKey() + "`", false)
                            .addField("Value", suggestion.getSuggestedValue(), false)
                            .addField("Category", suggestion.getCategory().toUpperCase(), true)
                            .setDescription("Your localization suggestion has been approved by " + reviewerTag + "!")
                            .setColor(Color.GREEN);
                    } else {
                        embed.setTitle("Localization Suggestion Denied")
                            .addField("Key", "`" + suggestion.getKey() + "`", false)
                            .addField("Suggested Value", suggestion.getSuggestedValue(), false)
                            .addField("Category", suggestion.getCategory().toUpperCase(), true)
                            .setDescription("Your localization suggestion was denied by " + reviewerTag + ".")
                            .setColor(Color.RED);
                    }
                    
                    dm.sendMessageEmbeds(embed.build()).queue(
                        msg -> Log.info("Notified submitter of localization decision"),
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
        return "localization_approve";
    }
    
    @Override
    public boolean canDefer() {
        return false;
    }
}

