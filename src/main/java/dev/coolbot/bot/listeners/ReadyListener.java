package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.migrations.BotNotificationsChannelBackfill;
import dev.coolbot.bot.db.migrations.GuildBasicUserStatsMigration;
import dev.coolbot.bot.db.migrations.GuildLifecycleConfigResetMigration;
import dev.coolbot.bot.db.migrations.TicketsGuildFeatureOptionsMigration;
import dev.coolbot.bot.db.dbutils.GuildMessageUtils;
import dev.coolbot.bot.services.federation.FederationBridgeRegistry;
import dev.coolbot.bot.managers.DMSpamManager;
import dev.coolbot.bot.managers.ExhangReminderManager;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.ReminderManager;
import dev.coolbot.bot.managers.RosterOrganizerStartReminderManager;
import dev.coolbot.bot.managers.RosterReminderManager;
import dev.coolbot.bot.managers.guild.guildsync.GuildSyncManager;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.events.guild.GuildReadyEvent;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import org.jetbrains.annotations.NotNull;

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.util.concurrent.TimeUnit;

import dev.coolbot.bot.utils.HandoffScheduledTasks;
import dev.coolbot.bot.utils.ReadySignalServer;
import dev.coolbot.bot.utils.UpdateHandoffCoordinator;
import dev.coolbot.bot.utils.UpdateHandoffLogWatcher;

import static dev.coolbot.bot.Bot.globalInteractionsManager;
import static dev.coolbot.bot.Bot.guildManagers;
import static dev.coolbot.bot.utils.Log.logInfo;

public class ReadyListener extends CBGenericListener {

    public ReadyListener() {
        super();
    }

    @Override
    public void onReady(ReadyEvent event) {
        RuntimeMXBean bean = ManagementFactory.getRuntimeMXBean();
        logInfo(String.format("Bot (JDA Core) ready at %s ms", bean.getUptime()));

        // Interactions first and independent of the database: if anything below throws (e.g. MongoDB is down
        // at startup) the bot must still answer commands, and onReady must still reach the isReady=true step.
        globalInteractionsManager.init();
        Bot.jda.addEventListener(new InteractionsListener());

        initStep("ReminderManager", () -> Bot.reminderManager = new ReminderManager());
        initStep("VoiceCoordination", dev.coolbot.bot.services.coordination.CoordinationService.INSTANCE::initialize);
        initStep("DMSpamManager", () -> Bot.dmSpamManager = new DMSpamManager());
        initStep("GuildSyncManager", () -> Bot.syncManager = new GuildSyncManager());

        // Initialize roster reminder manager
        initStep("RosterReminderManager", RosterReminderManager::new);
        initStep("RosterOrganizerStartReminderManager", RosterOrganizerStartReminderManager::new);

        // Initialize exhang reminder manager
        initStep("ExhangReminderManager", ExhangReminderManager::new);

        // Recurring roster manager is initialized in Bot.java to prevent duplicates


        Bot.jda.addEventListener(new GuildLogListener());
        Bot.jda.addEventListener(new ChannelDeleteListener());
        Bot.jda.addEventListener(new ActivityListener());
        Bot.jda.addEventListener(new FederationBridgeListener());
        
        // ReadySignalServer is already started in Bot.main() - it will respond with NOT_READY until we set ready flags
        // Set initialization complete flag
        Bot.readyEventInitializationComplete = true;
        logInfo("Initialization complete - ReadyEvent fired (JDA status: " + Bot.jda.getStatus() + ")");

        try {
            BotNotificationsChannelBackfill.runOnce();
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
        }
        try {
            FederationBridgeRegistry.rebuildFromDatabase();
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
        }

        // Idempotent via _migrations; must run on --update/--restart deploys too (not only normal startup)
        try {
            GuildLifecycleConfigResetMigration.runMigration();
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
        }
        try {
            TicketsGuildFeatureOptionsMigration.runMigration();
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.logStackTrace(e);
        }

        if (Bot.inUpdateScenario) {
            // We're in an update/restart scenario - wait for old process to hand off
            // isReady will remain false until old process shuts down (handled in ReadySignalServer)
            // API Manager will be initialized after old process shutdown completes (handled in ReadySignalServer)
            logInfo("Update/restart scenario detected (--update/--restart arg) - new process ready but isReady=false, waiting for old process shutdown");
            UpdateHandoffLogWatcher.startWatching();
            if (!Bot.config.isPublicOnInternet) {
                logInfo("Public API disabled (isPublicOnInternet=false) APIManager will not start after handoff either");
            } else {
                // If no peer ever hits the ready port (e.g. stray --update on a lone instance), do not wait forever.
                Bot.scheduler.schedule(HandoffScheduledTasks.guard("no-handoff-peer-timeout", () -> {
                    if (Bot.apiManagerInitialized || ReadySignalServer.hasReceivedConnection()) {
                        return;
                    }
                    dev.coolbot.bot.utils.Log.warn(
                            "Update/restart args but no handoff peer detected,starting API and marking ready (solo/fallback)");
                    tryStartPublicApiAfterHandoff("no-handoff-peer-timeout");
                }), 60, TimeUnit.SECONDS);
                // Handoff completed (TCP or log watcher) but the deferred APIManager task failed, retry soon.
                Bot.scheduler.schedule(HandoffScheduledTasks.guard("handoff-without-api-retry", () -> {
                    if (Bot.apiManagerInitialized) {
                        return;
                    }
                    if (!UpdateHandoffCoordinator.handoffAlreadyApplied()) {
                        return;
                    }
                    dev.coolbot.bot.utils.Log.warn(
                            "Handoff finished but APIManager is not running, retrying public API startup");
                    tryStartPublicApiAfterHandoff("handoff-without-api-retry");
                }), 45, TimeUnit.SECONDS);
                // If handoff ran but SHUTDOWN_COMPLETE path failed to start the API (crash, missed signal, bind retry needed).
                Bot.scheduler.schedule(HandoffScheduledTasks.guard("post-handoff-timeout", () -> {
                    if (Bot.apiManagerInitialized) {
                        return;
                    }
                    dev.coolbot.bot.utils.Log.warn(
                            "APIManager still not running after handoff window, starting API (missed-SHUTDOWN_COMPLETE fallback)");
                    tryStartPublicApiAfterHandoff("post-handoff-timeout");
                }), 3, TimeUnit.MINUTES);
            }
        } else {
            // Normal startup (no --update/--restart arg) - set isReady=true immediately and initialize API Manager
            // Use setReadyWithInitializationComplete to ensure both flags are set correctly
            Bot.setReadyWithInitializationComplete(true);
            logInfo("Normal startup (no update arg) - setting isReady=true immediately");
            try {
                GuildBasicUserStatsMigration.runMigration();
            } catch (Exception e) {
                dev.coolbot.bot.utils.Log.logStackTrace(e);
            }
            if (Bot.config.isPublicOnInternet && !Bot.apiManagerInitialized) {
                try {
                    logInfo("Initializing API Manager (normal startup)");
                    new dev.coolbot.bot.api.APIManager();
                    Bot.apiManagerInitialized = true;
                    logInfo("API Manager initialized successfully");
                } catch (Exception e) {
                    logInfo("Failed to initialize API Manager: " + e.getMessage());
                    dev.coolbot.bot.utils.Log.logStackTrace(e);
                }
            } else if (Bot.apiManagerInitialized) {
                logInfo("API Manager already initialized, skipping");
            }
        }
    }

