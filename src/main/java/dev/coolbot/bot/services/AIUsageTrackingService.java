package dev.coolbot.bot.services;

import dev.coolbot.bot.api.realtime.RealtimeSocketHub;
import dev.coolbot.bot.db.dbutils.AIUsageEventUtils;
import dev.coolbot.bot.db.objects.AIUsageEvent;
import dev.coolbot.bot.utils.Log;

import java.util.HashMap;
import java.util.Map;

/**
 * Service for tracking AI usage and costs.
 * Records usage events and deducts credits.
 */
public class AIUsageTrackingService {
    
    private final AICreditService creditService;
    
    public AIUsageTrackingService() {
        this.creditService = new AICreditService();
    }
    
    /**
     * Track AI usage for a text generation request.
     * 
     * @param guildId Guild ID
     * @param userId User ID
     * @param feature Feature name ("gpt", "workflow_ai")
     * @param model Model identifier
     * @param inputTokens Input tokens used
     * @param outputTokens Output tokens used
     * @param requestId Optional request correlation ID
     * @return true if credits were sufficient and deducted, false otherwise
     */
    public boolean trackUsage(String guildId, String userId, String feature, String model, 
                              int inputTokens, int outputTokens, String requestId) {
        return trackUsage(guildId, userId, feature, model, inputTokens, outputTokens, requestId, false);
    }

    public boolean trackUsage(String guildId, String userId, String feature, String model,
                              int inputTokens, int outputTokens, String requestId, boolean guildOwned) {
        try {
            int totalTokens = inputTokens + outputTokens;
            
            // Calculate costs
            double baseCost = (totalTokens / 1000.0) * AIModelCostConfig.BASE_COST_PER_1K_TOKENS;
            double multiplier = AIModelCostConfig.getMultiplier(model);
            double finalCost = baseCost * multiplier;
            double creditsUsed = guildOwned ? 0 : AIModelCostConfig.calculateCreditsUsed(totalTokens, model);
            
            // Check and deduct credits
            AICreditService.CreditCheckResult result = guildOwned ? AICreditService.CreditCheckResult.SUFFICIENT : creditService.checkAndDeductCredits(guildId, totalTokens, model);
            
            if (result != AICreditService.CreditCheckResult.SUFFICIENT) {
                Log.warn("Insufficient credits for guild " + guildId + " (needed: " + creditsUsed + ")");
                return false;
            }
            
            // Create and save usage event
            AIUsageEvent event = new AIUsageEvent(guildId, userId, feature, model);
            event.setInputTokens(inputTokens);
            event.setOutputTokens(outputTokens);
            event.setTotalTokens(totalTokens);
            event.setBaseCost(baseCost);
            event.setCostMultiplier(multiplier);
            event.setFinalCost(finalCost);
            event.setCreditsUsed(creditsUsed);
            event.setRequestId(requestId);
            
            AIUsageEventUtils.saveUsageEvent(event);
            broadcastUsageEvent(guildId, event);

            Log.debug("Tracked AI usage: guild=" + guildId + ", model=" + model + ", tokens=" + totalTokens + ", credits=" + creditsUsed);

            return true;
            
        } catch (Exception e) {
            Log.error("Error tracking AI usage: " + e.getMessage());
            Log.logStackTrace(e);
            return false;
        }
    }
    
