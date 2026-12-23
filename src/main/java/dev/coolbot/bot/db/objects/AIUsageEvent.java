package dev.coolbot.bot.db.objects;

import java.util.UUID;

/**
 * AI usage event tracking per request.
 * Stored in collection "ai_usage_events".
 */
public class AIUsageEvent extends DBObject {
    private String guildId;
    private String userId;
    private String feature; // "gpt", "dalle", "workflow_ai"
    private String model; // Model identifier
    private int inputTokens;
    private int outputTokens;
    private int totalTokens;
    private double baseCost; // Cost before multiplier
    private double costMultiplier; // Model-specific multiplier
    private double finalCost; // baseCost * costMultiplier
    private double creditsUsed; // Tokens used with multiplier applied
    private long timestamp;
    private String requestId; // Optional correlation ID

    public AIUsageEvent() {
        super(UUID.randomUUID().toString());
        this.timestamp = System.currentTimeMillis();
    }

    public AIUsageEvent(String guildId, String userId, String feature, String model) {
        super(UUID.randomUUID().toString());
        this.guildId = guildId;
        this.userId = userId;
        this.feature = feature;
        this.model = model;
        this.timestamp = System.currentTimeMillis();
    }

    // Getters and setters
    public String getGuildId() { return guildId; }
    public void setGuildId(String guildId) { this.guildId = guildId; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public String getFeature() { return feature; }
    public void setFeature(String feature) { this.feature = feature; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public int getInputTokens() { return inputTokens; }
    public void setInputTokens(int inputTokens) { this.inputTokens = inputTokens; }

    public int getOutputTokens() { return outputTokens; }
    public void setOutputTokens(int outputTokens) { this.outputTokens = outputTokens; }

    public int getTotalTokens() { return totalTokens; }
    public void setTotalTokens(int totalTokens) { this.totalTokens = totalTokens; }

    public double getBaseCost() { return baseCost; }
    public void setBaseCost(double baseCost) { this.baseCost = baseCost; }

    public double getCostMultiplier() { return costMultiplier; }
    public void setCostMultiplier(double costMultiplier) { this.costMultiplier = costMultiplier; }

    public double getFinalCost() { return finalCost; }
    public void setFinalCost(double finalCost) { this.finalCost = finalCost; }

    public double getCreditsUsed() { return creditsUsed; }
    public void setCreditsUsed(double creditsUsed) { this.creditsUsed = creditsUsed; }

    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }

    @Override
    public int getCurrentVersion() {
        return 1;
    }
}
