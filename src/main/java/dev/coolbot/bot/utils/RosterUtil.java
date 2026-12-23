package dev.coolbot.bot.utils;

import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class RosterUtil {

    /**
     * Replace embedded {@link Roster#getOwner()} from Discord when it is missing or does not match {@link Roster#getOwnerID()}.
     * Mongo often carries a stale owner snapshot after transfers while {@code ownerID} was updated.
     */
    public static void hydrateOwnerFromGuild(Roster roster, Guild guild) {
        if (roster == null || guild == null) {
            return;
        }
        String ownerId = roster.getOwnerID();
        if (ownerId == null || ownerId.isBlank()) {
            return;
        }
        APIMember embedded = roster.getOwner();
        if (embedded != null && ownerId.equals(embedded.getObject_id())) {
            return;
        }
        try {
            Member ownerMember = guild.getMemberById(ownerId);
            if (ownerMember == null) {
                ownerMember = guild.retrieveMemberById(ownerId).complete();
            }
            if (ownerMember != null) {
                roster.setOwner(new APIMember(ownerMember, true));
            }
        } catch (Exception ignored) {
            // Keep embedded owner if member left guild or retrieve failed
        }
    }

    /** Normalize roster start time to milliseconds (stored value may be seconds). */
    private static long startTimeToMs(long t) {
        if (t <= 0) return 0;
        return t < 1_000_000_000_000L ? t * 1000 : t;
    }

    public static boolean clearChannel(Guild guild, String channelId){
        try {
            List<Roster> guildRosters = DBUtils.findRostersByServer(guild.getId());
            List<Roster> channelRosters = filterByChannel(guildRosters, channelId);

            Optional<MessageChannel> messageChannel = MessageUtil.tryGetChannel(guild, channelId);
            if(messageChannel.isEmpty()) return false;
            MessageChannel channel = messageChannel.get();
            List<String> msgIds = new ArrayList<>();
            channelRosters.forEach(roster -> msgIds.add(roster.getMessageID()));
            channelRosters.forEach(roster -> {
                roster.setMessageID(null).updateSelf(false);
                RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "updated", "", roster);
            });
            channel.purgeMessagesById(msgIds);

            return true;
        } catch (Exception e){
            Log.logStackTrace(e);
            return false;
        }
    }
    public static boolean postToChannel(Guild guild, String channelId){
        try {
            List<Roster> guildRosters = DBUtils.findRostersByServer(guild.getId());
            List<Roster> channelRosters = filterByChannel(guildRosters, channelId);

            Optional<MessageChannel> messageChannel = MessageUtil.tryGetChannel(guild, channelId);
            if(messageChannel.isEmpty()) return false;
            MessageChannel channel = messageChannel.get();
            channelRosters.sort((a, b) -> Long.compare(a.getStartTimeMs(), b.getStartTimeMs()));
            for (Roster roster : channelRosters) {
                channel.sendMessage(roster.getSnowflakeID()).queue(msg ->
                {
                    msg.editMessage("").useComponentsV2().setComponents(roster.asContainer()).queue();
                    roster.setMessageID(msg.getId());
                    roster.setChannelID(msg.getChannelId());
                    roster.setDraft(false);
                    roster.updateSelf(false);
                    RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "updated", "", roster);
                });
            }

            return true;
        } catch (Exception e){
            Log.logStackTrace(e);
            return false;
        }
    }



    public static List<Roster> filterByChannel(List<Roster> rosters, String channelId){
        List<Roster> rosterReturn = new ArrayList<>();
        for (Roster roster : rosters) {
            if(roster.isTemplate()) continue;;
            if(roster.isDraft()) continue;
            if(roster.getChannelID() == null) continue;
            if(roster.getChannelID().equals(channelId)){
                rosterReturn.add(roster);
            }
        }
        return rosterReturn;


    }

    /**
     * Checks if a roster's position in the channel would change if its startTime is updated.
     * Position is determined by sorting all rosters in the channel by startTime.
     * 
     * @param guild The guild containing the roster
     * @param channelId The channel ID where the roster is posted
     * @param rosterId The ID of the roster being updated
     * @param oldStartTime The current startTime of the roster
     * @param newStartTime The new startTime that would be set
     * @return true if the roster's position in the sorted list would change, false otherwise
     */
    public static boolean wouldPositionChange(Guild guild, String channelId, String rosterId, long oldStartTime, long newStartTime) {
        try {
            // If startTime hasn't changed, position won't change
            if (oldStartTime == newStartTime) {
                return false;
            }

            // Get all rosters in the channel
            List<Roster> guildRosters = DBUtils.findRostersByServer(guild.getId());
            List<Roster> channelRosters = filterByChannel(guildRosters, channelId);

            // Find the roster being updated
            Roster updatedRoster = null;
            for (Roster roster : channelRosters) {
                if (roster.getSnowflakeID().equals(rosterId)) {
                    updatedRoster = roster;
                    break;
                }
            }

            // If roster not found in channel, position can't change
            if (updatedRoster == null) {
                return false;
            }

            long oldMs = startTimeToMs(oldStartTime);
            long newMs = startTimeToMs(newStartTime);
            // Calculate position with old startTime
            int oldPosition = 0;
            for (Roster roster : channelRosters) {
                if (roster.getSnowflakeID().equals(rosterId)) {
                    continue; // Skip the roster itself
                }
                if (roster.getStartTimeMs() < oldMs) {
                    oldPosition++;
                }
            }

            // Calculate position with new startTime
            int newPosition = 0;
            for (Roster roster : channelRosters) {
                if (roster.getSnowflakeID().equals(rosterId)) {
                    continue; // Skip the roster itself
                }
                if (roster.getStartTimeMs() < newMs) {
                    newPosition++;
                }
            }

            // Position changes if the count of rosters before this one changes
            return oldPosition != newPosition;
        } catch (Exception e) {
            Log.logStackTrace(e);
            // On error, assume position might change to be safe (trigger repost)
            return true;
        }
    }
}
