package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.dbutils.ExhangReminderUtils;
import dev.coolbot.bot.db.objects.ExhangReminder;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;

public class ExhangRemindToggleButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        try {
            // Parse: exhang_remind_toggle:<timestamp>:<minutes>
            String[] parts = ctx.getEvent().getButton().getCustomId().split(":");
            if (parts.length != 3) {
                ctx.respond("Invalid button configuration!", true);
                return;
            }

            String openTimestamp = parts[1];
            int minutes = Integer.parseInt(parts[2]);
            
            // Get current reminder preferences
            String guildId = ctx.getGuild() != null ? ctx.getGuild().getId() : "unknown";
            ExhangReminder reminder = ExhangReminderUtils.getExhangReminder(ctx.getAuthorId(), openTimestamp, guildId);
            
            // Toggle the specific reminder
            boolean currentValue = reminder.shouldRemind(minutes);
            boolean newValue = !currentValue;
            
            // Check if this is the last non-0 reminder being turned off
            boolean isLastReminder = false;
            if (minutes != 0 && currentValue && !newValue) {
                // Check if all other non-0 reminders are also off
                boolean othersOff = true;
                if (minutes != 60) othersOff = othersOff && !reminder.isRemind60();
                if (minutes != 45) othersOff = othersOff && !reminder.isRemind45();
                if (minutes != 30) othersOff = othersOff && !reminder.isRemind30();
                if (minutes != 15) othersOff = othersOff && !reminder.isRemind15();
                if (minutes != 5) othersOff = othersOff && !reminder.isRemind5();
                isLastReminder = othersOff;
            }
            
            reminder.setReminder(minutes, newValue);
            
            // If enabling any reminder, automatically enable 0-minute reminder
            if (newValue && minutes != 0) {
                reminder.setRemind0(true);
            }
            // If disabling the last reminder (other than 0), also disable 0-minute reminder
            else if (isLastReminder) {
                reminder.setRemind0(false);
            }
            
            reminder.updateSelf();
            
            // Rebuild buttons with updated state
            Button btn60 = Button.success("exhang_remind_toggle:" + openTimestamp + ":60", 
                reminder.isRemind60() ? "✓ 60 min" : "60 min");
            Button btn45 = Button.success("exhang_remind_toggle:" + openTimestamp + ":45", 
                reminder.isRemind45() ? "✓ 45 min" : "45 min");
            Button btn30 = Button.success("exhang_remind_toggle:" + openTimestamp + ":30", 
                reminder.isRemind30() ? "✓ 30 min" : "30 min");
            Button btn15 = Button.success("exhang_remind_toggle:" + openTimestamp + ":15", 
                reminder.isRemind15() ? "✓ 15 min" : "15 min");
            Button btn5 = Button.success("exhang_remind_toggle:" + openTimestamp + ":5", 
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
        return "exhang_remind_toggle";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}

