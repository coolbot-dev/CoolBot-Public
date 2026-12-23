package dev.coolbot.bot.utils.wf;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.Arbitration;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.ArchonHunt;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.GenericMission;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.Sortie;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import dev.coolbot.bot.utils.MessageUtil;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.exceptions.RateLimitedException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class WFMissions implements Runnable{
    private static final int TASK_TIMEOUT_SECONDS = 180; // 3 minute timeout for entire task
    private static final int MISSION_API_TIMEOUT_SECONDS = 15; // 15 second timeout per API call
    
    @Override
    public void run() {
        // Use CompletableFuture with timeout protection via shared scheduler
        CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
            try {
                runInternal();
            } catch (Exception e) {
                Log.format(LogLevel.ERROR, "Unhandled exception in WFMissions.runInternal()");
                Log.logStackTrace(e);
                throw new RuntimeException(e);
            }
        }, Bot.scheduler)
        .orTimeout(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .exceptionally(throwable -> {
            if (throwable instanceof TimeoutException) {
                Log.format(LogLevel.ERROR, "WFMissions task timed out after %d seconds", TASK_TIMEOUT_SECONDS);
            } else {
                Throwable cause = throwable.getCause();
                if (cause != null) {
                    Log.format(LogLevel.ERROR, "WFMissions task execution failed");
                    Log.logStackTrace(cause);
                } else {
                    Log.format(LogLevel.ERROR, "WFMissions task failed: %s", throwable.getMessage());
                    Log.logStackTrace(throwable);
                }
            }
            return null;
        });
        
        // Wait for completion - CompletableFuture handles timeout internally
        future.join();
    }
    
    private void runInternal() {
        List<GenericMission> missions = new ArrayList<GenericMission>();

        // Fetch missions with timeout protection
        ExecutorService apiExecutor = Executors.newSingleThreadExecutor();
        
        try {
            Future<Sortie> sortieFuture = apiExecutor.submit(() -> 
                GsonUtils.fromJson(WarframeUtil.doRequest("https://api.warframestat.us/pc/sortie/?language=en"), Sortie.class));
            try {
                missions.add(sortieFuture.get(MISSION_API_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            } catch (TimeoutException | ExecutionException e) {
                // Suppress network errors - they're expected and non-critical
                Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
                if (!(cause instanceof java.net.UnknownHostException || 
                      cause instanceof java.net.ConnectException ||
                      cause instanceof java.net.SocketTimeoutException)) {
                    Log.format(LogLevel.ERROR, "Failed to fetch sortie data");
                    Log.logStackTrace(cause);
                }
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
        
        try {
            Future<Arbitration> arbitrationFuture = apiExecutor.submit(() -> 
                GsonUtils.fromJson(WarframeUtil.doRequest("https://api.warframestat.us/pc/arbitration/?language=en"), Arbitration.class));
            try {
                missions.add(arbitrationFuture.get(MISSION_API_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            } catch (TimeoutException | ExecutionException e) {
                // Suppress network errors - they're expected and non-critical
                Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
                if (!(cause instanceof java.net.UnknownHostException || 
                      cause instanceof java.net.ConnectException ||
                      cause instanceof java.net.SocketTimeoutException)) {
                    Log.format(LogLevel.ERROR, "Failed to fetch arbitration data");
                    Log.logStackTrace(cause);
                }
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
        
        try {
            Future<ArchonHunt> archonFuture = apiExecutor.submit(() -> 
                GsonUtils.fromJson(WarframeUtil.doRequest("https://api.warframestat.us/pc/archonHunt/?language=en"), ArchonHunt.class));
            try {
                missions.add(archonFuture.get(MISSION_API_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            } catch (TimeoutException | ExecutionException e) {
                // Suppress network errors - they're expected and non-critical
                Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
                if (!(cause instanceof java.net.UnknownHostException || 
                      cause instanceof java.net.ConnectException ||
                      cause instanceof java.net.SocketTimeoutException)) {
                    Log.format(LogLevel.ERROR, "Failed to fetch archon hunt data");
                    Log.logStackTrace(cause);
                }
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
        } finally {
            apiExecutor.shutdownNow();
        }
        for (Guild guild : Bot.jda.getGuilds()) {
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
            if (!guildConfig.getFeature(GuildFeatureType.WARFRAME).isEnabled()) {
                continue;
            }
            TextChannel missionChannel = null;
            try {
                missionChannel = WarframeUtil.getOrCreateChannel(guild, "mission");
            } catch (RateLimitedException e) {
                Log.format(LogLevel.ERROR, "Encountered rate limit while getting mission channel in %s (%s)", guild.getName(), guild.getId());
                Log.logStackTrace(e);
                continue;
            }
            for (GenericMission mission : missions) {
                Message message = null;

                try {
                    message = WarframeUtil.getOrCreateMessage(guild, missionChannel, mission.getName());
                } catch (Exception e) {
                    Log.format(LogLevel.ERROR, "Encountered rate limit while getting message in %s (%s), %s (%s)",
                            missionChannel.getName(), missionChannel.getId(), guild.getName(), guild.getId());
                    Log.logStackTrace(e);
                    continue;
                }

                boolean shouldUpdate = false;
                MessageEmbed missionEmbed = null;
                
                try {
                    missionEmbed = mission.asEmbed();
                } catch (Exception e) {
                    Log.format(LogLevel.ERROR, "Failed to create embed for mission %s in guild %s (%s)", 
                            mission.getName(), guild.getName(), guild.getId());
                    Log.logStackTrace(e);
                    continue;
                }
                
                if (message.getEmbeds().isEmpty()) {
                    shouldUpdate = true;
                    Log.format(LogLevel.DEBUG, "Updating mission %s in %s (%s) - no existing embed", 
                            mission.getName(), guild.getName(), guild.getId());
                } else {
                    MessageEmbed existingEmbed = message.getEmbeds().get(0);
                    // Compare both footer ID and description, since descriptions contain timestamps
                    String existingFooter = existingEmbed.getFooter() != null ? existingEmbed.getFooter().getText() : null;
                    String missionId = mission.getId() != null ? mission.getId() : "";
                    String existingDesc = existingEmbed.getDescription();
                    String newDesc = missionEmbed.getDescription();
                    
                    // Update if ID changed (new mission) or description changed (timestamp refresh)
                    if (existingFooter == null || !existingFooter.equals(missionId)) {
                        shouldUpdate = true;
                        Log.format(LogLevel.DEBUG, "Updating mission %s in %s (%s) - ID changed: %s -> %s", 
                                mission.getName(), guild.getName(), guild.getId(), existingFooter, missionId);
                    } else if (existingDesc == null || newDesc == null || !existingDesc.equals(newDesc)) {
                        shouldUpdate = true;
                        Log.format(LogLevel.DEBUG, "Updating mission %s in %s (%s) - description changed", 
                                mission.getName(), guild.getName(), guild.getId());
                    }
                }
                
                if (shouldUpdate) {
                    MessageUtil.tryUpdateMessage(message, missionEmbed);
                    Log.format(LogLevel.DEBUG, "Updated mission %s message in %s (%s)", 
                            mission.getName(), guild.getName(), guild.getId());
                }
            }
        }
    }
}