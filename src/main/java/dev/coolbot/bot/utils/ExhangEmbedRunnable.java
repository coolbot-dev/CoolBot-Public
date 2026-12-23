package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.BotVar;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.services.exhang.ExhangSchedule;
import dev.coolbot.bot.services.exhang.ExhangSyncService;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.section.Section;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.awt.*;
import java.net.SocketTimeoutException;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;

public class ExhangEmbedRunnable implements Runnable{
    
    // Per-channel locks to prevent concurrent operations on the same channel
    private static final Map<String, ReentrantLock> channelLocks = new ConcurrentHashMap<>();
    
    // Track in-flight operations per channel to prevent duplicates
    private static final Map<String, Long> inFlightOperations = new ConcurrentHashMap<>();
    private static final long OPERATION_TIMEOUT_MS = 60000; // 60 seconds - consider operation stale after this
    
    // Circuit breaker for channels with repeated failures
    private static final Map<String, Long> channelCircuitBreakers = new ConcurrentHashMap<>();
    private static final long CIRCUIT_BREAKER_DURATION_MS = 300000; // 5 minutes
    
    /**
     * Gets or creates a lock for a specific channel
     */
    private static ReentrantLock getChannelLock(String channelId) {
        return channelLocks.computeIfAbsent(channelId, k -> new ReentrantLock(true)); // Fair lock
    }
    
    /**
     * Checks if an operation is already in flight for this channel
     */
    private static boolean isOperationInFlight(String channelId) {
        Long operationTime = inFlightOperations.get(channelId);
        if (operationTime == null) {
            return false;
        }
        // Check if operation is stale (timed out)
        long age = System.currentTimeMillis() - operationTime;
        if (age > OPERATION_TIMEOUT_MS) {
            // Operation is stale, remove it
            inFlightOperations.remove(channelId);
            return false;
        }
        return true;
    }
    
    /**
     * Marks an operation as in flight for a channel
     */
    private static void markOperationInFlight(String channelId) {
        inFlightOperations.put(channelId, System.currentTimeMillis());
    }
    
    /**
     * Clears the in-flight operation for a channel
     */
    private static void clearOperationInFlight(String channelId) {
        inFlightOperations.remove(channelId);
    }
    
    /**
     * Checks if a channel is in circuit breaker state
     */
    private static boolean isChannelCircuitBreakerOpen(String channelId) {
        Long circuitBreakerTime = channelCircuitBreakers.get(channelId);
        if (circuitBreakerTime == null) {
            return false;
        }
        long age = System.currentTimeMillis() - circuitBreakerTime;
        if (age > CIRCUIT_BREAKER_DURATION_MS) {
            // Circuit breaker expired, remove it
            channelCircuitBreakers.remove(channelId);
            return false;
        }
        return true;
    }
    
    /**
     * Opens the circuit breaker for a channel (after repeated failures)
     */
    private static void openCircuitBreaker(String channelId) {
        channelCircuitBreakers.put(channelId, System.currentTimeMillis());
        clearOperationInFlight(channelId);
    }
    
