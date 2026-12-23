package dev.coolbot.bot.db.objects;

import dev.coolbot.bot.db.GlobalAiModelDefaults;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class GuildAIConfig extends DBObject {
    public String guildID;
    public String defaultModel = "gpt-5.2";
    public String defaultSystemPrompt = "chat";

    /** Optional: different default model per scenario. Keys: mention, analytics, kb_draft, gpt, moderation_enrichment. If absent, use defaultModel. */
    public Map<String, String> scenarioDefaultModel;

    /** Image generation provider: "dalle" (default) or "openrouter". When "openrouter", uses same key as chat for unified billing. */
    public String imageProvider = "dalle";
    /** OpenRouter Images API model for image generation. */
    public String imageModelId;

    // Rate limiting - stored per guild, adjustable only via dashboard with owner auth
    public RateLimitConfig rateLimit;
    
    // User-configurable settings
    public Map<String, AIModel> availableModels;
    public Map<String, String> customPrompts;
    public UsageStats usageStats;
    public boolean enabled = true;
    public long lastModelSync = 0; // Timestamp of last sync with OpenRouter models

    public GuildAIConfig(String guildID) {
        super(guildID);
        this.guildID = guildID;
        this.rateLimit = new RateLimitConfig();
        this.availableModels = new HashMap<>();
        this.customPrompts = new HashMap<>();
        this.scenarioDefaultModel = new HashMap<>();
        this.usageStats = new UsageStats();
        initializeDefaultModels();
    }

    /** Resolve model id for a scenario (e.g. "mention", "analytics", "kb_draft", "gpt", "moderation_enrichment"). Falls back to defaultModel if not set. */
    public String resolveModelForScenario(String scenario) {
        if (scenarioDefaultModel != null) {
            String scenarioModel = scenarioDefaultModel.get(scenario);
            if (scenarioModel != null && !scenarioModel.isBlank()) {
                return scenarioModel;
            }
        }
        return defaultModel;
    }
    
    private void initializeDefaultModels() {
        for (GlobalAiModelDefaults.Model model : GlobalAiModelDefaults.models()) {
            availableModels.put(model.configId, new AIModel(
                    model.configId,
                    model.displayName,
                    model.openRouterId,
                    true,
                    model.maxTokens,
                    model.temperature
            ));
        }

        // Add default prompt (from global default when available)
        String defaultChat = dev.coolbot.bot.db.dbutils.GlobalAiPromptsUtils.get(dev.coolbot.bot.db.GlobalAiPromptDefaults.KEY_DEFAULT_FALLBACK);
        customPrompts.put("chat", defaultChat != null ? defaultChat : "You are Cool Bot, a helpful Discord bot. Provide helpful, accurate, and friendly responses.");
    }
    
    // Rate limit configuration - per guild, owner-adjustable via dashboard
    public static class RateLimitConfig {
        public int requestsPerMinute = 10;
        public int requestsPerHour = 50;
        public int requestsPerDay = 200;
        public boolean enabled = true;
    }
    
    public static class AIModel {
        public String id;
        public String displayName;
        public String openRouterId;
        public boolean enabled;
        public int maxTokens;
        public double temperature;
        public Map<String, Object> parameters;
        
        public AIModel(String id, String displayName, String openRouterId, boolean enabled, int maxTokens, double temperature) {
            this.id = id;
            this.displayName = displayName;
            this.openRouterId = openRouterId;
            this.enabled = enabled;
            this.maxTokens = maxTokens;
            this.temperature = temperature;
            this.parameters = new HashMap<>();
        }
    }
    
    
    public static class UsageStats {
        public int requestsToday = 0;
        public int requestsThisHour = 0;
        public int requestsThisMinute = 0;
        public long lastReset = System.currentTimeMillis();
        public Map<String, Integer> modelUsage = new HashMap<>();
        public List<Long> requestTimestamps = new ArrayList<>();
    }
}
