package dev.coolbot.bot.db;

import java.util.List;

/**
 * Shared default OpenRouter model seed data used when the API or database has no model list yet.
 */
public final class GlobalAiModelDefaults {

    private static final List<Model> MODELS = List.of(
            new Model("grok-4.1-fast", "Grok 4.1 Fast", "x-ai/grok-4.1-fast", 8000, 0.7, 0.0002, 0.0005, 1.0),
            new Model("claude-sonnet-4.6", "Claude Sonnet 4.6", "anthropic/claude-sonnet-4.6", 8000, 0.7, 0.003, 0.015, 2.0),
            new Model("gpt-5.2", "GPT-5.2", "openai/gpt-5.2", 8000, 0.7, 0.00175, 0.014, 2.0)
    );

    private GlobalAiModelDefaults() {
    }

    public static List<Model> models() {
        return MODELS;
    }

    public static final class Model {
        public final String configId;
        public final String displayName;
        public final String openRouterId;
        public final int maxTokens;
        public final double temperature;
        public final double promptCost;
        public final double completionCost;
        public final double costMultiplier;

        private Model(
                String configId,
                String displayName,
                String openRouterId,
                int maxTokens,
                double temperature,
                double promptCost,
                double completionCost,
                double costMultiplier
        ) {
            this.configId = configId;
            this.displayName = displayName;
            this.openRouterId = openRouterId;
            this.maxTokens = maxTokens;
            this.temperature = temperature;
            this.promptCost = promptCost;
            this.completionCost = completionCost;
            this.costMultiplier = costMultiplier;
        }
    }
}
