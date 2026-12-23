package dev.coolbot.bot.managers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.ReminderUtils;
import dev.coolbot.bot.db.objects.Reminder;
import net.dv8tion.jda.api.entities.User;

import java.util.*;

import static dev.coolbot.bot.utils.Log.logInfo;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class ReminderManager {

    Timer timer;
    private ArrayList<Reminder> reminderList;

    /**
     * The ReminderManager class is responsible for managing reminders and sending reminders to users.
     */
    public ReminderManager() {

        timer = new Timer();
        timer.schedule(new TimerTask() {
            public void run() {
                Thread.currentThread().setName("ReminderManager");
                reminderList = ReminderUtils.getAllRemindersFromDB();
                Date d = new Date();
                long timeNow = d.getTime();
                if (!reminderList.isEmpty()) {
                    try {
                        for (Reminder r : reminderList) {
                            if (r.getTime() < timeNow) {
                                sendUserReminder(r);
                                ReminderUtils.removeReminderByDBObject(r);
                                logInfo(r + " sent");
                            } else {
                                continue;
                            }
                        }
                    } catch (NullPointerException | ConcurrentModificationException e) {
                        logStackTrace(e);
                    }
                }
            }
        }, 1000, 1000);
    }

    public static void sendUserReminder(Reminder r) {
        User user = Bot.jda.getUserById(r.getSnowflakeID());
        user.openPrivateChannel().queue(channel -> channel.sendMessage("**Reminder:**\n" + r.getMessage()));
    }

    public void close() {
        timer.cancel();
    }


}
