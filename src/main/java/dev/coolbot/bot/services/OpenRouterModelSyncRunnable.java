package dev.coolbot.bot.services;

import dev.coolbot.bot.db.dbutils.GlobalAiConfigUtils;
import dev.coolbot.bot.db.objects.OpenRouterModel;
import dev.coolbot.bot.utils.Log;

import java.util.List;

/**
 * Scheduled task to sync OpenRouter models daily.
 */
public class OpenRouterModelSyncRunnable implements Runnable {

    private final OpenRouterModelService modelService;

    public OpenRouterModelSyncRunnable() {
        this.modelService = new OpenRouterModelService();
    }

    @Override
    public void run() {
        try {
            if (GlobalAiConfigUtils.isAiDisabled()) {
                Log.info("OpenRouter model sync skipped because CoolBot AI features are disabled globally");
                return;
            }

            List<OpenRouterModel> models = modelService.fetchModelsFromAPI();

            if (models.isEmpty()) {
                Log.warn("No models fetched from OpenRouter API - check API key and network connectivity");
                return;
            }

            modelService.updateModelsInDatabase(models);
            modelService.updateCostConfigMultipliers();
        } catch (IllegalStateException e) {
            Log.warn("OpenRouter API key not configured - skipping model sync and using defaults: " + e.getMessage());
        } catch (Exception e) {
            Log.error("Failed to sync OpenRouter models: " + e.getMessage());
            Log.logStackTrace(e);
        } finally {
            ensureDefaultModelsExist();
        }
    }

    private void ensureDefaultModelsExist() {
        try {
            modelService.ensureDefaultModelsExist();
        } catch (Exception e) {
            Log.error("Failed to ensure default models: " + e.getMessage());
        }
    }
}