    @Override
    public void run() {
        try {
            List<Guild> guilds = Bot.jda.getGuilds();
            for(Guild guild : guilds){
                try {
                    GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
                    Map<String, Object> persistentExhang = guildConfig.getStorage("persistent-exhang");

            if(persistentExhang != null){
                for(String ids : persistentExhang.keySet()){
                    String channelId = ids.split(":")[0];
                    String messageId = ids.split(":")[1];
                    Optional<Message> messageOpt = MessageUtil.tryGetMessage(guild, messageId, channelId);
                    if(messageOpt.isPresent()){
                        Message message = messageOpt.get();
                        EmbedBuilder exhangEmbed = EmbedUtils.getBuilder();
                        Integer count = 5;
                        try{
                            count = Integer.parseInt(String.format("%.0f", Double.parseDouble(persistentExhang.get(ids).toString())));
                        } catch (NumberFormatException e){
                            Log.format(LogLevel.ERROR, "Failed to parse integer for exhang, defaulting to 5");
                            Log.logStackTrace(e);
                        }
                        try {
                            exhangEmbed = createExhangEmbed(count);
                        } catch (Exception e){
                            Log.logStackTrace(e);
                        }
                        String currentTitle = message.getEmbeds().isEmpty() ? "<none>" : message.getEmbeds().getFirst().getTitle();
                        String newTitle = exhangEmbed.build().getTitle();
                        if(!currentTitle.equals(newTitle)){
                            message.editMessageEmbeds(exhangEmbed.build()).setComponents(ActionRow.of(Button.primary("exhang_refresh", "Refresh"))).queue();
                        } else {
                        }
                    } else {
                        if(Bot.jda.getStatus().equals(JDA.Status.CONNECTED)){
                            Map<String, Object> storage = guildConfig.getStorage("persistent-exhang");
                            storage.remove(ids);
                            guildConfig.setStorage("persistent-exhang", storage).updateSelf();
                        }

                    }
                }
            } else {
            }

            // Update channel names with exhang progress indicators
            Map<String, Object> exhangStorage = guildConfig.getStorage("exhang-channel-name");
            if(exhangStorage != null && exhangStorage.containsKey("channel-id")){
                try {
                    String channelId = exhangStorage.get("channel-id").toString();
                    GuildChannel channel = guild.getGuildChannelById(channelId);
                    if(channel != null){
                        String newName = generateChannelNameWithProgress();
                        String lastKnownName = exhangStorage.containsKey("last-channel-name") ? 
                            exhangStorage.get("last-channel-name").toString() : null;
                        
                        // Only update channel name if it changed (compare against stored value, not Discord's value, to avoid emoji encoding issues)
                        if(lastKnownName == null || !lastKnownName.equals(newName)){
                            String finalNewName = newName;
                            channel.getManager().setName(newName).queue(
                                success -> {
                                    // Store the name we just set so we can compare against it next time
                                    guildConfig.putStorageItem("exhang-channel-name", "last-channel-name", finalNewName).updateSelf();
                                },
                                error -> Log.error("Failed to update exhang channel name: " + channelId, error)
                            );
                        }

                        // Always update container message (timestamps change frequently)
                        if(exhangStorage.containsKey("message-id")){
                            String messageId = exhangStorage.get("message-id").toString();
                            try {
                                Optional<Message> messageOpt = MessageUtil.tryGetMessage(guild, messageId, channelId);
                                if(messageOpt.isPresent()){
                                    Message message = messageOpt.get();
                                    try {
                                        Container exhangContainer = createExhangContainer(guildConfig);
                                        message.editMessage("").useComponentsV2().setComponents(exhangContainer).queue(
                                            success -> {
                                                // Clear any failure count on success
                                                if(exhangStorage.containsKey("message-fail-count")){
                                                    exhangStorage.remove("message-fail-count");
                                                    guildConfig.putStorageItem("exhang-channel-name", "message-fail-count", null).updateSelf();
                                                }
                                                // Clean up any duplicate bot messages in the channel
                                                TextChannel textChannel = guild.getTextChannelById(channelId);
                                                if(textChannel != null){
                                                    // Use async method to avoid blocking in callback
                                                    textChannel.getIterableHistory().takeAsync(50).thenAccept(messages -> {
                                                        List<Message> botMessages = messages.stream()
                                                            .filter(msg -> msg.getAuthor().equals(Bot.jda.getSelfUser()) && !msg.getId().equals(messageId))
                                                            .toList();
                                                        for (Message duplicateMsg : botMessages) {
                                                            duplicateMsg.delete().queue(
                                                                deleted -> {},
                                                                error -> Log.error("Failed to delete duplicate exhang message " + duplicateMsg.getId() + " in channel " + channelId, error)
                                                            );
                                                        }
                                                    }).exceptionally(error -> {
                                                        // Log but don't fail - cleanup is best effort
                                                        // Connection interruptions during startup are expected, log at WARN level
                                                        Throwable cause = error;
                                                        if (error instanceof java.util.concurrent.CompletionException) {
                                                            cause = error.getCause();
                                                        }
                                                        boolean isConnectionError = cause != null && (
                                                            cause.getClass().getName().contains("InterruptedIOException") ||
                                                            cause.getClass().getName().contains("SocketTimeoutException") ||
                                                            (cause.getMessage() != null && cause.getMessage().contains("Interrupted"))
                                                        );
                                                        if (isConnectionError) {
                                                            Log.warn("Cleanup of duplicate exhang messages in channel " + channelId + " interrupted (likely during startup) - this is expected");
                                                        } else {
                                                            Log.error("Failed to cleanup duplicate exhang messages in channel " + channelId, error);
                                                        }
                                                        return null;
                                                    });
                                                }
                                            },
                                            error -> {
                                                // Track failures and self-heal after 3 consecutive failures
                                                int failCount = exhangStorage.containsKey("message-fail-count") ? 
                                                    Integer.parseInt(exhangStorage.get("message-fail-count").toString()) : 0;
                                                failCount++;
                                                
                                                if(failCount >= 3){
                                                    // Self-heal: clear message-id so it gets recreated
                                                    Log.error("Exhang container message " + messageId + " failed " + failCount + " times - clearing to trigger recreation", error);
                                                    exhangStorage.remove("message-id");
                                                    exhangStorage.remove("message-fail-count");
                                                    guildConfig.setStorage("exhang-channel-name", exhangStorage).updateSelf();
                                                } else {
                                                    // Store failure count for next cycle
                                                    guildConfig.putStorageItem("exhang-channel-name", "message-fail-count", failCount).updateSelf();
                                                    Log.error("Failed to update exhang container message: " + messageId + " (fail count: " + failCount + "/3) - will retry next cycle", error);
                                                }
                                            }
                                        );
                                    } catch (Exception containerEx) {
                                        // Container creation failed - log but continue
                                        Log.error("Failed to create exhang container for message " + messageId + " in guild " + guild.getName() + " - will retry next cycle");
                                        Log.logStackTrace(containerEx, guild, "Exhang - Creating Container");
                                    }
                                } else {
                                    // Message no longer exists, clear message-id and try to recreate it
                                    Log.error("Exhang container message " + messageId + " no longer exists - recreating");
                                    exhangStorage.remove("message-id");
                                    exhangStorage.remove("message-fail-count");
                                    guildConfig.setStorage("exhang-channel-name", exhangStorage).updateSelf();
                                    
                                    TextChannel textChannel = guild.getTextChannelById(channelId);
                                    if(textChannel != null){
                                        try {
                                            Container exhangContainer = createExhangContainer(guildConfig);
                                            // Search for existing bot messages in the channel
                                            findAndUpdateOrCreateExhangMessage(textChannel, exhangContainer, guildConfig, channelId, 0);
                                        } catch (Exception containerEx) {
                                            // Container creation failed during recreation - log but continue
                                            Log.error("Failed to create exhang container for recreation in channel " + channelId + " in guild " + guild.getName() + " - will retry next cycle");
                                            Log.logStackTrace(containerEx, guild, "Exhang - Recreating Container");
                                        }
                                    }
                                }
                            } catch (Exception messageEx) {
                                // MessageUtil or other operations failed - log but continue
                                Log.error("Error accessing message " + messageId + " in channel " + channelId + " - will retry next cycle");
                                Log.logStackTrace(messageEx, guild, "Exhang - Message Access");
                            }
                        } else {
                            // No message-id stored, try to find and edit existing bot messages or create one
                            TextChannel textChannel = guild.getTextChannelById(channelId);
                            if(textChannel != null){
                                try {
                                    Container exhangContainer = createExhangContainer(guildConfig);
                                    // Search for existing bot messages in the channel
                                    findAndUpdateOrCreateExhangMessage(textChannel, exhangContainer, guildConfig, channelId, 0);
                                } catch (Exception containerEx) {
                                    Log.error("Failed to create exhang container in channel " + channelId + " in guild " + guild.getName() + " - will retry next cycle");
                                    Log.logStackTrace(containerEx, guild, "Exhang - Creating Container");
                                }
                            }
                        }
                    } else {
                        // Channel no longer exists, remove from storage
                        if(Bot.jda.getStatus().equals(JDA.Status.CONNECTED)){
                            guildConfig.setStorage("exhang-channel-name", new HashMap<>()).updateSelf();
                        }
                    }
                } catch (Exception e){
                    Log.logStackTrace(e, guild, "Exhang - Updating Channel Name");
                }
            }
                } catch (Exception e) {
                    // Log but continue processing other guilds - don't let one guild's error stop the whole runnable
                    Log.error("Error processing exhang for guild " + guild.getName() + " (" + guild.getId() + "): " + e.getMessage());
                    Log.logStackTrace(e, guild, "Exhang - Guild Processing");
                }
            }
        } catch (Exception e) {
            Log.error("Fatal error in ExhangEmbedRunnable: " + e.getMessage());
            Log.logStackTrace(e);
        }
    }


