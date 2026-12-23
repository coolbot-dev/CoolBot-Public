package dev.coolbot.bot.managers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.BotVar;
import dev.coolbot.bot.db.dbutils.ExhangReminderUtils;
import dev.coolbot.bot.db.objects.ExhangReminder;
import dev.coolbot.bot.services.exhang.ExhangSchedule;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.User;

import java.time.Instant;
import java.util.List;
import java.util.Timer;
import java.util.TimerTask;

import static dev.coolbot.bot.utils.Log.logStackTrace;

public class ExhangReminderManager {

    Timer timer;

    public ExhangReminderManager() {
        timer = new Timer();
        timer.schedule(new TimerTask() {
            public void run() {
                Thread.currentThread().setName("ExhangReminderManager");
                checkAndSendReminders();
            }
        }, 1000, 60000); // Check every minute
    }

    private void checkAndSendReminders() {
        try {
            boolean hangarAvailable = Boolean.parseBoolean(Bot.config.getVar(BotVar.VarType.SC_HANGAR_AVAILABLE).getValue().toString());
            if (!hangarAvailable) {
                return;
            }

            ExhangSchedule schedule = ExhangSchedule.fromConfig();
            long OPEN_DURATION = schedule.openDuration(); // ~65 minutes in milliseconds
            long CLOSE_DURATION = schedule.closeDuration(); // ~120 minutes in milliseconds
            long INITIAL_OPEN_TIME = schedule.initialOpenTimeMillis();
            long currentTime = Instant.now().toEpochMilli();
            long elapsedTimeSinceInitialOpen = (currentTime - INITIAL_OPEN_TIME);
            long CYCLE_DURATION = schedule.cycleDuration();
            long timeInCurrentCycle = elapsedTimeSinceInitialOpen % CYCLE_DURATION;

            // Calculate next opening time
            long nextOpenTime;
            if (timeInCurrentCycle < OPEN_DURATION) {
                // Currently open, next open is after close
                nextOpenTime = currentTime + (OPEN_DURATION - timeInCurrentCycle) + CLOSE_DURATION;
            } else {
                // Currently closed, next open is when this close period ends
                long remainingCloseDuration = timeInCurrentCycle - OPEN_DURATION;
                nextOpenTime = currentTime + (CLOSE_DURATION - remainingCloseDuration);
            }

            // Check the next 11 opening times (to cover a reasonable window)
            long openTime = nextOpenTime;
            for (int i = 0; i < 11; i++) {
                String openTimestamp = String.valueOf(openTime / 1000); // Convert to seconds for storage key
                
                // Check each reminder interval
                checkReminderWindow(openTimestamp, openTime, 60, currentTime);
                checkReminderWindow(openTimestamp, openTime, 45, currentTime);
                checkReminderWindow(openTimestamp, openTime, 30, currentTime);
                checkReminderWindow(openTimestamp, openTime, 15, currentTime);
                checkReminderWindow(openTimestamp, openTime, 5, currentTime);
                checkReminderWindow(openTimestamp, openTime, 0, currentTime);

                // Move to next opening time
                openTime = openTime + CYCLE_DURATION;
            }
        } catch (Exception e) {
            logStackTrace(e);
        }
    }

    private void checkReminderWindow(String openTimestamp, long openTimeMillis, int reminderMinutes, long currentTime) {
        long reminderTime = openTimeMillis - (reminderMinutes * 60 * 1000L); // Convert minutes to milliseconds
        long timeUntilReminder = reminderTime - currentTime;
        
        // Check if we're within 2 minutes of the reminder time (wider window since we run every minute)
        if (timeUntilReminder > -120000 && timeUntilReminder <= 120000) {
            List<ExhangReminder> reminders = ExhangReminderUtils.getRemindersByOpenTime(openTimestamp);
            
            for (ExhangReminder reminder : reminders) {
                if (reminder.shouldRemind(reminderMinutes) && !reminder.wasRecentlySent(reminderMinutes, currentTime)) {
                    sendReminder(reminder, openTimeMillis, reminderMinutes);
                    reminder.markAsSent(reminderMinutes, currentTime);
                }
            }
        }
    }

    private void sendReminder(ExhangReminder reminder, long openTimeMillis, int minutes) {
        try {
            Guild guild = Bot.jda.getGuildById(reminder.getGuildId());
            if (guild == null) {
                return;
            }

            // Extract userId from composite key (userId:openTimestamp)
            String compositeKey = reminder.getSnowflakeID();
            String userId = compositeKey.substring(0, compositeKey.lastIndexOf(":"));

            guild.retrieveMemberById(userId).queue(member -> {
                if (member != null) {
                    User user = member.getUser();
                    user.openPrivateChannel().queue(channel -> {
                        String message = buildReminderMessage(openTimeMillis, minutes);
                        channel.sendMessage(message).queue();
                    });
                }
            }, failure -> {});

        } catch (Exception e) {
            logStackTrace(e);
        }
    }

    private String buildReminderMessage(long openTimeMillis, int minutes) {
        long openTimeSeconds = openTimeMillis / 1000;
        
        if (minutes == 0) {
            return String.format("**Executive Hangar Reminder**\n\n" +
                "The Executive Hangar is now **OPEN**!\n" +
                "Open time: <t:%d:F>\n" +
                openTimeSeconds);
        } else {
            return String.format("**Executive Hangar Reminder**\n\n" +
                "Open time: <t:%d:F>\n" +
                "That's <t:%d:R>", 
                minutes, openTimeSeconds, openTimeSeconds);
        }
    }

    public void close() {
        if (timer != null) {
            timer.cancel();
        }
    }
}

