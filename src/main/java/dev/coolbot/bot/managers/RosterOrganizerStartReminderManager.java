package dev.coolbot.bot.managers;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;
import java.util.Timer;
import java.util.TimerTask;

import static dev.coolbot.bot.utils.Log.logInfo;
import static dev.coolbot.bot.utils.Log.logStackTrace;

/**
 * DMs the roster owner when a posted roster has passed its scheduled start time but has not been
 * started yet, every 2 minutes, until started, muted, or a cap is reached. Opt-in per guild.
 */
public class RosterOrganizerStartReminderManager {

    private static final long REMINDER_PERIOD_MS = 120_000L;
    /** Stop nagging after this many 2-minute slots from start (3 hours). */
    private static final long MAX_SLOT_INDEX = 90L;
    private static final long MEANINGFUL_START_THRESHOLD_MS = 1577836800000L; // 2020-01-01 UTC

    private final Timer timer;

    public RosterOrganizerStartReminderManager() {
        timer = new Timer();
        timer.schedule(new TimerTask() {
            @Override
            public void run() {
                Thread.currentThread().setName("RosterOrganizerStartReminderManager");
                tick();
            }
        }, 15_000L, 60_000L);
        logInfo("RosterOrganizerStartReminderManager: tick every 60s (2-minute reminder cadence)");
    }

    private void tick() {
        if (!Bot.isReady) {
            return;
        }
        try {
            List<Roster> candidates = loadCandidates();
            long now = System.currentTimeMillis();
            for (Roster roster : candidates) {
                try {
                    if (!isGuildFeatureEnabled(roster.getGuildID())) {
                        continue;
                    }
                    if (shouldSendReminder(roster, now)) {
                        sendReminder(roster, now);
                    }
                } catch (Exception e) {
                    Log.error("RosterOrganizerStartReminderManager error for roster " + roster.getSnowflakeID() + ": " + e.getMessage());
                    logStackTrace(e);
                }
            }
        } catch (Exception e) {
            logStackTrace(e);
        }
    }

    private static boolean isGuildFeatureEnabled(String guildId) {
        try {
            GuildConfig cfg = GuildsUtils.findGuildByID(guildId);
            if (cfg == null) {
                return false;
            }
            GuildFeature f = cfg.getFeature(GuildFeatureType.ROSTER);
            if (f == null || !f.isEnabled()) {
                return false;
            }
            String v = f.getOption("remind_organizer_unstarted_at_start").getValue();
            return "true".equalsIgnoreCase(v);
        } catch (Exception ignored) {
            return false;
        }
    }

    private static List<Roster> loadCandidates() {
        MongoCollection<Document> collection = Bot.database.getCollection("roster");
        FindIterable<Document> docs = collection.find(
                Filters.and(
                        Filters.eq("draft", false),
                        Filters.eq("archived", false),
                        Filters.eq("ended", false),
                        Filters.eq("template", false),
                        Filters.eq("started", false)));
        List<Roster> list = new ArrayList<>();
        for (Document doc : docs) {
            list.add(GsonUtils.getGson().fromJson(doc.toJson(), Roster.class));
        }
        return list;
    }

    private static boolean shouldSendReminder(Roster roster, long nowMs) {
        if (roster.isOrganizerStartReminderMuted()) {
            return false;
        }
        long startMs = roster.getStartTimeMs();
        if (startMs <= 0 || startMs < MEANINGFUL_START_THRESHOLD_MS) {
            return false;
        }
        if (nowMs < startMs) {
            return false;
        }
        long currentSlot = (nowMs - startMs) / REMINDER_PERIOD_MS;
        if (currentSlot > MAX_SLOT_INDEX) {
            return false;
        }
        long lastSent = roster.getOrganizerStartReminderLastSentAt();
        long lastSlot = lastSent <= 0 ? -1L : (lastSent - startMs) / REMINDER_PERIOD_MS;
        return currentSlot > lastSlot;
    }

    private void sendReminder(Roster roster, long nowMs) {
        String ownerId = roster.getOwnerID();
        if (ownerId == null || ownerId.isBlank()) {
            return;
        }

        String rosterUrl = dev.coolbot.bot.utils.DashboardUrls.guild(roster.getGuildID(), "/roster/" + roster.getSnowflakeID());
        String dashboardHost = Bot.config != null ? Bot.config.getDashboardHost() : "coolbot.dev";
        String discordJump = null;
        if (roster.getChannelID() != null && roster.getMessageID() != null
                && !roster.getChannelID().isBlank() && !roster.getMessageID().isBlank()) {
            discordJump = "https://discord.com/channels/" + roster.getGuildID() + "/"
                    + roster.getChannelID() + "/" + roster.getMessageID();
        }

        String body = String.format(
                "**Time to start your roster!**\n\n"
                        + "**%s** was scheduled to start at <t:%d:F>, but has not been started yet :(\n"
                        + "Use **Start** on the roster message when you are ready.\n\n"
                        + "[Edit on " + dashboardHost + "](%s)",
                roster.getName() != null ? roster.getName() : "Roster",
                roster.getStartTimeSeconds(),
                rosterUrl);

        List<ActionRow> rows = new ArrayList<>();
        if (discordJump != null) {
            rows.add(ActionRow.of(Button.link(discordJump, "Jump to roster")));
        }
        rows.add(ActionRow.of(Button.link(rosterUrl, "Open in dashboard")));
        rows.add(ActionRow.of(Button.secondary(
                "roster_org_start_reminder_mute:" + roster.getSnowflakeID(),
                "Mute these reminders")));

        Bot.jda.retrieveUserById(ownerId).queue(owner -> {
            if (owner == null) {
                return;
            }
            owner.openPrivateChannel().queue(ch -> ch.sendMessage(body)
                    .setComponents(rows)
                    .queue(ok -> {
                        roster.setOrganizerStartReminderLastSentAt(nowMs);
                        roster.updateSelf();
                        logInfo("Sent organizer start reminder for roster " + roster.getSnowflakeID());
                    }, err -> Log.error("Organizer start reminder send failed for roster "
                            + roster.getSnowflakeID() + ": " + err.getMessage())),
                    err -> Log.error("Could not open DM for organizer start reminder " + ownerId + ": " + err.getMessage()));
        }, err -> Log.error("retrieveUserById failed for organizer " + ownerId + ": " + err.getMessage()));
    }

    public void close() {
        if (timer != null) {
            timer.cancel();
        }
    }
}