    private static void initStep(String name, Runnable step) {
        try {
            step.run();
        } catch (Throwable t) {
            dev.coolbot.bot.utils.Log.error("Startup step " + name + " failed: " + t);
            dev.coolbot.bot.utils.Log.logStackTrace(t instanceof Exception ? (Exception) t : new RuntimeException(t));
        }
    }

    /**
     * Same startup sequence as a normal run: mark ready, run user-stats migration, start Spark.
     * Used when {@link Bot#inUpdateScenario} deferred the API but handoff did not complete.
     */
    private static void tryStartPublicApiAfterHandoff(String context) {
        if (!Bot.config.isPublicOnInternet || Bot.apiManagerInitialized) {
            return;
        }
        try {
            Bot.setReadyWithInitializationComplete(true);
            try {
                GuildBasicUserStatsMigration.runMigration();
            } catch (Exception e) {
                dev.coolbot.bot.utils.Log.logStackTrace(e);
            }
            logInfo("Initializing API Manager (" + context + ")");
            new dev.coolbot.bot.api.APIManager();
            Bot.apiManagerInitialized = true;
            logInfo("API Manager initialized successfully (" + context + ")");
        } catch (Throwable e) {
            logInfo("Failed to initialize API Manager (" + context + "): " + e.getMessage());
            dev.coolbot.bot.utils.Log.logStackTrace(e);
        }
    }

    @Override
    public void onGuildReady(@NotNull GuildReadyEvent event) {
        Guild guild = event.getGuild();
        GuildManager manager = guildManagers.get(guild.getId());
        if (manager == null) {
            manager = new GuildManager(guild);
            guildManagers.put(guild.getId(), manager);
        }
        // Always register this JDA (e.g. main bot). If GuildManager was created earlier by
        // GuildJoin or the VCWatcher bootstrap without availableJDAs, this fixes an empty pool.
        manager.availableJDAs.add(event.getJDA());
        Bot.scheduler.execute(() -> GuildMessageUtils.backfillRecentMessagesForGuild(guild, 1000));

    }
}