    public static EmbedBuilder createExhangEmbed(int events){
        boolean hangarAvailable = Boolean.parseBoolean(Bot.config.getVar(BotVar.VarType.SC_HANGAR_AVAILABLE).getValue().toString());

        if(!hangarAvailable){
            return new EmbedBuilder().setDescription("The executive hangar status is not available. This could be because a new patch was just released or the hangar is broken.").setTitle("Not available").setColor(Color.MAGENTA).setTimestamp(ZonedDateTime.now());
        }


        ExhangSchedule schedule = ExhangSchedule.fromConfig();
        long OPEN_DURATION = schedule.openDuration();
        long CLOSE_DURATION = schedule.closeDuration();
        long CYCLE_DURATION = schedule.cycleDuration();
        long INITIAL_OPEN_TIME = schedule.initialOpenTimeMillis();
        long currentTime = Instant.now().toEpochMilli();
        long elapsedTimeSinceInitialOpen = (currentTime - INITIAL_OPEN_TIME);
        long timeInCurrentCycle = elapsedTimeSinceInitialOpen % CYCLE_DURATION;
        String status;
        long nextChangeTime;
        if (timeInCurrentCycle < OPEN_DURATION) {
            // hangars are online
            status = "OPEN";
            nextChangeTime = (currentTime + (OPEN_DURATION - timeInCurrentCycle));
        } else {
            // hangars are offline
            long remainingCloseDuration = timeInCurrentCycle - OPEN_DURATION;
            status = "CLOSED";
            nextChangeTime = (currentTime + (CLOSE_DURATION - remainingCloseDuration));
        }
        EmbedBuilder builder = EmbedUtils.getBuilder();
        StringBuilder description = new StringBuilder();
        if(status.equals("OPEN")){
            builder.setTitle("Executive Hangar is OPEN");
            builder.setColor(Color.GREEN);
            description.append("## The hangar will close <t:");
            description.append(nextChangeTime / 1000);
            description.append(":R>");
        } else {
            builder.setTitle("Executive Hangar is CLOSED");
            builder.setColor(Color.RED);
            description.append("## The hangar will open <t:");
            description.append(nextChangeTime / 1000);
            description.append(":R>");
        }
        description.append("\n### Events:\n");
        for(int i = 0; i < events; i++){
            if(status.equals("OPEN")){
                description.append(":red_circle:");
                description.append("<t:");
                description.append(nextChangeTime / 1000);
                description.append(":f>\n");
                nextChangeTime = nextChangeTime+CLOSE_DURATION;
                status = "CLOSED";
            } else {
                description.append(":white_check_mark:");
                description.append("<t:");
                description.append(nextChangeTime / 1000);
                description.append(":f>\n");
                nextChangeTime = nextChangeTime+OPEN_DURATION;
                status = "OPEN";
            }
        }
        builder.setDescription(description);
        String footer = ExhangSyncService.footerPlain();
        if(footer != null){
            builder.setFooter(footer);
        }
        return builder;
    }

