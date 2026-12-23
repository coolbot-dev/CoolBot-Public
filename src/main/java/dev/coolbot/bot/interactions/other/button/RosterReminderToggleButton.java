package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.dbutils.RosterReminderUtils;
import dev.coolbot.bot.db.objects.RosterReminder;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;


public class RosterReminderToggleButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        try {
            // Parse: roster_reminder_toggle:rosterId:minutes
            String[] parts = ctx.getEvent().getButton().getCustomId().split(":");
            if (parts.length != 3) {
                ctx.respond("Invalid button configuration!", true);
                return;
            }

            String rosterId = parts[1];
            int minutes = Integer.parseInt(parts[2]);
            
            // Get current reminder preferences
            RosterReminder reminder = RosterReminderUtils.getRosterReminder(ctx.getAuthorId(), rosterId);
            
            // Toggle the specific reminder
            boolean newValue = !reminder.shouldRemind(minutes);
            reminder.setReminder(minutes, newValue);
            reminder.updateSelf();
            
            // Rebuild buttons with updated state
            Button btn60 = Button.success("roster_reminder_toggle:" + rosterId + ":60", 
                reminder.isRemind60() ? "✓ 60 min" : "60 min");
            Button btn45 = Button.success("roster_reminder_toggle:" + rosterId + ":45", 
                reminder.isRemind45() ? "✓ 45 min" : "45 min");
            Button btn30 = Button.success("roster_reminder_toggle:" + rosterId + ":30", 
                reminder.isRemind30() ? "✓ 30 min" : "30 min");
            Button btn15 = Button.success("roster_reminder_toggle:" + rosterId + ":15", 
                reminder.isRemind15() ? "✓ 15 min" : "15 min");
            Button btn5 = Button.success("roster_reminder_toggle:" + rosterId + ":5", 
                reminder.isRemind5() ? "✓ 5 min" : "5 min");

            // Update the message
            ctx.getEvent().editComponents(
                ActionRow.of(btn60, btn45, btn30, btn15, btn5)
            ).queue();
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.respond("Failed to update reminder preference!", true);
        }
    }

    @Override
    public String getName() {
        return "roster_reminder_toggle";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}

