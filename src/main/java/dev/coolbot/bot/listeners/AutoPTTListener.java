package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.PermissionOverride;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Listener for automatic push-to-talk management in voice channels.
 * Enables or disables PTT based on the number of users in a channel.
 */
public class AutoPTTListener extends ListenerAdapter {

    // Rate limiting for channel name changes (2 changes per 10 minutes per channel)
    private static final Map<String, ChannelNameChangeTracker> channelNameChangeTrackers = new ConcurrentHashMap<>();
    private static final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);
    
    // Debouncing: delay before processing PTT updates (milliseconds)
    private static final long DEBOUNCE_DELAY_MS = 2500;
    
    // Tracks scheduled debounced updates per channel to cancel previous ones
    private static final Map<String, ScheduledFuture<?>> scheduledUpdates = new ConcurrentHashMap<>();
    
    /**
     * Tracks channel name changes to respect Discord's rate limits
     */
    private static class ChannelNameChangeTracker {
        private final String channelId;
        private int changeCount = 0;
        private long lastResetTime = System.currentTimeMillis();
        private final Object lock = new Object();
        
        public ChannelNameChangeTracker(String channelId) {
            this.channelId = channelId;
        }
        
        public boolean canChangeName() {
            synchronized (lock) {
                long currentTime = System.currentTimeMillis();
                // Reset counter every 10 minutes
                if (currentTime - lastResetTime >= 10 * 60 * 1000) {
                    changeCount = 0;
                    lastResetTime = currentTime;
                }
                return changeCount < 2;
            }
        }
        
        public void recordChange() {
            synchronized (lock) {
                changeCount++;
            }
        }
        
        public long getTimeUntilReset() {
            synchronized (lock) {
                long currentTime = System.currentTimeMillis();
                long timeSinceReset = currentTime - lastResetTime;
                return Math.max(0, (10 * 60 * 1000) - timeSinceReset);
            }
        }
    }

    @Override
    public void onGuildVoiceUpdate(GuildVoiceUpdateEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        Guild guild = event.getGuild();
        try {
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
            
            if (guildConfig == null) {
                return;
            }
            
            GuildFeature autoPTT = guildConfig.getFeature(GuildFeatureType.AUTOPTT);
            
            // Check if feature is enabled
            if (!autoPTT.isEnabled()) {
                return;
            }
            
             // Get configuration
             List<String> categoryIds = autoPTT.getOption("categories").getValues();
             List<String> excludedChannelIds = autoPTT.getOption("excluded_channels").getValues();
             List<String> immuneRoleIds = autoPTT.getOption("immune_roles").getValues();
             int threshold = autoPTT.getOption("threshold").getValueAsInt();
            
            // Check both joined and left channels
            VoiceChannel joinedChannel = event.getChannelJoined() != null ? event.getChannelJoined().asVoiceChannel() : null;
            VoiceChannel leftChannel = event.getChannelLeft() != null ? event.getChannelLeft().asVoiceChannel() : null;
            
             // Schedule debounced updates for channels (cancels previous update if rapid events occur)
             if (joinedChannel != null) {
                 scheduleDebouncedUpdate(guild, joinedChannel, categoryIds, excludedChannelIds, immuneRoleIds, threshold);
             }
             
             if (leftChannel != null) {
                 scheduleDebouncedUpdate(guild, leftChannel, categoryIds, excludedChannelIds, immuneRoleIds, threshold);
             }
            
        } catch (Exception e) {
            Log.logStackTrace(e, guild, "AutoPTT - Voice Update Event");
        }
    }
    
    /**
     * Schedule a debounced PTT update for a channel.
     * If a previous update is scheduled, cancel it and schedule a new one.
     * This consolidates rapid subsequent updates into a single update.
     */
    private void scheduleDebouncedUpdate(Guild guild, VoiceChannel channel, List<String> categoryIds, 
                                        List<String> excludedChannelIds, List<String> immuneRoleIds, int threshold) {
        String channelId = channel.getId();
        
        // Cancel any existing scheduled update for this channel
        ScheduledFuture<?> existingUpdate = scheduledUpdates.remove(channelId);
        if (existingUpdate != null && !existingUpdate.isDone()) {
            existingUpdate.cancel(false);
            Log.debug(String.format("AutoPTT: Cancelled previous debounced update for channel '%s'", channel.getName()));
        }
        
        // Schedule a new update after the debounce delay
        ScheduledFuture<?> scheduled = scheduler.schedule(() -> {
            try {
                // Refresh channel to get latest state
                VoiceChannel currentChannel = guild.getVoiceChannelById(channelId);
                if (currentChannel != null) {
                    checkAndUpdatePTT(guild, currentChannel, categoryIds, excludedChannelIds, immuneRoleIds, threshold);
                }
            } catch (Exception e) {
                Log.logStackTrace(e, guild, "AutoPTT - Debounced Update");
            } finally {
                // Remove from tracking once executed
                scheduledUpdates.remove(channelId);
            }
        }, DEBOUNCE_DELAY_MS, TimeUnit.MILLISECONDS);
        
        scheduledUpdates.put(channelId, scheduled);
        Log.debug(String.format("AutoPTT: Scheduled debounced update for channel '%s' in %d ms", channel.getName(), DEBOUNCE_DELAY_MS));
    }
    
    /**
     * Check and update PTT status for a voice channel
     * Now called after debounce delay, so we have the latest state
     */
    private void checkAndUpdatePTT(Guild guild, VoiceChannel channel, List<String> categoryIds, List<String> excludedChannelIds, List<String> immuneRoleIds, int threshold) {
        String channelId = channel.getId();
        final VoiceChannel channelRef = channel; // Use the channel passed in (already refreshed by debounce)
        
        try {
            // Skip if channel is in excluded list
            if (excludedChannelIds.contains(channelId)) {
                return;
            }
            
            // Check if channel's category is in the configured categories
            String channelCategoryId = channelRef.getParentCategory() != null ? channelRef.getParentCategory().getId() : null;
            boolean inConfiguredCategory = false;
            
            for (String categoryId : categoryIds) {
                if (categoryId == null || categoryId.equals("DEFAULT_VALUE") || categoryId.equals("unknown")) {
                    continue;
                }
                if (categoryId.equals(channelCategoryId)) {
                    inConfiguredCategory = true;
                    break;
                }
            }
            
            // Skip if not in configured category
            if (!inConfiguredCategory) {
                return;
            }
            
            // Check bot permissions
            if (!guild.getSelfMember().hasPermission(channelRef, Permission.MANAGE_CHANNEL)) {
                Log.warn("AutoPTT: Missing MANAGE_CHANNEL permission in " + channelRef.getName() + " (" + guild.getName() + ")");
                return;
            }
            
            // Capture member list and count (after debounce, this should be stable)
            List<Member> channelMembers = channelRef.getMembers();
                int memberCount = 0;
                List<Member> nonBotMembers = new java.util.ArrayList<>();
                for (Member member : channelMembers) {
                    if (!member.getUser().isBot()) {
                        memberCount++;
                        nonBotMembers.add(member);
                    }
                }
                
                // Determine if PTT should be enabled
                boolean shouldEnablePTT = memberCount >= threshold;
            
                Log.info(String.format("AutoPTT: Channel '%s' in guild '%s' has %d members (threshold: %d). PTT should be: %s",
                        channelRef.getName(), guild.getName(), memberCount, threshold, shouldEnablePTT ? "ENABLED" : "DISABLED"));
                
                // Get all existing permission overrides for this channel (fresh read)
                List<PermissionOverride> existingOverrides = channelRef.getPermissionOverrides();
            
                Log.debug(String.format("AutoPTT: Found %d permission overrides for channel '%s'", existingOverrides.size(), channelRef.getName()));
                
                // Track if any permissions were actually changed
                boolean permissionsChanged = false;
                
                // Build a list of permission updates to apply atomically
                List<PermissionUpdate> permissionUpdates = new java.util.ArrayList<>();
                
                // Process all existing role overrides (skip user overrides)
                int roleOverrideCount = 0;
                for (PermissionOverride override : existingOverrides) {
                    if (override.getRole() == null) {
                        continue; // Skip user overrides
                    }
                    
                    roleOverrideCount++;
                Role role = override.getRole();
                
                    // Skip immune roles
                    if (isRoleImmune(role, immuneRoleIds)) {
                        Log.debug(String.format("AutoPTT: Skipping immune role '%s' for channel '%s'", role.getName(), channelRef.getName()));
                        continue;
                    }
                    
                    // Check current PTT state explicitly
                    // PTT is enabled when VOICE_USE_VAD is explicitly denied in the channel override
                    boolean pttCurrentlyEnabled = override.getDenied().contains(Permission.VOICE_USE_VAD);
                    
                    // Only update if the desired state differs from current state
                    if (shouldEnablePTT != pttCurrentlyEnabled) {
                        permissionsChanged = true;
                        Log.debug(String.format("AutoPTT: Will %s PTT for role '%s' in channel '%s' (current: %s, desired: %s)",
                                shouldEnablePTT ? "enable" : "disable", role.getName(), channelRef.getName(), 
                                pttCurrentlyEnabled ? "enabled" : "disabled", shouldEnablePTT ? "enabled" : "disabled"));
                        
                        // Store the override and desired state to update explicitly
                        permissionUpdates.add(new PermissionUpdate(override, shouldEnablePTT));
                    }
                }
            
                Log.debug(String.format("AutoPTT: Processed %d role overrides for channel '%s', permissions changed: %s", 
                        roleOverrideCount, channelRef.getName(), permissionsChanged));
                
                // Apply all permission updates atomically
                if (permissionsChanged && !permissionUpdates.isEmpty()) {
                    applyPermissionUpdates(channelRef, permissionUpdates, shouldEnablePTT, memberCount, threshold, nonBotMembers, guild);
                } else {
                    Log.debug(String.format("AutoPTT: No permissions changed for channel '%s', skipping notification", channelRef.getName()));
                }
                
        } catch (Exception e) {
            Log.logStackTrace(e, guild, "AutoPTT - Updating Channel Permissions");
        }
    }
    
    /**
     * Helper class to track permission updates
     */
    private static class PermissionUpdate {
        final PermissionOverride override;
        final boolean shouldEnablePTT;
        
        PermissionUpdate(PermissionOverride override, boolean shouldEnablePTT) {
            this.override = override;
            this.shouldEnablePTT = shouldEnablePTT;
        }
    }
    
    /**
     * Apply permission updates explicitly using PermissionOverride Manager API
     */
    private void applyPermissionUpdates(VoiceChannel channel, List<PermissionUpdate> updates, boolean pttEnabled, 
                                       int memberCount, int threshold, List<Member> nonBotMembers, Guild guild) {
        try {
            AtomicInteger updateCount = new AtomicInteger(updates.size());
            AtomicInteger successCount = new AtomicInteger(0);
            AtomicInteger failureCount = new AtomicInteger(0);
            
            for (PermissionUpdate update : updates) {
                PermissionOverride override = update.override;
                boolean shouldEnablePTT = update.shouldEnablePTT;
                
                // Get the action for this specific override to update permissions explicitly
                net.dv8tion.jda.api.requests.restaction.PermissionOverrideAction action = override.getManager();
                
                // Explicitly set the permission state using setAllowed/setDenied
                if (shouldEnablePTT) {
                    // Enable PTT: explicitly deny VOICE_USE_VAD
                    action.setDenied(Permission.VOICE_USE_VAD);
                } else {
                    // Disable PTT: explicitly allow VOICE_USE_VAD
                    action.setAllowed(Permission.VOICE_USE_VAD);
                }
                
                // Apply the update
                action.queue(
                    success -> {
                        int successCountValue = successCount.incrementAndGet();
                        Log.debug(String.format("AutoPTT: Successfully updated PTT permission for role '%s' in channel '%s' (PTT %s)", 
                                override.getRole() != null ? override.getRole().getName() : "unknown", 
                                channel.getName(), shouldEnablePTT ? "enabled" : "disabled"));
                        
                        // If this is the last update, send notification
                        if (successCountValue + failureCount.get() == updateCount.get()) {
                            sendPTTNotification(channel, pttEnabled, memberCount, threshold, nonBotMembers);
                            updateChannelName(channel, pttEnabled);
                            GuildLogListener.logPTTEvent(guild, channel.getName(), channel.getId(), pttEnabled, memberCount, threshold);
                        }
                    },
                    error -> {
                        int failures = failureCount.incrementAndGet();
                        int successes = successCount.get();
                        Log.error(String.format("AutoPTT: Failed to update PTT permission for role '%s' in channel '%s'", 
                                override.getRole() != null ? override.getRole().getName() : "unknown", 
                                channel.getName()), error);
                        
                        // If this is the last update, still send notification (best effort)
                        if (successes + failures == updateCount.get()) {
                            if (successes > 0) { // Only notify if at least one update succeeded
                                sendPTTNotification(channel, pttEnabled, memberCount, threshold, nonBotMembers);
                                updateChannelName(channel, pttEnabled);
                                GuildLogListener.logPTTEvent(guild, channel.getName(), channel.getId(), pttEnabled, memberCount, threshold);
                            }
                        }
                    }
                );
            }
            
            Log.debug(String.format("AutoPTT: Queued %d permission updates for channel '%s'", updateCount.get(), channel.getName()));
            
        } catch (Exception e) {
            Log.logStackTrace(e, guild, "AutoPTT - Applying Permission Updates");
        }
    }
    
    /**
     * Check if a role is immune to PTT changes
     */
    private boolean isRoleImmune(Role role, List<String> immuneRoleIds) {
        for (String immuneRoleId : immuneRoleIds) {
            if (immuneRoleId == null || immuneRoleId.equals("DEFAULT_VALUE") || immuneRoleId.equals("unknown")) {
                continue;
            }
            if (immuneRoleId.equals(role.getId())) {
                return true;
            }
        }
        return false;
    }
    
    /**
     * Send a notification message to the voice channel's text channel when PTT status changes
     * Uses the captured member list to avoid race conditions
     */
    private void sendPTTNotification(VoiceChannel voiceChannel, boolean pttEnabled, int memberCount, int threshold, List<Member> nonBotMembers) {
        try {
            Log.debug(String.format("AutoPTT: Attempting to send notification for channel '%s', PTT enabled: %s", voiceChannel.getName(), pttEnabled));
            
            // Check if bot has permission to send messages in the voice channel
            if (!voiceChannel.getGuild().getSelfMember().hasPermission(voiceChannel, Permission.MESSAGE_SEND)) {
                Log.warn("AutoPTT: Missing MESSAGE_SEND permission in voice channel " + voiceChannel.getName());
                return;
            }
            
            // Build mention string using the captured member list to avoid inconsistencies
            StringBuilder mentions = new StringBuilder();
            for (Member member : nonBotMembers) {
                mentions.append(member.getAsMention()).append(" ");
            }
            
            // Create the notification message
            String status = pttEnabled ? "**ENABLED**" : "**DISABLED**";
            String reason = pttEnabled ? 
                String.format("(%d ≥ %d threshold)", memberCount, threshold) :
                String.format("(%d < %d threshold)", memberCount, threshold);
            
            String message = String.format("Push-to-Talk %s %s\n%s",
                status, reason, mentions.toString().trim());
            
            // Send the message directly to the voice channel
            voiceChannel.sendMessage(message).queue(
                success -> Log.debug(String.format("AutoPTT: Successfully sent notification to voice channel %s", voiceChannel.getName())),
                error -> Log.error(String.format("AutoPTT: Failed to send notification to voice channel %s", voiceChannel.getName()), error)
            );
            
        } catch (Exception e) {
            Log.logStackTrace(e, voiceChannel.getGuild(), "AutoPTT - Sending Text Notification");
        }
    }
    
    /**
     * Update channel name to include or remove (PTT) suffix with rate limiting
     */
    private void updateChannelName(VoiceChannel channel, boolean pttEnabled) {
        try {
            String channelId = channel.getId();
            ChannelNameChangeTracker tracker = channelNameChangeTrackers.computeIfAbsent(channelId, ChannelNameChangeTracker::new);
            
            String currentName = channel.getName();
            String newName = currentName;
            
            if (pttEnabled) {
                // Add (PTT) if not already present
                if (!currentName.endsWith(" (PTT)")) {
                    newName = currentName + " (PTT)";
                }
            } else {
                // Remove (PTT) if present
                if (currentName.endsWith(" (PTT)")) {
                    newName = currentName.substring(0, currentName.length() - 6); // Remove " (PTT)"
                }
            }
            
            // Only update if name actually changed
            if (!newName.equals(currentName)) {
                if (tracker.canChangeName()) {
                    Log.debug(String.format("AutoPTT: Updating channel name from '%s' to '%s'", currentName, newName));
                    
                    final String finalNewName = newName;
                    channel.getManager().setName(newName).queue(
                        success -> {
                            tracker.recordChange();
                            Log.debug(String.format("AutoPTT: Successfully updated channel name to '%s'", finalNewName));
                        },
                        error -> Log.error(String.format("AutoPTT: Failed to update channel name: %s", error.getMessage()), error)
                    );
                } else {
                    long timeUntilReset = tracker.getTimeUntilReset();
                    long minutesUntilReset = timeUntilReset / (60 * 1000);
                    long secondsUntilReset = (timeUntilReset % (60 * 1000)) / 1000;
                    
                    Log.warn(String.format("AutoPTT: Rate limited for channel '%s'. Cannot change name from '%s' to '%s'. Reset in %d minutes %d seconds", 
                            channel.getName(), currentName, newName, minutesUntilReset, secondsUntilReset));
                    
                    // Schedule the name change for after the rate limit resets
                    scheduleDelayedNameChange(channel, newName, timeUntilReset + 1000); // Add 1 second buffer
                }
            } else {
                Log.debug(String.format("AutoPTT: Channel name '%s' already correct, no update needed", currentName));
            }
            
        } catch (Exception e) {
            Log.logStackTrace(e, channel.getGuild(), "AutoPTT - Updating Channel Name");
        }
    }
    
    /**
     * Schedule a delayed channel name change after rate limit resets
     */
    private void scheduleDelayedNameChange(VoiceChannel channel, String newName, long delayMs) {
        scheduler.schedule(() -> {
            try {
                // Re-check if the name change is still needed
                String currentName = channel.getName();
                if (!currentName.equals(newName)) {
                    Log.debug(String.format("AutoPTT: Executing delayed name change from '%s' to '%s'", currentName, newName));
                    
                    final String finalNewName = newName;
                    channel.getManager().setName(newName).queue(
                        success -> Log.debug(String.format("AutoPTT: Successfully executed delayed name change to '%s'", finalNewName)),
                        error -> Log.error(String.format("AutoPTT: Failed to execute delayed name change: %s", error.getMessage()), error)
                    );
                } else {
                    Log.debug(String.format("AutoPTT: Delayed name change no longer needed for channel '%s'", channel.getName()));
                }
            } catch (Exception e) {
                Log.logStackTrace(e, channel.getGuild(), "AutoPTT - Delayed Name Change");
            }
        }, delayMs, TimeUnit.MILLISECONDS);
        
        Log.debug(String.format("AutoPTT: Scheduled delayed name change for channel '%s' in %d ms", channel.getName(), delayMs));
    }
}