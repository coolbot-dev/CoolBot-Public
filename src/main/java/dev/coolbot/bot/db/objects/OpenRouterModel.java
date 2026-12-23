package dev.coolbot.bot.db.objects;

import java.util.List;
import java.util.Map;

/**
 * Represents a model fetched from OpenRouter API.
 * Stored globally (not per-guild) since models are available to all.
 */
public class OpenRouterModel extends DBObject {

    public String id; // e.g., "openai/gpt-4"
    public String canonicalSlug; // e.g., "openai/gpt-4"
    public String name; // e.g., "GPT-4"
    public long created; // Unix timestamp
    public Pricing pricing;
    public int contextLength;
    public Architecture architecture;
    public TopProvider topProvider;
    public Object perRequestLimits; // Can be null
    public List<String> supportedParameters;
    public Object defaultParameters; // Can be null
    public String description;
    public Object expirationDate; // Can be null
    public long lastUpdated; // When we last fetched this from API

    // Calculated fields
    public double calculatedMultiplier; // Based on pricing
    public boolean isActive = true; // Whether this model is still available

    public OpenRouterModel(String id) {
        super(id);
        this.id = id;
        this.lastUpdated = System.currentTimeMillis();
    }

    public static class Pricing {
        public String prompt; // Cost per token (e.g., "0.00003")
        public String completion; // Cost per token (e.g., "0.00006")
        public String request; // Cost per request (usually "0")
        public String image; // Cost per image (usually "0")

        public double getPromptCostPerToken() {
            return Double.parseDouble(prompt);
        }

        public double getCompletionCostPerToken() {
            return Double.parseDouble(completion);
        }

        /**
         * Effective $ per 1M tokens assuming a 3:1 input-to-output token ratio.
         * Formula: (3 * input_price_per_1M + 1 * output_price_per_1M) / 4.
         */
        public double getCostPer1MTokens() {
            double promptPer1M = getPromptCostPerToken() * 1_000_000;
            double completionPer1M = getCompletionCostPerToken() * 1_000_000;
            return (3.0 * promptPer1M + completionPer1M) / 4.0;
        }
    }

    public static class Architecture {
        public String modality;
        public List<String> inputModalities;
        public List<String> outputModalities;
        public String tokenizer;
        public String instructType;
    }

    public static class TopProvider {
        public boolean isModerated;
        public int contextLength;
        public int maxCompletionTokens;
    }

    @Override
    public int getCurrentVersion() {
        return 1;
    }
}