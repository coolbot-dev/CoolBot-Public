package dev.coolbot.bot;

import club.minnced.discord.jdave.interop.JDaveSessionFactory;
import com.formdev.flatlaf.themes.FlatMacDarkLaf;
import com.google.common.util.concurrent.ThreadFactoryBuilder;
import com.jagrosh.jdautilities.commons.waiter.EventWaiter;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.VoiceChannelUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.gui.BotUI;
import dev.coolbot.bot.interactions.commands.ai.GPTThread;
import dev.coolbot.bot.utils.spotify.SpotifyRunnable;
import dev.coolbot.bot.utils.wf.WarframeAPI;
import dev.coolbot.bot.listeners.*;
import dev.coolbot.bot.managers.DMSpamManager;
import dev.coolbot.bot.managers.GlobalInteractionsManager;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.RecurringRosterManager;
import dev.coolbot.bot.managers.ReminderManager;
import dev.coolbot.bot.managers.guild.guildsync.GuildSyncManager;
import dev.coolbot.bot.services.exhang.ExhangSyncService;
import dev.coolbot.bot.utils.*;
import dev.coolbot.bot.utils.fortnite.FNUtils;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.audio.AudioModuleConfig;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.requests.GatewayIntent;
import net.dv8tion.jda.api.utils.ChunkingFilter;
import net.dv8tion.jda.api.utils.MemberCachePolicy;
import net.dv8tion.jda.api.utils.cache.CacheFlag;
import se.michaelthelin.spotify.SpotifyApi;
import se.michaelthelin.spotify.SpotifyHttpManager;

import javax.swing.*;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Timer;
import java.util.*;
import java.util.concurrent.*;

import static dev.coolbot.bot.utils.Log.logStackTrace;

/**
 * The Bot class represents the main class for running the bot.
 * It initializes various components and starts the bot.
 */
public class Bot {
    public static BotConfig config;
    public static JDA jda;

    public static BotUI ui;
    public static String fileSep = File.separator;
    public static MongoClient mongoClient;
    public static MongoDatabase database;
    /** Pooled client for dashboard Auth.js database (same Atlas cluster or URI as configured). */
    public static MongoClient dashMongoClient;
    /** Dashboard Auth.js database (name is {@code dashboard-} plus main DB name). */
    public static MongoDatabase dashMongoDatabase;
    public static ReminderManager reminderManager;

    public static DMSpamManager dmSpamManager;
    public static GuildSyncManager syncManager;
    public static RecurringRosterManager recurringRosterManager;

    public static EventWaiter waiter;
    public static Map<String, String> tagEditing = new HashMap<>();
    public static Map<String, GuildManager> guildManagers;
    public static Map<String, GPTThread> gptSessions;
    public static String versionString;
    public static long startTime;
    public static GlobalInteractionsManager globalInteractionsManager = new GlobalInteractionsManager();
    public static SpotifyApi spotifyApi;

    public static WarframeAPI warframeAPI = new WarframeAPI();
    /**
     * Periodic tasks and {@code execute} work share this pool. Too few threads causes delayed {@code schedule}
     * tasks (same executor) to sit behind long-running jobs - update handoff, polls/votes, and timers look stuck or
     * "overdue" until threads free up. Size is {@code clamp(16 .. 32, max(16, cores*2))} for mostly IO-bound work.
     */
    public static ScheduledExecutorService scheduler = createMainScheduler();
    public static Map<String, String> scItemPairs;
    public static dev.coolbot.bot.services.analytics.UserAnalyticsService userAnalyticsService;
    public static dev.coolbot.bot.services.AIConversationHistoryService aiConversationHistoryService;
    public static int primaryHash;
    public static Set<JDA> slimJDAs = java.util.concurrent.ConcurrentHashMap.newKeySet();
    
    // Flag indicating that ReadyEvent initialization has completed
    // This ensures the new process is fully initialized before reporting READY during updates
    public static volatile boolean readyEventInitializationComplete = false;
    // Ready flag for zero-downtime updates
    // This is set based on readyEventInitializationComplete to ensure listeners only handle events when initialization is complete
    public static volatile boolean isReady = false;
    // Flag to track if API Manager has been initialized (prevents double initialization during updates)
    public static volatile boolean apiManagerInitialized = false;
    // Flag to indicate if we're in a zero-downtime update/restart scenario (set from command-line args)
    public static volatile boolean inUpdateScenario = false;
    public static volatile boolean guiEnabled = true;

