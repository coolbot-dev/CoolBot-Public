package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.dbutils.ExhangReminderUtils;
import dev.coolbot.bot.db.objects.ExhangReminder;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;

public class ExhangRemindButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        try {
            // Parse: exhang_remind:<timestamp>
            String[] parts = ctx.getEvent().getButton().getCustomId().split(":");
            if (parts.length != 2) {
                ctx.respond("Invalid button configuration!", true);
                return;
            }

            String openTimestamp = parts[1];
            long timestampSeconds = Long.parseLong(openTimestamp);
            long timestampMillis = timestampSeconds * 1000;
            
            // Check if reminder time is in the past
            long currentTime = System.currentTimeMillis();
            if (timestampMillis <= currentTime) {
                ctx.respond("This hangar opening time has already passed!", true);
                return;
            }
            
            // Get or create reminder preferences
            String guildId = ctx.getGuild() != null ? ctx.getGuild().getId() : "unknown";
            ExhangReminder reminder = ExhangReminderUtils.getExhangReminder(ctx.getAuthorId(), openTimestamp, guildId);
            
            // Create buttons with current state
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

            String message = "**Executive Hangar Opens**\n" + 
                "<t:" + timestampSeconds + ":F>\n" +
                "Select reminder intervals:";

            ctx.getEvent().reply(message)
                .setEphemeral(true)
                .addComponents(ActionRow.of(btn60, btn45, btn30, btn15, btn5))
                .queue();
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.respond("Failed to show reminder options!", true);
        }
    }

    @Override
    public String getName() {
        return "exhang_remind";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}