    /**
     * Generates a channel name with status emoji and progress indicators based on thresholds
     * Format: ✅🟩🟩🟩⬛⬛ (when open) or ❌🟩🟩🟩⬛⬛ (when closed)
     * Uses threshold-based logic matching the JavaScript implementation
     * 
     * @return The channel name with status emoji and progress indicator
     */
    public static String generateChannelNameWithProgress(){
        boolean hangarAvailable = Boolean.parseBoolean(Bot.config.getVar(BotVar.VarType.SC_HANGAR_AVAILABLE).getValue().toString());
        
        ExhangSchedule schedule = ExhangSchedule.fromConfig();
        long OPEN_DURATION = schedule.openDuration();
        long CYCLE_DURATION = schedule.cycleDuration();
        long INITIAL_OPEN_TIME = schedule.initialOpenTimeMillis();
        long currentTime = Instant.now().toEpochMilli();
        long elapsedTimeSinceInitialOpen = (currentTime - INITIAL_OPEN_TIME);
        long timeInCurrentCycle = elapsedTimeSinceInitialOpen % CYCLE_DURATION;

        String status;
        if (timeInCurrentCycle < OPEN_DURATION) {
            status = "OPEN";
        } else {
            status = "CLOSED";
        }

        // Determine status emoji
        String statusEmoji = status.equals("OPEN") ? "✅-" : "❌-";
        
        if(!hangarAvailable){
            // Return status emoji without progress if hangar status is unavailable
            return statusEmoji + "⬛⬛⬛⬛⬛";
        }

        // Threshold definitions matching the JavaScript snippet
        // Each threshold has min (inclusive), max (exclusive), and colors array
        Threshold[] thresholds = new Threshold[]{
            new Threshold(0, 12*60*1000, new String[]{"green", "green", "green", "green", "green"}), // Online 5G
            new Threshold(12*60*1000, 24*60*1000, new String[]{"green", "green", "green", "green", "empty"}), // Online 4G1E
            new Threshold(24*60*1000, 36*60*1000, new String[]{"green", "green", "green", "empty", "empty"}), // Online 3G2E
            new Threshold(36*60*1000, 48*60*1000, new String[]{"green", "green", "empty", "empty", "empty"}), // Online 2G3E
            new Threshold(48*60*1000, 60*60*1000, new String[]{"green", "empty", "empty", "empty", "empty"}), // Online 1G4E
            new Threshold(60*60*1000, 65*60*1000, new String[]{"empty", "empty", "empty", "empty", "empty"}), // Online 5E
            new Threshold(65*60*1000, 89*60*1000, new String[]{"red", "red", "red", "red", "red"}), // Offline 5R
            new Threshold(89*60*1000, 113*60*1000, new String[]{"green", "red", "red", "red", "red"}), // Offline 1G4R
            new Threshold(113*60*1000, 137*60*1000, new String[]{"green", "green", "red", "red", "red"}), // Offline 2G3R
            new Threshold(137*60*1000, 161*60*1000, new String[]{"green", "green", "green", "red", "red"}), // Offline 3G2R
            new Threshold(161*60*1000, 185*60*1000, new String[]{"green", "green", "green", "green", "red"}) // Offline 4G1R
        };

        // The cycle duration is approximately 185 minutes (65 min open + 120 min close)
        // The thresholds are defined in milliseconds and match the 185 minute cycle
        // Use timeInCurrentCycle directly since it's already in the correct timeframe
        
        // Find matching threshold
        String[] colors = new String[]{"empty", "empty", "empty", "empty", "empty"}; // default
        for(Threshold threshold : thresholds){
            if(timeInCurrentCycle >= threshold.min && timeInCurrentCycle < threshold.max){
                colors = threshold.colors;
                break;
            }
        }

        // Build emoji string based on colors
        StringBuilder emojiIndicator = new StringBuilder();
        for(String color : colors){
            if("green".equals(color)){
                emojiIndicator.append("🟩");
            } else if("red".equals(color)){
                emojiIndicator.append("🟥");
            } else { // empty
                emojiIndicator.append("⬛");
            }
        }

        // Combine status emoji with progress indicator
        return statusEmoji + emojiIndicator.toString();
    }

    /**
     * Creates a Container component displaying the Executive Hangar status with emoji progress indicators
     * Similar to the embed but using Container components like Roster
     * 
     * @param guildConfig The guild config to get the base name from feature option
     * @return Container with hangar status information
     */
    public static Container createExhangContainer(GuildConfig guildConfig){
        List<ContainerChildComponent> children = new ArrayList<>();
        
        boolean hangarAvailable = Boolean.parseBoolean(Bot.config.getVar(BotVar.VarType.SC_HANGAR_AVAILABLE).getValue().toString());
        
        ExhangSchedule schedule = ExhangSchedule.fromConfig();
        long OPEN_DURATION = schedule.openDuration();
        long CLOSE_DURATION = schedule.closeDuration();
        long CYCLE_DURATION = schedule.cycleDuration();
        long INITIAL_OPEN_TIME = schedule.initialOpenTimeMillis();
        long currentTime = Instant.now().toEpochMilli();
        long elapsedTimeSinceInitialOpen = (currentTime - INITIAL_OPEN_TIME);
        long timeInCurrentCycle = elapsedTimeSinceInitialOpen % CYCLE_DURATION;
        String syncFooter = ExhangSyncService.footerMarkdown();

        String status;
        if (timeInCurrentCycle < OPEN_DURATION) {
            status = "OPEN";
        } else {
            status = "CLOSED";
        }
        
        if(!hangarAvailable){
            children.add(TextDisplay.of("# Executive Hangar Status"));
            children.add(Separator.create(true, Separator.Spacing.SMALL));
            children.add(TextDisplay.of("The executive hangar status is not available. This could be because a new patch was just released or the hangar is broken."));
            children.add(TextDisplay.of("Progress: ⬛ ⬛ ⬛ ⬛ ⬛"));
            if(syncFooter != null){
                children.add(TextDisplay.of(syncFooter));
            }
            return Container.of(children);
        }

        long nextChangeTime;
        if (timeInCurrentCycle < OPEN_DURATION) {
            nextChangeTime = (currentTime + (OPEN_DURATION - timeInCurrentCycle));
        } else {
            long remainingCloseDuration = timeInCurrentCycle - OPEN_DURATION;
            nextChangeTime = (currentTime + (CLOSE_DURATION - remainingCloseDuration));
        }

        // Get progress emojis and next threshold time
        String progressEmojis = getProgressEmojis();
        // Add spaces between emojis for display - always exactly 5 emojis
        // Parse emojis properly (each emoji is a Unicode code point, not necessarily 2 chars)
        String[] emojiArray = new String[5];
        int emojiIndex = 0;
        int codePointIndex = 0;
        
        // Extract exactly 5 emojis from the string
        while (codePointIndex < progressEmojis.length() && emojiIndex < 5) {
            int codePoint = progressEmojis.codePointAt(codePointIndex);
            int charCount = Character.charCount(codePoint);
            emojiArray[emojiIndex] = progressEmojis.substring(codePointIndex, codePointIndex + charCount);
            emojiIndex++;
            codePointIndex += charCount;
        }
        
        // Ensure we have exactly 5 emojis - pad with empty squares if needed
        while (emojiIndex < 5) {
            emojiArray[emojiIndex] = "⬛";
            emojiIndex++;
        }
        
        // Build the spaced string with exactly 5 emojis
        StringBuilder progressEmojisWithSpaces = new StringBuilder();
        for (int i = 0; i < 5; i++) {
            if (i > 0) {
                progressEmojisWithSpaces.append(" ");
            }
            progressEmojisWithSpaces.append(emojiArray[i]);
        }
        long nextThresholdTime = getNextThresholdTime(timeInCurrentCycle);

        // Build container
        if(status.equals("OPEN")){
            children.add(TextDisplay.of("# Executive Hangar is OPEN"));
            children.add(Separator.create(true, Separator.Spacing.SMALL));
            children.add(TextDisplay.of("Progress: " + progressEmojisWithSpaces));
            children.add(TextDisplay.of("Indicator change in <t:" + (nextThresholdTime / 1000) + ":R>"));
            children.add(TextDisplay.of("The hangar will close <t:" + (nextChangeTime / 1000) + ":R>"));
        } else {
            children.add(TextDisplay.of("# Executive Hangar is CLOSED"));
            children.add(Separator.create(true, Separator.Spacing.SMALL));
            children.add(TextDisplay.of("Progress: " + progressEmojisWithSpaces));
            children.add(TextDisplay.of("Indicator change in <t:" + (nextThresholdTime / 1000) + ":R>"));
            children.add(TextDisplay.of("The hangar will open <t:" + (nextChangeTime / 1000) + ":R>"));
        }

        // Add upcoming events
        children.add(Separator.create(true, Separator.Spacing.LARGE));
        children.add(TextDisplay.of("## Upcoming Events"));
        
        String currentStatus = status;
        long eventTime = nextChangeTime;
        for(int i = 0; i < 11; i++){
            if(currentStatus.equals("OPEN")){
                // Close events don't have buttons, just use TextDisplay
                children.add(TextDisplay.of("🔴 Hangar closes <t:" + (eventTime / 1000) + ":f>"));
                eventTime = eventTime + CLOSE_DURATION;
                currentStatus = "CLOSED";
            } else {
                // Add remind button for open events - use Section with button as accessory
                Button remindButton = Button.primary("exhang_remind:" + (eventTime / 1000), "Remind");
                children.add(Section.of(remindButton, TextDisplay.of("✅ Hangar opens <t:" + (eventTime / 1000) + ":f>")));
                eventTime = eventTime + OPEN_DURATION;
                currentStatus = "OPEN";
            }
        }

        if(syncFooter != null){
            children.add(Separator.create(true, Separator.Spacing.SMALL));
            children.add(TextDisplay.of(syncFooter));
        }

        return Container.of(children);
    }

