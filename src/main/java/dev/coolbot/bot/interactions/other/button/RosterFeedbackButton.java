package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterFeedbackUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import net.dv8tion.jda.api.components.Component;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.selections.SelectOption;
import net.dv8tion.jda.api.components.textinput.TextInput;
import net.dv8tion.jda.api.components.textinput.TextInputStyle;
import net.dv8tion.jda.api.modals.Modal;
import net.dv8tion.jda.internal.components.selections.StringSelectMenuImpl;

import java.util.List;
import java.util.Optional;

public class RosterFeedbackButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        // Parse: roster_feedback:rosterId:guildId:userId
        String[] parts = ctx.getEvent().getButton().getCustomId().split(":");
        if (parts.length != 4) {
            ctx.respond("Invalid button configuration!", true);
            return;
        }

        String rosterId = parts[1];
        String guildId = parts[2];
        String userId = parts[3];
        
        // Get user ID from context (works in DM)
        String actualUserId = ctx.getEvent().getUser().getId();
        
        // Verify the user clicking is the intended recipient
        if (!actualUserId.equals(userId)) {
            ctx.respond("This feedback request was not sent to you!", true);
            return;
        }
        
        // Check if roster exists (try both active and archived)
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        if (rosterOpt.isEmpty()) {
            rosterOpt = DBUtils.findArchiveRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                ctx.respond("Roster not found!", true);
                return;
            }
        }
        
        Roster roster = rosterOpt.get();
        
        // Check if user already submitted feedback
        if (RosterFeedbackUtils.hasFeedback(actualUserId, rosterId)) {
            ctx.respond("You have already submitted feedback for this roster!", true);
            return;
        }
        
        // Create modal with rating select and comment text input
        // Pass userId in modal ID since we're in DM context
        Modal.Builder modal = Modal.create("roster_feedback_modal:" + rosterId + ":" + actualUserId, "Rate: " + roster.getName());
        
        // Star rating select menu (1-5)
        StringSelectMenuImpl ratingSelect = new StringSelectMenuImpl(
            "feedback_rating",
            1, // order
            "Select rating",
            1, 1, false,
            List.of(
                SelectOption.of("⭐ 1 - Poor", "1"),
                SelectOption.of("⭐⭐ 2 - Below Average", "2"),
                SelectOption.of("⭐⭐⭐ 3 - Average", "3"),
                SelectOption.of("⭐⭐⭐⭐ 4 - Good", "4"),
                SelectOption.of("⭐⭐⭐⭐⭐ 5 - Excellent", "5")
            ),
            true // required
        );
        
        modal.addComponents(Label.of("Rating (Required)", ratingSelect));
        
        // Optional comment
        TextInput commentInput = TextInput.create("feedback_comment", TextInputStyle.PARAGRAPH)
            .setPlaceholder("Share your thoughts about the event...")
            .setRequired(false)
            .setMaxLength(1000)
            .build();
        
        modal.addComponents(Label.of("Comments", commentInput));
        
        ctx.getEvent().replyModal(modal.build()).queue();
    }

    @Override
    public String getName() {
        return "roster_feedback";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}