    private static ScheduledExecutorService createMainScheduler() {
        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        // Mostly IO-bound (Discord, DB, HTTP): floor 16 so delayed schedule/execute work is rarely starved;
        // scales with cores*2 on larger hosts, capped to avoid huge pools.
        int poolSize = Math.min(32, Math.max(16, cores * 2));
        ScheduledThreadPoolExecutor ex = new ScheduledThreadPoolExecutor(poolSize,
                new ThreadFactoryBuilder()
                        .setNameFormat("CB Task Thread-%d")
                        .setUncaughtExceptionHandler(new CBUncaughtExceptionHandler())
                        .build());
        ex.setRemoveOnCancelPolicy(true);
        return ex;
    }
    
    /**
     * Sets the ready state, ensuring it's only true when initialization is complete.
     * @param ready Whether the bot should be ready
     */
    public static void setReady(boolean ready) {
        // Only allow isReady to be true if initialization is complete
        // But allow it to be set to false regardless of initialization state
        if (ready) {
            isReady = readyEventInitializationComplete;
        } else {
            isReady = false;
        }
    }
    
    /**
     * Sets the ready state and initialization complete flag together.
     * Use this when initialization completes.
     * @param ready Whether the bot should be ready
     */
    public static void setReadyWithInitializationComplete(boolean ready) {
        readyEventInitializationComplete = ready;
        isReady = ready;
    }

    /**
     * Closes the dashboard Mongo client (if any), then the main bot Mongo client.
     */
    public static void closeMongoClients() {
        if (dashMongoClient != null) {
            try {
                dashMongoClient.close();
            } catch (Exception e) {
                Log.error("Error closing dashboard MongoDB client: " + e.getMessage());
                logStackTrace(e);
            }
        }
        if (mongoClient != null) {
            mongoClient.close();
        }
    }

