package dev.coolbot.bot.services;

import dev.coolbot.bot.db.dbutils.OpenRouterModelUtils;
import dev.coolbot.bot.db.objects.OpenRouterModel;

import java.util.HashMap;
import java.util.Map;

/**
 * Configuration for AI model cost multipliers.
 * Credits used = (tokens * multiplier). Multiplier is normally loaded from DB (OpenRouterModel.calculatedMultiplier);
 * the static map below is only a fallback for models not in the DB (e.g. before sync).
 *
 * Baseline: 1x multiplier = BASE_COST_PER_1K_TOKENS per 1K tokens. OpenRouterModelService uses a $/1M baseline
 * to compute calculatedMultiplier when syncing (see OpenRouterModelService.BASE_COST_PER_1M_TOKENS).
 */
public class AIModelCostConfig {

    /** Cost per 1K tokens at 1x multiplier (env: AI_BASE_COST_PER_1K_TOKENS, default 0.001). */
    public static final double BASE_COST_PER_1K_TOKENS =
        Double.parseDouble(System.getProperty("AI_BASE_COST_PER_1K_TOKENS", "0.001"));

    /** Free tokens cap per month (env: AI_FREE_TOKENS_MONTHLY_CAP, default 250000). */
    public static final long FREE_TOKENS_MONTHLY_CAP =
        Long.parseLong(System.getProperty("AI_FREE_TOKENS_MONTHLY_CAP", "250000"));

    /** Fallback multipliers when model is not in DB (model id → multiplier). */
    private static final Map<String, Double> MODEL_MULTIPLIERS = new HashMap<>();

    static {
        // Free models (OpenRouter free tier, etc.) – 0 credits
        MODEL_MULTIPLIERS.put("openrouter/openrouter-free", 0.0);
        MODEL_MULTIPLIERS.put("openrouter-free", 0.0);

        // Default multipliers
        MODEL_MULTIPLIERS.put("gpt-3.5-turbo", 1.0);
        MODEL_MULTIPLIERS.put("openai/gpt-3.5-turbo", 1.0);
        MODEL_MULTIPLIERS.put("gpt-4", 2.0);
        MODEL_MULTIPLIERS.put("openai/gpt-4", 2.0);
        MODEL_MULTIPLIERS.put("claude-3-haiku", 1.0);
        MODEL_MULTIPLIERS.put("anthropic/claude-3-haiku", 1.0);
        MODEL_MULTIPLIERS.put("claude-3-opus", 3.0);
        MODEL_MULTIPLIERS.put("anthropic/claude-3-opus", 3.0);
        MODEL_MULTIPLIERS.put("google/gemini-3-flash-preview", 1.0);

        // DALL-E models (per image, not per token)
        MODEL_MULTIPLIERS.put("dall-e-2", 5.0);
        MODEL_MULTIPLIERS.put("dall-e-3", 8.0);
        MODEL_MULTIPLIERS.put("gpt-image-1", 6.0);

        // Embedding models (typically lower cost per token than chat)
        MODEL_MULTIPLIERS.put("openai/text-embedding-3-small", 0.1);
        MODEL_MULTIPLIERS.put("openai/text-embedding-3-large", 0.2);
        MODEL_MULTIPLIERS.put("qwen/qwen3-embedding-8b", 0.1);
    }
    
    /**
     * Get cost multiplier for a model.
     * Prefer the value from the DB (OpenRouterModel.calculatedMultiplier) so free models
     * (pricing 0, calculatedMultiplier 0) are always 0 even if in-memory map is stale.
     *
     * @param modelId Model identifier (OpenRouter id, e.g. "openrouter/openrouter-free")
     * @return Multiplier (0 for free models, default 1.0 if not found)
     */
    public static double getMultiplier(String modelId) {
        if (modelId == null) {
            return 1.0;
        }
        OpenRouterModel fromDb = OpenRouterModelUtils.getModelById(modelId);
        if (fromDb != null) {
            return fromDb.calculatedMultiplier;
        }
        OpenRouterModel fromDbLower = OpenRouterModelUtils.getModelById(modelId.toLowerCase());
        if (fromDbLower != null) {
            return fromDbLower.calculatedMultiplier;
        }
        return MODEL_MULTIPLIERS.getOrDefault(modelId.toLowerCase(), 1.0);
    }
    
    /**
     * Calculate final cost for a given number of tokens and model.
     * @param tokens Number of tokens used
     * @param modelId Model identifier
     * @return Final cost in credit units
     */
    public static double calculateCost(long tokens, String modelId) {
        double multiplier = getMultiplier(modelId);
        double baseCost = (tokens / 1000.0) * BASE_COST_PER_1K_TOKENS;
        return baseCost * multiplier;
    }
    
    /**
     * Calculate credits used (tokens with multiplier applied).
     * For DALL-E, this is just the multiplier (per image).
     * @param tokens Number of tokens (or 1 for DALL-E images)
     * @param modelId Model identifier
     * @return Credits used
     */
    public static double calculateCreditsUsed(long tokens, String modelId) {
        double multiplier = getMultiplier(modelId);
        // For DALL-E models, tokens is typically 1 (per image)
        if (isImageModel(modelId)) {
            return multiplier;
        }
        return tokens * multiplier;
    }
    
    /**
     * Check if model is an image generation model.
     */
    public static boolean isImageModel(String modelId) {
        if (modelId == null) return false;
        String lower = modelId.toLowerCase();
        return lower.contains("dall-e") || lower.contains("gpt-image");
    }
    
    /**
     * Add or update a model multiplier.
     */
    public static void setMultiplier(String modelId, double multiplier) {
        MODEL_MULTIPLIERS.put(modelId.toLowerCase(), multiplier);
    }
}
