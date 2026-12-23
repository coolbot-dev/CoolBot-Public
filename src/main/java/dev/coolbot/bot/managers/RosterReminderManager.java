package dev.coolbot.bot.managers;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.RosterReminderUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.RosterReminder;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.User;
import org.bson.Document;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Timer;
import java.util.TimerTask;

import static dev.coolbot.bot.utils.Log.logStackTrace;

public class RosterReminderManager {

    Timer timer;
    private List<Roster> activeRosters;

    public RosterReminderManager() {
        timer = new Timer();
        timer.schedule(new TimerTask() {
            public void run() {
                Thread.currentThread().setName("RosterReminderManager");
                checkAndSendReminders();
            }
        }, 1000, 60000); // Check every minute
    }

    private void checkAndSendReminders() {
        try {
            // Get all active rosters from all guilds
            activeRosters = getAllActiveRosters();
            
            if (activeRosters.isEmpty()) {
                return;
            }

            Date now = new Date();
            long currentTime = now.getTime();

            for (Roster roster : activeRosters) {
                // Skip archived, ended, draft, or template rosters
                if (roster.isArchived() || roster.isEnded() || roster.isDraft() || roster.isTemplate()) {
                    continue;
                }

                long startTime = roster.getStartTimeMs();
                long timeUntilStart = startTime - currentTime;

                // Check if we're within any of the reminder windows
                checkReminderWindow(roster, timeUntilStart, 60, currentTime);
                checkReminderWindow(roster, timeUntilStart, 45, currentTime);
                checkReminderWindow(roster, timeUntilStart, 30, currentTime);
                checkReminderWindow(roster, timeUntilStart, 15, currentTime);
                checkReminderWindow(roster, timeUntilStart, 5, currentTime);
            }
        } catch (Exception e) {
            logStackTrace(e);
        }
    }

    private void checkReminderWindow(Roster roster, long timeUntilStart, int reminderMinutes, long currentTime) {
        long exactReminderTime = reminderMinutes * 60 * 1000L; // Convert minutes to milliseconds
        
        // Check if we're within 2 minutes of the reminder time (wider window since we run every minute)
        if (timeUntilStart > 0 && timeUntilStart <= exactReminderTime && timeUntilStart > (exactReminderTime - 120000)) {
            List<RosterReminder> reminders = RosterReminderUtils.getRemindersByRoster(roster.getSnowflakeID());
            
            for (RosterReminder reminder : reminders) {
                if (reminder.shouldRemind(reminderMinutes) && !reminder.wasRecentlySent(reminderMinutes, currentTime)) {
                    sendReminder(reminder, roster, reminderMinutes);
                    reminder.markAsSent(reminderMinutes, currentTime);
                }
            }
        }
    }

    private void sendReminder(RosterReminder reminder, Roster roster, int minutes) {
        try {
            Guild guild = Bot.jda.getGuildById(roster.getGuildID());
            if (guild == null) {
                return;
            }

            // Extract userId from composite key (userId:rosterId)
            String compositeKey = reminder.getSnowflakeID();
            String userId = compositeKey.substring(0, compositeKey.lastIndexOf(":"));

            guild.retrieveMemberById(userId).queue(member -> {
                if (member != null) {
                    if(!RosterChecks.canView(roster, member)){
                        return;
                    }

                    User user = member.getUser();
                    user.openPrivateChannel().queue(channel -> {
                        String message = buildReminderMessage(roster, minutes);
                        channel.sendMessage(message).queue();
                    });
                }
            }, failure -> {});

        } catch (Exception e) {
            logStackTrace(e);
        }
    }

    private String buildReminderMessage(Roster roster, int minutes) {
        String rosterLink = "https://discord.com/channels/" + roster.getGuildID() + "/" + roster.getChannelID() + "/" + roster.getMessageID();
        
        return String.format("**Roster Reminder**\n\n" +
            "**%s**\n" +
            "Starts in %d minutes!\n" +
            "Start time: <t:%d:F>\n" +
            "[View Roster](%s)", 
            roster.getName(), minutes, roster.getStartTimeSeconds(), rosterLink);
    }

    private List<Roster> getAllActiveRosters() {
        MongoCollection<Document> collection = Bot.database.getCollection("roster");
        // Only get rosters that are linked (draft = false), not archived, not ended, and not templates
        FindIterable<Document> docs = collection.find(
            Filters.and(
                Filters.eq("draft", false),
                Filters.eq("archived", false),
                Filters.eq("ended", false),
                Filters.eq("template", false)
            )
        );
        
        List<Roster> rosters = new ArrayList<>();
        for (Document doc : docs) {
            rosters.add(GsonUtils.getGson().fromJson(doc.toJson(), Roster.class));
        }
        
        return rosters;
    }

    public void close() {
        if (timer != null) {
            timer.cancel();
        }
    }
}