    /**
     * The main method of the Bot class.
     * This method initializes and runs the bot.
     *
     * @param args the command line arguments
     * @throws FileNotFoundException if the bot configuration file is not found
     * @throws InterruptedException  if the thread is interrupted while sleeping
     */
    public static void main(String[] args) throws IOException, InterruptedException {
        // Record startup time for uptime calculations
        startTime = System.currentTimeMillis();
        configureAwtStabilityProperties();
        guiEnabled = shouldStartGui(args);
        if (!guiEnabled) {
            System.setProperty("java.awt.headless", "true");
        }

        // Load bot
        ConfigUtils.loadConfig();
        LibraryLogging.start(config.getDirectory());
        if (scheduler instanceof ScheduledThreadPoolExecutor ste) {
            Log.info("Main task scheduler: poolSize=" + ste.getPoolSize() + " corePoolSize=" + ste.getCorePoolSize()
                    + " (IO-heavy workloads; increase via Bot.java if you still see delayed timers)");
        }
        
        // Check command-line arguments to detect update/restart scenario
        // If --update or --restart is present, we're in a zero-downtime update scenario
        // Do this after config load so we can use Log.info()
        for (String arg : args) {
            if (arg.equals("--update") || arg.equals("--restart")) {
                inUpdateScenario = true;
                Log.info("Update/restart scenario detected from command-line argument: " + arg);
                break;
            }
        }
        FileUtils.createDirectories();
        try {
            dev.coolbot.bot.services.GuildOpenRouterCredentials.initializeEncryptionKey();
        } catch (IllegalStateException e) {
            Log.warn(e.getMessage());
        }
        long afterConfig = System.currentTimeMillis();
        Log.info(String.format("Config loaded in %d ms", afterConfig - startTime));
        if (inUpdateScenario) {
            try {
                java.time.format.DateTimeFormatter df = java.time.format.DateTimeFormatter.ISO_LOCAL_DATE;
                String logPath = config.getDirectory() + fileSep + "Logs" + fileSep + "Bot-"
                        + LocalDate.now().format(df) + ".log";
                System.err.println("[CoolBot] --update/--restart child pid=" + ProcessHandle.current().pid()
                        + " cwd=" + new File(System.getProperty("user.dir")).getAbsolutePath()
                        + " main_log=" + new File(logPath).getAbsolutePath());
            } catch (Throwable t) {
                System.err.println("[CoolBot] update child: could not print log path banner: " + t);
            }
        }
        
        // Start ready signal server immediately so old process can check readiness right away
        // Server will respond with NOT_READY until bot is fully initialized
        Log.info("Starting ReadySignalServer (new process startup)");
        dev.coolbot.bot.utils.ReadySignalServer.start();
        Log.info("ReadySignalServer.start() completed");
        
        // Set global uncaught exception handler to catch JDA and other exceptions (after config load for log location)
        Thread.setDefaultUncaughtExceptionHandler(new CBUncaughtExceptionHandler());
        
        // Add shutdown hook to detect unexpected process termination
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                Log.info("JVM shutdown hook triggered - process is exiting");
                // Thread dump is opt-in (-Dcoolbot.shutdownThreadDump=true); a normal Ctrl+C is not an error
                if (!Boolean.getBoolean("coolbot.shutdownThreadDump")) {
                    return;
                }
                java.lang.management.ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();
                java.lang.management.ThreadInfo[] threads = threadBean.dumpAllThreads(true, true);
                Log.error("Thread dump at shutdown:");
                for (java.lang.management.ThreadInfo thread : threads) {
                    Log.error("Thread: " + thread.getThreadName() + " State: " + thread.getThreadState());
                    if (thread.getLockInfo() != null) {
                        Log.error("  Lock: " + thread.getLockInfo());
                    }
                    StackTraceElement[] stack = thread.getStackTrace();
                    if (stack.length > 0) {
                        Log.error("  Stack trace:");
                        for (int i = 0; i < Math.min(stack.length, 10); i++) {
                            Log.error("    " + stack[i]);
                        }
                    }
                }
            } catch (Exception e) {
                // Even if logging fails, try to write to stderr
                System.err.println("Error in shutdown hook: " + e.getMessage());
                e.printStackTrace();
            }
        }, "ShutdownHookLogger"));

        waiter = new EventWaiter();
        guildManagers = new HashMap<>();
        gptSessions = new HashMap<>();


        try{
            // Configure MongoDB connection with connection pooling for better performance
            MongoClientSettings settings = MongoClientSettings.builder()
                .applyConnectionString(new ConnectionString(config.getDatabaseURL()))
                .applyToConnectionPoolSettings(builder ->
                    builder.maxSize(20) // Maximum connection pool size
                        .minSize(5)   // Minimum connection pool size
                        .maxWaitTime(5, TimeUnit.SECONDS) // Max wait time for connection (5 seconds)
                        .maxConnectionIdleTime(30, TimeUnit.SECONDS
                        ) // Max idle time (30 seconds)
                )
                // Fail fast when Mongo is down instead of stalling callers for the 30s driver default
                .applyToClusterSettings(builder ->
                    builder.serverSelectionTimeout(5, TimeUnit.SECONDS)
                        .addClusterListener(dev.coolbot.bot.utils.DbHealth.LISTENER))
                .applyToSocketSettings(builder ->
                    builder.connectTimeout(5, TimeUnit.SECONDS)
                        .readTimeout(60, TimeUnit.SECONDS))
                .build();

            mongoClient = MongoClients.create(settings);
            database = dev.coolbot.bot.utils.DbHealth.guard(mongoClient.getDatabase(config.getDatabaseName()));
            dev.coolbot.bot.utils.DbHealth.startProbe();
            long afterDB = System.currentTimeMillis();
            Log.info(String.format("Database connection established in %d ms (total: %d ms)", afterDB - afterConfig, afterDB - startTime));

            String dashUri = config.getDashMongoURI();
            if (dashUri != null && !dashUri.isBlank()
                && !dashUri.equals("MONGODB_DASHBOARD_DB_URI_HERE")) {
                try {
                    MongoClientSettings dashSettings = MongoClientSettings.builder()
                        .applyConnectionString(new ConnectionString(dashUri))
                        .applyToConnectionPoolSettings(builder ->
                            builder.maxSize(10)
                                .minSize(0)
                                .maxWaitTime(5, TimeUnit.SECONDS)
                                .maxConnectionIdleTime(60, TimeUnit.SECONDS)
                        )
                        .build();
                    dashMongoClient = MongoClients.create(dashSettings);
                    dashMongoDatabase = dashMongoClient.getDatabase(
                        String.format("dashboard-%s", config.getDatabaseName()));
                    Log.info("Dashboard MongoDB client initialized (shared pool for ID resolution)");
                } catch (Exception e) {
                    Log.error("Failed to initialize dashboard MongoDB client: " + e.getMessage());
                    logStackTrace(e);
                }
            }


            // Initialize metrics system
            Log.info("Initializing metrics system...");
            try {
                // Force initialization of metrics collections
                dev.coolbot.bot.db.dbutils.MetricsUtils.clearCache();
                Log.info("Metrics system initialized successfully");
            } catch (Exception e) {
                Log.error("Failed to initialize metrics system: " + e.getMessage());
            }
            
            // Initialize metrics event system
            Log.info("Initializing metrics event system...");
            try {
                dev.coolbot.bot.db.dbutils.MetricsEventUtils.initialize();
                Log.info("Metrics event system initialized successfully");
            } catch (Exception e) {
                Log.error("Failed to initialize metrics event system: " + e.getMessage());
            }

            // Initialize metrics cleanup service
            Log.info("Initializing metrics cleanup service...");
            // Service is initialized via static block, just log that it's ready


        } catch (Exception e){
            Log.error("Failed to establish database connection: " + e.getMessage());
            logStackTrace(e);
        }


        versionString = "v-";
        String implementationVersion = Bot.class.getPackage().getImplementationVersion();
        if (implementationVersion == null) {
            versionString += "2.49.3";
        } else {
            versionString += implementationVersion;
        }


        long startupTime = System.currentTimeMillis() - startTime;
        Log.info(String.format("Reached JDA initialization after %d ms from bot start", startupTime));

        if (config.connect) {
            Log.info(String.format("Beginning JDA startup at %s ms", ManagementFactory.getRuntimeMXBean().getUptime()));

            try {
                jda = createJDA();
            } catch (Exception e) {
                logStackTrace(e);
            }
        } else {
            Log.info("Startup complete, did not connect to discord!");
        }
        // API initialization is delayed until after old process shutdown complete
        // This is handled in ReadySignalServer after receiving SHUTDOWN_COMPLETE signal

        final JFrame[] frameRef = new JFrame[1];
        if (guiEnabled) {
            long beforeLookAndFeel = System.currentTimeMillis();

            try {
                FlatMacDarkLaf.setup();
            } catch (Exception e) {
                Log.error("Failed to setup look and feel: " + e.getMessage());
                logStackTrace(e);
            }
            long afterLookAndFeel = System.currentTimeMillis();
            Log.info(String.format("Look and feel setup took %d ms (total: %d ms)", afterLookAndFeel - beforeLookAndFeel, afterLookAndFeel - startTime));
            long beforeUI = System.currentTimeMillis();

            // Initialize GUI on EDT to ensure proper Swing threading
            final boolean[] guiInitSuccess = new boolean[1];
            try {
                Runnable guiInit = () -> {
                    try {
                        Log.info("Creating GUI on EDT...");
                        String frameTitle = "Cool Bot " + VersionUtils.getDisplayVersion();
                        try {
                            ui = new BotUI();
                            frameRef[0] = new JFrame(frameTitle);
                            try {
                                ImageIcon icon = new ImageIcon(Bot.class.getResource("sunglasses_logo.png"));
                                frameRef[0].setIconImage(icon.getImage());
                            } catch (Exception ignored) {
                                // Icon loading failed, continue without it
                            }

                            frameRef[0].setContentPane(ui.mainPanel);
                            frameRef[0].setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
                            frameRef[0].pack();
                        } catch (Exception formError) {
                            // The form-bound BotUI only works when IntelliJ's form instrumentation ran
                            // (widgets are null in a Gradle build); fall back to a code-built window.
                            Log.warn("BotUI form unavailable (" + formError + "); using fallback window");
                            ui = null;
                            dev.coolbot.bot.gui.SimpleBotWindow simple = new dev.coolbot.bot.gui.SimpleBotWindow(frameTitle);
                            simple.attachLogging();
                            frameRef[0] = simple.getFrame();
                        }

                        // Ensure frame is on screen
                        frameRef[0].setLocationRelativeTo(null);
                        frameRef[0].setVisible(true);

                        // Force window to front
                        frameRef[0].toFront();
                        frameRef[0].repaint();

                        guiInitSuccess[0] = true;
                        Log.info("GUI frame created and made visible");
                    } catch (Exception e) {
                        guiInitSuccess[0] = false;
                        Log.error("Failed to create GUI on EDT: " + e.getMessage());
                        logStackTrace(e);
                    }
                };

                // Check if we're already on EDT (shouldn't be from main, but safer)
                if (EventQueue.isDispatchThread()) {
                    Log.info("Already on EDT, creating GUI directly");
                    guiInit.run();
                } else {
                    Log.info("Not on EDT, invoking GUI creation on EDT");
                    EventQueue.invokeAndWait(guiInit);
                }

                long afterGUI = System.currentTimeMillis();
                if (frameRef[0] != null && guiInitSuccess[0]) {
                    Log.info(String.format("Bot GUI started successfully in %d ms (total since start: %d ms)", afterGUI - beforeUI, afterGUI - startTime));
                } else {
                    Log.error("GUI frame is null or initialization failed after attempt");
                }
            } catch (Exception e) {
                Log.error("Failed to initialize GUI (EDT error): " + e.getMessage());
                logStackTrace(e);
                // Continue running even if GUI fails
            }
        } else {
            Log.info("GUI disabled; running Cool Bot in headless/server mode");
        }

        if (frameRef[0] != null) {
            frameRef[0].addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(WindowEvent e) {
                    super.windowClosing(e);
                    try {
                        Log.info("Stopping bot due to GUI close!");
                    } catch (Exception ignored) {

                    }

                    GeneralUtils.stopBot();
                }
            });
        } else {
            Log.error("GUI frame was not created - bot will run without GUI");
        }

        if (Bot.config.getSpotifyClientSecret() == null) {
            spotifyApi = null;
        } else {
            try {
                spotifyApi = new SpotifyApi.Builder()
                        .setClientId(config.getSpotifyClientId())
                        .setClientSecret(config.getSpotifyClientSecret())
                        .setRedirectUri(SpotifyHttpManager.makeUri(config.apiURL + "/spotify_redirect"))
                        .build()
                ;
            } catch (Exception e) {
                spotifyApi = null;
                logStackTrace(e);
            }

        }

        if (config.connect) {
            new Timer().schedule(new TimerTask() {
                public void run() {
                    Thread.currentThread().setName("VCWatcher");
                    jda.getPresence().setActivity(Activity.of(Activity.ActivityType.WATCHING, "/help", dev.coolbot.bot.utils.DashboardUrls.base()));

                    try {

                        for (Guild guild : jda.getGuilds()) {
                            if (guildManagers.get(guild.getId()) == null) {
                                GuildManager bootstrapGm = new GuildManager(guild);
                                bootstrapGm.availableJDAs.add(jda);
                                guildManagers.put(guild.getId(), bootstrapGm);
                            }
                            GuildConfig gc = GuildsUtils.findGuildByID(guild.getId());
                            if (gc.isVcMan() && VCManagerRouteSupport.hasConfiguredRoutes(gc)) {
                                Set<String> processedChannelIds = new HashSet<>();
                                for (String categoryId : VCManagerRouteSupport.getManagedCategoryIds(gc)) {
                                    var category = guild.getCategoryById(categoryId);
                                    if (category == null) {
                                        continue;
                                    }
                                    List<GuildChannel> audioChannels = category.getChannels();
                                    for (GuildChannel channel : audioChannels) {
                                        if (!processedChannelIds.add(channel.getId())
                                                || channel.getType() != ChannelType.VOICE
                                                || VCManagerRouteSupport.isManagedJoinChannel(gc, channel.getId())
                                                || !VoiceChannelUtils.isVoiceChannelInDBByID(channel.getId())) {
                                            continue;
                                        }
                                        VoiceChannelListener.updateActivityList(guild, channel.getId());
                                        VoiceChannelListener.updateChannelName(guild, channel.getId());
                                    }
                                }
                            }
                        }
                    } catch (Exception e) {
                        logStackTrace(e);
                    }

                }
            }, 60000, 500000);

            new Timer().schedule(new TimerTask() {
                public void run() {
                    startSecondaryIdentitiesWhenReady();

                }
            }, 120000);


            // SCHEDULING

            ZonedDateTime utc = ZonedDateTime.now(ZoneId.of("UTC"));
            int minute = utc.getMinute();
            int add = 0;
            while (minute % 5 != 0) {
                minute++;
                add++;
            }
            long now = ZonedDateTime.now(ZoneId.of("UTC")).toEpochSecond();

            // Spotify runnable: check every 5 minutes (300 seconds) instead of 2 minutes
            // Spotify API has rate limits and checking every 2 minutes is excessive
            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                    "spotify_sync_recurring",
                    "Spotify sync",
                    "Sync Spotify listening history on the recurring startup schedule",
                    new SpotifyRunnable(),
                    5,
                    300,
                    TimeUnit.SECONDS);
            // Reduced frequency from 60s to 120s to reduce rate limit issues
            // Exhang feature was hitting rate limits too frequently
            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                    "exhang_embed_refresh",
                    "Exhang embed refresh",
                    "Refresh Exhang feature embeds on the recurring startup schedule",
                    new ExhangEmbedRunnable(),
                    10,
                    120,
                    TimeUnit.SECONDS);

            // Pull exec hangar open time / drift / patch info from exec.xyxyll.com about hourly (jittered)
            ExhangSyncService.start();

            // Initialize AI conversation history service
            aiConversationHistoryService = new dev.coolbot.bot.services.AIConversationHistoryService();
            
            // Schedule conversation history cleanup every 10 minutes
            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                    "ai_conversation_history_cleanup",
                    "AI conversation history cleanup",
                    "Clean up expired AI conversation history on the recurring startup schedule",
                    () -> {
                        try {
                            aiConversationHistoryService.cleanupExpired();
                        } catch (Exception e) {
                            Log.error("Failed to cleanup conversation history: " + e.getMessage());
                        }
                    },
                    10,
                    10,
                    TimeUnit.MINUTES);
            
            // Schedule rate limiter cleanup every 5 minutes
            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                    "rate_limiter_cleanup",
                    "Rate limiter cleanup",
                    "Clean up expired rate limiter entries on the recurring startup schedule",
                    () -> {
                        try {
                            Class<?> rateLimiter = Class.forName("dev.coolbot.bot.api.v1.RateLimiter");
                            java.lang.reflect.Method cleanup = rateLimiter.getMethod("cleanup");
                            cleanup.invoke(null);
                        } catch (ClassNotFoundException e) {
                            // RateLimiter not in classpath (e.g. older JAR), skip
                        } catch (Exception e) {
                            Log.error("Failed to cleanup rate limiter: " + e.getMessage());
                        }
                    },
                    5,
                    5,
                    TimeUnit.MINUTES);
            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                    "timeline_cleanup_recurring",
                    "Timeline cleanup",
                    "Clean up expired timeline entries on the recurring startup schedule",
                    new TimelineCleanupRunnable(),
                    1,
                    30,
                    TimeUnit.MINUTES);
            Log.info("TimelineCleanupRunnable scheduled to run every 30 minutes");
            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                    "activity_monitor_recurring",
                    "Activity monitor",
                    "Process activity monitor ticks on the recurring startup schedule",
                    new ActivityMonitorRunnable(),
                    1,
                    30,
                    TimeUnit.MINUTES);
            Log.info("ActivityMonitorRunnable scheduled to run every 30 minutes");
            // RSI Compare daily run at midnight UTC + 5 minutes
            long rsiCompareMidnight = LocalDate.now(ZoneId.of("UTC")).atStartOfDay(ZoneId.of("UTC")).plusDays(1).plusMinutes(5).toEpochSecond();
            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                    "rsi_compare_daily_recurring",
                    "RSI Compare daily",
                    "Run RSI Compare for all configured guilds on the daily startup schedule",
                    new dev.coolbot.bot.utils.RsiCompareDailyRunnable(),
                    rsiCompareMidnight - now,
                    1440 * 60,
                    TimeUnit.SECONDS);
            Log.info("RsiCompareDailyRunnable scheduled - next run in " + ((rsiCompareMidnight - now) / 3600) + " hours");
            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                    "game_message_cleanup_recurring",
                    "Game message cleanup",
                    "Clean up game-related messages on the recurring startup schedule",
                    new dev.coolbot.bot.utils.GameMessageCleanupRunnable(),
                    1,
                    1,
                    TimeUnit.MINUTES);
            Log.info("GameMessageCleanupRunnable scheduled to run every 1 minute");
            // Analytics: schedule periodic guild aggregation
            new dev.coolbot.bot.services.analytics.AnalyticsScheduler(
                    new dev.coolbot.bot.services.analytics.GuildAnalyticsService()
            ).schedule();
            Log.info("AnalyticsScheduler scheduled with guild aggregation and cleanup tasks");
            
            // Schedule analytics cache flush
            dev.coolbot.bot.services.analytics.AnalyticsCacheFlushScheduler.schedule();
            Log.info("AnalyticsCacheFlushScheduler scheduled");
            
            // Schedule leaderboard role manager (assigns role to top users)
            dev.coolbot.bot.services.analytics.LeaderboardRoleManager.schedule();
            Log.info("LeaderboardRoleManager scheduled");

            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                    "analytics_scheduled_reports_recurring",
                    "Analytics scheduled reports",
                    "Post scheduled analytics summaries to configured Discord channels (plan-gated when enforcement is on)",
                    new dev.coolbot.bot.services.analytics.AnalyticsScheduledReportsRunnable(),
                    20,
                    120,
                    TimeUnit.MINUTES);
            Log.info("AnalyticsScheduledReportsRunnable scheduled every 120 minutes");
            
            // MetricsCleanupService is self-scheduling (runs every 6 hours)
            Log.info("MetricsCleanupService is self-scheduling (runs every 6 hours)");

            // Initialize recurring roster manager
            if (Bot.recurringRosterManager == null) {
                Bot.recurringRosterManager = new RecurringRosterManager();
                Log.info("RecurringRosterManager initialized");
            } else {
                Log.info("RecurringRosterManager already initialized, skipping duplicate");
            }

        // Initialize poll manager (closes overdue polls on startup and schedules periodic check)
        new dev.coolbot.bot.managers.PollManager();
        Log.info("PollManager initialized");

            // Initialize roster vote manager (finalizes overdue vote slots and refreshes boards)
            new dev.coolbot.bot.managers.RosterVoteManager();
            Log.info("RosterVoteManager initialized");
            
            // Initialize workflow scheduler for scheduled workflows
            dev.coolbot.bot.services.ManagedSchedulerService.runStartupTask(
                    "workflow_scheduler_initialize",
                    "Workflow scheduler initialize",
                    "Load and schedule active scheduled workflows on bot startup",
                    () -> dev.coolbot.bot.services.workflow.WorkflowScheduler.getInstance().initialize());
            Log.info("WorkflowScheduler initialized");


            Runnable fnShopRunnable = FNUtils.getFnShopRunnable();



            long midnight = LocalDate.now(ZoneId.of("UTC")).atStartOfDay(ZoneId.of("UTC")).plusDays(1).plusMinutes(5).toEpochSecond();

            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                    "fn_shop_daily_recurring",
                    "Fortnite shop",
                    "Run Fortnite shop updates on the daily startup schedule",
                    fnShopRunnable,
                    midnight - now,
                    1440 * 60,
                    TimeUnit.SECONDS);
            
            // Schedule roster owner update task to run once daily at midnight UTC + 5 minutes
            Runnable rosterOwnerUpdateTask = new dev.coolbot.bot.utils.RosterOwnerUpdateTask();
            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                    "roster_owner_update_recurring",
                    "Roster owner update",
                    "Update roster owner display names on the daily startup schedule",
                    rosterOwnerUpdateTask,
                    60,
                    1440 * 60,
                    TimeUnit.SECONDS);

            // Schedule roster tags normalization (uppercase, trim, spaces→dashes, max 10 tags, 20 chars) daily
            Runnable rosterTagsNormalizationTask = new dev.coolbot.bot.utils.RosterTagsNormalizationTask();
            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                    "roster_tags_normalization_recurring",
                    "Roster tags normalization",
                    "Normalize roster tags on the daily startup schedule",
                    rosterTagsNormalizationTask,
                    120,
                    1440 * 60,
                    TimeUnit.SECONDS);

            // Schedule monthly AI credit top-up to run on 1st of each month at midnight UTC
            // Calculate delay until next 1st of month at midnight UTC
            ZonedDateTime nowForCreditReset = ZonedDateTime.now(ZoneId.of("UTC"));
            ZonedDateTime nextMonth = nowForCreditReset.withDayOfMonth(1).plusMonths(1).withHour(0).withMinute(0).withSecond(0).withNano(0);
            long delayUntilNextMonth = java.time.Duration.between(nowForCreditReset, nextMonth).getSeconds();
            long period = 30L * 24 * 60 * 60; // Approximately 30 days in seconds (will be adjusted by scheduler)
            
            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                "ai_credit_monthly_reset_recurring",
                "AI credit monthly reset",
                "Apply monthly AI credit top-up on the recurring startup schedule",
                new dev.coolbot.bot.services.AICreditMonthlyResetRunnable(),
                delayUntilNextMonth,
                period,
                TimeUnit.SECONDS
            );
            Log.info("AICreditMonthlyResetRunnable scheduled - next run in " + (delayUntilNextMonth / 3600) + " hours");

            // Schedule OpenRouter model sync to run daily at midnight UTC
            long modelSyncMidnight = LocalDate.now(ZoneId.of("UTC")).atStartOfDay(ZoneId.of("UTC")).plusDays(1).toEpochSecond();
            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                "openrouter_model_sync_recurring",
                "OpenRouter model sync",
                "Sync OpenRouter models on the daily startup schedule",
                new dev.coolbot.bot.services.OpenRouterModelSyncRunnable(),
                modelSyncMidnight - now,
                24 * 60 * 60, // Daily
                TimeUnit.SECONDS
            );
            Log.info("OpenRouterModelSyncRunnable scheduled - next run in " + ((modelSyncMidnight - now) / 3600) + " hours");

            // Weekly: refresh dashboard Auth.js users.name / users.image from Discord (linked accounts only)
            dev.coolbot.bot.services.ManagedSchedulerService.scheduleAtFixedRate(
                    "dashboard_user_discord_sync_weekly",
                    "Dashboard user profile sync",
                    "Update dashboard users collection with current Discord display name and avatar (weekly)",
                    new dev.coolbot.bot.utils.DashboardUserDiscordProfileSyncTask(),
                    TimeUnit.HOURS.toSeconds(6),
                    TimeUnit.DAYS.toSeconds(7),
                    TimeUnit.SECONDS);
            Log.info("DashboardUserDiscordProfileSyncTask scheduled every 7 days (first run after 6 hours)");
        }

        // Run initial OpenRouter model sync (don't fail startup if it fails)
        try {
            new dev.coolbot.bot.services.OpenRouterModelSyncRunnable().run();
        } catch (Exception e) {
            Log.warn("Initial OpenRouter model sync failed, will retry on schedule: " + e.getMessage());
        }





    }

    private static void configureAwtStabilityProperties() {
        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!osName.contains("windows")) {
            return;
        }

        setSystemPropertyIfMissing("sun.java2d.d3d", "false");
        setSystemPropertyIfMissing("sun.java2d.noddraw", "true");
        setSystemPropertyIfMissing("sun.java2d.opengl", "false");
        setSystemPropertyIfMissing("sun.java2d.uiScale", "1");
    }

    private static void setSystemPropertyIfMissing(String key, String value) {
        if (System.getProperty(key) == null) {
            System.setProperty(key, value);
        }
    }

    private static boolean shouldStartGui(String[] args) {
        boolean forceGui = false;
        boolean forceNoGui = false;
        for (String arg : args) {
            if (arg.equalsIgnoreCase("--gui")) {
                forceGui = true;
            } else if (arg.equalsIgnoreCase("--no-gui")
                || arg.equalsIgnoreCase("--nogui")
                || arg.equalsIgnoreCase("--headless")) {
                forceNoGui = true;
            }
        }

        if (forceGui) {
            return true;
        }
        if (forceNoGui || Boolean.getBoolean("java.awt.headless")) {
            return false;
        }

        return !GraphicsEnvironment.isHeadless();
    }


    /**
     * Creates a JDA instance with the specified configuration.
     *
     * @return the JDA instance
     */
    public static JDA createJDA() {
        JDA jda = JDABuilder.createDefault(config.getToken())
                .addEventListeners(new MessageListener())
                .addEventListeners(new ConfigListener())
                .addEventListeners(new ReadyListener())
                .addEventListeners(new VoiceChannelListener())
                .addEventListeners(new dev.coolbot.bot.listeners.OpsRealtimeVoiceHookListener())
                .addEventListeners(new AudioSessionVoiceListener())
                .addEventListeners(new StarboardListener())
                .addEventListeners(new ReactionRoleListener())
                .addEventListeners(new AutoPTTListener())
                .addEventListeners(new dev.coolbot.bot.listeners.analytics.AnalyticsEventListener(
                        userAnalyticsService = new dev.coolbot.bot.services.analytics.UserAnalyticsService(
                                scheduler,
                                2,  // Back to 2 seconds for testing
                                10000
                        )
                ))
                .addEventListeners(new SpotifyListener())
                .addEventListeners(new MiscListener())
                .addEventListeners(new dev.coolbot.bot.listeners.RealtimeGuildMemberListener())
                .addEventListeners(new OldModalListener())
                .setAudioModuleConfig(new AudioModuleConfig()
                        .withDaveSessionFactory(new JDaveSessionFactory()))
                .addEventListeners(waiter)
                .setChunkingFilter(ChunkingFilter.ALL)
                .setMemberCachePolicy(MemberCachePolicy.ALL)
                .setActivity(Activity.playing(VersionUtils.getDisplayVersion()))
                .enableIntents(GatewayIntent.MESSAGE_CONTENT)
                .enableIntents(GatewayIntent.GUILD_MEMBERS)
                .enableIntents(GatewayIntent.GUILD_MESSAGE_REACTIONS)
                .enableIntents(GatewayIntent.DIRECT_MESSAGE_REACTIONS)
                .enableIntents(GatewayIntent.GUILD_VOICE_STATES)
                .enableIntents(GatewayIntent.GUILD_PRESENCES)
                .enableCache(CacheFlag.ACTIVITY)
                .build();
        Log.info(String.format("JDA %s built", jda.hashCode()));
        primaryHash = jda.hashCode();
        return jda;
    }

    public static JDA slimJDA(String token) {
        JDA jda = JDABuilder.createDefault(token)
                .addEventListeners(new MutliJDAListener())
                .addEventListeners(new AudioSessionVoiceListener())
                .setAudioModuleConfig(new AudioModuleConfig()
                        .withDaveSessionFactory(new JDaveSessionFactory()))
                .setChunkingFilter(ChunkingFilter.ALL)
                .setMemberCachePolicy(MemberCachePolicy.ALL)
                .setActivity(Activity.playing(VersionUtils.getDisplayVersion()))
                .enableIntents(GatewayIntent.GUILD_MEMBERS)
                .enableIntents(GatewayIntent.GUILD_VOICE_STATES)
                .enableIntents(GatewayIntent.GUILD_PRESENCES)
                .enableCache(CacheFlag.ACTIVITY)
                .build();
        Log.info(String.format("JDA Slim %s built", jda.hashCode()));
        return jda;
    }

    /** A standby update JVM must not log into the old process's secondary identities before handoff. */
    private static void startSecondaryIdentitiesWhenReady() {
        if (!isReady) {
            scheduler.schedule(Bot::startSecondaryIdentitiesWhenReady, 2, TimeUnit.SECONDS);
            return;
        }
        int slot = 0;
        for (String token : config.getAdditionalTokens()) {
            slot++;
            try {
                slimJDAs.add(slimJDA(token));
            } catch (RuntimeException error) {
                Log.error("Could not start secondary JDA at configured slot " + slot
                        + " (" + error.getClass().getSimpleName() + ")");
            }
        }
    }


}