    /**
     * Gets the timestamp when the next threshold will be reached
     * @param timeInCurrentCycle Current time in the cycle (milliseconds)
     * @return Timestamp in milliseconds when the next threshold starts
     */
    private static long getNextThresholdTime(long timeInCurrentCycle){
        Threshold[] thresholds = new Threshold[]{
            new Threshold(0, 12*60*1000, new String[]{"green", "green", "green", "green", "green"}),
            new Threshold(12*60*1000, 24*60*1000, new String[]{"green", "green", "green", "green", "empty"}),
            new Threshold(24*60*1000, 36*60*1000, new String[]{"green", "green", "green", "empty", "empty"}),
            new Threshold(36*60*1000, 48*60*1000, new String[]{"green", "green", "empty", "empty", "empty"}),
            new Threshold(48*60*1000, 60*60*1000, new String[]{"green", "empty", "empty", "empty", "empty"}),
            new Threshold(60*60*1000, 65*60*1000, new String[]{"empty", "empty", "empty", "empty", "empty"}),
            new Threshold(65*60*1000, 89*60*1000, new String[]{"red", "red", "red", "red", "red"}),
            new Threshold(89*60*1000, 113*60*1000, new String[]{"green", "red", "red", "red", "red"}),
            new Threshold(113*60*1000, 137*60*1000, new String[]{"green", "green", "red", "red", "red"}),
            new Threshold(137*60*1000, 161*60*1000, new String[]{"green", "green", "green", "red", "red"}),
            new Threshold(161*60*1000, 185*60*1000, new String[]{"green", "green", "green", "green", "red"})
        };

        // Find current threshold and next threshold
        Threshold currentThreshold = null;
        Threshold nextThreshold = null;
        
        for(int i = 0; i < thresholds.length; i++){
            Threshold threshold = thresholds[i];
            if(timeInCurrentCycle >= threshold.min && timeInCurrentCycle < threshold.max){
                currentThreshold = threshold;
                // Next threshold is the next one in the array, or wrap around to first
                if(i < thresholds.length - 1){
                    nextThreshold = thresholds[i + 1];
                } else {
                    // We're in the last threshold, next is the first threshold of next cycle
                    nextThreshold = thresholds[0];
                }
                break;
            }
        }

        long currentTime = Instant.now().toEpochMilli();
        
        if(nextThreshold != null && currentThreshold != null){
            // Calculate time until next threshold
            // If next threshold is later in the current cycle, calculate directly
            if(nextThreshold.min > timeInCurrentCycle){
                long timeUntilNextThreshold = nextThreshold.min - timeInCurrentCycle;
                return currentTime + timeUntilNextThreshold;
            } else {
                // Next threshold is in the next cycle (wrapped around)
                // Time until end of current cycle + time to next threshold start
                long CYCLE_DURATION = ExhangSchedule.fromConfig().cycleDuration();
                long timeUntilCycleEnds = CYCLE_DURATION - timeInCurrentCycle;
                long timeUntilNextThreshold = timeUntilCycleEnds + nextThreshold.min;
                return currentTime + timeUntilNextThreshold;
            }
        }
        
        // Fallback: if we couldn't find a threshold, return current time
        return currentTime;
    }

    /**
     * Gets the progress emoji string based on current cycle time
     * Reuses generateChannelNameWithProgress() and extracts just the 5 progress emojis
     * @return String of 5 emoji squares (🟩, 🟥, or ⬛) - always exactly 5 emojis
     */
    private static String getProgressEmojis(){
        try {
            // Use the working channel name generation logic
            String channelName = generateChannelNameWithProgress();
            
            // Find the dash after the status emoji and extract everything after it
            // Format is: "✅-" or "❌-" followed by 5 emojis
            int dashIndex = channelName.indexOf('-');
            if(dashIndex >= 0 && dashIndex < channelName.length() - 1){
                String progressEmojis = channelName.substring(dashIndex + 1);
                // Ensure we have exactly 5 emojis by parsing with code points
                StringBuilder result = new StringBuilder();
                int codePointIndex = 0;
                int emojiCount = 0;
                
                // Extract exactly 5 emojis
                while(codePointIndex < progressEmojis.length() && emojiCount < 5){
                    int codePoint = progressEmojis.codePointAt(codePointIndex);
                    int charCount = Character.charCount(codePoint);
                    result.append(progressEmojis.substring(codePointIndex, codePointIndex + charCount));
                    emojiCount++;
                    codePointIndex += charCount;
                }
                
                // Pad with empty squares if we have fewer than 5
                while(emojiCount < 5){
                    result.append("⬛");
                    emojiCount++;
                }
                
                return result.toString();
            }
            
            // Fallback: return 5 empty squares if parsing fails
            return "⬛⬛⬛⬛⬛";
        } catch (Exception e) {
            // Fallback: return 5 empty squares if anything goes wrong
            return "⬛⬛⬛⬛⬛";
        }
    }

