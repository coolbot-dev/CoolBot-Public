package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.db.dbutils.RosterFeedbackUtils;
import dev.coolbot.bot.db.objects.RosterFeedback;
import dev.coolbot.bot.interactions.other.handler.IModalInteraction;
import dev.coolbot.bot.interactions.other.handler.ModalInteractionContext;
import dev.coolbot.bot.utils.Log;

import java.util.Optional;

public class RosterFeedbackModal implements IModalInteraction {

    @Override
    public void handle(ModalInteractionContext ctx) {
        try {
            // Parse: roster_feedback_modal:rosterId:userId
            String rosterId = ctx.getArg(1);
            String userId = ctx.getArg(2);
            
            // Get actual user ID from context (works in DM)
            String actualUserId = ctx.getEvent().getUser().getId();
            
            // Verify the user submitting is the intended recipient
            if (!actualUserId.equals(userId)) {
                ctx.respond("This feedback form was not sent to you!");
                return;
            }
            
            // Get rating from select menu
            Optional<String> ratingOpt = Optional.of(ctx.getRawValue("feedback_rating").getAsStringList().getFirst());
            if (ratingOpt.isEmpty()) {
                ctx.respond("Please select a rating!");
                return;
            }
            
            int rating;
            try {
                rating = Integer.parseInt(ratingOpt.get());
                if (rating < 1 || rating > 5) {
                    ctx.respond("Invalid rating! Please select a value between 1 and 5.");
                    return;
                }
            } catch (NumberFormatException e) {
                ctx.respond("Invalid rating format!");
                return;
            }
            
            // Get optional comment
            String comment = null;
            Optional<String> commentOpt = ctx.getValue("feedback_comment");
            if (commentOpt.isPresent() && !commentOpt.get().trim().isEmpty()) {
                comment = commentOpt.get().trim();
            }
            
            // Check if user already submitted feedback (double-check)
            if (RosterFeedbackUtils.hasFeedback(actualUserId, rosterId)) {
                ctx.respond("You have already submitted feedback for this roster!");
                return;
            }
            
            // Save feedback
            RosterFeedback feedback = new RosterFeedback(rosterId, actualUserId, rating, comment);
            RosterFeedbackUtils.saveFeedback(feedback);
            
            // Build response
            String stars = "⭐".repeat(rating);
            String response = "**Thank you for your feedback!**\n\n" +
                            "Your rating: " + stars + " (" + rating + "/5)";
            
            if (comment != null) {
                response += "\n\nYour comment has been recorded.";
            }
            
            ctx.respond(response);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.respond("An error occurred while saving your feedback. Please try again later.");
        }
    }

    @Override
    public String getName() {
        return "roster_feedback_modal";
    }
}

