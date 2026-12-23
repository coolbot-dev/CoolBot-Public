package dev.coolbot.bot.managers;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.RecurringRosterUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.RecurrencePattern;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.RosterNotificationService;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.RosterUtil;
import org.bson.Document;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.time.DayOfWeek;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;

import static dev.coolbot.bot.utils.Log.logInfo;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class RecurringRosterManager {

    Timer timer;

    public RecurringRosterManager() {
        timer = new Timer();
        
        // Calculate delay until next 12:01 AM
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 1);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        
        // If it's already past 12:01 AM today, schedule for tomorrow
        if (calendar.getTimeInMillis() <= System.currentTimeMillis()) {
            calendar.add(Calendar.DAY_OF_MONTH, 1);
        }
        
        long delay = calendar.getTimeInMillis() - System.currentTimeMillis();
        long period = 86400000; // 24 hours in milliseconds
        
        timer.schedule(new TimerTask() {
            public void run() {
                Thread.currentThread().setName("RecurringRosterManager");
                checkAndCreateRosters();
            }
        }, delay, period);
        
        logInfo("RecurringRosterManager initialized - daily at 12:01 AM: recurring rosters + stale-draft organizer DMs (next run in " + (delay / 1000 / 60) + " minutes)");
    }

    private void checkAndCreateRosters() {
        try {
            // First, check for rosters that need to be posted (using scheduledPostTime)
            long nowSeconds = ZonedDateTime.now(ZoneId.of("UTC")).toEpochSecond();
            List<Roster> rostersToPost = RecurringRosterUtils.getRostersReadyToPost(nowSeconds);
            
            if (!rostersToPost.isEmpty()) {
                logInfo("Found " + rostersToPost.size() + " roster(s) ready to post");
                
                // Filter out rosters that are in the past (startTime < currentTime)
                long nowMs = nowSeconds * 1000;
                List<Roster> validRosters = new java.util.ArrayList<>();
                for (Roster instance : rostersToPost) {
                    long startMs = instance.getStartTimeMs();
                    if (startMs > 0 && startMs < nowMs) {
                        logInfo("Skipping roster instance " + instance.getSnowflakeID() + " - startTime is in the past (startTime: " + startMs + ", now: " + nowMs + ")");
                        RecurringRosterUtils.markInstanceExpired(instance.getSnowflakeID());
                        continue;
                    }
                    validRosters.add(instance);
                }
                
                if (validRosters.isEmpty()) {
                    logInfo("No valid rosters to post after filtering out past rosters");
                    return;
                }
                
                // Group rosters by guild, then sort by startTime within each guild
                // This ensures rosters with sooner start times are posted first
                Map<String, List<Roster>> rostersByGuild = new java.util.HashMap<>();
                for (Roster instance : validRosters) {
                    String guildId = instance.getGuildID();
                    rostersByGuild.computeIfAbsent(guildId, k -> new java.util.ArrayList<>()).add(instance);
                }
                
                // Sort each guild's rosters by startTime (sooner first)
                for (List<Roster> guildRosters : rostersByGuild.values()) {
                    guildRosters.sort((a, b) -> {
                        long startTimeA = a.getStartTimeMs();
                        long startTimeB = b.getStartTimeMs();
                        if (startTimeA <= 0 && startTimeB <= 0) return 0;
                        if (startTimeA <= 0) return 1;
                        if (startTimeB <= 0) return -1;
                        return Long.compare(startTimeA, startTimeB);
                    });
                }
                
                // Post rosters in sorted order (by guild, then by startTime)
                for (Map.Entry<String, List<Roster>> entry : rostersByGuild.entrySet()) {
                    String guildId = entry.getKey();
                    List<Roster> guildRosters = entry.getValue();
                    logInfo("Posting " + guildRosters.size() + " roster(s) for guild " + guildId + " (sorted by startTime)");
                    
                    for (Roster instance : guildRosters) {
                        try {
                            // Get the template to pass to postRosterInstance
                            Roster template = RecurringRosterUtils.getTemplateById(instance.getParentTemplateId());
                            if (template != null) {
                                postRosterInstance(instance, template);
                            } else {
                                Log.error("Template " + instance.getParentTemplateId() + " not found for roster " + instance.getSnowflakeID());
                            }
                        } catch (Exception e) {
                            Log.error("Error posting roster instance " + instance.getSnowflakeID() + ": " + e.getMessage());
                            logStackTrace(e);
                        }
                    }
                }
            }
            
            // Then, check templates for new rosters to clone
            List<Roster> recurringTemplates = RecurringRosterUtils.getRecurringTemplates();
            
            if (recurringTemplates.isEmpty()) {
                return;
            }
            
            logInfo("Checking " + recurringTemplates.size() + " recurring templates for cloning");
            
            // Track processed templates to prevent duplicate processing
            java.util.Set<String> processedTemplateIds = new java.util.HashSet<>();
            
            for (Roster template : recurringTemplates) {
                String templateId = template.getSnowflakeID();
                
                // Check if we've already processed this template (duplicate in list)
                if (processedTemplateIds.contains(templateId)) {
                    Log.error("WARNING: Template " + templateId + " appears multiple times in recurring templates list - skipping duplicate");
                    continue;
                }
                
                processedTemplateIds.add(templateId);
                
                try {
                    processRecurringTemplate(template);
                } catch (Exception e) {
                    Log.error("Error processing recurring template " + templateId + ": " + e.getMessage());
                    logStackTrace(e);
                }
            }
        } catch (Exception e) {
            logStackTrace(e);
        } finally {
            try {
                checkAndSendStaleDraftOrganizerReminders();
            } catch (Exception e) {
                logStackTrace(e);
            }
        }
    }

    private void processRecurringTemplate(Roster template) {
        RecurrencePattern recurrence = template.getRecurrence();
        if (recurrence == null || !recurrence.isEnabled()) {
            logInfo("Template " + template.getSnowflakeID() + " has no recurrence or recurrence is disabled");
            return;
        }
        
        // Calculate next occurrence (always use UTC for recurrence)
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of("UTC"));
        ZonedDateTime nextOccurrence = calculateNextOccurrence(recurrence, now);
        
        if (nextOccurrence == null) {
            logInfo("Template " + template.getSnowflakeID() + " has no more occurrences (past end date)");
            return;
        }
        
        long startTimeSeconds = nextOccurrence.toEpochSecond();
        logInfo("Template " + template.getSnowflakeID() + " - Next occurrence: " + nextOccurrence + " (timestamp: " + startTimeSeconds + ")");
        
        // Check if we should clone the roster (7 days before the event)
        ZonedDateTime cloneTime = nextOccurrence.minusDays(7);
        logInfo("Template " + template.getSnowflakeID() + " - Clone window: " + cloneTime + " to " + nextOccurrence + " (now: " + now + ")");
        
        if (now.isAfter(cloneTime) && now.isBefore(nextOccurrence)) {
            logInfo("Template " + template.getSnowflakeID() + " - Within clone window, checking for existing instance...");
            
            // Check if roster already exists for this date
            boolean exists = RecurringRosterUtils.hasInstanceForDate(template.getSnowflakeID(), startTimeSeconds);
            logInfo("Template " + template.getSnowflakeID() + " - Instance exists check for timestamp " + startTimeSeconds + ": " + exists);
            
            if (!exists) {
                logInfo("Template " + template.getSnowflakeID() + " - No existing instance found, proceeding to clone...");
                cloneRosterInstance(template, startTimeSeconds);
            } else {
                logInfo("Template " + template.getSnowflakeID() + " - Instance already exists for timestamp " + startTimeSeconds + ", skipping clone");
            }
        } else {
            if (now.isBefore(cloneTime)) {
                long daysUntilClone = ChronoUnit.DAYS.between(now, cloneTime);
                logInfo("Template " + template.getSnowflakeID() + " - Too early to clone (will clone in " + daysUntilClone + " days)");
            } else {
                logInfo("Template " + template.getSnowflakeID() + " - Too late to clone (event has passed or is too soon)");
            }
        }
    }

    private ZonedDateTime calculateNextOccurrence(RecurrencePattern recurrence, ZonedDateTime from) {
        // Find next occurrence of the specified day and time
        DayOfWeek targetDay = DayOfWeek.of((recurrence.getDayOfWeek() == 0 ? 7 : recurrence.getDayOfWeek())); // 0=Sunday=7 in Java
        
        ZonedDateTime next = from
            .with(TemporalAdjusters.nextOrSame(targetDay))
            .withHour(recurrence.getHour())
            .withMinute(recurrence.getMinute())
            .withSecond(0)
            .withNano(0);
        
        // If this occurrence is in the past, move to next week
        if (next.isBefore(from)) {
            next = next.plusWeeks(1);
        }
        
        // Check if past end date
        if (recurrence.getEndDate() != null && next.toEpochSecond() > recurrence.getEndDate()) {
            return null; // Recurrence has ended
        }
        
        return next;
    }

    private void cloneRosterInstance(Roster template, long startTimeSeconds) {
        try {
            logInfo("=== CLONING ROSTER INSTANCE ===");
            logInfo("Template ID: " + template.getSnowflakeID());
            logInfo("Template Name: " + template.getName());
            logInfo("Start Time (seconds): " + startTimeSeconds);
            logInfo("Start Time (date): " + new java.util.Date(startTimeSeconds * 1000L));
            
            // Double-check before creating (race condition protection)
            boolean existsBeforeCreate = RecurringRosterUtils.hasInstanceForDate(template.getSnowflakeID(), startTimeSeconds);
            if (existsBeforeCreate) {
                logInfo("WARNING: Instance already exists for template " + template.getSnowflakeID() + " at timestamp " + startTimeSeconds + " - ABORTING CLONE to prevent duplicate");
                return;
            }
            
            // Get guild
            Guild guild = Bot.jda.getGuildById(template.getGuildID());
            if (guild == null) {
                Log.error("Guild " + template.getGuildID() + " not found for template " + template.getSnowflakeID());
                return;
            }
            
            // Get default_channel from guild config
            String defaultChannelId = null;
            try {
                defaultChannelId = GuildsUtils.findGuildByID(guild.getId())
                    .getFeature(GuildFeatureType.ROSTER)
                    .getOption("default_channel")
                    .getValue();
            } catch (Exception e) {
                Log.error("Failed to get default_channel for guild " + guild.getId() + ": " + e.getMessage());
            }
            
            if (defaultChannelId == null || defaultChannelId.equals("DEFAULT_VALUE") || defaultChannelId.equals("unknown")) {
                Log.error("No default_channel configured for guild " + guild.getId() + ", cannot clone recurring roster");
                return;
            }
            
            logInfo("Default channel ID: " + defaultChannelId);
            
            // Create instance from template, setting the channel to default_channel
            Roster instance = RecurringRosterUtils.createInstanceFromTemplate(template, startTimeSeconds);
            instance.setChannelID(defaultChannelId);
            
            logInfo("Created instance object with ID: " + instance.getSnowflakeID());
            logInfo("Instance parentTemplateId: " + instance.getParentTemplateId());
            logInfo("Instance templateScheduledStartTime: " + instance.getTemplateScheduledStartTime());
            
            // Final check right before saving (last chance to prevent duplicate)
            boolean existsBeforeSave = RecurringRosterUtils.hasInstanceForDate(template.getSnowflakeID(), startTimeSeconds);
            if (existsBeforeSave) {
                logInfo("WARNING: Instance appeared between creation and save for template " + template.getSnowflakeID() + " at timestamp " + startTimeSeconds + " - ABORTING SAVE to prevent duplicate");
                return;
            }
            
            // Save to database
            instance.updateSelf();
            logInfo("Instance saved to database: " + instance.getSnowflakeID());
            
            // Verify it was saved correctly
            boolean existsAfterSave = RecurringRosterUtils.hasInstanceForDate(template.getSnowflakeID(), startTimeSeconds);
            logInfo("Verification after save - instance exists: " + existsAfterSave);
            
            if (!existsAfterSave) {
                Log.error("CRITICAL: Instance was not found in database after save! Instance ID: " + instance.getSnowflakeID());
            }
            
            logInfo("Cloned recurring roster instance " + instance.getSnowflakeID() + " (not yet posted)");
            
            // Send DM to organizer with roster link
            sendOrganizerDM(instance, guild);
            
            logInfo("=== CLONE COMPLETE ===");
            
        } catch (Exception e) {
            Log.error("Error cloning roster instance from template " + template.getSnowflakeID());
            logStackTrace(e);
        }
    }
    
    private void postRosterInstance(Roster instance, Roster template) {
        try {
            logInfo("Posting roster instance " + instance.getSnowflakeID() + " to channel");
            
            // Get guild
            Guild guild = Bot.jda.getGuildById(instance.getGuildID());
            if (guild == null) {
                Log.error("Guild " + instance.getGuildID() + " not found for roster instance " + instance.getSnowflakeID());
                return;
            }
            
            // Get channel ID - use instance's channel ID, or fall back to default_channel from guild config
            String channelIdTemp = instance.getChannelID();
            if (channelIdTemp == null || channelIdTemp.isEmpty()) {
                logInfo("Instance " + instance.getSnowflakeID() + " has no channel ID, attempting to use default_channel from guild config");
                try {
                    channelIdTemp = GuildsUtils.findGuildByID(guild.getId())
                        .getFeature(GuildFeatureType.ROSTER)
                        .getOption("default_channel")
                        .getValue();
                } catch (Exception e) {
                    Log.error("Failed to get default_channel for guild " + guild.getId() + ": " + e.getMessage());
                }
                
                if (channelIdTemp == null || channelIdTemp.equals("DEFAULT_VALUE") || channelIdTemp.equals("unknown") || channelIdTemp.isEmpty()) {
                    Log.error("No channel ID available for roster instance " + instance.getSnowflakeID() + " (instance channel ID is null and no valid default_channel configured)");
                    return;
                }
                
                // Update the instance with the default channel ID for future use
                instance.setChannelID(channelIdTemp);
                instance.updateSelf();
                logInfo("Updated instance " + instance.getSnowflakeID() + " with default channel ID: " + channelIdTemp);
            }
            
            // Make final for use in lambda
            final String channelId = channelIdTemp;
            
            TextChannel channel = guild.getTextChannelById(channelId);
            if (channel == null) {
                Log.error("Channel " + channelId + " not found in guild " + guild.getId() + " for roster instance " + instance.getSnowflakeID());
                return;
            }
            
            // Post the roster message
            channel.sendMessage("").useComponentsV2().setComponents(instance.asContainer()).queue(message -> {
                instance.setMessageID(message.getId());
                instance.setDraft(false); // No longer a draft once posted
                instance.updateSelf();
                logInfo("Posted recurring roster instance " + instance.getSnowflakeID() + " to channel " + channel.getId());
                
                // Check if roster is in correct position and trigger repost if needed
                checkAndRepostIfNeeded(guild, channelId, instance);
                
                // Send notifications to opted-in users
                try {
                    RosterNotificationService.sendLinkNotifications(instance, guild);
                } catch (Exception e) {
                    Log.error("Failed to send notifications for recurring roster " + instance.getSnowflakeID());
                    logStackTrace(e);
                }
            }, failure -> {
                Log.error("Failed to post recurring roster instance " + instance.getSnowflakeID() + ": " + failure.getMessage());
            });
            
        } catch (Exception e) {
            Log.error("Error posting roster instance " + instance.getSnowflakeID());
            logStackTrace(e);
        }
    }
    
    /**
     * Checks if the newly posted roster is in the correct position based on startTime.
     * If it's out of position, triggers a repost of all rosters in the channel.
     * 
     * @param guild The guild containing the roster
     * @param channelId The channel ID where the roster was posted
     * @param newlyPostedRoster The roster that was just posted
     */
    private void checkAndRepostIfNeeded(Guild guild, String channelId, Roster newlyPostedRoster) {
        try {
            // Get all rosters in the channel (excluding templates and drafts)
            List<Roster> guildRosters = DBUtils.findRostersByServer(guild.getId());
            List<Roster> channelRosters = RosterUtil.filterByChannel(guildRosters, channelId);
            
            // Need at least 2 rosters to have a position issue
            if (channelRosters.size() < 2) {
                logInfo("Only one roster in channel " + channelId + " - no position check needed");
                return;
            }
            
            long newRosterStartMs = newlyPostedRoster.getStartTimeMs();
            if (newRosterStartMs <= 0) {
                logInfo("Newly posted roster " + newlyPostedRoster.getSnowflakeID() + " has no startTime - skipping position check");
                return;
            }
            
            int rostersAfter = 0;
            for (Roster otherRoster : channelRosters) {
                if (otherRoster.getSnowflakeID().equals(newlyPostedRoster.getSnowflakeID())) {
                    continue;
                }
                long otherStartMs = otherRoster.getStartTimeMs();
                if (otherStartMs > 0 && otherStartMs > newRosterStartMs) {
                    rostersAfter++;
                }
            }
            
            boolean needsRepost = rostersAfter > 0;
            if (needsRepost) {
                logInfo("Roster " + newlyPostedRoster.getSnowflakeID() + " (startTime: " + newRosterStartMs + 
                        ") has " + rostersAfter + " roster(s) with later start times - triggering repost to ensure correct order");
                // Use a small delay to ensure the message is fully posted before reposting
                Bot.scheduler.schedule(() -> {
                    try {
                        // Clear the channel first to remove existing messages before reposting
                        boolean clearSuccess = RosterUtil.clearChannel(guild, channelId);
                        if (!clearSuccess) {
                            Log.error("Failed to clear channel " + channelId + " before repost");
                            return;
                        }
                        // Add a small delay after clearing to ensure purge completes
                        Bot.scheduler.schedule(() -> {
                            try {
                                boolean repostSuccess = RosterUtil.postToChannel(guild, channelId);
                                if (repostSuccess) {
                                    logInfo("Successfully reposted rosters in channel " + channelId + " to correct order");
                                } else {
                                    Log.error("Failed to repost rosters in channel " + channelId);
                                }
                            } catch (Exception e) {
                                Log.error("Error during repost for channel " + channelId + ": " + e.getMessage());
                                logStackTrace(e);
                            }
                        }, 1, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (Exception e) {
                        Log.error("Error during clear for channel " + channelId + ": " + e.getMessage());
                        logStackTrace(e);
                    }
                }, 2, java.util.concurrent.TimeUnit.SECONDS);
            } else {
                logInfo("Roster " + newlyPostedRoster.getSnowflakeID() + " is in correct position (no rosters with later start times) - no repost needed");
            }
            
        } catch (Exception e) {
            Log.error("Error checking roster position for " + newlyPostedRoster.getSnowflakeID() + ": " + e.getMessage());
            logStackTrace(e);
            // On error, trigger repost to be safe
            try {
                Bot.scheduler.schedule(() -> {
                    RosterUtil.postToChannel(guild, channelId);
                }, 2, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception repostError) {
                Log.error("Failed to trigger repost after position check error: " + repostError.getMessage());
            }
        }
    }
    
    private void sendOrganizerDM(Roster instance, Guild guild) {
        try {
            String ownerId = instance.getOwnerID();
            if (ownerId == null) {
                Log.error("No owner ID found for roster instance " + instance.getSnowflakeID());
                return;
            }
            
            // Use retrieveUserById to fetch user if not cached
            Bot.jda.retrieveUserById(ownerId).queue(owner -> {
                if (owner == null) {
                    Log.error("Owner " + ownerId + " not found for roster instance " + instance.getSnowflakeID());
                    return;
                }
                
                String rosterUrl = dev.coolbot.bot.utils.DashboardUrls.guild(instance.getGuildID(), "/roster/" + instance.getSnowflakeID());
                String message = String.format(
                    "**Recurring Roster Created**\n\n" +
                    "A new instance of your recurring roster **%s** has been created.\n" +
                    "It will be automatically posted in 2 days.\n\n" +
                    "[View and Edit Roster](%s)",
                    instance.getName(),
                    rosterUrl
                );
                
                owner.openPrivateChannel().queue(channel -> {
                    channel.sendMessage(message).queue(
                        success -> logInfo("Sent DM to organizer " + ownerId + " for roster " + instance.getSnowflakeID()),
                        failure -> Log.error("Failed to send DM to organizer " + ownerId + " for roster " + instance.getSnowflakeID() + ": " + failure.getMessage())
                    );
                }, failure -> {
                    Log.error("Could not open DM channel for organizer " + ownerId + " for roster " + instance.getSnowflakeID() + ": " + failure.getMessage());
                });
            }, failure -> {
                Log.error("Failed to retrieve owner " + ownerId + " for roster instance " + instance.getSnowflakeID() + ": " + failure.getMessage());
            });
            
        } catch (Exception e) {
            Log.error("Error sending DM to organizer for roster " + instance.getSnowflakeID());
            logStackTrace(e);
        }
    }

    private void checkAndSendStaleDraftOrganizerReminders() {
        long now = System.currentTimeMillis();
        List<Roster> drafts = loadNonTemplateDraftRosters();
        logInfo("Stale-draft organizer reminder pass: " + drafts.size() + " draft roster(s) to evaluate");
        for (Roster roster : drafts) {
            if (!isStaleDraftOrganizerRemindCandidate(roster, now)) {
                continue;
            }
            if (!isStaleDraftOrganizerRemindEnabled(roster.getGuildID())) {
                continue;
            }
            sendStaleDraftOrganizerReminder(roster);
        }
    }

    /** Same meaningful-start floor as AI roster tools; skips unset/epoch starts. */
    private static final long STALE_DRAFT_START_THRESHOLD_MS = 1577836800000L; // 2020-01-01 UTC

    private static boolean isStaleDraftOrganizerRemindCandidate(Roster r, long nowMs) {
        if (!r.isDraft() || r.isTemplate() || r.isArchived() || r.isEnded()) {
            return false;
        }
        long start = r.getStartTimeMs();
        if (start <= 0 || start < STALE_DRAFT_START_THRESHOLD_MS) {
            return false;
        }
        return start < nowMs;
    }

    private static boolean isStaleDraftOrganizerRemindEnabled(String guildId) {
        try {
            GuildConfig cfg = GuildsUtils.findGuildByID(guildId);
            if (cfg == null) {
                return false;
            }
            GuildFeature f = cfg.getFeature(GuildFeatureType.ROSTER);
            if (f == null || !f.isEnabled()) {
                return false;
            }
            String v = f.getOption("remind_organizer_stale_drafts").getValue();
            return "true".equalsIgnoreCase(v);
        } catch (Exception ignored) {
            return false;
        }
    }

    private void sendStaleDraftOrganizerReminder(Roster roster) {
        String ownerId = roster.getOwnerID();
        if (ownerId == null || ownerId.isBlank()) {
            return;
        }
        Bot.jda.retrieveUserById(ownerId).queue(owner -> {
            if (owner == null) {
                return;
            }
            String rosterUrl = dev.coolbot.bot.utils.DashboardUrls.guild(roster.getGuildID(), "/roster/" + roster.getSnowflakeID());
            String message = String.format(
                    "**Draft roster needs attention**\n\n"
                            + "Your draft **%s** has a scheduled start in the past (<t:%d:F>).\n"
                            + "Update the start time or publish the roster when you are ready.\n\n"
                            + "[Edit on Cool Bot](%s)",
                    roster.getName() != null ? roster.getName() : "Roster",
                    roster.getStartTimeSeconds(),
                    rosterUrl);
            owner.openPrivateChannel().queue(
                    channel -> channel.sendMessage(message).queue(
                            ok -> logInfo("Sent stale-draft organizer DM for roster " + roster.getSnowflakeID()),
                            err -> Log.error("Stale draft organizer DM failed for roster " + roster.getSnowflakeID() + ": " + err.getMessage())),
                    err -> Log.error("Could not open DM for stale draft reminder " + ownerId + ": " + err.getMessage()));
        }, err -> Log.error("retrieveUserById failed for organizer " + ownerId + ": " + err.getMessage()));
    }

    private static List<Roster> loadNonTemplateDraftRosters() {
        MongoCollection<Document> collection = Bot.database.getCollection("roster");
        FindIterable<Document> docs = collection.find(
                Filters.and(
                        Filters.eq("draft", true),
                        Filters.eq("template", false),
                        Filters.eq("archived", false),
                        Filters.eq("ended", false)));
        List<Roster> rosters = new ArrayList<>();
        for (Document doc : docs) {
            rosters.add(GsonUtils.getGson().fromJson(doc.toJson(), Roster.class));
        }
        return rosters;
    }
}