    /**
     * Checks if an error is a timeout-related exception that should be suppressed
     * @param error The error to check
     * @return true if the error is a timeout that should be suppressed
     */
    private static boolean isTimeoutError(Throwable error) {
        if (error == null) {
            return false;
        }
        
        // Check if it's a SocketTimeoutException directly
        if (error instanceof SocketTimeoutException) {
            return true;
        }
        
        // Check if it's an ErrorResponseException with a SocketTimeoutException cause
        if (error instanceof ErrorResponseException) {
            Throwable cause = error.getCause();
            if (cause instanceof SocketTimeoutException) {
                return true;
            }
        }
        
        // Recursively check the cause chain
        Throwable cause = error.getCause();
        if (cause != null && cause != error) {
            return isTimeoutError(cause);
        }
        
        return false;
    }

    /**
     * Attempts to find and delete any existing bot messages in the channel, then creates a new one
     */
    private static void cleanupAndCreateNewMessage(TextChannel textChannel, Container exhangContainer, 
                                                   GuildConfig guildConfig, String channelId, int retryCount) {
        // Fully asynchronous: this is reached from JDA callback threads, where blocking
        // (RestAction#complete / iterable history streams) is refused and risks deadlock.
        try {
            textChannel.getHistory().retrievePast(20).queue(
                history -> {
                    try {
                        for (Message msg : history) {
                            if (!msg.getAuthor().equals(Bot.jda.getSelfUser())) {
                                continue;
                            }
                            msg.delete().queue(
                                deleted -> {},
                                deleteError -> Log.debug("Failed to delete exhang message " + msg.getId() + " in channel " + channelId + " during cleanup: " + deleteError.getMessage())
                            );
                        }
                    } catch (Exception e) {
                        Log.warn("Error deleting old exhang messages for channel " + channelId + ": " + e.getMessage());
                    }
                    // Wait a short time for deletions, then create new message
                    long waitTime = DiscordApiLatencyMonitor.isLatencyHigh() ? 1000 : 500;
                    Bot.scheduler.schedule(
                        () -> sendNewExhangMessage(textChannel, exhangContainer, guildConfig, channelId, retryCount),
                        waitTime, TimeUnit.MILLISECONDS);
                },
                historyError -> {
                    Log.warn("Could not read history for channel " + channelId + ", creating exhang message directly: " + historyError.getMessage());
                    sendNewExhangMessage(textChannel, exhangContainer, guildConfig, channelId, retryCount);
                }
            );
        } catch (Exception e) {
            Log.warn("Error during cleanup for channel " + channelId + ", attempting direct create: " + e.getMessage());
            sendNewExhangMessage(textChannel, exhangContainer, guildConfig, channelId, retryCount);
        }
    }

    private static void sendNewExhangMessage(TextChannel textChannel, Container exhangContainer,
                                             GuildConfig guildConfig, String channelId, int retryCount) {
        long startTime = System.currentTimeMillis();
        textChannel.sendMessage("").useComponentsV2().setComponents(exhangContainer).queue(
            msg -> {
                // Record response time for latency monitoring
                DiscordApiLatencyMonitor.recordResponseTime(System.currentTimeMillis() - startTime);
                clearOperationInFlight(channelId);
                guildConfig.putStorageItem("exhang-channel-name", "message-id", msg.getId()).updateSelf();
            },
            sendError -> {
                clearOperationInFlight(channelId);
                // Retry on timeout errors, otherwise log and wait for next cycle
                retryOnTimeout(textChannel, exhangContainer, guildConfig, channelId, sendError, retryCount);
            }
        );
    }

    /**
     * Deletes bot messages and creates a new one (fallback when edit fails)
     */
    private static void deleteAndRecreateMessage(TextChannel textChannel, List<Message> botMessages, 
                                                 Container exhangContainer, GuildConfig guildConfig, 
                                                 String channelId, int retryCount) {
        Log.error("Failed to edit exhang message in channel " + channelId + " - deleting and recreating");
        for (Message msg : botMessages) {
            msg.delete().queue(
                deleted -> {},
                deleteError -> Log.error("Failed to delete exhang message " + msg.getId() + " in channel " + channelId, deleteError)
            );
        }
        // Create new message after a short delay to ensure deletions complete
        // Adjust delay based on current latency
        long delayMs = DiscordApiLatencyMonitor.isLatencyHigh() ? 1000 : 500;
        long startTime = System.currentTimeMillis();
                textChannel.sendMessage("").useComponentsV2().setComponents(exhangContainer).queueAfter(delayMs, TimeUnit.MILLISECONDS,
            msg -> {
                // Record response time for latency monitoring
                long responseTime = System.currentTimeMillis() - startTime;
                DiscordApiLatencyMonitor.recordResponseTime(responseTime);
                
                // Clear in-flight operation on success
                clearOperationInFlight(channelId);
                
                guildConfig.putStorageItem("exhang-channel-name", "message-id", msg.getId()).updateSelf();
            },
            sendError -> {
                // Clear in-flight on error
                clearOperationInFlight(channelId);
                
                // Retry on timeout errors, otherwise log and wait for next cycle
                retryOnTimeout(textChannel, exhangContainer, guildConfig, channelId, sendError, retryCount);
            }
        );
    }

