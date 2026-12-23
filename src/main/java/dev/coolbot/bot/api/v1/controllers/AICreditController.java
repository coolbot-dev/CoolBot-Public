package dev.coolbot.bot.api.v1.controllers;

import com.google.gson.Gson;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.db.dbutils.AIUsageEventUtils;
import dev.coolbot.bot.db.dbutils.GuildAICreditsUtils;
import dev.coolbot.bot.db.dbutils.OpenRouterModelUtils;
import dev.coolbot.bot.db.objects.AIUsageEvent;
import dev.coolbot.bot.db.objects.CreditTransaction;
import dev.coolbot.bot.db.objects.GuildAICredits;
import dev.coolbot.bot.db.objects.OpenRouterModel;
import dev.coolbot.bot.services.AICreditService;
import dev.coolbot.bot.services.AIModelCostConfig;
import dev.coolbot.bot.services.OpenRouterModelService;
import dev.coolbot.bot.utils.GsonUtils;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AICreditController {
    private static final String URL_SLUG = "/api/v1";
    private static final Gson gson = GsonUtils.getGson();
    private final AICreditService creditService;
    
    public AICreditController() {
        this.creditService = new AICreditService();

        // Get credit balance
        Spark.get(path("/guilds/ai/credits"), this::handleGetCredits);

        // Get usage history (list of events). Path /guilds/ai/usage/history to avoid conflict with GuildAIController's GET /guilds/ai/usage which returns usageStats.
        Spark.get(path("/guilds/ai/usage/history"), this::handleGetUsage);

        // Get usage statistics
        Spark.get(path("/guilds/ai/usage/stats"), this::handleGetUsageStats);

        // Add credits (called by dashboard after Stripe payment)
        Spark.post(path("/guilds/ai/credits/add"), this::handleAddCredits);

        // Update Stripe customer mapping
        Spark.post(path("/guilds/ai/credits/update-stripe-customer"), this::handleUpdateStripeCustomer);

        // Track usage and deduct credits (called by dashboard)
        Spark.post(path("/guilds/ai/usage/track"), this::handleTrackUsage);

        // Get available AI models from OpenRouter
        Spark.get(path("/openrouter/models"), this::handleGetModels);
    }
    
    private String path(String route) {
        return URL_SLUG + route;
    }
    
    private boolean hasGuildAccess(Request request, String guildId) {
        try {
            String userIdRaw = JwtUtils.extractUserId(request);
            
            if (userIdRaw == null) {
                dev.coolbot.bot.utils.Log.warn("hasGuildAccess: No user ID provided in request");
                return false;
            }
            
            // Convert user ID to Discord ID
            String userId = ParamValidator.convertUserID(userIdRaw);
            
            // Get guild and member
            net.dv8tion.jda.api.entities.Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                dev.coolbot.bot.utils.Log.warn("hasGuildAccess: Guild not found: " + guildId);
                return false;
            }
            
            net.dv8tion.jda.api.entities.Member member = guild.getMemberById(userId);
            if (member == null) {
                dev.coolbot.bot.utils.Log.warn("hasGuildAccess: User not found in guild: " + userId + " in guild " + guildId);
                return false;
            }
            
            // Check if user has MANAGE_SERVER permission
            boolean hasPermission = member.hasPermission(net.dv8tion.jda.api.Permission.MANAGE_SERVER);
            dev.coolbot.bot.utils.Log.info("hasGuildAccess: User " + userId + " has MANAGE_SERVER permission: " + hasPermission);
            return hasPermission;
            
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.error("Error checking guild access: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * GET /guilds/ai/credits?guild={guildId}
     * Get current credit balance for a guild.
     */
    private Object handleGetCredits(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (guildId == null) {
            response.status(400);
            return ApiResponse.error("MISSING_PARAMETER", "Guild ID required", null, "/guilds/ai/credits", request);
        }
        
        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild", null, "/guilds/ai/credits", request);
        }
        
        try {
            AICreditService.CreditBalance balance = creditService.getCreditBalance(guildId);
            GuildAICredits credits = GuildAICreditsUtils.findGuildAICredits(guildId);
            
            Map<String, Object> data = new HashMap<>();
            data.put("guildId", guildId);
            data.put("freeTokensRemaining", balance.getFreeTokensRemaining());
            data.put("monthlyFreeTokenCap", creditService.getMonthlyFreeTokenCap(guildId));
            data.put("paidCredits", balance.getPaidCredits());
            data.put("totalTokensUsed", balance.getTotalTokensUsed());
            data.put("totalAvailable", balance.getTotalAvailable());
            if (credits != null) {
                data.put("freeTokensResetDate", credits.getFreeTokensResetDate());
            }
            
            return ApiResponse.success(data);
        } catch (Exception e) {
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to get credit balance: " + e.getMessage(), null, "/guilds/ai/credits", request);
        }
    }
    
    /**
     * GET /guilds/ai/usage?guild={guildId}&start={timestamp}&end={timestamp}
     * Get usage history for a guild.
     */
    private Object handleGetUsage(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (guildId == null) {
            response.status(400);
            return ApiResponse.error("MISSING_PARAMETER", "Guild ID required", null, "/guilds/ai/usage", request);
        }
        
        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild", null, "/guilds/ai/usage", request);
        }
        
        try {
            Long startTime = null;
            Long endTime = null;
            String startParam = request.queryParams("start");
            String endParam = request.queryParams("end");
            
            if (startParam != null) {
                startTime = Long.parseLong(startParam);
            }
            if (endParam != null) {
                endTime = Long.parseLong(endParam);
            }
            
            int limit = 100; // Default limit
            String limitParam = request.queryParams("limit");
            if (limitParam != null) {
                limit = Integer.parseInt(limitParam);
            }
            
            List<AIUsageEvent> events = AIUsageEventUtils.getUsageEventsByGuild(guildId, startTime, endTime, limit);
            
            return ApiResponse.success(events);
        } catch (Exception e) {
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to get usage history: " + e.getMessage(), null, "/guilds/ai/usage", request);
        }
    }
    
    /**
     * GET /guilds/ai/usage/stats?guild={guildId}
     * Get aggregated usage statistics for a guild.
     */
    private Object handleGetUsageStats(Request request, Response response) {
        String guildId = request.queryParams("guild");
        if (guildId == null) {
            response.status(400);
            return ApiResponse.error("MISSING_PARAMETER", "Guild ID required", null, "/guilds/ai/usage/stats", request);
        }
        
        if (!hasGuildAccess(request, guildId)) {
            response.status(403);
            return ApiResponse.error("ACCESS_DENIED", "No access to guild", null, "/guilds/ai/usage/stats", request);
        }
        
        try {
            // Get last 30 days of usage
            long endTime = System.currentTimeMillis();
            long startTime = endTime - (30L * 24 * 60 * 60 * 1000);
            
            List<AIUsageEvent> events = AIUsageEventUtils.getUsageEventsByGuild(guildId, startTime, endTime, 10000);
            
            // Aggregate statistics
            long totalTokens = 0;
            double totalCost = 0;
            double totalCredits = 0;
            Map<String, Long> tokensByModel = new HashMap<>();
            Map<String, Double> creditsByModel = new HashMap<>();
            Map<String, Integer> requestsByModel = new HashMap<>();
            Map<String, Double> multipliersByModel = new HashMap<>();
            
            for (AIUsageEvent event : events) {
                totalTokens += event.getTotalTokens();
                totalCost += event.getFinalCost();
                totalCredits += event.getCreditsUsed();
                
                String model = event.getModel();
                tokensByModel.put(model, tokensByModel.getOrDefault(model, 0L) + event.getTotalTokens());
                creditsByModel.put(model, creditsByModel.getOrDefault(model, 0.0) + event.getCreditsUsed());
                requestsByModel.put(model, requestsByModel.getOrDefault(model, 0) + 1);
                
                // Store multiplier for this model (from event or lookup current config)
                if (!multipliersByModel.containsKey(model)) {
                    double multiplier = event.getCostMultiplier();
                    if (multiplier <= 0) {
                        // Fallback to current config if event doesn't have multiplier
                        multiplier = AIModelCostConfig.getMultiplier(model);
                    }
                    multipliersByModel.put(model, multiplier);
                }
            }
            
            Map<String, Object> stats = new HashMap<>();
            stats.put("guildId", guildId);
            stats.put("periodStart", startTime);
            stats.put("periodEnd", endTime);
            stats.put("totalRequests", events.size());
            stats.put("totalTokens", totalTokens);
            stats.put("totalCost", totalCost);
            stats.put("totalCredits", totalCredits);
            stats.put("tokensByModel", tokensByModel);
            stats.put("creditsByModel", creditsByModel);
            stats.put("requestsByModel", requestsByModel);
            stats.put("multipliersByModel", multipliersByModel);
            
            return ApiResponse.success(stats);
        } catch (Exception e) {
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to get usage stats: " + e.getMessage(), null, "/guilds/ai/usage/stats", request);
        }
    }
    
    /**
     * POST /guilds/ai/credits/add
     * Add credits to a guild (called by dashboard after Stripe payment).
     * Body: { "guildId": "...", "amount": 1000000, "source": "...", "userId": "...", "stripePaymentIntentId": "...", "stripeSubscriptionId": "..." }
     */
    private Object handleAddCredits(Request request, Response response) {
        try {
            Map<String, Object> body = gson.fromJson(request.body(), Map.class);
            String guildId = (String) body.get("guildId");
            Double amount = ((Number) body.get("amount")).doubleValue();
            String source = (String) body.get("source");
            String userId = (String) body.get("userId");
            String stripePaymentIntentId = (String) body.get("stripePaymentIntentId");
            String stripeSubscriptionId = (String) body.get("stripeSubscriptionId");
            
            if (guildId == null || amount == null) {
                response.status(400);
                return ApiResponse.error("MISSING_PARAMETER", "guildId and amount required", null, "/guilds/ai/credits/add", request);
            }

            if (!Boolean.TRUE.equals(request.attribute("_systemAuth")) && !hasGuildAccess(request, guildId)) {
                response.status(403);
                return ApiResponse.error("ACCESS_DENIED", "No access to guild", null, "/guilds/ai/credits/add", request);
            }

            creditService.addCredits(guildId, amount, source != null ? source : "Purchase", userId, stripePaymentIntentId, stripeSubscriptionId);
            
            Map<String, Object> data = new HashMap<>();
            data.put("guildId", guildId);
            data.put("amount", amount);
            data.put("newBalance", creditService.getCreditBalance(guildId).getTotalAvailable());
            
            return ApiResponse.success(data);
        } catch (Exception e) {
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to add credits: " + e.getMessage(), null, "/guilds/ai/credits/add", request);
        }
    }
    
    /**
     * POST /guilds/ai/credits/update-stripe-customer
     * Update Stripe customer mapping for a guild.
     * Body: { "guildId": "...", "stripeCustomerId": "...", "stripeSubscriptionId": "...", "subscriptionStatus": "..." }
     */
    private Object handleUpdateStripeCustomer(Request request, Response response) {
        try {
            Map<String, Object> body = gson.fromJson(request.body(), Map.class);
            String guildId = (String) body.get("guildId");
            String stripeCustomerId = (String) body.get("stripeCustomerId");
            String stripeSubscriptionId = (String) body.get("stripeSubscriptionId");
            String subscriptionStatus = (String) body.get("subscriptionStatus");
            
            if (guildId == null) {
                response.status(400);
                return ApiResponse.error("MISSING_PARAMETER", "guildId required", null, "/guilds/ai/credits/update-stripe-customer", request);
            }

            if (!hasGuildAccess(request, guildId)) {
                response.status(403);
                return ApiResponse.error("ACCESS_DENIED", "No access to guild", null, "/guilds/ai/credits/update-stripe-customer", request);
            }
            
            // Get or create StripeCustomer record
            dev.coolbot.bot.db.objects.StripeCustomer customer = 
                dev.coolbot.bot.db.dbutils.StripeCustomerUtils.getOrCreateStripeCustomer(guildId);
            
            if (stripeCustomerId != null) {
                customer.setStripeCustomerId(stripeCustomerId);
            }
            if (stripeSubscriptionId != null) {
                customer.setStripeSubscriptionId(stripeSubscriptionId);
            }
            if (subscriptionStatus != null) {
                customer.setSubscriptionStatus(subscriptionStatus);
            }
            
            dev.coolbot.bot.db.dbutils.StripeCustomerUtils.updateStripeCustomer(customer);
            
            return ApiResponse.success(customer);
        } catch (Exception e) {
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update Stripe customer: " + e.getMessage(), null, "/guilds/ai/credits/update-stripe-customer", request);
        }
    }
    
    /**
     * POST /guilds/ai/usage/track
     * Track AI usage and deduct credits (called by dashboard).
     * Body: { "guildId": "...", "userId": "...", "feature": "...", "model": "...", "inputTokens": 100, "outputTokens": 200 }
     */
    private Object handleTrackUsage(Request request, Response response) {
        try {
            Map<String, Object> body = gson.fromJson(request.body(), Map.class);
            String guildId = (String) body.get("guildId");
            String userId = (String) body.get("userId");
            String feature = (String) body.get("feature");
            String model = (String) body.get("model");
            Integer inputTokens = ((Number) body.get("inputTokens")).intValue();
            Integer outputTokens = ((Number) body.get("outputTokens")).intValue();
            String requestId = (String) body.get("requestId");
            
            if (guildId == null || userId == null || feature == null || model == null || inputTokens == null || outputTokens == null) {
                response.status(400);
                return ApiResponse.error("MISSING_PARAMETER", "guildId, userId, feature, model, inputTokens, outputTokens required", null, "/guilds/ai/usage/track", request);
            }

            if (!hasGuildAccess(request, guildId)) {
                response.status(403);
                return ApiResponse.error("ACCESS_DENIED", "No access to guild", null, "/guilds/ai/usage/track", request);
            }
            
            // Track usage using the service
            dev.coolbot.bot.services.AIUsageTrackingService trackingService = new dev.coolbot.bot.services.AIUsageTrackingService();
            boolean tracked = trackingService.trackUsage(guildId, userId, feature, model, inputTokens, outputTokens, requestId);
            
            if (!tracked) {
                response.status(402); // Payment Required
                return ApiResponse.error("INSUFFICIENT_CREDITS", "Insufficient credits to complete this request", null, "/guilds/ai/usage/track", request);
            }
            
            Map<String, Object> data = new HashMap<>();
            data.put("guildId", guildId);
            data.put("tracked", true);
            data.put("remainingBalance", creditService.getCreditBalance(guildId).getTotalAvailable());
            
            return ApiResponse.success(data);
        } catch (Exception e) {
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to track usage: " + e.getMessage(), null, "/guilds/ai/usage/track", request);
        }
    }

    private Object handleGetModels(Request request, Response response) {
        try {
            // Ensure default models exist (for development/fallback)
            OpenRouterModelService modelService = new OpenRouterModelService();
            modelService.ensureDefaultModelsExist();

            // Only show models that support tool calls (tools + tool_choice); AI features use tool calls
            List<OpenRouterModel> models = OpenRouterModelUtils.getModelsWithToolSupport();

            // Convert to API response format
            List<Map<String, Object>> modelData = new ArrayList<>();
            for (OpenRouterModel model : models) {
                Map<String, Object> modelMap = new HashMap<>();
                modelMap.put("id", model.id);
                modelMap.put("name", model.name);
                modelMap.put("description", model.description);
                modelMap.put("contextLength", model.contextLength);

                // Pricing info
                if (model.pricing != null) {
                    Map<String, Object> pricingMap = new HashMap<>();
                    pricingMap.put("prompt", model.pricing.prompt);
                    pricingMap.put("completion", model.pricing.completion);
                    pricingMap.put("costPer1MTokens", model.pricing.getCostPer1MTokens());
                    modelMap.put("pricing", pricingMap);
                }

                modelMap.put("multiplier", model.calculatedMultiplier);

                // Architecture info
                if (model.architecture != null) {
                    Map<String, Object> archMap = new HashMap<>();
                    archMap.put("modality", model.architecture.modality);
                    archMap.put("inputModalities", model.architecture.inputModalities);
                    archMap.put("outputModalities", model.architecture.outputModalities);
                    modelMap.put("architecture", archMap);
                }

                modelMap.put("created", model.created);
                modelMap.put("lastUpdated", model.lastUpdated);

                modelData.add(modelMap);
            }

            Map<String, Object> data = new HashMap<>();
            data.put("models", modelData);
            data.put("count", modelData.size());

            return ApiResponse.success(data);
        } catch (Exception e) {
            response.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to fetch AI models: " + e.getMessage(), null, "/openrouter/models", request);
        }
    }
}
