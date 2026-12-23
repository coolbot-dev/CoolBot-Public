package dev.coolbot.bot.utils;

import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterReminderUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.VCTimelineChannel;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.RosterFeedbackService;
import dev.coolbot.bot.utils.FeatureRoleUtil;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.*;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.requests.restaction.ChannelAction;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public class RosterActions {

    public enum StartPttMode {
        FORCE_ON,
        FORCE_OFF,
        USE_GROUP_CONFIG;

        public static StartPttMode fromValue(String value) {
            if (value == null) {
                return USE_GROUP_CONFIG;
            }
            return switch (value.toLowerCase(Locale.ROOT)) {
                case "force_on" -> FORCE_ON;
                case "force_off" -> FORCE_OFF;
                case "use_group_config" -> USE_GROUP_CONFIG;
                default -> USE_GROUP_CONFIG;
            };
        }
    }

    public static String StartRoster(Category category, boolean ptt, Guild guild, Roster roster) {
        return StartRoster(category, ptt ? StartPttMode.FORCE_ON : StartPttMode.FORCE_OFF, guild, roster);
    }

    public static String StartRoster(Category category, StartPttMode pttMode, Guild guild, Roster roster) {
        Map<String, String> vcIDs = new HashMap<>();
        Map<String, VoiceChannel> vcs = new HashMap<>();
        
        // Collect VC group IDs from the new vcGroups structure
        for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
            vcIDs.put(vcGroup.getId(), null);
        }
        Member owner = guild.getMemberById(roster.getOwnerID());
        Role rosterLeaderRole = resolveRosterLeaderRole(guild, roster);

        List<PermissionOverride> catPermissions = category.getPermissionOverrides();

        for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
            String groupID = vcGroup.getId();
            String groupName = vcGroup.getName();
            boolean pttEnabled = isPttEnabledForGroup(vcGroup, pttMode);
            ChannelAction<VoiceChannel> channelAction = category.createVoiceChannel(groupName);
            applyRosterChannelOverwrites(channelAction, catPermissions, pttEnabled, owner, rosterLeaderRole);

            VoiceChannel channel = channelAction.complete();
            vcIDs.put(groupID, channel.getId());
            vcs.put(groupID, channel);
            grantTalkbackLeaderPriority(guild, roster, vcGroup, channel);
        }

        Map<String, String> memberChannelMap = new HashMap<>();
        roster.setVoiceChannels(vcIDs).setStarted(true).updateSelf();
        RealtimeEvents.publishRosterUpdated(guild.getId(), roster.getSnowflakeID(), "started", roster.getOwnerID(), roster);
        
        // Register roster channels in GuildManager for analytics tracking
        String id = guild.getId();
        GuildManager guildManager = Bot.guildManagers.get(id);
        for (String channelId : vcIDs.values()) {
            if (channelId != null) {
                guildManager.addRosterChannel(channelId, roster.getSnowflakeID());
            }
        }
        
        // Collect all members from the vcGroups hierarchy (roles and sub-roles)
        for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
            VoiceChannel targetVC = vcs.get(vcGroup.getId());
            if (targetVC == null) {
                continue;
            }
            
            for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                // If role has sub-roles, collect members from them
                if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                    for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                        // Add confirmed members
                        for (String memberID : subRole.getMemberIDs()) {
                            memberChannelMap.put(memberID, targetVC.getId());
                        }
                        // Add tentative members
                        for (String memberID : subRole.getTentativeMemberIDs()) {
                            memberChannelMap.put(memberID, targetVC.getId());
                        }
                    }
                } else {
                    // Role has no sub-roles, collect direct members
                    // Add confirmed members
                    for (String memberID : role.getMemberIDs()) {
                        memberChannelMap.put(memberID, targetVC.getId());
                    }
                    // Add tentative members
                    for (String memberID : role.getTentativeMemberIDs()) {
                        memberChannelMap.put(memberID, targetVC.getId());
                    }
                }
            }
        }

        List<JDA> jdasForVoiceMoves = jdAsForVoiceMoves(guild, guildManager);
        int jdaCount = jdasForVoiceMoves.size();
        List<Map<String, String>> subMapList = splitMap(memberChannelMap, jdaCount);
        int i = 0;
        if (!subMapList.isEmpty()) {
            for (JDA jda : jdasForVoiceMoves) {
                if (i >= subMapList.size()) {
                    break;
                }
                try {
                    moveVoiceMembers(subMapList.get(i), jda, id);
                } catch (Exception ignored) {

                }
                i++;
            }
        } else {
            Log.info("Roster - Start: SubMapList is empty, skipping voice move");
        }



        // Update the roster message to reflect new button states
        if (!roster.isDraft() && roster.getMessageID() != null && roster.getChannelID() != null) {
            Optional<Message> message = MessageUtil.tryGetMessage(guild, roster.getMessageID(), roster.getChannelID());
            message.ifPresent(msg -> msg.editMessage("").useComponentsV2().setComponents(roster.asContainer()).queue());
        }
        return roster.getName() + " is now starting! \n\n" + roster.asPing();
    }






    public static String EndRoster(VoiceChannel moveto, Guild guild, Roster roster){
        dev.coolbot.bot.services.coordination.CoordinationService.INSTANCE.rosterEnding(roster);

        try {
            roster.setEnded(true).updateSelf();
            Log.info("Roster - End: Set ended");
            RealtimeEvents.publishRosterUpdated(guild.getId(), roster.getSnowflakeID(), "ended", roster.getOwnerID(), roster);

            Map<String, String> memberChannelMap = new HashMap<>();
            for(String channelID : roster.getVoiceChannels().values()){
                if(channelID == null){
                    continue;
                }
                VoiceChannel currentVC = guild.getVoiceChannelById(channelID);

                if(currentVC != null){
                    for (Member member2 : currentVC.getMembers()) {
                        memberChannelMap.put(member2.getId(), moveto.getId());
                    }
                    currentVC.delete().queueAfter(1, TimeUnit.MINUTES, (success) -> {

                    });
                }
            }

            String id = guild.getId();
            GuildManager guildManager = Bot.guildManagers.get(id);

            List<JDA> jdasForVoiceMoves = jdAsForVoiceMoves(guild, guildManager);
            int jdaCount = jdasForVoiceMoves.size();
            List<Map<String, String>> subMapList = splitMap(memberChannelMap, jdaCount);
            int i = 0;
            if (!subMapList.isEmpty()) {
                for (JDA jda : jdasForVoiceMoves) {
                    if (i >= subMapList.size()) {
                        break;
                    }
                    try {
                        moveVoiceMembers(subMapList.get(i), jda, id);
                    } catch (Exception ignored) {

                    }

                    i++;
                }
            } else {
                Log.info("Roster - End: SubMapList is empty, skipping voice move");
            }

            Log.info("Roster - End: Attempted moving members with " + i + " JDA shard(s)");
            Optional<Message> message = MessageUtil.tryGetMessage(guild, roster.getMessageID(), roster.getChannelID());
            message.ifPresent(msg -> msg.editMessage("").useComponentsV2().setComponents(roster.asContainer()).queue());
            Log.info("Roster - End: Attempted to edit roster message, message presence: " + message.isPresent());

            // Schedule channel deletion and unregistration after delay to ensure all leave events are processed
            Log.info("Roster - EndModal: Scheduling channel deletion and unregistration for 65,000ms from now");
            new Timer().schedule(new TimerTask() {
                @Override
                public void run() {
                    Log.info("Roster - EndModal: Unregistering roster channels from GuildManager");
                    // Unregister roster channels from GuildManager (after channels are deleted and all voice events processed)
                    for (String channelId : roster.getVoiceChannels().values()) {
                        if (channelId != null) {
                            guildManager.removeRosterChannel(channelId);
                        }
                    }
                    Log.info("Roster - EndModal: LVT");
                    Roster updatedRoster = linkVoiceTimelines(roster);

                    RosterReminderUtils.deleteAllRemindersForRoster(updatedRoster.getSnowflakeID());

                    DBUtils.archiveRoster(updatedRoster);
                    RealtimeEvents.publishRosterUpdated(guild.getId(), updatedRoster.getSnowflakeID(), "archived", updatedRoster.getOwnerID(), updatedRoster);

                    MessageUtil.tryGetMessage(guild, roster.getMessageID(), roster.getChannelID()).ifPresent(value -> value.delete().queue());
                    Log.info("Roster - End: Attemped to delete message");

                    // Send feedback requests AFTER voice timelines are linked
                    // This way we can send to actual attendees, not just signups
                    try {
                        Log.info("Roster - EndModal: Sending feedback requests to attendees");
                        RosterFeedbackService.sendFeedbackRequests(updatedRoster, guild);
                    } catch (Exception e) {
                        Log.logStackTrace(e);
                        // Don't fail if feedback sending fails
                    }
                }
            }, 65000);

            return "Moving voice members, channels will be deleted in 1 minute.";
        } catch (Exception e){
            Log.error("Roster - End: Encountered an error");
            Log.logStackTrace(e);
            return "Encountered an issue ending the roster!";
        }


    }

    public static void moveVoiceMembers(Map<String, String> memberChannelMap, JDA jda, String guildId) {
        Set<String> managedBots=dev.coolbot.bot.services.coordination.VoiceIdentityRegistry.identities().stream().map(worker->worker.getSelfUser().getId()).collect(java.util.stream.Collectors.toSet());

        SelfUser selfUser = jda.getSelfUser();
        Log.format(LogLevel.INFO, "RosterActions - Moving Voice Members: JDA %s (%s) is handling %s in %s",
                selfUser.getEffectiveName(), selfUser.hashCode(), memberChannelMap.toString(), guildId);

        Guild guild = jda.getGuildById(guildId);
        for(String memberId : memberChannelMap.keySet()){
            if(managedBots.contains(memberId))continue;
            VoiceChannel vc = guild.getVoiceChannelById(memberChannelMap.get(memberId));
            try {
                guild.moveVoiceMember(UserSnowflake.fromId(memberId), vc).queue();
            } catch (Exception ignored){}

        }


    }

    /**
     * Updates voice channels for a roster based on current VC groups in roles.
     * Creates new channels for new VC groups, deletes channels for removed VC groups,
     * and moves members to their correct channels.
     *
     * @param guild The guild containing the roster
     * @param roster The roster to update
     * @return A message describing what was done
     */
    public static String UpdateRosterVCs(Guild guild, Roster roster) {
        try {
            Log.info("Roster - UpdateVCs: Starting VC update for roster " + roster.getSnowflakeID());

            // Get current VC groups from the vcGroups structure
            Set<String> currentVCGroups = roster.getVcGroups().values().stream()
                    .map(Roster.VCGroup::getId)
                    .filter(vcGroupId -> vcGroupId != null && !vcGroupId.isEmpty())
                    .collect(Collectors.toSet());

            // Get existing channels
            Map<String, String> existingChannels = roster.getVoiceChannels();
            if (existingChannels == null) {
                existingChannels = new HashMap<>();
            }

            // Get category from first existing channel, or use defaults
            Category category = null;
            List<PermissionOverride> catPermissions = null;
            Member owner = guild.getMemberById(roster.getOwnerID());
            Role rosterLeaderRole = resolveRosterLeaderRole(guild, roster);

            // Try to get category from first existing channel
            for (String channelId : existingChannels.values()) {
                if (channelId != null) {
                    VoiceChannel existingChannel = guild.getVoiceChannelById(channelId);
                    if (existingChannel != null) {
                        category = existingChannel.getParentCategory();
                        if (category != null) {
                            catPermissions = category.getPermissionOverrides();
                        }
                        break;
                    }
                }
            }

            // Fall back to default category if no existing channels
            if (category == null) {
                String guildId = guild.getId();
                GuildManager guildManager = Bot.guildManagers.get(guildId);
                if (guildManager != null) {
                    dev.coolbot.bot.managers.guild.features.GuildFeature feature = 
                            guildManager.getConfig().getFeature(GuildFeatureType.ROSTER);
                    String defaultStartCategoryId = feature.getOption("default_start_category").getValue();
                    if (defaultStartCategoryId != null && !defaultStartCategoryId.equals("DEFAULT_VALUE")) {
                        category = guild.getCategoryById(defaultStartCategoryId);
                        if (category != null) {
                            catPermissions = category.getPermissionOverrides();
                        }
                    }
                }
            }

            if (category == null) {
                return "Error: Could not determine category for voice channels. Please ensure channels exist or default_start_category is configured.";
            }

            StartPttMode inferredMode = inferStartPttMode(guild, roster, existingChannels);

            // Determine changes
            Set<String> newVCGroups = new HashSet<>(currentVCGroups);
            newVCGroups.removeAll(existingChannels.keySet());

            Set<String> removedVCGroups = new HashSet<>(existingChannels.keySet());
            removedVCGroups.removeAll(currentVCGroups);
            removedVCGroups.remove("none"); // Don't try to delete "none" group

            Set<String> unchangedVCGroups = new HashSet<>(currentVCGroups);
            unchangedVCGroups.retainAll(existingChannels.keySet());

            Log.info("Roster - UpdateVCs: New groups: " + newVCGroups + ", Removed groups: " + removedVCGroups + ", Unchanged groups: " + unchangedVCGroups);

            // Create new channels
            Map<String, VoiceChannel> newChannels = new HashMap<>();
            Map<String, String> updatedChannelMap = new HashMap<>(existingChannels);

            for (String groupID : newVCGroups) {
                try {
                    // Find the vcGroup to get its name
                    Roster.VCGroup vcGroup = roster.getVcGroups().get(groupID);
                    if (vcGroup == null) {
                        Log.error("Roster - UpdateVCs: VCGroup not found for ID " + groupID);
                        continue;
                    }
                    String groupName = vcGroup.getName();
                    boolean pttEnabled = isPttEnabledForGroup(vcGroup, inferredMode);
                    ChannelAction<VoiceChannel> channelAction = category.createVoiceChannel(groupName);
                    applyRosterChannelOverwrites(channelAction, catPermissions, pttEnabled, owner, rosterLeaderRole);
                    VoiceChannel channel = channelAction.complete();
                    newChannels.put(groupID, channel);
                    updatedChannelMap.put(groupID, channel.getId());
                    grantTalkbackLeaderPriority(guild, roster, vcGroup, channel);

                    // Register new channel in GuildManager
                    GuildManager guildManager = Bot.guildManagers.get(guild.getId());
                    if (guildManager != null) {
                        guildManager.addRosterChannel(channel.getId(), roster.getSnowflakeID());
                    }

                    Log.info("Roster - UpdateVCs: Created new channel " + channel.getId() + " for group " + groupID + " with name " + groupName);
                } catch (Exception e) {
                    Log.error("Roster - UpdateVCs: Failed to create channel for group " + groupID);
                    Log.logStackTrace(e);
                }
            }

            // Delete removed channels (after moving members)
            Map<String, String> membersToMoveFromDeleted = new HashMap<>();
            for (String groupID : removedVCGroups) {
                String channelId = existingChannels.get(groupID);
                if (channelId != null) {
                    VoiceChannel channelToDelete = guild.getVoiceChannelById(channelId);
                    if (channelToDelete != null) {
                        // Collect members in this channel to move them
                        for (Member member : channelToDelete.getMembers()) {
                            // Move to first remaining channel, or skip if no channels remain
                            if (!updatedChannelMap.isEmpty()) {
                                String firstRemainingChannelId = updatedChannelMap.values().iterator().next();
                                if (firstRemainingChannelId != null) {
                                    membersToMoveFromDeleted.put(member.getId(), firstRemainingChannelId);
                                }
                            }
                        }

                        // Unregister from GuildManager
                        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
                        if (guildManager != null) {
                            guildManager.removeRosterChannel(channelId);
                        }

                        // Delete the channel
                        channelToDelete.delete().queue();
                        updatedChannelMap.remove(groupID);
                        Log.info("Roster - UpdateVCs: Deleted channel " + channelId + " for removed group " + groupID);
                    }
                }
            }

            // Move members from deleted channels
            if (!membersToMoveFromDeleted.isEmpty()) {
                GuildManager guildManager = Bot.guildManagers.get(guild.getId());
                List<JDA> jdasForVoiceMoves = jdAsForVoiceMoves(guild, guildManager);
                int jdaCount = jdasForVoiceMoves.size();
                List<Map<String, String>> subMapList = splitMap(membersToMoveFromDeleted, jdaCount);
                int i = 0;
                if (!subMapList.isEmpty()) {
                    for (JDA jda : jdasForVoiceMoves) {
                        if (i >= subMapList.size()) break;
                        try {
                            moveVoiceMembers(subMapList.get(i), jda, guild.getId());
                        } catch (Exception ignored) {
                        }
                        i++;
                    }
                }
            }

            // Get all channels (both existing and newly created)
            Map<String, VoiceChannel> allChannels = new HashMap<>();
            for (Map.Entry<String, String> entry : updatedChannelMap.entrySet()) {
                String groupID = entry.getKey();
                String channelId = entry.getValue();
                VoiceChannel vc = guild.getVoiceChannelById(channelId);
                if (vc != null) {
                    allChannels.put(groupID, vc);
                }
            }

            // Map members to their target channels
            Map<String, String> memberChannelMap = new HashMap<>();

            // Map members to their target channels from vcGroups hierarchy
            for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
                String vcGroupId = vcGroup.getId();
                if (vcGroupId != null && allChannels.containsKey(vcGroupId)) {
                    VoiceChannel targetChannel = allChannels.get(vcGroupId);
                    
                    // Iterate through all roles in this VC group
                    for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                        // If role has sub-roles, collect members from them
                        if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                            for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                                // Process confirmed members
                                for (String memberID : subRole.getMemberIDs()) {
                                    Member member = guild.getMemberById(memberID);
                                    if (member != null && member.getVoiceState() != null && member.getVoiceState().inAudioChannel()) {
                                        VoiceChannel currentChannel = member.getVoiceState().getChannel().asVoiceChannel();
                                        if (currentChannel != null && currentChannel.getId().equals(targetChannel.getId())) {
                                            continue;
                                        }
                                    }
                                    memberChannelMap.put(memberID, targetChannel.getId());
                                }
                                // Process tentative members
                                for (String memberID : subRole.getTentativeMemberIDs()) {
                                    Member member = guild.getMemberById(memberID);
                                    if (member != null && member.getVoiceState() != null && member.getVoiceState().inAudioChannel()) {
                                        VoiceChannel currentChannel = member.getVoiceState().getChannel().asVoiceChannel();
                                        if (currentChannel != null && currentChannel.getId().equals(targetChannel.getId())) {
                                            continue;
                                        }
                                    }
                                    memberChannelMap.put(memberID, targetChannel.getId());
                                }
                            }
                        } else {
                            // Role has no sub-roles, collect direct members
                            // Process confirmed members
                            for (String memberID : role.getMemberIDs()) {
                                Member member = guild.getMemberById(memberID);
                                if (member != null && member.getVoiceState() != null && member.getVoiceState().inAudioChannel()) {
                                    VoiceChannel currentChannel = member.getVoiceState().getChannel().asVoiceChannel();
                                    if (currentChannel != null && currentChannel.getId().equals(targetChannel.getId())) {
                                        continue;
                                    }
                                }
                                memberChannelMap.put(memberID, targetChannel.getId());
                            }
                            // Process tentative members
                            for (String memberID : role.getTentativeMemberIDs()) {
                                Member member = guild.getMemberById(memberID);
                                if (member != null && member.getVoiceState() != null && member.getVoiceState().inAudioChannel()) {
                                    VoiceChannel currentChannel = member.getVoiceState().getChannel().asVoiceChannel();
                                    if (currentChannel != null && currentChannel.getId().equals(targetChannel.getId())) {
                                        continue;
                                    }
                                }
                                memberChannelMap.put(memberID, targetChannel.getId());
                            }
                        }
                    }
                }
            }

            // Legacy support: Also check roles that might not be in vcGroups yet
            for (Roster.RosterRole role : roster.getRoles().values()) {
                String vcGroup = role.getVcGroup();
                if (vcGroup != null && !vcGroup.equals("none") && allChannels.containsKey(vcGroup)) {
                    VoiceChannel targetChannel = allChannels.get(vcGroup);
                    for (String memberID : role.getMemberIDs()) {
                        // Check if member is already in the correct channel
                        Member member = guild.getMemberById(memberID);
                        if (member != null && member.getVoiceState() != null && member.getVoiceState().inAudioChannel()) {
                            VoiceChannel currentChannel = member.getVoiceState().getChannel().asVoiceChannel();
                            if (currentChannel != null && currentChannel.getId().equals(targetChannel.getId())) {
                                // Member is already in correct channel, skip
                                continue;
                            }
                        }
                        // Member needs to be moved
                        memberChannelMap.put(memberID, targetChannel.getId());
                    }
                }
            }

            // Move members to correct channels
            if (!memberChannelMap.isEmpty()) {
                GuildManager guildManager = Bot.guildManagers.get(guild.getId());
                List<JDA> jdasForVoiceMoves = jdAsForVoiceMoves(guild, guildManager);
                int jdaCount = jdasForVoiceMoves.size();
                List<Map<String, String>> subMapList = splitMap(memberChannelMap, jdaCount);
                int i = 0;
                if (!subMapList.isEmpty()) {
                    for (JDA jda : jdasForVoiceMoves) {
                        if (i >= subMapList.size()) break;
                        try {
                            moveVoiceMembers(subMapList.get(i), jda, guild.getId());
                        } catch (Exception ignored) {
                        }
                        i++;
                    }
                }
            }

            // Update roster with new channel map
            roster.setVoiceChannels(updatedChannelMap).updateSelf();
            syncTalkbackLeaderPriority(guild, roster);
            RealtimeEvents.publishRosterUpdated(guild.getId(), roster.getSnowflakeID(), "updated", roster.getOwnerID(), roster);

            // Build response message
            StringBuilder response = new StringBuilder();
            response.append("Voice channels updated for ").append(roster.getName()).append("!\n");
            if (!newVCGroups.isEmpty()) {
                response.append("Created ").append(newVCGroups.size()).append(" new channel(s). ");
            }
            if (!removedVCGroups.isEmpty()) {
                response.append("Deleted ").append(removedVCGroups.size()).append(" channel(s). ");
            }
            if (!memberChannelMap.isEmpty()) {
                response.append("Moved ").append(memberChannelMap.size()).append(" member(s) to correct channels.");
            }
            if (newVCGroups.isEmpty() && removedVCGroups.isEmpty() && memberChannelMap.isEmpty()) {
                response.append("No changes needed.");
            }

            Log.info("Roster - UpdateVCs: Completed VC update for roster " + roster.getSnowflakeID());
            return response.toString();

        } catch (Exception e) {
            Log.error("Roster - UpdateVCs: Encountered an error");
            Log.logStackTrace(e);
            return "Encountered an issue updating voice channels!";
        }
    }


    private static boolean isPttEnabledForGroup(Roster.VCGroup vcGroup, StartPttMode mode) {
        return switch (mode) {
            case FORCE_ON -> true;
            case FORCE_OFF -> false;
            case USE_GROUP_CONFIG -> vcGroup != null && vcGroup.isPttEnabled();
        };
    }

    private static Role resolveRosterLeaderRole(Guild guild, Roster roster) {
        String roleId = roster.getRoleID();
        if (!FeatureRoleUtil.isConfiguredRoleId(roleId)) {
            return null;
        }
        return guild.getRoleById(roleId);
    }

    /** Grants Discord Priority Speaker to role leaders in their VC so Priority PTT talk-back can work. */
    public static void syncTalkbackLeaderPriority(Guild guild, Roster roster) {
        if (guild == null || roster == null || roster.getVcGroups() == null || roster.getVoiceChannels() == null) {
            return;
        }
        if (!talkbackLeaderPriorityEnabled(roster)) {
            return;
        }
        for (Roster.VCGroup group : roster.getVcGroups().values()) {
            String channelId = roster.getVoiceChannels().get(group.getId());
            if (channelId == null) {
                continue;
            }
            VoiceChannel channel = guild.getVoiceChannelById(channelId);
            if (channel != null) {
                grantTalkbackLeaderPriority(guild, roster, group, channel);
            }
        }
    }

    private static boolean talkbackLeaderPriorityEnabled(Roster roster) {
        var policy = roster.getVoiceCoordination();
        return policy != null && policy.enabled() && policy.talkback();
    }

    private static void grantTalkbackLeaderPriority(Guild guild, Roster roster, Roster.VCGroup group, VoiceChannel channel) {
        if (!talkbackLeaderPriorityEnabled(roster) || group == null || channel == null) {
            return;
        }
        for (String leaderId : leaderIdsForGroup(roster, group)) {
            Member leader = guild.getMemberById(leaderId);
            if (leader == null) {
                continue;
            }
            try {
                channel.upsertPermissionOverride(leader).grant(Permission.PRIORITY_SPEAKER).queue();
            } catch (Exception e) {
                Log.warn("Roster - Could not grant Priority Speaker to leader " + leaderId + " in " + channel.getId());
                Log.logStackTrace(e);
            }
        }
    }

    private static Set<String> leaderIdsForGroup(Roster roster, Roster.VCGroup group) {
        Set<String> leaders = new LinkedHashSet<>();
        var policy = roster.getVoiceCoordination();
        if (policy != null && policy.includeLeaders() && roster.getOwnerID() != null && !roster.getOwnerID().isBlank()) {
            leaders.add(roster.getOwnerID());
        }
        if (group.getRoles() == null) {
            return leaders;
        }
        for (Roster.RosterRole role : group.getRoles().values()) {
            collectLeaderIds(role, leaders);
        }
        return leaders;
    }

    private static void collectLeaderIds(Roster.RosterRole role, Set<String> leaders) {
        if (role == null) {
            return;
        }
        String leaderId = role.getLeaderID();
        if (leaderId != null && !leaderId.isBlank()) {
            leaders.add(leaderId);
        }
        if (role.getSubRoles() != null) {
            for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                collectLeaderIds(subRole, leaders);
            }
        }
    }

    private static boolean isPttDeniedOnChannel(VoiceChannel channel) {
        for (PermissionOverride override : channel.getPermissionOverrides()) {
            if (override.getDenied().contains(Permission.VOICE_USE_VAD)) {
                return true;
            }
        }
        return false;
    }

    private static StartPttMode inferStartPttMode(Guild guild, Roster roster, Map<String, String> existingChannels) {
        boolean foundAnyChannel = false;
        boolean anyPttDenied = false;
        boolean anyPttAllowed = false;
        boolean matchesGroupConfig = true;

        for (Map.Entry<String, String> entry : existingChannels.entrySet()) {
            String groupId = entry.getKey();
            String channelId = entry.getValue();
            if (channelId == null || "none".equalsIgnoreCase(groupId)) {
                continue;
            }
            VoiceChannel channel = guild.getVoiceChannelById(channelId);
            if (channel == null) {
                continue;
            }

            foundAnyChannel = true;
            boolean denied = isPttDeniedOnChannel(channel);
            if (denied) {
                anyPttDenied = true;
            } else {
                anyPttAllowed = true;
            }

            Roster.VCGroup vcGroup = roster.getVcGroups().get(groupId);
            if (vcGroup != null && vcGroup.isPttEnabled() != denied) {
                matchesGroupConfig = false;
            }
        }

        if (!foundAnyChannel) {
            return StartPttMode.USE_GROUP_CONFIG;
        }
        if (anyPttDenied && !anyPttAllowed) {
            return StartPttMode.FORCE_ON;
        }
        if (!anyPttDenied && anyPttAllowed) {
            return matchesGroupConfig ? StartPttMode.USE_GROUP_CONFIG : StartPttMode.FORCE_OFF;
        }
        return matchesGroupConfig ? StartPttMode.USE_GROUP_CONFIG : StartPttMode.FORCE_ON;
    }

    private static void applyRosterChannelOverwrites(
            ChannelAction<VoiceChannel> channelAction,
            List<PermissionOverride> categoryOverrides,
            boolean pttEnabled,
            Member owner,
            Role rosterLeaderRole
    ) {
        if (categoryOverrides != null) {
            categoryOverrides.forEach(override -> {
                EnumSet<Permission> allowed = override.getAllowed().isEmpty()
                        ? EnumSet.noneOf(Permission.class)
                        : EnumSet.copyOf(override.getAllowed());
                EnumSet<Permission> denied = override.getDenied().isEmpty()
                        ? EnumSet.noneOf(Permission.class)
                        : EnumSet.copyOf(override.getDenied());

                allowed.add(Permission.MESSAGE_SEND);
                allowed.add(Permission.MESSAGE_HISTORY);
                denied.remove(Permission.MESSAGE_SEND);
                denied.remove(Permission.MESSAGE_HISTORY);

                if (pttEnabled) {
                    allowed.remove(Permission.VOICE_USE_VAD);
                    denied.add(Permission.VOICE_USE_VAD);
                } else {
                    denied.remove(Permission.VOICE_USE_VAD);
                }

                try {
                    channelAction.addPermissionOverride(override.getPermissionHolder(), allowed, denied);
                } catch (Exception ignored) {
                    Log.logStackTrace(ignored);
                }
            });
        }

        if (owner != null) {
            channelAction.addPermissionOverride(owner, List.of(Permission.MANAGE_CHANNEL, Permission.VOICE_MOVE_OTHERS), List.of());
        }
        if (rosterLeaderRole != null) {
            channelAction.addPermissionOverride(rosterLeaderRole, List.of(Permission.MANAGE_CHANNEL, Permission.VOICE_MOVE_OTHERS), List.of());
        }
    }

    /**
     * Discord identities to use for roster voice moves. {@link GuildManager#availableJDAs} holds
     * the primary Cool Bot JDA plus any slim JDAs registered for this guild - separate application
     * identities to spread REST work across rate-limit buckets ({@link Bot#slimJDAs}), not gateway
     * sharding. If the set is still empty (e.g. race before listeners run), fall back to
     * {@link Bot#jda} when it is in this guild, otherwise {@link Guild#getJDA()}.
     */
    private static List<JDA> jdAsForVoiceMoves(Guild guild, GuildManager guildManager) {
        if (guildManager != null && !guildManager.availableJDAs.isEmpty()) {
            return new ArrayList<>(guildManager.availableJDAs);
        }
        JDA primary = Bot.jda;
        if (primary != null && primary.getGuildById(guild.getId()) != null) {
            return List.of(primary);
        }
        return List.of(guild.getJDA());
    }

    public static <K, V> List<Map<K, V>> splitMap(Map<K, V> originalMap, int parts) {
        if (parts <= 0) throw new IllegalArgumentException("Parts must be > 0");

        List<Map.Entry<K, V>> entries = new ArrayList<>(originalMap.entrySet());
        int chunkSize = (int) Math.ceil((double) entries.size() / parts);

        return IntStream.range(0, parts)
                .mapToObj(i -> entries.stream()
                        .skip((long) i * chunkSize)
                        .limit(chunkSize)
                        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                                (a, b) -> b, LinkedHashMap::new)))
                .filter(map -> !map.isEmpty())
                .collect(Collectors.toList());
    }

    /**
     * Links voice timelines to a roster based on the voice channel snowflake IDs.
     * This should be called when a roster is ending to preserve attendance data.
     *
     * @param roster The roster to link timelines to
     * @return The roster with linked timelines
     */
    public static Roster linkVoiceTimelines(Roster roster) {
        Log.info("Roster - LVT invoked");
        Optional<Roster> rosterColRoster = DBUtils.findRosterByID(roster.getSnowflakeID());
        if(rosterColRoster.isEmpty()){
            Log.info("Roster - LVT: Roster not found in roster collection");
            Optional<Roster> archiveColRoster = DBUtils.findArchiveRosterByID(roster.getSnowflakeID());
            if(archiveColRoster.isPresent()){
                Log.info("Roster - LVT: Roster found in roster_archive collection");
                roster = archiveColRoster.get();
            } else {
                Log.info("Roster - LVT: Roster not found in roster_archive or roster collection");
                return roster;
            }
        }


        if (roster.getVoiceChannels() == null || roster.getVoiceChannels().isEmpty()) {
            Log.info("Roster - LVT: Roster has no voice channels, skipping timeline linking");
            return roster;
        }

        Log.info("Roster - LVT: Voice channels found: " + roster.getVoiceChannels().size());

        // Iterate through all voice channels created for this roster
        for (String channelID : roster.getVoiceChannels().values()) {
            if (channelID == null) {
                continue;
            }

            Log.info("Roster - LVT: Looking for timeline for channel: " + channelID);

            // Try to find a timeline for this channel
            Optional<VCTimelineChannel> timelineByID = DBUtils.findTimelineByID(channelID);

            if (timelineByID.isPresent()) {
                Log.info("Roster - LVT: Found timeline for channel " + channelID + ", adding to roster");
                roster.addVoiceTimeline(timelineByID.get().setDeleted());
            } else {
                Log.info("Roster - LVT: No timeline found for channel: " + channelID);
            }
        }

        if (roster.getVoiceTimelines() != null) {
            Log.info("Roster - LVT: Total timelines linked: " + roster.getVoiceTimelines().size());
        } else {
            Log.info("Roster - LVT: Voice timelines map is null after linking");
        }

        // Update the roster in the database with the linked timelines
        roster.updateSelf();

        if (roster.isArchived()) {
            GuildManager gm = Bot.guildManagers != null ? Bot.guildManagers.get(roster.getGuildID()) : null;
            if (gm != null) {
                gm.recordArchivedRosterEmbeddedAttendance(roster);
            }
        }

        return roster;
    }
}



