package dev.coolbot.bot.utils.wf;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.Alert;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.exceptions.RateLimitedException;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class WFFeed implements Runnable{
    private static final int TASK_TIMEOUT_SECONDS = 120; // 2 minute timeout for entire task
    private static final int ALERT_API_TIMEOUT_SECONDS = 20; // 20 second timeout for API call
    
    @Override
    public void run() {
        // Use CompletableFuture with timeout protection via shared scheduler
        CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
            try {
                runInternal();
            } catch (Exception e) {
                Log.format(LogLevel.ERROR, "Unhandled exception in WFFeed.runInternal()");
                Log.logStackTrace(e);
                throw new RuntimeException(e);
            }
        }, Bot.scheduler)
        .orTimeout(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .exceptionally(throwable -> {
            if (throwable instanceof TimeoutException) {
                Log.format(LogLevel.ERROR, "WFFeed task timed out after %d seconds", TASK_TIMEOUT_SECONDS);
            } else {
                Throwable cause = throwable.getCause();
                if (cause != null) {
                    Log.format(LogLevel.ERROR, "WFFeed task execution failed");
                    Log.logStackTrace(cause);
                } else {
                    Log.format(LogLevel.ERROR, "WFFeed task failed: %s", throwable.getMessage());
                    Log.logStackTrace(throwable);
                }
            }
            return null;
        });
        
        // Wait for completion - CompletableFuture handles timeout internally
        future.join();
    }
    
    private void runInternal() {
        Alert[] alerts = null;
        
        // Fetch alerts with timeout protection
        try {
            ExecutorService apiExecutor = Executors.newSingleThreadExecutor();
            Future<Alert[]> alertsFuture = apiExecutor.submit(() -> WarframeAPI.getAlerts());
            
            try {
                alerts = alertsFuture.get(ALERT_API_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                Log.format(LogLevel.ERROR, "Warframe alerts API call timed out after %d seconds", ALERT_API_TIMEOUT_SECONDS);
                alertsFuture.cancel(true);
                return;
            } catch (ExecutionException e) {
                Log.format(LogLevel.ERROR, "Warframe alerts API call failed");
                Log.logStackTrace(e.getCause());
                return;
            } finally {
                apiExecutor.shutdownNow();
            }
        } catch (Exception e) {
            Log.format(LogLevel.ERROR, "Critical error fetching Warframe alerts");
            Log.logStackTrace(e);
            return;
        }
        
        if (alerts == null) {
            return;
        }
        
        for (Guild guild : Bot.jda.getGuilds()) {
            try {
                String guildId = guild.getId();
                GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
                if (guildConfig == null) {
                    Log.format(LogLevel.WARN, "Guild config is null for guild %s, skipping", guildId);
                    continue;
                }
                
                if (!guildConfig.getFeature(GuildFeatureType.WARFRAME).isEnabled()) {
                    continue;
                }
                
                String guildName = guild.getName();
                
                TextChannel alertChannel = null;
                try {
                    alertChannel = WarframeUtil.getOrCreateChannel(guild, "feed");
                } catch (RateLimitedException e) {
                    Log.format(LogLevel.ERROR, "Encountered rate limit while getting alert channel in %s (%s)", guildName, guildId);
                    Log.logStackTrace(e);
                    continue;
                } catch (Exception e) {
                    Log.format(LogLevel.ERROR, "Unexpected error getting alert channel in %s (%s)", guildName, guildId);
                    Log.logStackTrace(e);
                    continue;
                }

                if (alertChannel == null) {
                    continue;
                }

                int alertsSent = 0;
                int alertsSkipped = 0;
                int alertsFailed = 0;
                
                for (Alert alert : alerts) {
                    try {
                        if (alert == null || alert.getId() == null) {
                            continue;
                        }
                        
                        // Skip if alert has already expired
                        if (alert.isExpired()) {
                            Log.format(LogLevel.DEBUG, "Skipping expired alert %s in %s (%s)", 
                                    alert.getId(), guildName, guildId);
                            alertsSkipped++;
                            continue;
                        }
                        
                        if (WarframeUtil.hasBeenAlerted(guildConfig, alert.getId())) {
                            alertsSkipped++;
                            continue;
                        }
                        
                        // Send message and mark as alerted only on success
                        alertChannel.sendMessageEmbeds(alert.asEmbed()).queue(
                            success -> {
                                try {
                                    WarframeUtil.addAlerted(guildConfig, alert.getId()).updateSelf();
                                } catch (Exception e) {
                                    Log.format(LogLevel.ERROR, "Failed to mark alert as alerted in %s (%s) for alert %s", 
                                            guildName, guildId, alert.getId());
                                    Log.logStackTrace(e);
                                }
                            },
                            failure -> {
                                Log.format(LogLevel.ERROR, "Failed to send alert message in %s (%s) for alert %s", 
                                        guildName, guildId, alert.getId());
                                Log.logStackTrace(failure);
                            }
                        );
                        alertsSent++;
                        
                        // Small delay to avoid rate limits
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        Log.format(LogLevel.WARN, "WFFeed interrupted while processing alerts for %s (%s)", guildName, guildId);
                        break;
                    } catch (Exception e) {
                        alertsFailed++;
                        Log.format(LogLevel.ERROR, "Error processing alert in %s (%s)", guildName, guildId);
                        Log.logStackTrace(e);
                    }
                }
            } catch (Exception e) {
                Log.format(LogLevel.ERROR, "Error processing alerts for guild %s", guild.getId());
                Log.logStackTrace(e);
            }
        }
    }
}