    /**
     * Track AI usage for an image generation request (DALL-E).
     * 
     * @param guildId Guild ID
     * @param userId User ID
     * @param model Model identifier (e.g., "dall-e-2", "dall-e-3")
     * @param requestId Optional request correlation ID
     * @return true if credits were sufficient and deducted, false otherwise
     */
    public boolean trackImageUsage(String guildId, String userId, String model, String requestId, boolean guildOwned) {
        try {
            // For image models, we use 1 "token" unit (but multiplier applies)
            int tokens = 1;
            
            // Calculate costs
            double baseCost = AIModelCostConfig.BASE_COST_PER_1K_TOKENS; // Base cost for 1 "token"
            double multiplier = AIModelCostConfig.getMultiplier(model);
            double finalCost = baseCost * multiplier;
            double creditsUsed = guildOwned ? 0 : AIModelCostConfig.calculateCreditsUsed(tokens, model);
            
            // Check and deduct credits
            AICreditService.CreditCheckResult result = guildOwned ? AICreditService.CreditCheckResult.SUFFICIENT : creditService.checkAndDeductCredits(guildId, tokens, model);
            
            if (result != AICreditService.CreditCheckResult.SUFFICIENT) {
                Log.warn("Insufficient credits for guild " + guildId + " (needed: " + creditsUsed + ")");
                return false;
            }
            
            // Create and save usage event
            AIUsageEvent event = new AIUsageEvent(guildId, userId, "dalle", model);
            event.setInputTokens(0);
            event.setOutputTokens(0);
            event.setTotalTokens(tokens);
            event.setBaseCost(baseCost);
            event.setCostMultiplier(multiplier);
            event.setFinalCost(finalCost);
            event.setCreditsUsed(creditsUsed);
            event.setRequestId(requestId);
            
            AIUsageEventUtils.saveUsageEvent(event);
            broadcastUsageEvent(guildId, event);

            Log.debug("Tracked AI image usage: guild=" + guildId + ", model=" + model + ", credits=" + creditsUsed);

            return true;
            
        } catch (Exception e) {
            Log.error("Error tracking AI image usage: " + e.getMessage());
            Log.logStackTrace(e);
            return false;
        }
    }
    
    /**
     * Track embedding usage (RAG index or query). Deducts credits and saves event with feature "embeddings".
     *
     * @param guildId   Guild ID
     * @param userId    User ID (may be null for backfill; stored as "system")
     * @param model     Embedding model id (e.g. qwen/qwen3-embedding-8b)
     * @param totalTokens Tokens from embedding API response
     * @param requestId Optional correlation ID
     * @return true if credits were sufficient and deducted
     */
    public boolean trackEmbeddingUsage(String guildId, String userId, String model, int totalTokens, String requestId, boolean guildOwned) {
        if (totalTokens <= 0) {
            return true;
        }
        try {
            String effectiveUserId = userId != null ? userId : "system";
            double baseCost = (totalTokens / 1000.0) * AIModelCostConfig.BASE_COST_PER_1K_TOKENS;
            double multiplier = AIModelCostConfig.getMultiplier(model);
            double finalCost = baseCost * multiplier;
            double creditsUsed = guildOwned ? 0 : AIModelCostConfig.calculateCreditsUsed(totalTokens, model);

            AICreditService.CreditCheckResult result = guildOwned ? AICreditService.CreditCheckResult.SUFFICIENT : creditService.checkAndDeductCredits(guildId, totalTokens, model);
            if (result != AICreditService.CreditCheckResult.SUFFICIENT) {
                Log.warn("Insufficient credits for guild " + guildId + " (embedding, needed: " + creditsUsed + ")");
                return false;
            }

            AIUsageEvent event = new AIUsageEvent(guildId, effectiveUserId, "embeddings", model);
            event.setInputTokens(totalTokens);
            event.setOutputTokens(0);
            event.setTotalTokens(totalTokens);
            event.setBaseCost(baseCost);
            event.setCostMultiplier(multiplier);
            event.setFinalCost(finalCost);
            event.setCreditsUsed(creditsUsed);
            event.setRequestId(requestId);
            AIUsageEventUtils.saveUsageEvent(event);
            broadcastUsageEvent(guildId, event);
            Log.debug("Tracked embedding usage: guild=" + guildId + ", model=" + model + ", tokens=" + totalTokens);
            return true;
        } catch (Exception e) {
            Log.error("Error tracking embedding usage: " + e.getMessage());
            Log.logStackTrace(e);
            return false;
        }
    }

    /**
     * Get the credit service instance.
     */
    public AICreditService getCreditService() {
        return creditService;
    }

    /**
     * Broadcast a new usage event to dashboard WebSocket subscribers for this guild.
     */
    private static void broadcastUsageEvent(String guildId, AIUsageEvent event) {
        if (guildId == null || event == null) {
            return;
        }
        Map<String, Object> payload = new HashMap<>();
        payload.put("timestamp", event.getTimestamp());
        payload.put("feature", event.getFeature());
        payload.put("model", event.getModel());
        payload.put("totalTokens", event.getTotalTokens());
        payload.put("creditsUsed", event.getCreditsUsed());
        payload.put("userId", event.getUserId());
        payload.put("inputTokens", event.getInputTokens());
        payload.put("outputTokens", event.getOutputTokens());
        payload.put("requestId", event.getRequestId());
        RealtimeSocketHub.publishGuild(guildId, "ai.usage.new", payload);
    }
}
