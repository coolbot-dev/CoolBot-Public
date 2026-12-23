package dev.coolbot.bot.services;

import dev.coolbot.bot.db.dbutils.RosterFeedbackOptinUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.entities.Guild;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class RosterFeedbackService {

    public static void sendFeedbackRequests(Roster roster, Guild guild) {
        try {
            // Get all unique member IDs who actually attended (from voice timelines)
            Set<String> attendeeIds = new HashSet<>();
            
            if (roster.getVoiceTimelines() != null && !roster.getVoiceTimelines().isEmpty()) {
                // Use voice timeline data to get actual attendees
                for (dev.coolbot.bot.db.objects.VCTimelineChannel timeline : roster.getVoiceTimelines().values()) {
                    if (timeline.getEvents() != null) {
                        attendeeIds.addAll(timeline.getEvents().keySet());
                    }
                }
                Log.info("Found " + attendeeIds.size() + " unique attendees from voice timelines for roster " + roster.getSnowflakeID());
            } else {
                // Fallback: if no voice timeline data, use signup data
                Log.info("No voice timeline data available for roster " + roster.getSnowflakeID() + ", using signup data");
                for (Roster.RosterRole role : roster.getRoles().values()) {
                    if (!role.getId().equals("none")) {
                        attendeeIds.addAll(role.getMemberIDs());
                    }
                }
            }
            
            if (attendeeIds.isEmpty()) {
                Log.info("No attendees in roster " + roster.getSnowflakeID() + " to send feedback requests to");
                return;
            }
            
            // Filter attendees to only those opted in
            // Default is opted-in, so we exclude only those who explicitly opted out
            Set<String> attendeesToNotify = new HashSet<>();
            for (String memberId : attendeeIds) {
                boolean isOptedIn = RosterFeedbackOptinUtils.getOptinStatus(memberId, guild.getId());
                if (isOptedIn) {
                    attendeesToNotify.add(memberId);
                }
            }
            
            if (attendeesToNotify.isEmpty()) {
                Log.info("No opted-in attendees in roster " + roster.getSnowflakeID() + " to send feedback requests to (all opted out)");
                return;
            }
            
            Log.info("Sending feedback requests to " + attendeesToNotify.size() + " attendees for roster " + roster.getSnowflakeID());
            
            // Send DM to each opted-in attendee
            for (String userId : attendeesToNotify) {
                try {
                    guild.retrieveMemberById(userId).queue(member -> {
                        if (member != null) {
                            if(!RosterChecks.canView(roster, member)){
                                return;
                            }
                            member.getUser().openPrivateChannel().queue(channel -> {
                                String message = "## **How was the event?**\n" +
                                               "The roster **" + roster.getName() + "** has ended. " +
                                               "Please take a moment to rate your experience!\n" +
                                        "You can disable feedback using the command `/rstr feedback` in the server where the roster was posted";
                                
                                // Include guildId and userId in button ID for DM context
                                Button rateButton = Button.primary(
                                    "roster_feedback:" + roster.getSnowflakeID() + ":" + guild.getId() + ":" + userId, 
                                    "Rate Event"
                                );
                                
                                channel.sendMessage(message)
                                    .addComponents(ActionRow.of(rateButton))
                                    .queue(
                                        success -> Log.info("Sent feedback request to " + userId + " for roster " + roster.getSnowflakeID()),
                                        failure -> Log.info("Failed to send feedback request to " + userId + ": " + failure.getMessage())
                                    );
                            }, failure -> Log.info("Could not open DM channel for " + userId));
                        }
                    }, failure -> Log.info("Could not retrieve member " + userId));
                } catch (Exception e) {
                    Log.logStackTrace(e);
                }
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
    }
}

