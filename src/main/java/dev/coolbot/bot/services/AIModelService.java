package dev.coolbot.bot.services;

import dev.coolbot.bot.db.GlobalAiModelDefaults;
import dev.coolbot.bot.db.dbutils.GuildAIConfigUtils;
import dev.coolbot.bot.db.dbutils.OpenRouterModelUtils;
import dev.coolbot.bot.db.objects.GuildAIConfig;
import dev.coolbot.bot.db.objects.OpenRouterModel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class AIModelService {
    
    public List<GuildAIConfig.AIModel> getAvailableModels(String guildID) {
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildID);
        return config.availableModels.values().stream()
            .filter(model -> model.enabled)
            .collect(Collectors.toList());
    }

    /**
     * Sync guild's available models with OpenRouter models.
     */
    public void syncWithOpenRouterModels(String guildID) {
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildID);
        List<OpenRouterModel> openRouterModels = OpenRouterModelUtils.getTextToTextModels();

        // Clear existing models and add OpenRouter models
        config.availableModels.clear();

        for (OpenRouterModel orModel : openRouterModels) {
            GuildAIConfig.AIModel guildModel = new GuildAIConfig.AIModel(
                orModel.id,
                orModel.name != null ? orModel.name : orModel.id,
                orModel.id,
                true,
                orModel.topProvider != null ? orModel.topProvider.contextLength : 4096,
                0.7
            );

            if (orModel.supportedParameters != null && !orModel.supportedParameters.isEmpty()) {
                guildModel.parameters = new HashMap<>();
                for (String param : orModel.supportedParameters) {
                    switch (param) {
                        case "temperature":
                            guildModel.parameters.put("temperature", 0.7);
                            break;
                        case "top_p":
                            guildModel.parameters.put("top_p", 1.0);
                            break;
                        case "max_tokens":
                            guildModel.parameters.put("max_tokens", orModel.topProvider != null ?
                                orModel.topProvider.maxCompletionTokens : 4096);
                            break;
                        case "frequency_penalty":
                            guildModel.parameters.put("frequency_penalty", 0.0);
                            break;
                        case "presence_penalty":
                            guildModel.parameters.put("presence_penalty", 0.0);
                            break;
                    }
                }
            }

            config.availableModels.put(guildModel.id, guildModel);
        }

        // Ensure we have at least some default models if OpenRouter fetch failed
        if (config.availableModels.isEmpty()) {
            initializeDefaultModels(config);
        }

        config.lastModelSync = System.currentTimeMillis();
        GuildAIConfigUtils.updateGuildAIConfig(config);
    }

    /**
     * Initialize default models if OpenRouter is unavailable.
     */
    private void initializeDefaultModels(GuildAIConfig config) {
        for (GlobalAiModelDefaults.Model model : GlobalAiModelDefaults.models()) {
            config.availableModels.put(model.configId, new GuildAIConfig.AIModel(
                    model.configId,
                    model.displayName,
                    model.openRouterId,
                    true,
                    model.maxTokens,
                    model.temperature
            ));
        }
    }
    
    
    public void addCustomModel(String guildID, GuildAIConfig.AIModel model) {
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildID);
        config.availableModels.put(model.id, model);
        GuildAIConfigUtils.updateGuildAIConfig(config);
    }
    
    
    public void updateModel(String guildID, String modelId, GuildAIConfig.AIModel updatedModel) {
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildID);
        if (config.availableModels.containsKey(modelId)) {
            config.availableModels.put(modelId, updatedModel);
            GuildAIConfigUtils.updateGuildAIConfig(config);
        }
    }
    
    public void removeModel(String guildID, String modelId) {
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildID);
        config.availableModels.remove(modelId);
        GuildAIConfigUtils.updateGuildAIConfig(config);
    }
    
    public String getSystemPrompt(String guildID, String promptId) {
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildID);
        String prompt = config.customPrompts.getOrDefault(promptId, config.customPrompts.get(config.defaultSystemPrompt));
        
        // Fallback to global default prompt if none found
        if (prompt == null || prompt.isEmpty()) {
            String fallback = dev.coolbot.bot.db.dbutils.GlobalAiPromptsUtils.get(dev.coolbot.bot.db.GlobalAiPromptDefaults.KEY_DEFAULT_FALLBACK);
            return fallback != null ? fallback : "You are Cool Bot, a helpful Discord bot. Provide helpful, accurate, and friendly responses.";
        }
        
        return prompt;
    }
    
    public void updateSystemPrompt(String guildID, String promptId, String prompt) {
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildID);
        config.customPrompts.put(promptId, prompt);
        GuildAIConfigUtils.updateGuildAIConfig(config);
    }
    
    public Map<String, String> getAllPrompts(String guildID) {
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildID);
        return new HashMap<>(config.customPrompts);
    }
}
