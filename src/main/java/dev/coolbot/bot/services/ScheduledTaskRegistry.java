package dev.coolbot.bot.services;

import dev.coolbot.bot.utils.DashboardUserDiscordProfileSyncTask;
import dev.coolbot.bot.utils.ActivityMonitorRunnable;
import dev.coolbot.bot.utils.EmbeddingCreatedAtSyncRunnable;
import dev.coolbot.bot.utils.ExhangEmbedRunnable;
import dev.coolbot.bot.utils.GameMessageCleanupRunnable;
import dev.coolbot.bot.utils.KbArticleSuggestionsFromChatRunnable;
import dev.coolbot.bot.utils.RosterOwnerUpdateTask;
import dev.coolbot.bot.utils.RosterTagsNormalizationTask;
import dev.coolbot.bot.utils.RsiEnlistedDateBackfillRunnable;
import dev.coolbot.bot.utils.RsiCompareDailyRunnable;
import dev.coolbot.bot.utils.TimelineCleanupRunnable;
import dev.coolbot.bot.utils.fortnite.FNUtils;
import dev.coolbot.bot.utils.spotify.SpotifyRunnable;
import dev.coolbot.bot.services.analytics.AnalyticsCacheFlushScheduler;
import dev.coolbot.bot.services.exhang.ExhangSyncService;

import java.util.List;
import java.util.Map;

public final class ScheduledTaskRegistry {

    static {
        ManagedSchedulerService.registerTriggerableTask("spotify_sync", "Spotify sync", "Sync Spotify listening history for linked users", new SpotifyRunnable());
        ManagedSchedulerService.registerTriggerableTask("exhang_embed", "Exhang embed", "Refresh Exhang feature embeds across guilds", new ExhangEmbedRunnable());
        ManagedSchedulerService.registerTriggerableTask("exhang_site_sync", "Exhang site sync", "Pull the exec hangar open time, drift and patch info from exec.xyxyll.com now", ExhangSyncService::syncNow);
        ManagedSchedulerService.registerTriggerableTask("timeline_cleanup", "Timeline cleanup", "Clean up expired timeline entries", new TimelineCleanupRunnable());
        ManagedSchedulerService.registerTriggerableTask("activity_monitor", "Activity monitor", "Process activity monitor ticks", new ActivityMonitorRunnable());
        ManagedSchedulerService.registerTriggerableTask("rsi_compare_daily", "RSI Compare (all guilds)", "Run RSI Compare for all configured guilds and post reports", new RsiCompareDailyRunnable());
        ManagedSchedulerService.registerTriggerableTask("game_message_cleanup", "Game message cleanup", "Clean up old game-related messages", new GameMessageCleanupRunnable());
        ManagedSchedulerService.registerTriggerableTask("analytics_flush", "Analytics cache flush", "Flush dirty analytics caches to MongoDB", AnalyticsCacheFlushScheduler::flushAllCaches);
        ManagedSchedulerService.registerTriggerableTask("openrouter_model_sync", "OpenRouter model sync", "Sync available models from OpenRouter API", new OpenRouterModelSyncRunnable());
        ManagedSchedulerService.registerTriggerableTask("ai_credit_monthly_reset", "AI credit monthly reset", "Apply monthly AI credit top-up for configured guilds", new AICreditMonthlyResetRunnable());
        ManagedSchedulerService.registerTriggerableTask("kb_article_suggestions", "KB article suggestions", "Generate KB article suggestions from chat", new KbArticleSuggestionsFromChatRunnable());
        ManagedSchedulerService.registerTriggerableTask("roster_owner_update", "Roster owner update", "Update roster owner display names from Discord", new RosterOwnerUpdateTask());
        ManagedSchedulerService.registerTriggerableTask("roster_tags_normalization", "Roster tags normalization", "Normalize roster tags (uppercase, trim, format)", new RosterTagsNormalizationTask());
        ManagedSchedulerService.registerTriggerableTask("fn_shop", "Fortnite shop", "Run Fortnite shop search and post updates", FNUtils.getFnShopRunnable());
        ManagedSchedulerService.registerTriggerableTask("embedding_created_at_sync", "Embedding createdAt sync", "Set guild_message_embeddings.createdAt from guildmessages.timeCreated (by messageId)", new EmbeddingCreatedAtSyncRunnable());
        ManagedSchedulerService.registerTriggerableTask("dashboard_user_discord_sync", "Dashboard user profile sync", "Refresh dashboard users name/image from Discord for linked accounts", new DashboardUserDiscordProfileSyncTask());
        ManagedSchedulerService.registerTriggerableTask(
                "rsi_enlist_date_backfill",
                "RSI enlist date backfill",
                "Fetch Enlisted dates from RSI profiles for verified rsi_links missing rsiEnlistedAt, then rescore trust. "
                        + "Tune with RSI_ENLIST_BACKFILL_CAP and RSI_ENLIST_BACKFILL_DELAY_MS.",
                new RsiEnlistedDateBackfillRunnable());
    }

    private ScheduledTaskRegistry() {}

    public static List<Map<String, String>> listTasks() {
        return ManagedSchedulerService.listTriggerableTasks();
    }

    public static boolean runTask(String id) {
        return ManagedSchedulerService.runTriggerableTask(id);
    }

    public static boolean hasTask(String id) {
        return ManagedSchedulerService.hasTriggerableTask(id);
    }
}
