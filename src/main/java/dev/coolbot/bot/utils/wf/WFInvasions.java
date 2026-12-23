package dev.coolbot.bot.utils.wf;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.Invasion;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import dev.coolbot.bot.utils.MessageUtil;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.exceptions.RateLimitedException;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class WFInvasions implements Runnable{
    private static final int TASK_TIMEOUT_SECONDS = 300; // 5 minute timeout for entire task
    private static final int INVASION_API_TIMEOUT_SECONDS = 20; // 20 second timeout for API call
    
    @Override
    public void run() {
        // Use CompletableFuture with timeout protection via shared scheduler
        CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
            try {
                runInternal();
            } catch (Exception e) {
                Log.format(LogLevel.ERROR, "Unhandled exception in WFInvasions.runInternal()");
                Log.logStackTrace(e);
                throw new RuntimeException(e);
            }
        }, Bot.scheduler)
        .orTimeout(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .exceptionally(throwable -> {
            if (throwable instanceof TimeoutException) {
                Log.format(LogLevel.ERROR, "WFInvasions task timed out after %d seconds", TASK_TIMEOUT_SECONDS);
            } else {
                Throwable cause = throwable.getCause();
                if (cause != null) {
                    Log.format(LogLevel.ERROR, "WFInvasions task execution failed");
                    Log.logStackTrace(cause);
                } else {
                    Log.format(LogLevel.ERROR, "WFInvasions task failed: %s", throwable.getMessage());
                    Log.logStackTrace(throwable);
                }
            }
            return null;
        });
        
        // Wait for completion - CompletableFuture handles timeout internally
        future.join();
    }
    
    private void runInternal() {
        Invasion[] invasions = null;
        
        // Fetch invasions with timeout protection
        try {
            ExecutorService apiExecutor = Executors.newSingleThreadExecutor();
            Future<Invasion[]> invasionsFuture = apiExecutor.submit(() -> WarframeAPI.getInvasions());
            
            try {
                invasions = invasionsFuture.get(INVASION_API_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                Log.format(LogLevel.ERROR, "Warframe invasions API call timed out after %d seconds", INVASION_API_TIMEOUT_SECONDS);
                invasionsFuture.cancel(true);
                return;
            } catch (ExecutionException e) {
                Log.format(LogLevel.ERROR, "Warframe invasions API call failed");
                Log.logStackTrace(e.getCause());
                return;
            } finally {
                apiExecutor.shutdownNow();
            }
        } catch (Exception e) {
            Log.format(LogLevel.ERROR, "Critical error fetching Warframe invasions");
            Log.logStackTrace(e);
            return;
        }
        
        if (invasions == null) {
            return;
        }

        for (Guild guild : Bot.jda.getGuilds()) {
            String guildId = guild.getId();
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
            if (!guildConfig.getFeature(GuildFeatureType.WARFRAME).isEnabled()) {
                continue;
            }
            String guildName = guild.getName();
            TextChannel invasionChannel = null;
            try {
                invasionChannel = WarframeUtil.getOrCreateChannel(guild, "invasion");
            } catch (RateLimitedException e) {
                Log.format(LogLevel.ERROR, "Encountered rate limit while getting invasion channel in %s (%s)", guildName, guildId);
                Log.logStackTrace(e);
                continue;
            }
            Map<String, Invasion> invasionMap = new HashMap<String, Invasion>();
            Arrays.stream(invasions).forEach(invasion -> {
                if (!invasion.isCompleted()) {
                    invasionMap.put(invasion.getId(), invasion);
                }
            });
            List<String> existingIds = new ArrayList<String>();
            List<String> toDelete = new ArrayList<String>();
            Map<String, String> toUpdate = new HashMap<String, String>();
            try {
                invasionChannel.getIterableHistory().stream()
                        .limit(100) // Limit to prevent hanging on large channels
                        .forEach(message -> {
                if (!message.getAuthor().getId().equals(Bot.jda.getSelfUser().getId())) {
                    return;
                }
                if (!message.getEmbeds().isEmpty()) {
                    String embedId = message.getEmbeds().getFirst().getFooter().getText();
                    existingIds.add(embedId);
                    if (invasionMap.get(embedId.split(":")[0]) == null) {
                        toDelete.add(message.getId());
                    } else {
                        toUpdate.put(embedId.split(":")[0], message.getId());
                    }
                }
                        });
            } catch (Exception e) {
                Log.format(LogLevel.ERROR, "Error reading invasion channel history for %s (%s)", 
                        guildName, guildId);
                Log.logStackTrace(e);
            }
            
            if (toDelete.size() == 1) {
                invasionChannel.deleteMessageById(toDelete.getFirst()).queue();
            } else if (toDelete.size() > 1) {
                invasionChannel.deleteMessagesByIds(toDelete).queue();
            }
            int count = 30;
            for (Invasion invasion : invasions) {
                if (invasion.isCompleted()) {
                    continue;
                }

                if (existingIds.contains(invasion.getCombinedId())) {
                    continue;
                }

                if (toUpdate.get(invasion.getId()) != null) {
                    Message message = null;
                    try {
                        Optional<Message> messageOptional = WarframeUtil.getMessageById(invasionChannel, toUpdate.get(invasion.getId()));
                        if (messageOptional.isPresent()) {
                            message = messageOptional.get();
                        }
                    } catch (Exception e) {
                        Log.format(LogLevel.ERROR, "Encountered rate limit while getting message in %s (%s), %s (%s)",
                                invasionChannel.getName(), invasion.getId(), guildName, guildId);
                        Log.logStackTrace(e);
                        continue;
                    }
                    if (message == null) {
                        invasionChannel.sendMessageEmbeds(invasion.asEmbed()).queue();
                    } else {
                        MessageUtil.tryUpdateMessage(message, invasion.asEmbed(), count, TimeUnit.SECONDS);
                        count += 15;
                        continue;
                    }

                }
                invasionChannel.sendMessageEmbeds(invasion.asEmbed()).queue();

            }
        }
        for (User user : Bot.jda.getUsers()) {
            UserConfig userConfig = UsersUtils.findUserByID(user.getId());
            if (userConfig.isSwitch("invasions")) {
                for (Invasion invasion : invasions) {
                    if (invasion.isCompleted()) {
                        continue;
                    }
                    // Check if rewards are null before accessing
                    if (invasion.getAttackerRewards() == null || invasion.getDefenderRewards() == null) {
                        continue;
                    }
                    
                    List<String> standardRewards = new ArrayList<String>();
                    standardRewards.add("Fieldron");
                    standardRewards.add("Mutagen Mass");
                    standardRewards.add("Detonite Injector");
                    standardRewards.add("");
                    
                    String attackerKey = invasion.getAttackerRewards().getItemKey();
                    String defenderKey = invasion.getDefenderRewards().getItemKey();
                    boolean nonStandardItem = (attackerKey != null && !standardRewards.contains(attackerKey)) 
                                            || (defenderKey != null && !standardRewards.contains(defenderKey));
                    
                    UserStorage storage = userConfig.getStorage();
                    if (nonStandardItem && storage.wasNotified(invasion.getActivation())) {
                        user.openPrivateChannel().queue(channel -> {
                            storage.addWfNotified(invasion.getActivation()).updateSelf(false);
                            channel.sendMessageEmbeds(invasion.asEmbed())
                                    .setComponents().queue();
                        });

                    }

                }
            }
        }
    }
}