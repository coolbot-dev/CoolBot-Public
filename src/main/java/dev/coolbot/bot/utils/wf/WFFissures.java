package dev.coolbot.bot.utils.wf;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.Fissure;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.components.selections.SelectOption;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;
import net.dv8tion.jda.internal.components.selections.StringSelectMenuImpl;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class WFFissures implements Runnable{
    private static final int TASK_TIMEOUT_SECONDS = 300; // 5 minute timeout for entire task
    
    @Override
    public void run() {
        // Use CompletableFuture with timeout protection via shared scheduler
        CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
            try {
                runInternal();
            } catch (Exception e) {
                Log.format(LogLevel.ERROR, "Unhandled exception in WFFissures.runInternal()");
                Log.logStackTrace(e);
                throw new RuntimeException(e);
            }
        }, Bot.scheduler)
        .orTimeout(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .exceptionally(throwable -> {
            if (throwable instanceof TimeoutException) {
                Log.format(LogLevel.ERROR, "WFFissures task timed out after %d seconds", TASK_TIMEOUT_SECONDS);
            } else {
                Throwable cause = throwable.getCause();
                if (cause != null) {
                    Log.format(LogLevel.ERROR, "WFFissures task execution failed");
                    Log.logStackTrace(cause);
                } else {
                    Log.format(LogLevel.ERROR, "WFFissures task failed: %s", throwable.getMessage());
                    Log.logStackTrace(throwable);
                }
            }
            return null;
        });
        
        // Wait for completion - CompletableFuture handles timeout internally
        future.join();
    }
    
    private void runInternal() {
        Log.format(LogLevel.DEBUG, "WFFissures.runInternal() started");
        try {
            if (Bot.warframeAPI == null) {
                Log.format(LogLevel.ERROR, "Bot.warframeAPI is null!");
                return;
            }
            
            Log.format(LogLevel.DEBUG, "Fetching fissures from API...");
            Bot.warframeAPI.updateVoidFissures();
            
            Log.format(LogLevel.DEBUG, "Getting active fissures...");
            List<Fissure> activeFissures = Bot.warframeAPI.getActiveFissures();
            if (activeFissures == null) {
                Log.format(LogLevel.WARN, "Active fissures list is null");
                return;
            }
            
            Log.format(LogLevel.DEBUG, "Found %d active fissures", activeFissures.size());
            
            List<String> activeIDs = new ArrayList<String>();
            activeFissures.forEach(fissure -> activeIDs.add(fissure.getId()));
            Bot.warframeAPI.removeExpiredFissures();
            
            for (Guild guild : Bot.jda.getGuilds()) {
                String guildId = guild.getId();
                String guildName = guild.getName();
                try {
                    GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
                    if (guildConfig == null) {
                        Log.format(LogLevel.WARN, "Guild config is null for guild %s (%s)", guildName, guildId);
                        continue;
                    }

                    if (guildConfig.getFeature(GuildFeatureType.WARFRAME).isEnabled()) {
                        TextChannel fissureChannel;
                        try {
                            fissureChannel = WarframeUtil.getOrCreateChannel(guild, "fissure");
                        } catch (Exception e) {
                            Log.format(LogLevel.ERROR, "Encountered error while getting fissure channel in %s (%s)", guildName, guildId);
                            Log.logStackTrace(e);
                            continue;
                        }
                        
                        if (fissureChannel == null) {
                            Log.format(LogLevel.WARN, "Fissure channel is null for %s (%s), skipping", guildName, guildId);
                            continue;
                        }

                        List<String> toDelete = new ArrayList<String>();

                        List<String> existingIDs = new ArrayList<String>();
                        try {
                            fissureChannel.getIterableHistory().stream()
                                    .limit(100) // Limit to prevent hanging on large channels
                                    .forEach(message -> {
                                        try {
                                            if (!message.getAuthor().getId().equals(Bot.jda.getSelfUser().getId())) {
                                                return;
                                            }
                                            if (message.getEmbeds().isEmpty()) {
                                                return;
                                            }
                                            MessageEmbed embed = message.getEmbeds().get(0);
                                            if (embed.getFooter() == null) {
                                                return;
                                            }
                                            existingIDs.add(embed.getFooter().getText());
                                            boolean delete = !activeIDs.contains(embed.getFooter().getText());
                                            if (delete) {
                                                toDelete.add(message.getId());
                                            }
                                        } catch (Exception e) {
                                            Log.format(LogLevel.WARN, "Error processing message in fissure channel for %s (%s)", 
                                                    guildName, guildId);
                                            Log.logStackTrace(e);
                                        }
                                    });
                        } catch (Exception e) {
                            Log.format(LogLevel.ERROR, "Error reading fissure channel history for %s (%s)", 
                                    guildName, guildId);
                            Log.logStackTrace(e);
                        }

                        if (toDelete.size() == 1) {
                            fissureChannel.deleteMessageById(toDelete.get(0)).queue(
                                null,
                                failure -> Log.format(LogLevel.WARN, "Failed to delete message in fissure channel for %s (%s)", 
                                        guildName, guildId)
                            );
                        } else if (toDelete.size() > 1) {
                            try {
                                fissureChannel.deleteMessagesByIds(toDelete).queue(
                                    null,
                                    failure -> {
                                        Log.format(LogLevel.WARN, "Failed to delete messages in fissure channel for %s (%s), trying individual deletes", 
                                                guildName, guildId);
                                        // Fallback to individual deletes
                                        toDelete.forEach(id -> fissureChannel.deleteMessageById(id).queue());
                                    }
                                );
                            } catch (IllegalArgumentException e) {
                                Log.format(LogLevel.WARN, "Invalid message IDs for bulk delete in %s (%s), skipping", 
                                        guildName, guildId);
                            }
                        }

                        int fissuresPosted = 0;
                        for (Fissure fissure : activeFissures) {
                            try {
                                if (existingIDs.contains(fissure.getId())) {
                                    Log.format(LogLevel.DEBUG, "Skipping fissure %s in %s (%s) - already posted", 
                                            fissure.getId(), guildName, guildId);
                                    continue;
                                }
                                Log.format(LogLevel.DEBUG, "Posting fissure %s in %s (%s)", 
                                        fissure.getId(), guildName, guildId);
                                fissureChannel.sendMessageEmbeds(fissure.asEmbed()).queue(
                                    success -> {
                                        Log.format(LogLevel.DEBUG, "Successfully posted fissure %s in %s (%s)", 
                                                fissure.getId(), guildName, guildId);
                                    },
                                    failure -> {
                                        Log.format(LogLevel.ERROR, "Failed to send fissure message in %s (%s) for fissure %s", 
                                                guildName, guildId, fissure.getId());
                                        Log.logStackTrace(failure);
                                    }
                                );
                                fissuresPosted++;
                            } catch (Exception e) {
                                Log.format(LogLevel.ERROR, "Error sending fissure message in %s (%s) for fissure %s", 
                                        guildName, guildId, fissure.getId());
                                Log.logStackTrace(e);
                            }
                        }
                        Log.format(LogLevel.DEBUG, "Posted %d new fissures in %s (%s)", fissuresPosted, guildName, guildId);
                    }
                } catch (Exception e) {
                    Log.format(LogLevel.ERROR, "Failure doing fissures for %s (%s)", guildName, guildId);
                    Log.logStackTrace(e);
                }
            }

            for (User user : Bot.jda.getUsers()) {
                try {
                    UserConfig userConfig = UsersUtils.findUserByID(user.getId());
                    if (!userConfig.isWarframeAlerts()) {
                        continue;
                    }
                    activeFissures.forEach(fissure -> {
                        Set<String> wfWatchFissures = userConfig.getWfWatchFissures();
                        UserStorage storage = userConfig.getStorage();
                        if (wfWatchFissures.contains(fissure.getNodeKey()) || wfWatchFissures.contains(fissure.getMissionType())) {
                            if (!storage.wasNotified(fissure.getId())) {
                                if (fissure.isHard() && !userConfig.isSteelPathFissures()) {
                                    return;
                                }
                                if (ZonedDateTime.now(ZoneId.of("UTC")).toEpochSecond() > userConfig.getMuteFissuresUntil()) {
                                    try {
                                        user.openPrivateChannel().queue(privateChannel -> privateChannel.sendMessageEmbeds(fissure.asEmbed())
                                                .addComponents(ActionRow.of(new ButtonImpl(String.format("wf_node_unfollow:%s", fissure.getNodeKey()), "Unfollow this node",
                                                                ButtonStyle.DANGER, false, null),
                                                        new ButtonImpl(String.format("wf_type_unfollow:%s", fissure.getMissionType()), "Unfollow this type",
                                                                ButtonStyle.DANGER, false, null)))
                                                .addComponents(ActionRow.of(new StringSelectMenuImpl("wf_fissure_mute", 1, "Mute for 1 hour", 1, 5, false,
                                                        List.of(SelectOption.of("Mute for 1 hour", "60"), SelectOption.of("Mute for 2 hours", "120"),
                                                                SelectOption.of("Mute for 4 hours", "240"), SelectOption.of("Mute for 6 hours", "360"),
                                                                SelectOption.of("Mute for 8 hours", "480"), SelectOption.of("Mute for 12 hours", "720")), true))).queue());
                                    } catch (Exception e) {
                                        Log.logStackTrace(e);
                                    }
                                }

                            }
                            storage.addWfNotified(fissure.getId()).updateSelf();
                        }
                    });
                } catch (Exception e) {
                    Log.format(LogLevel.ERROR, "Failure doing fissures for %s (%s)", user.getName(), user.getId());
                    Log.logStackTrace(e);
                }

            }
        } catch (Exception e) {
            Log.format(LogLevel.ERROR, "Critical failure in WFFissures.runInternal()");
            Log.logStackTrace(e);
        }
        Log.format(LogLevel.DEBUG, "WFFissures.runInternal() completed");
    }
}