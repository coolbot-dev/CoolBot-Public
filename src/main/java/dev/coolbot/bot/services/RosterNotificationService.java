package dev.coolbot.bot.services;

import dev.coolbot.bot.db.dbutils.RosterNotificationUtils;
import dev.coolbot.bot.db.objects.Roster;
import net.dv8tion.jda.api.entities.Guild;
import dev.coolbot.bot.utils.Log;

import java.util.List;

public class RosterNotificationService {

    public static void sendLinkNotifications(Roster roster, Guild guild) {
        try {
            List<String> optedInUsers = RosterNotificationUtils.getOptedInUsers(guild.getId());
            
            if (optedInUsers.isEmpty()) {
                return;
            }

            String message = buildRosterLinkMessage(roster, guild);
            
            for (String userId : optedInUsers) {
                try {
                    guild.retrieveMemberById(userId).queue(member -> {
                        if (member != null) {
                            member.getUser().openPrivateChannel().queue(channel -> {
                                channel.sendMessage("").useComponentsV2().setComponents(roster.asNotificationContainer()).queue(
                                    success -> Log.logInfo("Sent roster link notification to " + userId),
                                    failure -> Log.logInfo("Failed to send roster link notification to " + userId + ": " + failure.getMessage())
                                );
                            }, failure -> Log.logInfo("Could not open DM channel for " + userId));
                        }
                    }, failure -> {});
                } catch (Exception e) {
                    Log.logStackTrace(e);
                }
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
    }

    private static String buildRosterLinkMessage(Roster roster, Guild guild) {
        String guildName = guild.getName();
        String rosterName = roster.getName();
        String rosterLink = "https://discord.com/channels/" + roster.getGuildID() + "/" + roster.getChannelID() + "/" + roster.getMessageID();
        
        return String.format("**New Roster Linked in %s**\n\n" +
            "**%s**\n" +
            "Starts: <t:%d:F>\n" +
            "[View Roster](%s)", 
            guildName, rosterName, roster.getStartTimeSeconds(), rosterLink);
    }
}















