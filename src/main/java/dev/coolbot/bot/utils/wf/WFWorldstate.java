package dev.coolbot.bot.utils.wf;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.*;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.*;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.exceptions.RateLimitedException;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class WFWorldstate implements Runnable{
    private static final int TASK_TIMEOUT_SECONDS = 300; // 5 minute timeout for entire task
    private static final int WORLDSTATE_API_TIMEOUT_SECONDS = 15; // 15 second timeout per API call
    
    /**
     * Retrieves the runnable that fetches the worldstate from the Warframe API and updates relevant messages in each guild.
     *
     * @return The runnable.
     */
    @Override
    public void run() {
        // Use CompletableFuture with timeout protection via shared scheduler
        CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
            try {
                runInternal();
            } catch (Exception e) {
                Log.format(LogLevel.ERROR, "Unhandled exception in WFWorldstate.runInternal()");
                Log.logStackTrace(e);
                throw new RuntimeException(e);
            }
        }, Bot.scheduler)
        .orTimeout(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .exceptionally(throwable -> {
            if (throwable instanceof TimeoutException) {
                Log.format(LogLevel.ERROR, "WFWorldstate task timed out after %d seconds", TASK_TIMEOUT_SECONDS);
            } else {
                Throwable cause = throwable.getCause();
                if (cause != null) {
                    Log.format(LogLevel.ERROR, "WFWorldstate task execution failed");
                    Log.logStackTrace(cause);
                } else {
                    Log.format(LogLevel.ERROR, "WFWorldstate task failed: %s", throwable.getMessage());
                    Log.logStackTrace(throwable);
                }
            }
            return null;
        });
        
        // Wait for completion - CompletableFuture handles timeout internally
        future.join();
    }
    
    private void runInternal() {
        Set<GenericCycle> cycles = new HashSet<GenericCycle>();
        Upgrade[] upgrades = null;
        VoidTrader voidTrader = null;
        ConstructionProgress progress = null;
        
        // Fetch worldstate data with timeout protection
        ExecutorService apiExecutor = Executors.newSingleThreadExecutor();
        
        try {
            Future<CetusCycle> cetusFuture = apiExecutor.submit(() -> {
                String json = WarframeUtil.doRequest("https://api.warframestat.us/pc/cetusCycle?lang=en");
                Log.format(LogLevel.DEBUG, "Fetched CetusCycle JSON: %s", json);
                return GsonUtils.fromJson(json, CetusCycle.class);
            });
            try {
                CetusCycle cetus = cetusFuture.get(WORLDSTATE_API_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                if (cetus != null) {
                    cycles.add(cetus);
                    Log.format(LogLevel.DEBUG, "Successfully fetched CetusCycle: id=%s, state=%s", 
                            cetus.getId(), cetus.getState());
                } else {
                    Log.format(LogLevel.WARN, "CetusCycle fetch returned null");
                }
            } catch (TimeoutException | ExecutionException e) {
                // Suppress network errors - they're expected and non-critical
                Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
                if (!(cause instanceof java.net.UnknownHostException || 
                      cause instanceof java.net.ConnectException ||
                      cause instanceof java.net.SocketTimeoutException)) {
                    Log.format(LogLevel.ERROR, "Failed to fetch cetus cycle data");
                    Log.logStackTrace(cause);
                }
            }
        } catch (Exception e) {
            Log.format(LogLevel.ERROR, "Exception fetching CetusCycle");
            Log.logStackTrace(e);
        }
        
        try {
            Future<CambionCycle> cambionFuture = apiExecutor.submit(() -> 
                GsonUtils.fromJson(WarframeUtil.doRequest("https://api.warframestat.us/pc/cambionCycle?lang=en"), CambionCycle.class));
            try {
                cycles.add(cambionFuture.get(WORLDSTATE_API_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            } catch (TimeoutException | ExecutionException e) {
                // Suppress network errors - they're expected and non-critical
                Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
                if (!(cause instanceof java.net.UnknownHostException || 
                      cause instanceof java.net.ConnectException ||
                      cause instanceof java.net.SocketTimeoutException)) {
                    Log.format(LogLevel.ERROR, "Failed to fetch cambion cycle data");
                    Log.logStackTrace(cause);
                }
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
        
        try {
            Future<VallisCycle> vallisFuture = apiExecutor.submit(() -> {
                String json = WarframeUtil.doRequest("https://api.warframestat.us/pc/vallisCycle?lang=en");
                Log.format(LogLevel.DEBUG, "Fetched VallisCycle JSON: %s", json);
                return GsonUtils.fromJson(json, VallisCycle.class);
            });
            try {
                VallisCycle vallis = vallisFuture.get(WORLDSTATE_API_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                if (vallis != null) {
                    cycles.add(vallis);
                    Log.format(LogLevel.DEBUG, "Successfully fetched VallisCycle: id=%s", vallis.getId());
                } else {
                    Log.format(LogLevel.WARN, "VallisCycle fetch returned null");
                }
            } catch (TimeoutException | ExecutionException e) {
                // Suppress network errors - they're expected and non-critical
                Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
                if (!(cause instanceof java.net.UnknownHostException || 
                      cause instanceof java.net.ConnectException ||
                      cause instanceof java.net.SocketTimeoutException)) {
                    Log.format(LogLevel.ERROR, "Failed to fetch vallis cycle data");
                    Log.logStackTrace(cause);
                }
            }
        } catch (Exception e) {
            Log.format(LogLevel.ERROR, "Exception fetching VallisCycle");
            Log.logStackTrace(e);
        }
        
        try {
            Future<EarthCycle> earthFuture = apiExecutor.submit(() -> 
                GsonUtils.fromJson(WarframeUtil.doRequest("https://api.warframestat.us/pc/earthCycle?lang=en"), EarthCycle.class));
            try {
                cycles.add(earthFuture.get(WORLDSTATE_API_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            } catch (TimeoutException | ExecutionException e) {
                // Suppress network errors - they're expected and non-critical
                Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
                if (!(cause instanceof java.net.UnknownHostException || 
                      cause instanceof java.net.ConnectException ||
                      cause instanceof java.net.SocketTimeoutException)) {
                    Log.format(LogLevel.ERROR, "Failed to fetch earth cycle data");
                    Log.logStackTrace(cause);
                }
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
        
        try {
            Future<Upgrade[]> upgradesFuture = apiExecutor.submit(() -> 
                GsonUtils.fromJson(WarframeUtil.doRequest("https://api.warframestat.us/pc/globalUpgrades?lang=en"), Upgrade[].class));
            try {
                upgrades = upgradesFuture.get(WORLDSTATE_API_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (TimeoutException | ExecutionException e) {
                // Suppress network errors - they're expected and non-critical
                Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
                if (!(cause instanceof java.net.UnknownHostException || 
                      cause instanceof java.net.ConnectException ||
                      cause instanceof java.net.SocketTimeoutException)) {
                    Log.format(LogLevel.ERROR, "Failed to fetch upgrades data");
                    Log.logStackTrace(cause);
                }
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
        
        try {
            Future<VoidTrader> voidTraderFuture = apiExecutor.submit(() -> 
                GsonUtils.fromJson(WarframeUtil.doRequest("https://api.warframestat.us/pc/voidTrader?lang=en"), VoidTrader.class));
            try {
                voidTrader = voidTraderFuture.get(WORLDSTATE_API_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (TimeoutException | ExecutionException e) {
                // Suppress network errors - they're expected and non-critical
                Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
                if (!(cause instanceof java.net.UnknownHostException || 
                      cause instanceof java.net.ConnectException ||
                      cause instanceof java.net.SocketTimeoutException)) {
                    Log.format(LogLevel.ERROR, "Failed to fetch void trader data");
                    Log.logStackTrace(cause);
                }
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
        
        try {
            Future<ConstructionProgress> progressFuture = apiExecutor.submit(() -> 
                GsonUtils.fromJson(WarframeUtil.doRequest("https://api.warframestat.us/pc/constructionProgress?lang=en"), ConstructionProgress.class));
            try {
                progress = progressFuture.get(WORLDSTATE_API_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (TimeoutException | ExecutionException e) {
                // Suppress network errors - they're expected and non-critical
                Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
                if (!(cause instanceof java.net.UnknownHostException || 
                      cause instanceof java.net.ConnectException ||
                      cause instanceof java.net.SocketTimeoutException)) {
                    Log.format(LogLevel.ERROR, "Failed to fetch construction progress data");
                    Log.logStackTrace(cause);
                }
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
        } finally {
            apiExecutor.shutdownNow();
        }

        List<User> users = Bot.jda.getUsers();
        List<Guild> guilds = Bot.jda.getGuilds();

        for (Guild guild : guilds) {
            try {
                String guildId = guild.getId();
                GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
                if (!guildConfig.getFeature(GuildFeatureType.WARFRAME).isEnabled()) {
                    continue;
                }
                String guildName = guild.getName();
                TextChannel worldstate = null;
                try {
                    worldstate = WarframeUtil.getOrCreateChannel(guild, "worldstate");
                } catch (RateLimitedException e) {
                    Log.format(LogLevel.ERROR, "Encountered rate limit while getting worldstate channel in %s (%s)",
                            guildName, guildId);
                    Log.logStackTrace(e);
                    continue;
                }

                if (upgrades != null) {
                    Message upgradeMessage = null;
                    try {
                        upgradeMessage = WarframeUtil.getOrCreateMessage(guild, worldstate, "upgrade-message");
                    } catch (Exception e) {
                        Log.format(LogLevel.ERROR, "Encountered rate limit while getting message in %s (%s), %s (%s)",
                                worldstate.getName(), worldstate.getId(), guildName, guildId);
                        Log.logStackTrace(e);
                        continue;
                    }
                    EmbedBuilder builder = EmbedUtils.getBuilder();
                    builder.setTitle("Global Upgrades");
                    StringBuilder description = new StringBuilder();
                    for (Upgrade upgrade : upgrades) {
                        description.append(upgrade.getName()).append("\n> Started at: ")
                                .append(WarframeUtil.zonedToTimestamp(upgrade.getStartZoned())).append("\n> Ends at: ")
                                .append(WarframeUtil.zonedToTimestamp(upgrade.getExpiryZoned())).append("\n");

                    }
                    if (description.toString().equals("")) {
                        description.append("No active upgrades");
                    }
                    builder.setDescription(description);
                    String existingDescription = upgradeMessage.getEmbeds().getFirst().getDescription();
                    if (existingDescription == null) {
                        MessageUtil.tryUpdateMessage(upgradeMessage, builder.build());
                    } else if (!existingDescription.contentEquals(description)) {
                        MessageUtil.tryUpdateMessage(upgradeMessage, builder.build());
                    }
                }


                if (voidTrader != null) {
                    Message message = null;
                    try {
                        message = WarframeUtil.getOrCreateMessage(guild, worldstate, "baro-message");
                    } catch (Exception e) {
                        Log.format(LogLevel.ERROR, "Encountered rate limit while getting message in %s (%s), %s (%s)",
                                worldstate.getName(), worldstate.getId(), guildName, guildId);
                        Log.logStackTrace(e);
                        continue;
                    }
                    MessageEmbed traderEmbed = voidTrader.asEmbed();
                    boolean shouldUpdate = false;
                    
                    if (message.getEmbeds().isEmpty()) {
                        shouldUpdate = true;
                    } else {
                        MessageEmbed existingEmbed = message.getEmbeds().getFirst();
                        // Always update Baro to refresh relative timestamps, but check if content actually changed
                        String existingDesc = existingEmbed.getDescription();
                        String newDesc = traderEmbed.getDescription();
                        // Compare footer to see if it's a different Baro visit, or descriptions are different
                        String existingFooter = existingEmbed.getFooter() != null ? existingEmbed.getFooter().getText() : null;
                        String newFooter = traderEmbed.getFooter() != null ? traderEmbed.getFooter().getText() : null;
                        if (existingDesc == null || newDesc == null || !existingDesc.equals(newDesc) || 
                            existingFooter == null || !existingFooter.equals(newFooter)) {
                            shouldUpdate = true;
                        }
                    }
                    
                    if (shouldUpdate) {
                        MessageUtil.tryUpdateMessage(message, traderEmbed, 15, TimeUnit.SECONDS);
                    }
                }
                if (progress != null) {
                    Message message = null;
                    try {
                        message = WarframeUtil.getOrCreateMessage(guild, worldstate, "progress-message");
                    } catch (Exception e) {
                        Log.format(LogLevel.ERROR, "Encountered rate limit while getting message in %s (%s), %s (%s)",
                                worldstate.getName(), worldstate.getId(), guildName, guildId);
                        Log.logStackTrace(e);
                        continue;
                    }
                    boolean shouldUpdate = false;
                    MessageEmbed progressEmbed = progress.asEmbed();
                    
                    if (message.getEmbeds().isEmpty()) {
                        shouldUpdate = true;
                    } else {
                        MessageEmbed existingEmbed = message.getEmbeds().get(0);
                        String existingFooter = existingEmbed.getFooter() != null ? existingEmbed.getFooter().getText() : null;
                        String progressId = progress.getId() != null ? progress.getId() : "";
                        if (existingFooter == null || !existingFooter.equals(progressId)) {
                            shouldUpdate = true;
                        }
                    }
                    
                    if (shouldUpdate) {
                        MessageUtil.tryUpdateMessage(message, progressEmbed, 30, TimeUnit.SECONDS);
                    }
                }
                int count = 0;
                for (GenericCycle cycle : cycles) {
                    Message message = null;
                    try {
                        message = WarframeUtil.getOrCreateMessage(guild, worldstate, cycle.getMessageName());
                    } catch (Exception e) {
                        Log.format(LogLevel.ERROR, "Encountered rate limit while getting message in %s (%s), %s (%s)",
                                worldstate.getName(), worldstate.getId(), guildName, guildId);
                        Log.logStackTrace(e);
                        continue;
                    }
                    boolean shouldUpdate = false;
                    MessageEmbed cycleEmbed = null;
                    
                    try {
                        cycleEmbed = cycle.asEmbed();
                    } catch (Exception e) {
                        Log.format(LogLevel.ERROR, "Failed to create embed for cycle %s in guild %s (%s)", 
                                cycle.getMessageName(), guildName, guildId);
                        Log.logStackTrace(e);
                        continue;
                    }
                    
                    if (message.getEmbeds().isEmpty()) {
                        shouldUpdate = true;
                        Log.format(LogLevel.DEBUG, "Updating cycle %s in %s (%s) - no existing embed", 
                                cycle.getMessageName(), guildName, guildId);
                    } else {
                        MessageEmbed existingEmbed = message.getEmbeds().get(0);
                        // Compare both footer ID and description
                        // Footer ID changes when a new cycle starts, description changes when state flips
                        String existingFooter = existingEmbed.getFooter() != null ? existingEmbed.getFooter().getText() : null;
                        String cycleId = cycle.getId() != null ? cycle.getId() : "";
                        String existingDesc = existingEmbed.getDescription();
                        String newDesc = cycleEmbed.getDescription();
                        
                        // Always update if ID changed (new cycle) or description changed (state flip or timestamp update)
                        if (existingFooter == null || !existingFooter.equals(cycleId)) {
                            shouldUpdate = true;
                            Log.format(LogLevel.DEBUG, "Updating cycle %s in %s (%s) - ID changed: %s -> %s", 
                                    cycle.getMessageName(), guildName, guildId, existingFooter, cycleId);
                        } else if (existingDesc == null || newDesc == null || !existingDesc.equals(newDesc)) {
                            shouldUpdate = true;
                            Log.format(LogLevel.DEBUG, "Updating cycle %s in %s (%s) - description changed", 
                                    cycle.getMessageName(), guildName, guildId);
                        }
                    }
                    
                    if (shouldUpdate) {
                        MessageUtil.tryUpdateMessage(message, cycleEmbed, count, TimeUnit.MINUTES);
                        Log.format(LogLevel.DEBUG, "Updated cycle %s message in %s (%s)", 
                                cycle.getMessageName(), guildName, guildId);
                    }
                    count++;
                }
            } catch (Exception e) {
                Log.logStackTrace(e);
            }
        }
        for (User user : users) {
            if (voidTrader != null) {
                try {
                    UserConfig userConfig = UsersUtils.findUserByID(user.getId());
                    UserStorage storage = userConfig.getStorage();
                    if (!userConfig.isSwitch("voidtrader")) {
                        continue;
                    }
                    MessageEmbed traderEmbed = voidTrader.asEmbed();
                    if (storage.wasNotified(traderEmbed.getDescription())) {
                        continue;
                    }
                    VoidTrader finalVoidTrader = voidTrader;
                    user.openPrivateChannel().queue(channel -> channel.sendMessageEmbeds(finalVoidTrader.asEmbed()).queue());
                    storage.addWfNotified(traderEmbed.getDescription()).updateSelf();
                } catch (Exception e) {
                    Log.format(LogLevel.ERROR, "Failure doing baro notification for %s (%s)", user.getName(), user.getId());
                    Log.logStackTrace(e);
                }
            }
        }
    }
}