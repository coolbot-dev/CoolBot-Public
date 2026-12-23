package dev.coolbot.bot.db.objects;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.mediagallery.MediaGallery;
import net.dv8tion.jda.api.components.mediagallery.MediaGalleryItem;
import net.dv8tion.jda.api.components.selections.SelectOption;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class Roster extends DBObject{

    private String channelID;
    private String guildID;
    private String messageID;
    private String ownerID;
    private APIMember owner;
    private String name;
    private String description;
    private long startTime;
    private String rondevous;
    private LinkedHashMap<String, VCGroup> vcGroups; // Primary structure
    @Deprecated
    private Map<String, RosterRole> roles; // Backwards compatibility for v1/v2 API (read-only)
    private String roleID;
    Map<String, String> voiceChannels;
    Map<String, VCTimelineChannel> voiceTimelines;
    private Map<String, APIMember> memberMap;
    boolean draft;
    boolean template;
    boolean archived;
    boolean started;
    boolean ended;
    private int readyTimeOffset;
    private List<String> tags;
    private RecurrencePattern recurrence;
    private String parentTemplateId;
    private dev.coolbot.bot.services.coordination.VoicePolicy voiceCoordination;

    public dev.coolbot.bot.services.coordination.VoicePolicy getVoiceCoordination() { return voiceCoordination; }
    public Roster setVoiceCoordination(dev.coolbot.bot.services.coordination.VoicePolicy value) { this.voiceCoordination = value; return this; }
    private long templateScheduledStartTime; // Original startTime from template (for recurring rosters, tracks when it was originally scheduled)
    private long scheduledPostTime; // When this roster should be auto-posted (for recurring rosters)
    private long lastUpdated; // Shadows DBObject's transient field for serialization
    private String mediaUrl; // Deprecated: use mediaUrls; kept for backward compat
    private List<String> mediaUrls; // Up to 4 image URLs
    private long createdAt; // Timestamp when roster was created
    /** When true, organizer DM reminders for "start roster" at/after start time are suppressed for this roster. */
    private boolean organizerStartReminderMuted;
    /** Last time an organizer start reminder was sent (ms); 0 = none yet. Used for 2-minute cadence. */
    private long organizerStartReminderLastSentAt;
    /**
     * Millis when roster definition/metadata last changed. Not bumped on join/leave/switch (only {@link #updateSelf()} paths
     * that mutate structure should call {@link #bumpRosterStructureRevision()}). Used for optimistic concurrency without
     * conflicting on membership activity.
     */
    private long rosterStructureUpdatedAt;

    public Roster(String guildID, String channelID, String ownerID, APIMember owner, String name, String description) {
        super(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.guildID = guildID;
        this.channelID = channelID;
        this.ownerID = ownerID;
        this.name = name;
        this.owner = owner;
        this.description = description;
        this.vcGroups = new LinkedHashMap<>();
        this.roles = new HashMap<>(); // For backwards compatibility
        this.voiceChannels = new HashMap<>();
        this.voiceTimelines = null;
        this.memberMap = new HashMap<>();
        this.draft = false;
        this.template = false;
        readyTimeOffset = 30;
        this.tags = new ArrayList<>();
        this.recurrence = null;
        this.parentTemplateId = null;
        this.templateScheduledStartTime = 0;
        this.scheduledPostTime = 0;
        this.lastUpdated = 0;
        this.mediaUrl = null;
        this.mediaUrls = new ArrayList<>();
        this.organizerStartReminderMuted = false;
        this.organizerStartReminderLastSentAt = 0;
        this.rosterStructureUpdatedAt = 0;
    }


    public String getMessageID() {
        return messageID;
    }

    public Roster setChannelID(String channelID) {
        this.channelID = channelID;
        return this;
    }

    public Map<String, String> getVoiceChannels() {
        return voiceChannels;
    }

    public Roster setVoiceChannels(Map<String, String> voiceChannels) {
        this.voiceChannels = voiceChannels;
        return this;
    }

    public Roster setOwner(APIMember owner) {
        this.owner = owner;
        return this;
    }

    public Map<String, VCTimelineChannel> getVoiceTimelines() {
        return voiceTimelines;
    }

    public APIMember getOwner() {
        return owner;
    }

    public Roster setVoiceTimelines(Map<String, VCTimelineChannel> voiceTimelines) {
        this.voiceTimelines = voiceTimelines;
        return this;
    }

    public String getGuildID() {
        return guildID;
    }

    public Roster setGuildID(String guildID) {
        this.guildID = guildID;
        return this;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public Roster setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
        return this;
    }

    public boolean isOrganizerStartReminderMuted() {
        return organizerStartReminderMuted;
    }

    public Roster setOrganizerStartReminderMuted(boolean organizerStartReminderMuted) {
        this.organizerStartReminderMuted = organizerStartReminderMuted;
        return this;
    }

    public long getOrganizerStartReminderLastSentAt() {
        return organizerStartReminderLastSentAt;
    }

    public Roster setOrganizerStartReminderLastSentAt(long organizerStartReminderLastSentAt) {
        this.organizerStartReminderLastSentAt = organizerStartReminderLastSentAt;
        return this;
    }

    public String getMediaUrl() {
        return mediaUrl;
    }

    public Roster setMediaUrl(String mediaUrl) {
        this.mediaUrl = mediaUrl;
        return this;
    }

    /** Effective media list (max 4). Uses mediaUrls if set, else [mediaUrl] for backward compat. */
    public List<String> getMediaUrls() {
        if (mediaUrls != null && !mediaUrls.isEmpty()) {
            return mediaUrls.stream()
                    .filter(u -> u != null && !u.isBlank())
                    .limit(4)
                    .collect(Collectors.toList());
        }
        if (mediaUrl != null && !mediaUrl.isBlank()) {
            return List.of(mediaUrl);
        }
        return List.of();
    }

    public Roster setMediaUrls(List<String> mediaUrls) {
        this.mediaUrls = mediaUrls != null ? mediaUrls.stream()
                .filter(u -> u != null && !u.isBlank())
                .limit(4)
                .collect(Collectors.toList()) : new ArrayList<>();
        this.mediaUrl = this.mediaUrls.isEmpty() ? null : this.mediaUrls.get(0);
        return this;
    }

    public LinkedHashMap<String, VCGroup> getVcGroups() {
        return vcGroups;
    }

    public Roster setVcGroups(LinkedHashMap<String, VCGroup> vcGroups) {
        this.vcGroups = vcGroups;
        return this;
    }

    public boolean isDraft() {
        return draft;
    }

    public boolean isTemplate() {
        return template;
    }

    public Roster setDraft(boolean draft) {
        this.draft = draft;
        return this;
    }

    public boolean isArchived() {
        return archived;
    }

    public Roster setArchived(boolean archived) {
        this.archived = archived;
        return this;
    }

    public boolean isStarted() {
        return started;
    }

    public Roster setStarted(boolean started) {
        this.started = started;
        return this;
    }

    public boolean isEnded() {
        return ended;
    }

    public Roster setEnded(boolean ended) {
        this.ended = ended;
        return this;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Roster setMessageID(String messageID) {
        this.messageID = messageID;
        return this;
    }

    public void setRoleID(String roleID) {
        this.roleID = roleID;
    }

    public String getRoleID() {
        return roleID;
    }

    public long getStartTime() {
        return startTime;
    }

    /** Values below this are stored as epoch seconds (not ms). Normalize so callers get ms. */
    private static final long LIKELY_SECONDS_THRESHOLD_MS = 1_000_000_000_000L;

    /** Start time in milliseconds. Use for comparisons with System.currentTimeMillis() and for Instant.ofEpochMilli. */
    public long getStartTimeMs() {
        if (startTime <= 0) return 0;
        return startTime < LIKELY_SECONDS_THRESHOLD_MS ? startTime * 1000 : startTime;
    }

    /** Start time in seconds (for Discord &lt;t:sec:F&gt; and other second-based APIs). */
    public long getStartTimeSeconds() {
        return getStartTimeMs() / 1000;
    }

    public void setStartTime(long startTime) {
        this.startTime = startTime;
    }

    public String getRondevous() {
        return rondevous;
    }

    public void setRondevous(String rondevous) {
        this.rondevous = rondevous;
    }

    public Map<String, RosterRole> getRoles() {
        return roles;
    }

    public Roster setRoles(Map<String, RosterRole> roles){
        this.roles = roles;
        return this;
    }
    public Roster removeUserFromRoles(String userID){
        if (vcGroups != null && !vcGroups.isEmpty()) {
            // Remove from vcGroups structure
            for (VCGroup vcGroup : vcGroups.values()) {
                for (RosterRole role : vcGroup.getRoles().values()) {
                    role.getMemberIDs().remove(userID);
                    if (role.tentativeMemberIDs != null) {
                        role.tentativeMemberIDs.remove(userID);
                    }
                    // Also remove from sub-roles
                    if (role.getSubRoles() != null) {
                        for (RosterRole subRole : role.getSubRoles().values()) {
                            subRole.getMemberIDs().remove(userID);
                            if (subRole.tentativeMemberIDs != null) {
                                subRole.tentativeMemberIDs.remove(userID);
                            }
                        }
                    }
                }
            }
        } else {
            // Fallback to old structure
            for (String s : getRoles().keySet()) {
                RosterRole role = roles.get(s);
                role.removeMember(userID);
                roles.put(s, role);
            }
        }
        
        // Remove roster signup from analytics (user is no longer in any role)
        GuildManager guildManager = Bot.guildManagers.get(guildID);
        if (guildManager != null) {
            guildManager.removeRosterSignup(userID, getSnowflakeID());
        }
        
        return this;
    }

    public Roster addVoiceTimeline(VCTimelineChannel timeline){
        if(voiceTimelines == null){
            voiceTimelines = new HashMap<>();
        }
        voiceTimelines.put(timeline.getSnowflakeID(), timeline);
        return this;
    }

    /**
     * Legacy method for backwards compatibility - delegates to new signature
     */
    @Deprecated
    public Roster addUserToRole(String roleID, String userID, APIMember member){
        // Find which vcGroup and role this roleID belongs to
        if (vcGroups != null) {
            for (VCGroup vcGroup : vcGroups.values()) {
                if (vcGroup.getRoles().containsKey(roleID)) {
                    return addUserToRole(vcGroup.getId(), roleID, null, userID, member, false);
                }
            }
        }
        // Fallback to old behavior
        RosterRole role = roles.get(roleID);
        if (role != null) {
            roles.put(roleID, role.addMember(userID));
            memberMap.put(userID, member);
        }
        return this;
    }

    /**
     * Add user to a role with tentative support and overflow handling
     * @param vcGroupId The VC group ID
     * @param roleId The role ID (parent role if has sub-roles)
     * @param subRoleId The sub-role ID (null if role has no sub-roles)
     * @param userId The user ID to add
     * @param member The member object
     * @param tentative Whether this is a tentative signup
     * @return This roster for chaining
     */
    public Roster addUserToRole(String vcGroupId, String roleId, String subRoleId, String userId, APIMember member, boolean tentative) {
        if (vcGroups == null || vcGroups.isEmpty()) {
            return this;
        }
        
        VCGroup vcGroup = vcGroups.get(vcGroupId);
        if (vcGroup == null) {
            return this;
        }
        
        RosterRole role = vcGroup.getRoles().get(roleId);
        if (role == null) {
            return this;
        }
        
        // Determine target role (sub-role if specified, otherwise parent)
        RosterRole targetRole = role;
        if (subRoleId != null && role.getSubRoles() != null) {
            targetRole = role.getSubRoles().get(subRoleId);
            if (targetRole == null) {
                return this;
            }
        } else if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
            // Cannot join parent role directly if it has sub-roles
            Log.warn("Cannot add user directly to role with sub-roles");
            return this;
        }
        
        // Check if user is already in this exact role (status change case)
        boolean wasConfirmed = targetRole.getMemberIDs().contains(userId);
        boolean wasTentative = targetRole.tentativeMemberIDs != null && targetRole.tentativeMemberIDs.contains(userId);
        
        if ((wasConfirmed || wasTentative) && !tentative) {
            // Trying to switch from tentative to confirmed or re-confirm
            // maxMembers = 0 means unlimited, so never full
            if (wasTentative && targetRole.getMaxMembers() > 0 && targetRole.getMemberIDs().size() >= targetRole.getMaxMembers()) {
                // Cannot switch to confirmed - role is full
                Log.warn("Role is full, cannot change from tentative to confirmed");
                return this;
            }
            // Simple status change - remove from old and add to new
            if (wasTentative && targetRole.tentativeMemberIDs != null) {
                targetRole.tentativeMemberIDs.remove(userId);
            }
            if (!wasConfirmed) {
                targetRole.getMemberIDs().add(userId);
            }
        } else if (tentative) {
            // Tentative signup - don't count against capacity, but still prevent joining if full
            // Check if role is full (only confirmed members count)
            // maxMembers = 0 means unlimited, so never full
            if (targetRole.getMaxMembers() > 0 && targetRole.getMemberIDs().size() >= targetRole.getMaxMembers()) {
                // Role is full - check if overflow is allowed
                if (!role.isAllowOverflow()) {
                    Log.warn("Role is full, cannot add tentative member (no overflow allowed)");
                    return this;
                }
                // Overflow allowed - create overflow role for tentative member
                net.dv8tion.jda.api.entities.Member discordMember = null;
                try {
                    discordMember = Bot.jda.getGuildById(guildID).getMemberById(userId);
                } catch (Exception e) {
                    Log.error("Failed to get member for overflow creation");
                }
                
                if (discordMember != null) {
                    RosterRole overflowRole = createOverflowRole(vcGroup, role, userId, discordMember);
                    if (overflowRole != null) {
                        // Map original sub-role ID to overflow sub-role ID
                        String overflowSubRoleId = null;
                        if (subRoleId != null && overflowRole.getSubRoles() != null && !overflowRole.getSubRoles().isEmpty()) {
                            // Find the corresponding sub-role in overflow role by matching the original sub-role's name
                            RosterRole originalSubRole = role.getSubRoles().get(subRoleId);
                            if (originalSubRole != null) {
                                for (Map.Entry<String, RosterRole> entry : overflowRole.getSubRoles().entrySet()) {
                                    if (entry.getValue().getRoleName().equals(originalSubRole.getRoleName())) {
                                        overflowSubRoleId = entry.getKey();
                                        break;
                                    }
                                }
                            }
                        }
                        // Recursively add user to overflow role with mapped sub-role ID
                        Roster result = addUserToRole(vcGroupId, overflowRole.getId(), overflowSubRoleId, userId, member, tentative);
                        
                        // Verify user was actually added - if not, remove the empty overflow role
                        boolean userAdded = false;
                        if (overflowSubRoleId != null && overflowRole.getSubRoles() != null) {
                            RosterRole overflowSubRole = overflowRole.getSubRoles().get(overflowSubRoleId);
                            if (overflowSubRole != null) {
                                userAdded = overflowSubRole.getMemberIDs().contains(userId) ||
                                          (overflowSubRole.getTentativeMemberIDs() != null && 
                                           overflowSubRole.getTentativeMemberIDs().contains(userId));
                            }
                        } else {
                            userAdded = overflowRole.getMemberIDs().contains(userId) ||
                                      (overflowRole.getTentativeMemberIDs() != null && 
                                       overflowRole.getTentativeMemberIDs().contains(userId));
                        }
                        
                        if (!userAdded) {
                            // User wasn't added - remove the empty overflow role
                            Log.warn("Removing empty overflow role " + overflowRole.getRoleName() + " - tentative user addition failed");
                            LinkedHashMap<String, RosterRole> roles = vcGroup.getRoles();
                            roles.remove(overflowRole.getId());
                            vcGroup.setRoles(roles);
                        }
                        
                        return result;
                    }
                }
                Log.warn("Role is full and overflow creation failed for tentative member");
                return this;
            }
            // Role has space - add as tentative
            // Ensure tentativeMemberIDs is initialized
            if (targetRole.tentativeMemberIDs == null) {
                targetRole.tentativeMemberIDs = new LinkedHashSet<>();
            }
            targetRole.tentativeMemberIDs.add(userId);
        } else {
            // Confirmed signup - check capacity
            // maxMembers = 0 means unlimited
            if (targetRole.getMaxMembers() == 0 || targetRole.getMemberIDs().size() < targetRole.getMaxMembers()) {
                // Space available
                targetRole.getMemberIDs().add(userId);
            } else if (targetRole.tentativeMemberIDs != null && !targetRole.tentativeMemberIDs.isEmpty()) {
                // Full but has tentative - displace one (LIFO - most recent)
                String displacedUserId = null;
                Iterator<String> iter = targetRole.tentativeMemberIDs.iterator();
                while (iter.hasNext()) {
                    displacedUserId = iter.next();
                }
                if (displacedUserId != null) {
                    final String finalDisplacedUserId = displacedUserId;
                    final String finalRoleName = targetRole.getRoleName();
                    targetRole.tentativeMemberIDs.remove(displacedUserId);
                    // Send DM notification
                    try {
                        Bot.jda.getUserById(finalDisplacedUserId).openPrivateChannel().queue(
                            channel -> channel.sendMessage("You were moved to tentative for " + finalRoleName + 
                                " in " + name + " because a confirmed member joined.").queue(),
                            failure -> Log.warn("Failed to send tentative displacement DM to " + finalDisplacedUserId + " for roster " + getSnowflakeID())
                        );
                    } catch (Exception e) {
                        Log.warn("Failed to send tentative displacement DM to " + finalDisplacedUserId + " for roster " + getSnowflakeID());
                    }
                }
                targetRole.getMemberIDs().add(userId);
            } else if (role.isAllowOverflow()) {
                // Full with no tentative - create overflow
                net.dv8tion.jda.api.entities.Member discordMember = null;
                try {
                    discordMember = Bot.jda.getGuildById(guildID).getMemberById(userId);
                } catch (Exception e) {
                    Log.error("Failed to get member for overflow creation");
                }
                
                if (discordMember != null) {
                    RosterRole overflowRole = createOverflowRole(vcGroup, role, userId, discordMember);
                    if (overflowRole != null) {
                        // Map original sub-role ID to overflow sub-role ID
                        String overflowSubRoleId = null;
                        if (subRoleId != null && overflowRole.getSubRoles() != null && !overflowRole.getSubRoles().isEmpty()) {
                            // Find the corresponding sub-role in overflow role by matching the original sub-role's name
                            RosterRole originalSubRole = role.getSubRoles().get(subRoleId);
                            if (originalSubRole != null) {
                                for (Map.Entry<String, RosterRole> entry : overflowRole.getSubRoles().entrySet()) {
                                    if (entry.getValue().getRoleName().equals(originalSubRole.getRoleName())) {
                                        overflowSubRoleId = entry.getKey();
                                        break;
                                    }
                                }
                            }
                        }
                        // Recursively add user to overflow role with mapped sub-role ID
                        Roster result = addUserToRole(vcGroupId, overflowRole.getId(), overflowSubRoleId, userId, member, tentative);
                        
                        // Verify user was actually added - if not, remove the empty overflow role
                        boolean userAdded = false;
                        if (overflowSubRoleId != null && overflowRole.getSubRoles() != null) {
                            RosterRole overflowSubRole = overflowRole.getSubRoles().get(overflowSubRoleId);
                            if (overflowSubRole != null) {
                                userAdded = overflowSubRole.getMemberIDs().contains(userId) ||
                                          (overflowSubRole.getTentativeMemberIDs() != null && 
                                           overflowSubRole.getTentativeMemberIDs().contains(userId));
                            }
                        } else {
                            userAdded = overflowRole.getMemberIDs().contains(userId) ||
                                      (overflowRole.getTentativeMemberIDs() != null && 
                                       overflowRole.getTentativeMemberIDs().contains(userId));
                        }
                        
                        if (!userAdded) {
                            // User wasn't added - remove the empty overflow role
                            Log.warn("Removing empty overflow role " + overflowRole.getRoleName() + " - user addition failed");
                            LinkedHashMap<String, RosterRole> roles = vcGroup.getRoles();
                            roles.remove(overflowRole.getId());
                            vcGroup.setRoles(roles);
                        }
                        
                        return result;
                    }
                }
                Log.warn("Role is full and overflow creation failed");
                return this;
            } else {
                // Full with no overflow allowed
                Log.warn("Role is full and overflow not allowed");
                return this;
            }
        }
        
        // Validate Discord role requirements for sub-roles
        if (subRoleId != null && targetRole.getRequiredRoleIds() != null && !targetRole.getRequiredRoleIds().isEmpty()) {
            try {
                net.dv8tion.jda.api.entities.Member discordMember = Bot.jda.getGuildById(guildID).getMemberById(userId);
                if (discordMember != null) {
                    boolean hasRequiredRole = false;
                    for (String requiredRoleId : targetRole.getRequiredRoleIds()) {
                        net.dv8tion.jda.api.entities.Role discordRole = discordMember.getGuild().getRoleById(requiredRoleId);
                        if (discordRole != null && discordMember.getRoles().contains(discordRole)) {
                            hasRequiredRole = true;
                            break;
                        }
                    }
                    if (!hasRequiredRole) {
                        // Remove user - they don't have required roles
                        targetRole.getMemberIDs().remove(userId);
                        if (targetRole.tentativeMemberIDs != null) {
                            targetRole.tentativeMemberIDs.remove(userId);
                        }
                        Log.warn("User does not have required Discord roles for sub-role");
                        return this;
                    }
                }
            } catch (Exception e) {
                Log.error("Failed to validate Discord role requirements");
            }
        }
        
        memberMap.put(userId, member);
        
        // Record roster signup in analytics with status
        GuildManager guildManager = Bot.guildManagers.get(guildID);
        if (guildManager != null) {
            String status = tentative ? "tentative" : "confirmed";
            guildManager.recordRosterSignup(userId, getSnowflakeID(), name, targetRole.getRoleName(), status);
        }
        
        syncRolesMapFromVCGroups();
        return this;
    }
    public Roster removeUserFromRole(String roleID, String userID){
        roles.put(roleID, roles.get(roleID).removeMember(userID));
        
        // Check if user is no longer in any role, if so remove from analytics
        boolean stillInRoster = false;
        for (RosterRole rosterRole : roles.values()) {
            if (rosterRole.getMemberIDs().contains(userID)) {
                stillInRoster = true;
                break;
            }
        }
        if (!stillInRoster) {
            GuildManager guildManager = dev.coolbot.bot.Bot.guildManagers.get(guildID);
            if (guildManager != null) {
                guildManager.removeRosterSignup(userID, getSnowflakeID());
            }
        }
        
        return this;
    }

    public String getDescription() {
        return description;
    }

    public String getName() {
        return name;
    }

    public String getOwnerID() {
        return ownerID;
    }

    public void setOwnerID(String ownerID) {
        this.ownerID = ownerID;
    }

    public String getChannelID() {
        return channelID;
    }

    public String asMessage(){
        StringBuilder message = new StringBuilder();
        message.append("# ").append(name);
        message.append("\n").append(description);
        message.append("\n\nLocation: ").append(rondevous);
        message.append("\n## Start time: <t:").append(startTime).append(":F>");
        if(readyTimeOffset != 0){
            message.append("\n## Ready time: <t:").append(startTime - (readyTimeOffset * 60L)).append(":F>");
        }
        
        // Use vcGroups if available
        if (vcGroups != null && !vcGroups.isEmpty()) {
            List<VCGroup> sortedGroups = new ArrayList<>(vcGroups.values());
            sortedGroups.sort(Comparator.comparingInt(VCGroup::getOrder));
            
            for (VCGroup vcGroup : sortedGroups) {
                message.append("\n## ").append(vcGroup.getName());
                
                for (RosterRole role : vcGroup.getRoles().values()) {
                    if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                        // Role with sub-roles - show aggregate
                        int aggregateConfirmed = 0;
                        for (RosterRole subRole : role.getSubRoles().values()) {
                            aggregateConfirmed += subRole.getMemberIDs().size();
                        }
                        message.append("\n### ").append(role.getRoleName());
                        // Only show limit if maxMembers > 0 (0 means unlimited)
                        if (role.getMaxMembers() > 0) {
                            message.append(" [ ").append(aggregateConfirmed).append(" / ").append(role.getMaxMembers()).append(" ]");
                        } else {
                            message.append(" [ ").append(aggregateConfirmed).append(" ]");
                        }
                        
                        // Show sub-roles
                        for (RosterRole subRole : role.getSubRoles().values()) {
                            message.append("\n**").append(subRole.getRoleName()).append("**");
                            // Only show limit if maxMembers > 0 (0 means unlimited)
                            if (subRole.getMaxMembers() > 0) {
                                message.append(" [ ").append(subRole.getMemberIDs().size())
                                      .append(" / ").append(subRole.getMaxMembers()).append(" ]");
                            } else {
                                message.append(" [ ").append(subRole.getMemberIDs().size()).append(" ]");
                            }
                            if (subRole.getTentativeMemberIDs().size() > 0) {
                                message.append(" (").append(subRole.getTentativeMemberIDs().size()).append(" tentative)");
                            }
                            
                            for (String memberID : subRole.getMemberIDs()) {
                                message.append("\n- ✓ <@").append(memberID).append(">");
                                if (memberID.equals(subRole.getLeaderID())) {
                                    message.append("    <@&").append(this.roleID).append(">");
                                }
                            }
                            for (String memberID : subRole.getTentativeMemberIDs()) {
                                message.append("\n- ? <@").append(memberID).append(">");
                            }
                        }
                    } else {
                        // Role without sub-roles
                        message.append("\n### ").append(role.getRoleName());
                        // Only show limit if maxMembers > 0 (0 means unlimited)
                        if (role.getMaxMembers() > 0) {
                            message.append(" [ ").append(role.getMemberIDs().size())
                                  .append(" / ").append(role.getMaxMembers()).append(" ]");
                        } else {
                            message.append(" [ ").append(role.getMemberIDs().size()).append(" ]");
                        }
                        if (role.getTentativeMemberIDs().size() > 0) {
                            message.append(" (").append(role.getTentativeMemberIDs().size()).append(" tentative)");
                        }
                        
                        for (String memberID : role.getMemberIDs()) {
                            message.append("\n- ✓ <@").append(memberID).append(">");
                            if (memberID.equals(role.getLeaderID())) {
                                message.append("    <@&").append(this.roleID).append(">");
                            }
                        }
                        for (String memberID : role.getTentativeMemberIDs()) {
                            message.append("\n- ? <@").append(memberID).append(">");
                        }
                    }
                }
            }
        } else {
            // Fallback to old structure
            message.append("\n## Roles");
            for (String rolesID : roles.keySet()) {
                RosterRole role = roles.get(rolesID);
                if(rolesID.equals("none")){
                    continue;
                }
                message.append("\n### ").append(role.getRoleName()).append(" [ ").append(role.getMemberIDs().size())
                        .append(" / ").append(role.getMaxMembers()).append(" ]");
                for (String memberID : role.getMemberIDs()) {
                    message.append("\n- <@").append(memberID).append(">");
                    if(memberID.equals(role.getLeaderID())){
                        message.append("    <@&").append(this.roleID).append(">");
                    }
                }
            }
        }
        
        message.append("\n\n\nID: `").append(snowflakeID).append("`");
        return message.toString();
    }

    public Container asContainer(){
        List<ContainerChildComponent> children = new ArrayList<>();
        
        children.add(TextDisplay.of("# [" + name + "](" + dev.coolbot.bot.utils.DashboardUrls.guild(getGuildID(), "/roster/" + getSnowflakeID()) + ")"));
        List<String> media = getMediaUrls();
        if (!media.isEmpty()) {
            List<MediaGalleryItem> items = new ArrayList<>();
            for (String url : media) {
                if (url != null && !url.isBlank()) items.add(MediaGalleryItem.fromUrl(url));
            }
            if (!items.isEmpty()) children.add(MediaGallery.of(items));
        }
        
        // Combine header information into single TextDisplay to save components
        StringBuilder headerInfo = new StringBuilder();
        headerInfo.append("-# Organized by: <@").append(ownerID).append(">\n");
        headerInfo.append(description).append("\n");
        headerInfo.append("Location: ").append(rondevous).append("\n");
        headerInfo.append("## Start time: <t:").append(startTime).append(":F>");
        if(readyTimeOffset != 0){
            headerInfo.append("\n## Ready time: <t:").append(startTime - (readyTimeOffset * 60L)).append(":F>");
        }
        children.add(TextDisplay.of(headerInfo.toString()));

        children.add(Separator.create(true, Separator.Spacing.LARGE));
        
        // Use vcGroups if available, otherwise fallback to old structure
        if (vcGroups != null && !vcGroups.isEmpty()) {
            // Sort by order and display vcGroups
            List<VCGroup> sortedGroups = new ArrayList<>(vcGroups.values());
            sortedGroups.sort(Comparator.comparingInt(VCGroup::getOrder));
            
            for (int i = 0; i < sortedGroups.size(); i++) {
                VCGroup vcGroup = sortedGroups.get(i);
                // Build a set of all sub-role IDs to skip them if they appear as top-level roles
                Set<String> subRoleIds = new HashSet<>();
                for (RosterRole parentRole : vcGroup.getRoles().values()) {
                    if (parentRole.getSubRoles() != null && !parentRole.getSubRoles().isEmpty()) {
                        for (RosterRole subRole : parentRole.getSubRoles().values()) {
                            subRoleIds.add(subRole.getId());
                        }
                    }
                }
                
                // Build combined display for all roles in this VC group
                StringBuilder vcGroupDisplay = new StringBuilder();
                vcGroupDisplay.append("### ").append(vcGroup.getName());
                
                boolean firstRole = true;
                for (RosterRole role : vcGroup.getRoles().values()) {
                    // Skip roles that are sub-roles (they should only appear within their parent)
                    if (subRoleIds.contains(role.getId())) {
                        continue;
                    }
                    
                    // Don't skip any roles - show all roles including overflow roles
                    
                    // Calculate aggregate capacity if role has sub-roles
                    int aggregateConfirmed = 0;
                    
                    if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                        for (RosterRole subRole : role.getSubRoles().values()) {
                            // Count all sub-roles for aggregate (unlimited ones still have members)
                            aggregateConfirmed += subRole.getMemberIDs().size();
                        }
                        
                        // Add spacing before role - add newline for header
                        if (firstRole) {
                            // First role - just add newline for header (after VC group name)
                            vcGroupDisplay.append("\n");
                            firstRole = false;
                        } else {
                            // Subsequent roles - add blank line separator before header
                            vcGroupDisplay.append("\n");
                        }
                        
                        vcGroupDisplay.append("### ").append(role.getRoleName());
                        // Only show limit if maxMembers > 0 (0 means unlimited)
                        if (role.getMaxMembers() > 0) {
                            vcGroupDisplay.append(" [").append(aggregateConfirmed).append("/").append(role.getMaxMembers()).append("]");
                            
                            // Check if role is full but overflow is enabled and available (only for master roles, not overflow roles)
                            if (aggregateConfirmed >= role.getMaxMembers() && role.isAllowOverflow() && role.getBaseRoleId() == null) {
                                // Check if any existing overflow roles have space
                                boolean existingOverflowHasSpace = false;
                                for (RosterRole overflowRole : vcGroup.getRoles().values()) {
                                    if (overflowRole.getBaseRoleId() != null && overflowRole.getBaseRoleId().equals(role.getId())) {
                                        int overflowMembers = 0;
                                        if (overflowRole.getSubRoles() != null && !overflowRole.getSubRoles().isEmpty()) {
                                            for (RosterRole subRole : overflowRole.getSubRoles().values()) {
                                                if (subRole.getMaxMembers() > 0) {
                                                    overflowMembers += subRole.getMemberIDs().size();
                                                }
                                            }
                                        } else {
                                            overflowMembers = overflowRole.getMemberIDs().size();
                                        }
                                        if (overflowRole.getMaxMembers() == 0 || overflowMembers < overflowRole.getMaxMembers()) {
                                            existingOverflowHasSpace = true;
                                            break;
                                        }
                                    }
                                }
                                // Only show overflow indicator if no existing overflow roles have space AND we can create more
                                if (!existingOverflowHasSpace) {
                                    int overflowCount = countOverflowDescendants(vcGroup, role.getId());
                                    int remainingOverflowSlots = role.getMaxOverflowRoles() - overflowCount;
                                    if (remainingOverflowSlots > 0) {
                                        if (remainingOverflowSlots == 1) {
                                            vcGroupDisplay.append(" (Overflow - new role will be created on signup)");
                                        } else {
                                            vcGroupDisplay.append(" (Overflow - new role will be created on signup)");
                                        }
                                    }
                                }
                            }
                        } else {
                            vcGroupDisplay.append(" [").append(aggregateConfirmed).append("]");
                        }
                        
                        // Combine sub-roles into parent role TextDisplay to save components
                        // Use indented list for sub-roles
                        for (RosterRole subRole : role.getSubRoles().values()) {
                            // Include all sub-roles, even those with maxMembers = 0 (unlimited)
                            
                            // Add spacing before sub-role name - newline for each sub-role
                            vcGroupDisplay.append("\n  **").append(subRole.getRoleName()).append("**");
                            // Only show limit if maxMembers > 0 (0 means unlimited)
                            if (subRole.getMaxMembers() > 0) {
                                vcGroupDisplay.append(" [").append(subRole.getMemberIDs().size())
                                           .append("/").append(subRole.getMaxMembers()).append("]");
                            } else {
                                vcGroupDisplay.append(" [").append(subRole.getMemberIDs().size()).append("]");
                            }
                            
                            // List confirmed members (indented, no bullet, no extra newline)
                            for (String memberID : subRole.getMemberIDs()) {
                                vcGroupDisplay.append("\n      ✓ <@").append(memberID).append(">");
                                if (memberID.equals(subRole.getLeaderID())) {
                                    vcGroupDisplay.append("    <@&").append(this.roleID).append(">");
                                }
                            }
                            
                            // List tentative members (indented, no bullet)
                            for (String memberID : subRole.getTentativeMemberIDs()) {
                                vcGroupDisplay.append("\n      ? <@").append(memberID).append(">");
                                if (memberID.equals(subRole.getLeaderID())) {
                                    vcGroupDisplay.append("    <@&").append(this.roleID).append(">");
                                }
                            }
                        }
                        
                        // Display parent-level tentative members (if any) after all sub-roles
                        // They should appear directly after sub-roles without extra blank line
                        if (role.getTentativeMemberIDs() != null && !role.getTentativeMemberIDs().isEmpty()) {
                            for (String memberID : role.getTentativeMemberIDs()) {
                                vcGroupDisplay.append("\n      ? <@").append(memberID).append(">");
                                if (memberID.equals(role.getLeaderID())) {
                                    vcGroupDisplay.append("    <@&").append(this.roleID).append(">");
                                }
                            }
                        }
                    } else {
                        // Role without sub-roles
                        
                        // Add spacing before role - add newline for header
                        if (firstRole) {
                            // First role - just add newline for header (after VC group name)
                            vcGroupDisplay.append("\n");
                            firstRole = false;
                        } else {
                            // Subsequent roles - the previous role content ends with \n, so add one more \n for blank line
                            vcGroupDisplay.append("\n");
                        }
                        
                        vcGroupDisplay.append("### ").append(role.getRoleName());
                        // Only show limit if maxMembers > 0 (0 means unlimited)
                        if (role.getMaxMembers() > 0) {
                            int currentMembers = role.getMemberIDs().size();
                            vcGroupDisplay.append(" [").append(currentMembers)
                                      .append("/").append(role.getMaxMembers()).append("]");
                            
                            // Check if role is full but overflow is enabled and available (only for master roles, not overflow roles)
                            if (currentMembers >= role.getMaxMembers() && role.isAllowOverflow() && role.getBaseRoleId() == null) {
                                // Check if any existing overflow roles have space
                                boolean existingOverflowHasSpace = false;
                                for (RosterRole overflowRole : vcGroup.getRoles().values()) {
                                    if (overflowRole.getBaseRoleId() != null && overflowRole.getBaseRoleId().equals(role.getId())) {
                                        int overflowMembers = overflowRole.getMemberIDs().size();
                                        if (overflowRole.getMaxMembers() == 0 || overflowMembers < overflowRole.getMaxMembers()) {
                                            existingOverflowHasSpace = true;
                                            break;
                                        }
                                    }
                                }
                                // Only show overflow indicator if no existing overflow roles have space AND we can create more
                                if (!existingOverflowHasSpace) {
                                    int overflowCount = countOverflowDescendants(vcGroup, role.getId());
                                    int remainingOverflowSlots = role.getMaxOverflowRoles() - overflowCount;
                                    if (remainingOverflowSlots > 0) {
                                        if (remainingOverflowSlots == 1) {
                                            vcGroupDisplay.append(" (Overflow - 1 left, new role will be created)");
                                        } else {
                                            vcGroupDisplay.append(" (Overflow enabled, new role will be created)");
                                        }
                                    }
                                }
                            }
                        } else {
                            vcGroupDisplay.append(" [").append(role.getMemberIDs().size()).append("]");
                        }
                        
                        // List confirmed members (indented, no bullet)
                        for (String memberID : role.getMemberIDs()) {
                            vcGroupDisplay.append("\n  ✓ <@").append(memberID).append(">");
                            if (memberID.equals(role.getLeaderID())) {
                                vcGroupDisplay.append("    <@&").append(this.roleID).append(">");
                            }
                        }
                        
                        // List tentative members (indented, no bullet)
                        for (String memberID : role.getTentativeMemberIDs()) {
                            vcGroupDisplay.append("\n  ? <@").append(memberID).append(">");
                            if (memberID.equals(role.getLeaderID())) {
                                vcGroupDisplay.append("    <@&").append(this.roleID).append(">");
                            }
                        }
                        
                        // Show tentative count only if there are tentative members and no confirmed members
                        if (role.getTentativeMemberIDs().size() > 0 && role.getMemberIDs().isEmpty()) {
                            vcGroupDisplay.append("\n-# ").append(role.getTentativeMemberIDs().size()).append(" tentative");
                        }
                    }
                }
                
                // Add VC group display
                children.add(TextDisplay.of(vcGroupDisplay.toString()));
                
                // Add separator between VC groups (except after the last one)
                if (i < sortedGroups.size() - 1) {
                    children.add(Separator.create(true, Separator.Spacing.LARGE));
                }
            }
            
            // Add single StringSelectMenu for role selection (only before start/end)
            if (!ended && !started && !sortedGroups.isEmpty()) {
                // Build a set of all sub-role IDs to skip them
                Set<String> allSubRoleIds = new HashSet<>();
                for (VCGroup vcGroup : sortedGroups) {
                    for (RosterRole parentRole : vcGroup.getRoles().values()) {
                        if (parentRole.getSubRoles() != null && !parentRole.getSubRoles().isEmpty()) {
                            for (RosterRole subRole : parentRole.getSubRoles().values()) {
                                allSubRoleIds.add(subRole.getId());
                            }
                        }
                    }
                }
                
                List<net.dv8tion.jda.api.components.selections.SelectOption> roleOptions = new ArrayList<>();
                for (VCGroup vcGroup : sortedGroups) {
                    // First, collect all overflow roles that have space (to show instead of their masters)
                    Set<String> masterRoleIdsWithAvailableOverflow = new HashSet<>();
                    for (RosterRole role : vcGroup.getRoles().values()) {
                        // Skip sub-roles
                        if (allSubRoleIds.contains(role.getId())) {
                            continue;
                        }
                        
                        // Check if this is an overflow role with space
                        if (role.getBaseRoleId() != null) {
                            // This is an overflow role - check if it has space
                            if (canRoleAcceptMembers(vcGroup, role)) {
                                masterRoleIdsWithAvailableOverflow.add(role.getBaseRoleId());
                            }
                        }
                    }
                    
                    roleLoop: for (RosterRole role : vcGroup.getRoles().values()) {
                        // Skip sub-roles
                        if (allSubRoleIds.contains(role.getId())) {
                            continue;
                        }
                        
                        // Don't skip roles with maxMembers = 0 - show all roles (unlimited ones just won't show capacity)
                        
                        // Skip overflow roles (they reference their master via baseRoleId)
                        // BUT include them if they have space (we'll add them separately)
                        if (role.getBaseRoleId() != null) {
                            // This is an overflow role - only include it if it has space
                            if (canRoleAcceptMembers(vcGroup, role)) {
                                // Add overflow role to options (will be handled below)
                                // Don't skip it, continue to add it
                            } else {
                                continue;
                            }
                        } else {
                            // This is a master role - hide it if overflow roles with space exist
                            if (masterRoleIdsWithAvailableOverflow.contains(role.getId())) {
                                // There are overflow roles with space - hide the master
                                continue;
                            }
                        }
                        
                        // Fallback: Check if this looks like an overflow role by name pattern (e.g., "R1 2", "R1 3")
                        // This handles cases where baseRoleId might not be set (legacy data)
                        // Only mark as overflow if there's an exact base role match (e.g., "R1" exists and "R1 2" is overflow)
                        Pattern overflowPattern = Pattern.compile("^(.+?)\\s+(\\d+)$");
                        Matcher overflowMatcher = overflowPattern.matcher(role.getRoleName());
                        if (overflowMatcher.matches() && role.getBaseRoleId() == null) {
                            String baseName = overflowMatcher.group(1);
                            // Check if there's a base role with the EXACT base name (not a numbered variant)
                            // For example, "rr 2" should only be overflow if "rr" (not "rr 1") exists
                            boolean foundExactBaseRole = false;
                            for (RosterRole otherRole : vcGroup.getRoles().values()) {
                                // Check for exact match of base name (e.g., "rr" matches "rr", not "rr 1")
                                if (otherRole.getRoleName().equals(baseName) && 
                                    otherRole.isAllowOverflow() && 
                                    otherRole.getBaseRoleId() == null &&
                                    !otherRole.getId().equals(role.getId())) {
                                    // Verify this other role is not itself a numbered variant
                                    Matcher otherMatcher = overflowPattern.matcher(otherRole.getRoleName());
                                    if (!otherMatcher.matches()) {
                                        // This is the exact base role (not numbered), so current role is overflow
                                        foundExactBaseRole = true;
                                        break;
                                    }
                                }
                            }
                            if (foundExactBaseRole) {
                                // Check if any overflow roles from this base have space
                                boolean overflowHasSpace = false;
                                for (RosterRole overflowRole : vcGroup.getRoles().values()) {
                                    if (overflowRole.getBaseRoleId() != null && 
                                        overflowRole.getBaseRoleId().equals(role.getId()) &&
                                        canRoleAcceptMembers(vcGroup, overflowRole)) {
                                        overflowHasSpace = true;
                                        break;
                                    }
                                }
                                if (overflowHasSpace) {
                                    // Hide master, show overflow roles instead
                                    continue roleLoop;
                                }
                            }
                        }
                        
                        // Skip roles that are full and cannot accept more members (no overflow or max overflow reached)
                        if (!canRoleAcceptMembers(vcGroup, role)) {
                            continue;
                        }
                        
                        String roleLabel = role.getRoleName();
                        
                        // Check if role is full but overflow is available
                        boolean isFullButOverflowAvailable = false;
                        int remainingOverflowSlots = 0;
                        if (role.getMaxMembers() > 0) {
                            int currentMembers = 0;
                            if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                                // Calculate aggregate for roles with sub-roles
                                for (RosterRole subRole : role.getSubRoles().values()) {
                                    if (subRole.getMaxMembers() > 0) {
                                        currentMembers += subRole.getMemberIDs().size();
                                    }
                                }
                            } else {
                                currentMembers = role.getMemberIDs().size();
                            }
                            
                            // Role is full if currentMembers >= maxMembers
                            if (currentMembers >= role.getMaxMembers() && role.isAllowOverflow()) {
                                // First check if any existing overflow roles have space
                                boolean existingOverflowHasSpace = false;
                                for (RosterRole overflowRole : vcGroup.getRoles().values()) {
                                    if (overflowRole.getBaseRoleId() != null && overflowRole.getBaseRoleId().equals(role.getId())) {
                                        // This is an overflow role of the current role
                                        // Check if it has space
                                        int overflowMembers = 0;
                                        if (overflowRole.getSubRoles() != null && !overflowRole.getSubRoles().isEmpty()) {
                                            for (RosterRole subRole : overflowRole.getSubRoles().values()) {
                                                if (subRole.getMaxMembers() > 0) {
                                                    overflowMembers += subRole.getMemberIDs().size();
                                                }
                                            }
                                        } else {
                                            overflowMembers = overflowRole.getMemberIDs().size();
                                        }
                                        
                                        if (overflowRole.getMaxMembers() == 0 || overflowMembers < overflowRole.getMaxMembers()) {
                                            // This overflow role has space - don't show "(Overflow)", show normal capacity
                                            existingOverflowHasSpace = true;
                                            break;
                                        }
                                    }
                                }
                                
                                // Only show "(Overflow)" if no existing overflow roles have space AND we can create more
                                if (!existingOverflowHasSpace) {
                                    // Check if we can create more overflow roles
                                    RosterRole rootRole = role;
                                    while (rootRole.getBaseRoleId() != null) {
                                        RosterRole parent = findRoleById(rootRole.getBaseRoleId());
                                        if (parent == null) break;
                                        rootRole = parent;
                                    }
                                    int overflowCount = countOverflowDescendants(vcGroup, rootRole.getId());
                                    remainingOverflowSlots = rootRole.getMaxOverflowRoles() - overflowCount;
                                    if (remainingOverflowSlots > 0) {
                                        isFullButOverflowAvailable = true;
                                    }
                                }
                                // If existingOverflowHasSpace is true, we don't set isFullButOverflowAvailable,
                                // so the role will show with normal capacity below
                            }
                        }
                        
                        // Handle label for overflow roles vs master roles
                        if (role.getBaseRoleId() != null) {
                            // This is an overflow role - show it with normal capacity
                            if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                                // Calculate aggregate for roles with sub-roles
                                int aggregateConfirmed = 0;
                                for (RosterRole subRole : role.getSubRoles().values()) {
                                    if (subRole.getMaxMembers() > 0) {
                                        aggregateConfirmed += subRole.getMemberIDs().size();
                                    }
                                }
                                if (role.getMaxMembers() > 0) {
                                    roleLabel += " [" + aggregateConfirmed + "/" + role.getMaxMembers() + "]";
                                }
                            } else {
                                roleLabel += " [" + role.getMemberIDs().size() + "/" + role.getMaxMembers() + "]";
                            }
                        } else if (isFullButOverflowAvailable) {
                            // Master role is full, no overflow roles have space, but can create more
                            // Show "(Overflow)" when only overflow is available (no existing overflow roles have space)
                            // Show remaining overflow count if it's 1 (to indicate last slot)
                            if (remainingOverflowSlots == 1) {
                                roleLabel += " (Overflow - 1 left)";
                            } else {
                                roleLabel += " (Overflow)";
                            }
                        } else if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                            // Calculate aggregate for roles with sub-roles
                            int aggregateConfirmed = 0;
                            for (RosterRole subRole : role.getSubRoles().values()) {
                                aggregateConfirmed += subRole.getMemberIDs().size();
                            }
                            if (role.getMaxMembers() > 0) {
                                roleLabel += " [" + aggregateConfirmed + "/" + role.getMaxMembers() + "]";
                            } else {
                                // Unlimited - just show count
                                roleLabel += " [" + aggregateConfirmed + "]";
                            }
                        } else {
                            if (role.getMaxMembers() > 0) {
                                roleLabel += " [" + role.getMemberIDs().size() + "/" + role.getMaxMembers() + "]";
                            } else {
                                // Unlimited - just show count
                                roleLabel += " [" + role.getMemberIDs().size() + "]";
                            }
                        }
                        
                        if (roleOptions.size() >= dev.coolbot.bot.utils.RosterRoleLimits.MAX_JOIN_SELECT_OPTIONS_PER_ROSTER) {
                            break roleLoop;
                        }

                        // Format: "vcGroupId:roleId"
                        roleOptions.add(net.dv8tion.jda.api.components.selections.SelectOption.of(
                            roleLabel,
                            vcGroup.getId() + ":" + role.getId()
                        ));
                    }
                    if (roleOptions.size() >= dev.coolbot.bot.utils.RosterRoleLimits.MAX_JOIN_SELECT_OPTIONS_PER_ROSTER) {
                        break;
                    }
                }
                
                if (!roleOptions.isEmpty()) {
                    net.dv8tion.jda.api.components.selections.StringSelectMenu roleSelect = 
                        net.dv8tion.jda.api.components.selections.StringSelectMenu.create(
                            String.format("roster_join_role:%s", getSnowflakeID())
                        )
                        .addOptions(roleOptions)
                        .setPlaceholder("Select Role")
                        .setRequiredRange(1, 1)
                        .build();
                    
                    children.add(net.dv8tion.jda.api.components.actionrow.ActionRow.of(roleSelect));
                }
            }
        } else {
            // Fallback to old display structure
            children.add(TextDisplay.of("## Roles"));
            for (String rolesID : roles.keySet()) {
                RosterRole role = roles.get(rolesID);
                if(rolesID.equals("none")){
                    continue;
                }
                StringBuilder message = new StringBuilder();
                message.append("### ").append(role.getRoleName());

                if(role.getMaxMembers() > 0) {
                    message.append(" [").append(role.getMemberIDs().size()).append(" / ").append(role.getMaxMembers()).append("]");
                }

                for (String memberID : role.getMemberIDs()) {
                    message.append("\n- <@").append(memberID).append(">");
                    if(memberID.equals(role.getLeaderID())){
                        message.append("    <@&").append(this.roleID).append(">");
                    }
                }
                children.add(TextDisplay.of(message.toString()));
                children.add(Separator.create(true, Separator.Spacing.SMALL));
            }
            
            if(!ended && !started){
                ActionRow menu = getMenu();
                if (menu != null) {
                    children.add(menu);
                    children.add(Separator.create(true, Separator.Spacing.SMALL));
                }
            }
        }

        if(!ended){
            // Add leave and swap status buttons
            if (vcGroups != null && !vcGroups.isEmpty()) {
                children.add(ActionRow.of(
                    Button.danger(
                        String.format("roster_leave:%s", getSnowflakeID()),
                        "Leave Role"
                    ),
                    Button.secondary(
                        String.format("roster_swap_status:%s", getSnowflakeID()),
                        "Swap Status"
                    )
                ));
                children.add(Separator.create(true, Separator.Spacing.SMALL));
            }
            
            children.add(TextDisplay.of("ID: `" + getSnowflakeID() + "`\n-# Only <@" + ownerID+ "> or roster managers can use these buttons."));

            // Create buttons with enable/disable based on roster state
            Button startButton = Button.success(String.format("roster_start:%s", getSnowflakeID()), "Start")
                    .withDisabled(started);
            Button endButton = Button.secondary(String.format("roster_delete:%s", getSnowflakeID()), "End")
                    .withDisabled(!RosterChecks.canEnd(this));
            Button vcButton = Button.primary(String.format("roster_vc:%s", getSnowflakeID()), "VC")
                    .withDisabled(!started);

            children.add(ActionRow.of(startButton, endButton, vcButton));
        }

        return Container.of(children);
    }

    public Container asNotificationContainer(){

        int count = (int) roles.values().stream()
                .map(RosterRole::getVcGroup)
                .filter(vcGroup -> vcGroup != null && !vcGroup.isEmpty() && !vcGroup.equals("none"))
                .distinct()
                .count();
        List<ContainerChildComponent> children = new ArrayList<>();
        children.add(TextDisplay.of("# A new roster is available!\n## [" + name + "](" + dev.coolbot.bot.utils.DashboardUrls.guild(getGuildID(), "/roster/" + getSnowflakeID()) + ")"));
        children.add(TextDisplay.of("-# Organized by: <@" + ownerID + ">"));
        children.add(TextDisplay.of(description));
        children.add(TextDisplay.of("Location: " + rondevous));
        children.add(TextDisplay.of("Start time: <t:" + startTime  + ":F>"));
        if(readyTimeOffset != 0){
            children.add(TextDisplay.of("Ready time: <t:" + (startTime - (readyTimeOffset * 60L)) + ":F>"));
        }
        List<String> media = getMediaUrls();
        if (!media.isEmpty()) {
            List<MediaGalleryItem> items = new ArrayList<>();
            for (String url : media) {
                if (url != null && !url.isBlank()) items.add(MediaGalleryItem.fromUrl(url));
            }
            if (!items.isEmpty()) children.add(MediaGallery.of(items));
        }
        children.add(Separator.create(true, Separator.Spacing.LARGE));
        children.add(TextDisplay.of("## Roles"));
        for (String rolesID : roles.keySet()) {
            RosterRole role = roles.get(rolesID);
            if(rolesID.equals("none")){
                continue;
            }
            StringBuilder message = new StringBuilder();
            message.append("### ").append(role.getRoleName());

            if(count > 1){
                message.append(" | VC Group: **").append(role.getVcGroup()).append("**");
            }


            children.add(TextDisplay.of(message.toString()));
            children.add(Separator.create(true, Separator.Spacing.SMALL));
        }
        children.add(ActionRow.of(Button.link(String.format("https://discord.com/channels/%s/%s/%s", guildID, channelID, messageID), "View")));
        return Container.of(children);
    }

    /**
     * @deprecated Replaced by join buttons in asContainer()
     */
    @Deprecated
    public ActionRow getMenu(){
        if (vcGroups != null && !vcGroups.isEmpty()) {
            // Return empty for vcGroups-based rosters
            return null;
        }
        List<SelectOption> validOptions = new ArrayList<>();
        for (String s : roles.keySet()) {
            RosterRole role = roles.get(s);
            validOptions.add(SelectOption.of(role.getRoleName(), role.getId()));
        }
        StringSelectMenu selectMenu = StringSelectMenu.create(String.format("roster_ssm:%s", snowflakeID))
                .addOptions(validOptions)
                .setPlaceholder("Select a role")
                .setRequiredRange(1, 1)
                .build();
        return ActionRow.of(selectMenu);
    }

    public String asPing(){
        StringBuilder ping = new StringBuilder();
        
        // Use vcGroups if available, otherwise fallback to old structure
        if (vcGroups != null && !vcGroups.isEmpty()) {
            for (VCGroup vcGroup : vcGroups.values()) {
                for (RosterRole role : vcGroup.getRoles().values()) {
                    // If role has sub-roles, collect members from them
                    if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                        for (RosterRole subRole : role.getSubRoles().values()) {
                            // Add confirmed members
                            for (String memberID : subRole.getMemberIDs()) {
                                ping.append("<@").append(memberID).append("> ");
                            }
                            // Add tentative members
                            if (subRole.getTentativeMemberIDs() != null) {
                                for (String memberID : subRole.getTentativeMemberIDs()) {
                                    ping.append("<@").append(memberID).append("> ");
                                }
                            }
                        }
                    } else {
                        // Role has no sub-roles, collect direct members
                        // Add confirmed members
                        for (String memberID : role.getMemberIDs()) {
                            ping.append("<@").append(memberID).append("> ");
                        }
                        // Add tentative members
                        if (role.getTentativeMemberIDs() != null) {
                            for (String memberID : role.getTentativeMemberIDs()) {
                                ping.append("<@").append(memberID).append("> ");
                            }
                        }
                    }
                }
            }
        } else {
            // Fallback to old structure
            for (RosterRole role : getRoles().values()) {
                // Add confirmed members
                for (String memberID : role.getMemberIDs()) {
                    ping.append("<@").append(memberID).append("> ");
                }
                // Add tentative members
                if (role.getTentativeMemberIDs() != null) {
                    for (String memberID : role.getTentativeMemberIDs()) {
                        ping.append("<@").append(memberID).append("> ");
                    }
                }
            }
        }
        
        return ping.toString().strip();
    }

    /**
     * Normalizes a single tag: trim, uppercase, replace spaces with dashes.
     * Multiple spaces become one dash; leading/trailing dashes are removed.
     * @param tag raw tag (may be null or blank)
     * @return normalized tag, or null if input is null/blank
     */
    public static String normalizeTag(String tag) {
        if (tag == null || tag.isBlank()) {
            return null;
        }
        String normalized = tag.trim().toUpperCase(Locale.ROOT)
                .replaceAll("\\s+", "-")
                .replaceAll("-+", "-")
                .replaceAll("^-+|-+$", "");
        return normalized.isEmpty() ? null : normalized;
    }

    public List<String> getTags() {
        if (tags == null) {
            return Collections.emptyList();
        }
        return tags.stream()
                .map(Roster::normalizeTag)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
    }

    public Roster setTags(List<String> tags) {
        if (tags == null) {
            this.tags = new ArrayList<>();
            return this;
        }
        this.tags = tags.stream()
                .map(Roster::normalizeTag)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        return this;
    }

    public RecurrencePattern getRecurrence() {
        return recurrence;
    }

    public Roster setRecurrence(RecurrencePattern recurrence) {
        this.recurrence = recurrence;
        return this;
    }

    public String getParentTemplateId() {
        return parentTemplateId;
    }

    public Roster setParentTemplateId(String parentTemplateId) {
        this.parentTemplateId = parentTemplateId;
        return this;
    }

    public long getTemplateScheduledStartTime() {
        return templateScheduledStartTime;
    }

    public Roster setTemplateScheduledStartTime(long templateScheduledStartTime) {
        this.templateScheduledStartTime = templateScheduledStartTime;
        return this;
    }

    public long getScheduledPostTime() {
        return scheduledPostTime;
    }

    public Roster setScheduledPostTime(long scheduledPostTime) {
        this.scheduledPostTime = scheduledPostTime;
        return this;
    }

    // Shadow parent's transient lastUpdated for serialization
    public long getLastUpdated() {
        return lastUpdated;
    }

    public void setLastUpdated(long lastUpdated) {
        this.lastUpdated = lastUpdated;
        // Also update parent's transient field
        super.setLastUpdated(lastUpdated);
    }

    public long getRosterStructureUpdatedAt() {
        return rosterStructureUpdatedAt;
    }

    public Roster setRosterStructureUpdatedAt(long rosterStructureUpdatedAt) {
        this.rosterStructureUpdatedAt = rosterStructureUpdatedAt;
        return this;
    }

    /**
     * Call before {@link #updateSelf()} on saves that change roster definition (not join/leave).
     */
    public void bumpRosterStructureRevision() {
        this.rosterStructureUpdatedAt = System.currentTimeMillis();
    }

    public int getReadyTimeOffset() {
        return readyTimeOffset;
    }

    /**
     * Syncs the deprecated roles map from the vcGroups structure for backwards compatibility with v1/v2 API
     */
    public void syncRolesMapFromVCGroups() {
        if (vcGroups == null || vcGroups.isEmpty()) {
            return;
        }
        
        // First, clean up any sub-roles that might have been incorrectly added as top-level roles
        cleanupSubRolesFromTopLevel();
        
        Map<String, RosterRole> flatRoles = new HashMap<>();
        for (VCGroup vcGroup : vcGroups.values()) {
            for (RosterRole role : vcGroup.getRoles().values()) {
                flatRoles.put(role.getId(), role);
                // Also add sub-roles to flat map
                if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                    for (RosterRole subRole : role.getSubRoles().values()) {
                        flatRoles.put(subRole.getId(), subRole);
                    }
                }
            }
        }
        this.roles = flatRoles;
    }
    
    /**
     * Cleans up any sub-roles that were incorrectly added as top-level roles in VC groups.
     * This can happen due to MongoDB deserialization issues or bugs in role manipulation.
     * Simply checks if any top-level role ID matches a sub-role ID and removes it.
     */
    private void cleanupSubRolesFromTopLevel() {
        if (vcGroups == null || vcGroups.isEmpty()) {
            return;
        }
        
        for (VCGroup vcGroup : vcGroups.values()) {
            // Build a set of all sub-role IDs across all roles in this VC group
            Set<String> allSubRoleIds = new HashSet<>();
            for (RosterRole role : vcGroup.getRoles().values()) {
                if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                    for (RosterRole subRole : role.getSubRoles().values()) {
                        allSubRoleIds.add(subRole.getId());
                    }
                }
            }
            
            // Remove any top-level roles that have the same ID as a sub-role
            LinkedHashMap<String, RosterRole> cleanedRoles = new LinkedHashMap<>();
            boolean removedAny = false;
            for (Map.Entry<String, RosterRole> entry : vcGroup.getRoles().entrySet()) {
                if (allSubRoleIds.contains(entry.getKey())) {
                    // This top-level role has the same ID as a sub-role - remove it
                    Log.warn("Removed sub-role " + entry.getValue().getRoleName() + " (ID: " + entry.getKey() + 
                            ") from top-level roles in VC group " + vcGroup.getName() + " - it's a duplicate of a sub-role");
                    removedAny = true;
                } else {
                    cleanedRoles.put(entry.getKey(), entry.getValue());
                }
            }
            
            if (removedAny) {
                vcGroup.setRoles(cleanedRoles);
            }
        }
    }

    /**
     * Validates the roster structure. Only enforces validation if roster has not started.
     * @return List of validation error messages, empty if valid
     */
    public List<String> validateRosterStructure() {
        List<String> errors = new ArrayList<>();
        
        // Skip validation if roster has already started
        if (started) {
            return errors;
        }
        
        if (vcGroups == null) {
            return errors;
        }
        
        for (VCGroup vcGroup : vcGroups.values()) {
            for (RosterRole role : vcGroup.getRoles().values()) {
                // Roles with sub-roles cannot have Discord role requirements
                if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                    if (role.getRequiredRoleIds() != null && !role.getRequiredRoleIds().isEmpty()) {
                        errors.add("Role '" + role.getRoleName() + "' has sub-roles and cannot have Discord role requirements");
                    }
                    
                    // Roles with sub-roles cannot have direct members
                    if (role.getMemberIDs() != null && !role.getMemberIDs().isEmpty()) {
                        errors.add("Role '" + role.getRoleName() + "' has sub-roles and cannot have direct members");
                    }
                    
                    // Sum of sub-role capacities must equal parent capacity
                    int subRoleCapacitySum = 0;
                    for (RosterRole subRole : role.getSubRoles().values()) {
                        subRoleCapacitySum += subRole.getMaxMembers();
                    }
                    if (subRoleCapacitySum != role.getMaxMembers()) {
                        errors.add("Role '" + role.getRoleName() + "' has capacity " + role.getMaxMembers() + 
                                   " but sub-roles sum to " + subRoleCapacitySum);
                    }
                }
            }
        }
        
        return errors;
    }

    /**
     * Creates an overflow role when a role is full. Synchronized to prevent concurrent overflow creation.
     * @param vcGroup The VC group containing the base role
     * @param baseRole The role that is full and triggering overflow
     * @param userId The user ID trying to join
     * @param member The Discord member trying to join
     * @return The newly created overflow role, or null if overflow not allowed/failed
     */
    public synchronized RosterRole createOverflowRole(VCGroup vcGroup, RosterRole baseRole, String userId, net.dv8tion.jda.api.entities.Member member) {
        // Find root role by traversing baseRoleId chain
        RosterRole rootRole = baseRole;
        while (rootRole.getBaseRoleId() != null) {
            RosterRole parent = findRoleById(rootRole.getBaseRoleId());
            if (parent == null) break;
            rootRole = parent;
        }
        
        // Count all overflow descendants of root role
        int overflowCount = countOverflowDescendants(vcGroup, rootRole.getId());
        if (overflowCount >= rootRole.getMaxOverflowRoles()) {
            Log.warn("Cannot create overflow role: max overflow limit reached (" + overflowCount + "/" + rootRole.getMaxOverflowRoles() + ")");
            return null;
        }
        
        // Check required first sub-role if specified
        if (baseRole.getRequiredFirstSubRoleId() != null && !baseRole.getRequiredFirstSubRoleId().isEmpty()) {
            RosterRole requiredSubRole = baseRole.getSubRoles().get(baseRole.getRequiredFirstSubRoleId());
            if (requiredSubRole == null || requiredSubRole.getMemberIDs().isEmpty()) {
                Log.warn("Cannot create overflow role: required sub-role has no members");
                return null;
            }
            
            // Validate user has required Discord roles for that sub-role
            if (requiredSubRole.getRequiredRoleIds() != null && !requiredSubRole.getRequiredRoleIds().isEmpty()) {
                boolean hasRequiredRole = false;
                for (String requiredRoleId : requiredSubRole.getRequiredRoleIds()) {
                    net.dv8tion.jda.api.entities.Role discordRole = member.getGuild().getRoleById(requiredRoleId);
                    if (discordRole != null && member.getRoles().contains(discordRole)) {
                        hasRequiredRole = true;
                        break;
                    }
                }
                if (!hasRequiredRole) {
                    Log.warn("Cannot create overflow role: user does not have required Discord roles");
                    return null;
                }
            }
        }
        
        // Parse base role name to generate numbered overflow name
        Pattern pattern = Pattern.compile("^(.+?)\\s+(\\d+)$");
        Matcher matcher = pattern.matcher(baseRole.getRoleName());
        
        String baseName;
        int currentNumber = 1;
        
        if (matcher.matches()) {
            baseName = matcher.group(1);
            currentNumber = Integer.parseInt(matcher.group(2));
        } else {
            baseName = baseRole.getRoleName();
        }
        
        // Find highest number for this base name in the VC group
        int highestNumber = currentNumber;
        for (RosterRole role : vcGroup.getRoles().values()) {
            Matcher m = pattern.matcher(role.getRoleName());
            if (m.matches() && m.group(1).equals(baseName)) {
                int num = Integer.parseInt(m.group(2));
                highestNumber = Math.max(highestNumber, num);
            }
        }
        
        // Generate new overflow role name
        String overflowName = baseName + " " + (highestNumber + 1);
        String overflowId = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");
        
        // Create new overflow role cloning properties
        RosterRole overflowRole = new RosterRole(overflowId, overflowName, baseRole.getMaxMembers(), vcGroup.getName());
        // Overflow roles should NOT have overflow enabled (they reference the master)
        overflowRole.setAllowOverflow(false);
        overflowRole.setMaxOverflowRoles(0);
        overflowRole.setRequiredFirstSubRoleId(baseRole.getRequiredFirstSubRoleId());
        overflowRole.setBaseRoleId(rootRole.getId()); // Always reference the root/master role, not the immediate parent
        
        // Deep copy sub-roles structure with empty members
        if (baseRole.getSubRoles() != null && !baseRole.getSubRoles().isEmpty()) {
            LinkedHashMap<String, RosterRole> overflowSubRoles = new LinkedHashMap<>();
            for (Map.Entry<String, RosterRole> entry : baseRole.getSubRoles().entrySet()) {
                RosterRole originalSubRole = entry.getValue();
                String newSubRoleId = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");
                RosterRole clonedSubRole = new RosterRole(newSubRoleId, originalSubRole.getRoleName(), 
                                                          originalSubRole.getMaxMembers(), vcGroup.getName());
                clonedSubRole.setRequiredRoleIds(new ArrayList<>(originalSubRole.getRequiredRoleIds()));
                overflowSubRoles.put(newSubRoleId, clonedSubRole);
            }
            overflowRole.setSubRoles(overflowSubRoles);
        }
        
        // Insert overflow role immediately after most recent overflow in chain
        RosterRole mostRecentOverflow = findMostRecentOverflow(vcGroup, baseName, highestNumber);
        insertRoleAfter(vcGroup, overflowRole, mostRecentOverflow != null ? mostRecentOverflow : baseRole);
        
        Log.format(LogLevel.INFO, "Created overflow role: %s in VC group: %s", overflowName, vcGroup.getName());
        return overflowRole;
    }

    /**
     * Find a role by ID in the vcGroups structure (searches both top-level roles and sub-roles).
     * Falls back to deprecated roles map if vcGroups is empty.
     */
    public RosterRole findRoleById(String roleId) {
        if (vcGroups != null && !vcGroups.isEmpty()) {
            for (VCGroup vcGroup : vcGroups.values()) {
                RosterRole role = vcGroup.getRoles().get(roleId);
                if (role != null) return role;
                // Check sub-roles
                for (RosterRole parentRole : vcGroup.getRoles().values()) {
                    if (parentRole.getSubRoles() != null) {
                        RosterRole subRole = parentRole.getSubRoles().get(roleId);
                        if (subRole != null) return subRole;
                    }
                }
            }
        }
        // Fallback to deprecated roles map for backwards compatibility
        if (roles != null) {
            return roles.get(roleId);
        }
        return null;
    }

    private int countOverflowDescendants(VCGroup vcGroup, String rootRoleId) {
        RosterRole rootRole = findRoleById(rootRoleId);
        if (rootRole == null) return 0;
        
        String rootName = rootRole.getRoleName();
        int count = 0;
        
        // Count overflow roles that have baseRoleId set and trace back to root
        for (RosterRole role : vcGroup.getRoles().values()) {
            if (role.getBaseRoleId() != null) {
                // Trace back to root to see if this overflow role descends from rootRoleId
                RosterRole current = role;
                while (current != null && current.getBaseRoleId() != null) {
                    if (current.getBaseRoleId().equals(rootRoleId)) {
                        count++;
                        break;
                    }
                    current = findRoleById(current.getBaseRoleId());
                }
            } else {
                // Fallback: Check if this looks like an overflow role by name pattern (e.g., "R1 2", "R1 3")
                // This handles cases where baseRoleId might not be set (legacy data)
                Pattern overflowPattern = Pattern.compile("^(.+?)\\s+(\\d+)$");
                Matcher overflowMatcher = overflowPattern.matcher(role.getRoleName());
                if (overflowMatcher.matches()) {
                    String baseName = overflowMatcher.group(1);
                    if (baseName.equals(rootName) && !role.getId().equals(rootRoleId)) {
                        // This is an overflow role of the root, count it
                        count++;
                    }
                }
            }
        }
        return count;
    }
    
    /**
     * Checks if a role can accept more members (either has space or can create overflow).
     * @param vcGroup The VC group containing the role
     * @param role The role to check
     * @return true if the role can accept more members, false otherwise
     */
    private boolean canRoleAcceptMembers(VCGroup vcGroup, RosterRole role) {
        // Roles with maxMembers = 0 are unlimited, so they can always accept members
        if (role.getMaxMembers() == 0) {
            return true;
        }
        
        // Check if role has space
        int currentMembers = 0;
        if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
            // For roles with sub-roles, count aggregate confirmed members
            // Only count sub-roles with maxMembers > 0 (unlimited sub-roles don't count toward parent capacity)
            for (RosterRole subRole : role.getSubRoles().values()) {
                if (subRole.getMaxMembers() > 0) {
                    currentMembers += subRole.getMemberIDs().size();
                }
            }
        } else {
            // For roles without sub-roles, count confirmed members
            currentMembers = role.getMemberIDs().size();
        }
        
        // If role has space, it can accept members
        if (currentMembers < role.getMaxMembers()) {
            return true;
        }
        
        // Role is full - check if overflow is enabled and not at max
        if (!role.isAllowOverflow()) {
            return false;
        }
        
        // First check if any existing overflow roles have space
        for (RosterRole overflowRole : vcGroup.getRoles().values()) {
            if (overflowRole.getBaseRoleId() != null && overflowRole.getBaseRoleId().equals(role.getId())) {
                // This is an overflow role of the current role
                // Check if it has space
                int overflowMembers = 0;
                if (overflowRole.getSubRoles() != null && !overflowRole.getSubRoles().isEmpty()) {
                    for (RosterRole subRole : overflowRole.getSubRoles().values()) {
                        if (subRole.getMaxMembers() > 0) {
                            overflowMembers += subRole.getMemberIDs().size();
                        }
                    }
                } else {
                    overflowMembers = overflowRole.getMemberIDs().size();
                }
                
                if (overflowRole.getMaxMembers() == 0 || overflowMembers < overflowRole.getMaxMembers()) {
                    // This overflow role has space - role can accept members
                    return true;
                }
            }
        }
        
        // No existing overflow roles have space - check if we can create more
        // Find root role to check overflow count
        RosterRole rootRole = role;
        while (rootRole.getBaseRoleId() != null) {
            RosterRole parent = findRoleById(rootRole.getBaseRoleId());
            if (parent == null) break;
            rootRole = parent;
        }
        
        // Count overflow descendants
        int overflowCount = countOverflowDescendants(vcGroup, rootRole.getId());
        
        // Can accept if we haven't reached max overflow roles
        return overflowCount < rootRole.getMaxOverflowRoles();
    }

    private RosterRole findMostRecentOverflow(VCGroup vcGroup, String baseName, int highestNumber) {
        Pattern pattern = Pattern.compile("^(.+?)\\s+(\\d+)$");
        for (RosterRole role : vcGroup.getRoles().values()) {
            Matcher m = pattern.matcher(role.getRoleName());
            if (m.matches() && m.group(1).equals(baseName)) {
                int num = Integer.parseInt(m.group(2));
                if (num == highestNumber) {
                    return role;
                }
            }
        }
        return null;
    }

    private void insertRoleAfter(VCGroup vcGroup, RosterRole newRole, RosterRole afterRole) {
        // First, ensure no sub-roles are in the top-level roles map
        cleanupSubRolesFromTopLevel();
        
        LinkedHashMap<String, RosterRole> roles = vcGroup.getRoles();
        List<Map.Entry<String, RosterRole>> roleList = new ArrayList<>(roles.entrySet());
        LinkedHashMap<String, RosterRole> newRoles = new LinkedHashMap<>();
        
        // Build set of all sub-role IDs to prevent accidentally adding sub-roles as top-level
        Set<String> allSubRoleIds = new HashSet<>();
        for (RosterRole role : roles.values()) {
            if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                for (RosterRole subRole : role.getSubRoles().values()) {
                    allSubRoleIds.add(subRole.getId());
                }
            }
        }
        // Also check the new role's sub-roles
        if (newRole.getSubRoles() != null && !newRole.getSubRoles().isEmpty()) {
            for (RosterRole subRole : newRole.getSubRoles().values()) {
                allSubRoleIds.add(subRole.getId());
            }
        }
        
        for (Map.Entry<String, RosterRole> entry : roleList) {
            // Skip any entries that have the same ID as a sub-role
            if (allSubRoleIds.contains(entry.getKey())) {
                continue;
            }
            newRoles.put(entry.getKey(), entry.getValue());
            if (entry.getKey().equals(afterRole.getId())) {
                // Don't add newRole if its ID matches a sub-role ID
                if (!allSubRoleIds.contains(newRole.getId())) {
                    newRoles.put(newRole.getId(), newRole);
                }
            }
        }
        
        vcGroup.setRoles(newRoles);
    }

    /**
     * Re-applies membership ({@code leaderID}, {@code memberIDs}, {@code tentativeMemberIDs}) and
     * {@code memberMap} entries from an authoritative DB snapshot onto this roster (typically the
     * client-shaped update). Prevents dashboard saves from reverting sign-ups when editor state is stale.
     * Also re-syncs the deprecated flat {@code roles} map from {@code vcGroups}.
     */
    public void preserveMembershipStateFromExisting(Roster existing) {
        if (existing == null) {
            return;
        }
        Map<String, MembershipSnapshot> snapshots = new HashMap<>();
        collectMembershipSnapshotsFromVcGroups(existing.getVcGroups(), snapshots);
        collectMembershipSnapshotsFromRolesMap(existing.getRoles(), snapshots);
        applyMembershipSnapshotsToVcGroups(this.vcGroups, snapshots);
        ensureNonNullMemberCollectionsOnVcGroups(this.vcGroups);

        if (this.memberMap == null) {
            this.memberMap = new HashMap<>();
        }
        if (existing.memberMap != null && !existing.memberMap.isEmpty()) {
            Map<String, APIMember> merged = new HashMap<>(existing.memberMap);
            merged.putAll(this.memberMap);
            this.memberMap = merged;
        }
        syncRolesMapFromVCGroups();
    }

    private record MembershipSnapshot(String leaderID, Set<String> memberIDs, LinkedHashSet<String> tentativeMemberIDs) {}

    private static void collectMembershipSnapshotsFromVcGroups(LinkedHashMap<String, VCGroup> groups, Map<String, MembershipSnapshot> out) {
        if (groups == null || groups.isEmpty()) {
            return;
        }
        for (VCGroup g : groups.values()) {
            if (g.getRoles() == null) {
                continue;
            }
            for (RosterRole role : g.getRoles().values()) {
                collectRoleAndSubSnapshots(role, out);
            }
        }
    }

    private static void collectMembershipSnapshotsFromRolesMap(Map<String, RosterRole> roles, Map<String, MembershipSnapshot> out) {
        if (roles == null || roles.isEmpty()) {
            return;
        }
        for (RosterRole role : roles.values()) {
            collectRoleAndSubSnapshots(role, out);
        }
    }

    private static void collectRoleAndSubSnapshots(RosterRole role, Map<String, MembershipSnapshot> out) {
        if (role == null) {
            return;
        }
        putMembershipSnapshot(role, out);
        if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
            for (RosterRole sub : role.getSubRoles().values()) {
                putMembershipSnapshot(sub, out);
            }
        }
    }

    private static void putMembershipSnapshot(RosterRole r, Map<String, MembershipSnapshot> out) {
        if (r == null || r.getId() == null) {
            return;
        }
        Set<String> members = r.getMemberIDs() != null ? new HashSet<>(r.getMemberIDs()) : new HashSet<>();
        LinkedHashSet<String> tentative = r.getTentativeMemberIDs() != null
                ? new LinkedHashSet<>(r.getTentativeMemberIDs())
                : new LinkedHashSet<>();
        out.put(r.getId(), new MembershipSnapshot(r.getLeaderID(), members, tentative));
    }

    private static void applyMembershipSnapshotsToVcGroups(LinkedHashMap<String, VCGroup> groups, Map<String, MembershipSnapshot> snapshots) {
        if (groups == null || snapshots.isEmpty()) {
            return;
        }
        for (VCGroup g : groups.values()) {
            if (g.getRoles() == null) {
                continue;
            }
            for (RosterRole role : g.getRoles().values()) {
                applySnapshotIfPresent(role, snapshots);
                if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                    for (RosterRole sub : role.getSubRoles().values()) {
                        applySnapshotIfPresent(sub, snapshots);
                    }
                }
            }
        }
    }

    private static void applySnapshotIfPresent(RosterRole r, Map<String, MembershipSnapshot> snapshots) {
        if (r == null || r.getId() == null) {
            return;
        }
        MembershipSnapshot s = snapshots.get(r.getId());
        if (s == null) {
            return;
        }
        r.setLeaderID(s.leaderID());
        r.setMemberIDs(s.memberIDs());
        r.setTentativeMemberIDs(s.tentativeMemberIDs());
    }

    private static void ensureNonNullMemberCollectionsOnVcGroups(LinkedHashMap<String, VCGroup> groups) {
        if (groups == null) {
            return;
        }
        for (VCGroup g : groups.values()) {
            if (g.getRoles() == null) {
                continue;
            }
            for (RosterRole role : g.getRoles().values()) {
                ensureRoleHasMemberCollections(role);
                if (role.getSubRoles() != null) {
                    for (RosterRole sub : role.getSubRoles().values()) {
                        ensureRoleHasMemberCollections(sub);
                    }
                }
            }
        }
    }

    private static void ensureRoleHasMemberCollections(RosterRole r) {
        if (r == null) {
            return;
        }
        if (r.getMemberIDs() == null) {
            r.setMemberIDs(new HashSet<>());
        }
    }

    public static class RosterRole{
        private String id;
        private String roleName;
        private int maxMembers;
        private String leaderID;
        private Set<String> memberIDs;
        private LinkedHashSet<String> tentativeMemberIDs; // Insertion-ordered for LIFO displacement
        private String vcID;
        private String vcGroup;
        private List<String> requiredRoleIds;
        private LinkedHashMap<String, RosterRole> subRoles; // 2-level max depth
        private boolean allowOverflow;
        private int maxOverflowRoles;
        private String requiredFirstSubRoleId; // Sub-role that must have members before overflow
        private String baseRoleId; // For overflow roles, tracks parent (for counting only)

        public RosterRole(String id, String roleName, int maxMembers, String vcGroup){
            this.id = id;
            this.roleName = roleName;
            this.maxMembers = maxMembers;
            this.vcGroup = vcGroup;
            memberIDs = new HashSet<>();
            tentativeMemberIDs = new LinkedHashSet<>();
            requiredRoleIds = new ArrayList<>();
            subRoles = new LinkedHashMap<>();
            allowOverflow = false;
            maxOverflowRoles = 0;
            requiredFirstSubRoleId = null;
            baseRoleId = null;
            requiredRoleIds = new ArrayList<>();
        }

        public String getVcGroup() {
            return vcGroup;
        }

        public Roster.RosterRole setVcGroup(String vcGroup) {
            this.vcGroup = vcGroup;
            return this;
        }

        public Roster.RosterRole setVcID(String vcID) {
            this.vcID = vcID;
            return this;
        }

        public String getVcID() {
            return vcID;
        }

        public RosterRole setLeaderID(String leaderID){
            this.leaderID = leaderID;
            return this;
        }

        public String getId() {
            return id;
        }

        public String getLeaderID() {
            return leaderID;
        }

        public String getRoleName() {
            return roleName;
        }

        public RosterRole setRoleName(String roleName) {
            this.roleName = roleName;
            return this;
        }

        public Map<String, RosterRole> getSubRoles() {
            return subRoles;
        }

        public RosterRole setSubRoles(Map<String, RosterRole> subRoles) {
            if (subRoles instanceof LinkedHashMap) {
                this.subRoles = (LinkedHashMap<String, RosterRole>) subRoles;
            } else {
                this.subRoles = new LinkedHashMap<>(subRoles);
            }
            return this;
        }

        public int getMaxMembers() {
            return maxMembers;
        }
        public RosterRole setMaxMembers(int maxMembers) {
            this.maxMembers = maxMembers;
            return this;
        }

        public Set<String> getMemberIDs() {
            return memberIDs;
        }

        /** Replace confirmed member set (defensive copy). Used when merging server membership onto client updates. */
        public RosterRole setMemberIDs(Set<String> memberIDs) {
            this.memberIDs = memberIDs == null ? new HashSet<>() : new HashSet<>(memberIDs);
            return this;
        }

        public RosterRole addMember(String memberID){
            memberIDs.add(memberID);
            return this;
        }
        public RosterRole removeMember(String memberID){
            if(isUserMember(memberID)){
                memberIDs.remove(memberID);
            }
            return this;
        }

        public boolean isUserMember(String memberID) {
            return memberIDs.contains(memberID) || (tentativeMemberIDs != null && tentativeMemberIDs.contains(memberID));
        }

        public RosterRole setRequiredRoleIds(List<String> requiredRoleIds) {
            this.requiredRoleIds = requiredRoleIds;
            return this;
        }

        public LinkedHashSet<String> getTentativeMemberIDs() {
            if(tentativeMemberIDs == null){
                tentativeMemberIDs = new LinkedHashSet<>();
            }
            return tentativeMemberIDs;
        }

        public RosterRole setTentativeMemberIDs(LinkedHashSet<String> tentativeMemberIDs) {
            this.tentativeMemberIDs = tentativeMemberIDs;
            return this;
        }

        public boolean isAllowOverflow() {
            return allowOverflow;
        }

        public RosterRole setAllowOverflow(boolean allowOverflow) {
            this.allowOverflow = allowOverflow;
            return this;
        }

        public int getMaxOverflowRoles() {
            return maxOverflowRoles;
        }

        public RosterRole setMaxOverflowRoles(int maxOverflowRoles) {
            this.maxOverflowRoles = maxOverflowRoles;
            return this;
        }

        public String getRequiredFirstSubRoleId() {
            return requiredFirstSubRoleId;
        }

        public RosterRole setRequiredFirstSubRoleId(String requiredFirstSubRoleId) {
            this.requiredFirstSubRoleId = requiredFirstSubRoleId;
            return this;
        }

        public String getBaseRoleId() {
            return baseRoleId;
        }

        public RosterRole setBaseRoleId(String baseRoleId) {
            this.baseRoleId = baseRoleId;
            return this;
        }

        public List<String> getRequiredRoleIds() {
            return requiredRoleIds;
        }

        @Override
        public int hashCode() {
            return roleName.hashCode();
        }

        @Override
        public boolean equals(Object obj) {
            if(obj instanceof RosterRole otherRole){
                return otherRole.getRoleName().equals(roleName);
            }
            return false;
        }

    }

    public static class VCGroup {
        private String id;
        private String name;
        private int order;
        private Boolean pttEnabled;
        private LinkedHashMap<String, RosterRole> roles;

        public VCGroup(String id, String name, int order) {
            this.id = id;
            this.name = name;
            this.order = order;
            this.pttEnabled = false;
            this.roles = new LinkedHashMap<>();
        }

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public VCGroup setName(String name) {
            this.name = name;
            return this;
        }

        public int getOrder() {
            return order;
        }

        public VCGroup setOrder(int order) {
            this.order = order;
            return this;
        }

        public boolean isPttEnabled() {
            return Boolean.TRUE.equals(pttEnabled);
        }

        public VCGroup setPttEnabled(boolean pttEnabled) {
            this.pttEnabled = pttEnabled;
            return this;
        }

        public LinkedHashMap<String, RosterRole> getRoles() {
            return roles;
        }

        public VCGroup setRoles(LinkedHashMap<String, RosterRole> roles) {
            this.roles = roles;
            return this;
        }
    }

    @Override
    public String toString() {
        return "Roster{" +
                "channelID='" + channelID + '\'' +
                ", guildID='" + guildID + '\'' +
                ", messageID='" + messageID + '\'' +
                ", ownerID='" + ownerID + '\'' +
                ", owner=" + owner +
                ", name='" + name + '\'' +
                ", description='" + description + '\'' +
                ", startTime=" + startTime +
                ", rondevous='" + rondevous + '\'' +
                ", roles=" + roles +
                ", roleID='" + roleID + '\'' +
                ", voiceChannels=" + voiceChannels +
                ", memberMap=" + memberMap +
                ", draft=" + draft +
                ", mediaUrl='" + mediaUrl + '\'' +
                ", lastUpdated=" + getLastUpdated() +
                ", rosterStructureUpdatedAt=" + rosterStructureUpdatedAt +
                '}';
    }
}