    /**
     * Retries creating/updating the exhang message if the error was a timeout
     * @param textChannel The channel to retry in
     * @param exhangContainer The container to set
     * @param guildConfig The guild config
     * @param channelId The channel ID
     * @param error The error that occurred
     * @param retryCount Current retry count (starts at 0)
     */
    private static void retryOnTimeout(TextChannel textChannel, Container exhangContainer, 
                                      GuildConfig guildConfig, String channelId, Throwable error, int retryCount) {
        final int MAX_RETRIES = 3;
        
        // Record timeout for latency monitoring
        if (isTimeoutError(error)) {
            DiscordApiLatencyMonitor.recordTimeout();
        }
        
        if (isTimeoutError(error) && retryCount < MAX_RETRIES) {
            // Base delay with exponential backoff
            long baseDelayMs = 1000 + (retryCount * 500);
            // Adjust delay based on current Discord API latency conditions
            long adjustedDelayMs = DiscordApiLatencyMonitor.getRecommendedRetryDelay(baseDelayMs);
            // Add jitter (±20%) to prevent thundering herd problem when multiple channels retry simultaneously
            double jitterFactor = 0.8 + (Math.random() * 0.4); // Random between 0.8 and 1.2
            long delayMs = (long) (adjustedDelayMs * jitterFactor);
            
            // Log with latency context
            if (DiscordApiLatencyMonitor.isLatencyHigh()) {
                Log.debug("Timeout error updating exhang message in channel " + channelId + 
                    " (Discord API latency is HIGH - " + String.format("%.0f", DiscordApiLatencyMonitor.getAverageLatency()) + "ms avg), " +
                    "retrying in " + delayMs + "ms (attempt " + (retryCount + 1) + "/" + MAX_RETRIES + ")");
            } else if (DiscordApiLatencyMonitor.isLatencyElevated()) {
                Log.debug("Timeout error updating exhang message in channel " + channelId + 
                    " (Discord API latency is ELEVATED - " + String.format("%.0f", DiscordApiLatencyMonitor.getAverageLatency()) + "ms avg), " +
                    "retrying in " + delayMs + "ms (attempt " + (retryCount + 1) + "/" + MAX_RETRIES + ")");
            } else {
                Log.debug("Timeout error updating exhang message in channel " + channelId + ", retrying in " + delayMs + "ms (attempt " + (retryCount + 1) + "/" + MAX_RETRIES + ")");
            }
            
            // Schedule retry using Bot's scheduler
            Bot.scheduler.schedule(() -> {
                try {
                    // Recreate container in case it's stale, then retry
                    Container retryContainer = createExhangContainer(guildConfig);
                    findAndUpdateOrCreateExhangMessage(textChannel, retryContainer, guildConfig, channelId, retryCount + 1);
                } catch (Exception e) {
                    Log.error("Failed to recreate container during retry for channel " + channelId, e);
                    // If container creation fails, log and give up on retry
                    Log.error("Failed to create exhang container message in channel " + channelId + " - will retry next cycle", error);
                }
            }, delayMs, TimeUnit.MILLISECONDS);
        } else {
            // Not a timeout or max retries reached - log the error
            if (!isTimeoutError(error) || retryCount >= MAX_RETRIES) {
                Log.error("Failed to create exhang container message in channel " + channelId + " - will retry next cycle", error);
                
                // If we've hit max retries multiple times, open circuit breaker for this channel
                if (retryCount >= MAX_RETRIES) {
                    openCircuitBreaker(channelId);
                    Log.warn("Opening circuit breaker for channel " + channelId + " after " + MAX_RETRIES + " failed retry attempts");
                }
            }
        }
    }

    /**
     * Finds existing bot messages in the channel, edits the first one if found, deletes any additional ones,
     * or creates a new message if none exist.
     * 
     * @param textChannel The channel to search in
     * @param exhangContainer The container to set on the message
     * @param guildConfig The guild config to update with the message ID
     * @param channelId The channel ID for logging
     * @param retryCount Internal retry count (pass 0 for initial call)
     */
    private static void findAndUpdateOrCreateExhangMessage(TextChannel textChannel, Container exhangContainer, 
                                                           GuildConfig guildConfig, String channelId, int retryCount) {
        // Check circuit breaker - skip if channel is in circuit breaker state
        if (isChannelCircuitBreakerOpen(channelId)) {
            Log.debug("Skipping exhang message update for channel " + channelId + " - circuit breaker is open");
            return;
        }
        
        // Check if operation is already in flight - prevent concurrent operations
        if (isOperationInFlight(channelId)) {
            Log.debug("Skipping exhang message update for channel " + channelId + " - operation already in flight");
            return;
        }
        
        // Acquire lock for this channel (non-blocking with timeout to prevent deadlocks)
        ReentrantLock lock = getChannelLock(channelId);
        boolean lockAcquired = false;
        try {
            // Try to acquire lock with timeout (500ms) - if latency is high, wait longer
            long lockTimeout = DiscordApiLatencyMonitor.isLatencyHigh() ? 2000 : 500;
            lockAcquired = lock.tryLock(lockTimeout, TimeUnit.MILLISECONDS);
            
            if (!lockAcquired) {
                Log.debug("Could not acquire lock for channel " + channelId + " - operation already in progress");
                return;
            }
            
            // Mark operation as in flight
            markOperationInFlight(channelId);
            
            // Perform the operation
            findAndUpdateOrCreateExhangMessageLocked(textChannel, exhangContainer, guildConfig, channelId, retryCount);
            
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Log.debug("Lock acquisition interrupted for channel " + channelId);
            return;
        } finally {
            if (lockAcquired) {
                lock.unlock();
            }
        }
    }
    
    /**
     * Internal method that performs the actual message update/create operation (assumes lock is held)
     */
    private static void findAndUpdateOrCreateExhangMessageLocked(TextChannel textChannel, Container exhangContainer, 
                                                                 GuildConfig guildConfig, String channelId, int retryCount) {
        // Use async method to avoid blocking operations
        textChannel.getIterableHistory().takeAsync(50).thenAccept(messages -> {
            // Filter for messages from the bot
            List<Message> botMessages = messages.stream()
                .filter(message -> message.getAuthor().equals(Bot.jda.getSelfUser()))
                .toList();
            
            if (!botMessages.isEmpty()) {
                // Try to edit the first (most recent) bot message
                Message firstMessage = botMessages.get(0);
                long startTime = System.currentTimeMillis();
                firstMessage.editMessage("").useComponentsV2().setComponents(exhangContainer).queue(
                    success -> {
                        // Record response time for latency monitoring
                        long responseTime = System.currentTimeMillis() - startTime;
                        DiscordApiLatencyMonitor.recordResponseTime(responseTime);
                        
                        // Clear in-flight operation on success
                        clearOperationInFlight(channelId);
                        
                        // Successfully edited - update stored message ID
                        guildConfig.putStorageItem("exhang-channel-name", "message-id", firstMessage.getId()).updateSelf();
                        // Delete any additional bot messages
                        if (botMessages.size() > 1) {
                            for (int i = 1; i < botMessages.size(); i++) {
                                final Message duplicateMessage = botMessages.get(i);
                                duplicateMessage.delete().queue(
                                    deleted -> {},
                                    error -> Log.error("Failed to delete duplicate exhang message " + duplicateMessage.getId() + " in channel " + channelId, error)
                                );
                            }
                        }
                    },
                    error -> {
                        // If it's a timeout, retry the edit operation first
                        if (isTimeoutError(error) && retryCount < 3) {
                            long delayMs = 1000 + (retryCount * 500);
                            Log.debug("Timeout error editing exhang message " + firstMessage.getId() + " in channel " + channelId + ", retrying in " + delayMs + "ms (attempt " + (retryCount + 1) + "/3)");
                            Bot.scheduler.schedule(() -> {
                                try {
                                    Container retryContainer = createExhangContainer(guildConfig);
                                    findAndUpdateOrCreateExhangMessage(textChannel, retryContainer, guildConfig, channelId, retryCount + 1);
                                } catch (Exception e) {
                                    Log.error("Failed to recreate container during edit retry for channel " + channelId, e);
                                    // Fall through to delete/recreate if container creation fails
                                    deleteAndRecreateMessage(textChannel, botMessages, exhangContainer, guildConfig, channelId, retryCount);
                                }
                            }, delayMs, TimeUnit.MILLISECONDS);
                        } else {
                            // Not a timeout or max retries - delete and recreate
                            deleteAndRecreateMessage(textChannel, botMessages, exhangContainer, guildConfig, channelId, retryCount);
                        }
                    }
                );
            } else {
                // No bot messages found, create a new one
                long startTime = System.currentTimeMillis();
                textChannel.sendMessage("").useComponentsV2().setComponents(exhangContainer).queue(
                    msg -> {
                        // Record response time for latency monitoring
                        long responseTime = System.currentTimeMillis() - startTime;
                        DiscordApiLatencyMonitor.recordResponseTime(responseTime);
                        
                        // Clear in-flight operation on success
                        clearOperationInFlight(channelId);
                        
                        guildConfig.putStorageItem("exhang-channel-name", "message-id", msg.getId()).updateSelf();
                    },
                    error -> {
                        // Clear in-flight on error, will be retried if needed
                        clearOperationInFlight(channelId);
                        
                        // Retry on timeout errors, otherwise log and wait for next cycle
                        retryOnTimeout(textChannel, exhangContainer, guildConfig, channelId, error, retryCount);
                    }
                );
            }
        }).exceptionally(error -> {
            // History fetch failed - try to use stored message-id first, then cleanup and create new if needed
            Log.error("Error finding/updating exhang messages in channel " + channelId + " - attempting recovery", error);
            
            try {
                // First, try to use the stored message-id if we have one
                Map<String, Object> exhangStorage = guildConfig.getStorage("exhang-channel-name");
                if (exhangStorage != null && exhangStorage.containsKey("message-id")) {
                    String storedMessageId = exhangStorage.get("message-id").toString();
                    Guild guild = textChannel.getGuild();
                    Optional<Message> storedMessageOpt = MessageUtil.tryGetMessage(guild, storedMessageId, channelId);
                    
                    if (storedMessageOpt.isPresent()) {
                        // Found the stored message - edit it
                        Message storedMessage = storedMessageOpt.get();
                        long startTime = System.currentTimeMillis();
                        storedMessage.editMessage("").useComponentsV2().setComponents(exhangContainer).queue(
                            success -> {
                                // Record response time for latency monitoring
                                long responseTime = System.currentTimeMillis() - startTime;
                                DiscordApiLatencyMonitor.recordResponseTime(responseTime);
                                
                                // Clear in-flight operation on success
                                clearOperationInFlight(channelId);
                            },
                            editError -> {
                                // Clear in-flight on error
                                clearOperationInFlight(channelId);
                                
                                // Edit failed - need to find and delete duplicates, then create new
                                cleanupAndCreateNewMessage(textChannel, exhangContainer, guildConfig, channelId, retryCount);
                            }
                        );
                        return null;
                    }
                }
                
                // No stored message or it's gone - try to find and delete any bot messages synchronously
                // before creating a new one
                cleanupAndCreateNewMessage(textChannel, exhangContainer, guildConfig, channelId, retryCount);
                
            } catch (Exception recoveryError) {
                // Recovery attempt failed - log and try to create new message anyway
                Log.error("Error during recovery attempt for channel " + channelId + ": " + recoveryError.getMessage(), recoveryError);
                cleanupAndCreateNewMessage(textChannel, exhangContainer, guildConfig, channelId, retryCount);
            }
            
            return null;
        });
    }

    /**
     * Helper class for threshold definitions
     */
    private static class Threshold {
        final long min;
        final long max;
        final String[] colors;

        Threshold(long min, long max, String[] colors){
            this.min = min;
            this.max = max;
            this.colors = colors;
        }
    }
}
