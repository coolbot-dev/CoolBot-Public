package dev.coolbot.bot.interactions.commands.ai;

import com.theokanning.openai.completion.chat.*;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.AIModelService;
import dev.coolbot.bot.services.OpenRouterServiceManager;
import dev.coolbot.bot.db.objects.GuildAIConfig;
import dev.coolbot.bot.db.dbutils.GuildAIConfigUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.textinput.TextInput;
import net.dv8tion.jda.api.components.textinput.TextInputStyle;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.modals.Modal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public class ModernGPTCommand extends CommandBase {
    private final OpenRouterServiceManager serviceManager;
    private final AIModelService modelService;
    
    public ModernGPTCommand() {
        this.serviceManager = new OpenRouterServiceManager();
        this.modelService = new AIModelService();
    }
    
    @Override
    public void handle(SlashCommandContext ctx) {
        if (AiCommandGuard.respondIfAiDisabled(ctx)) {
            return;
        }

        String guildId = ctx.getGuild().getId();
        String userId = ctx.getAuthorId();
        
        // Get available models for this guild
        List<GuildAIConfig.AIModel> availableModels = modelService.getAvailableModels(guildId);
        
        if (availableModels.isEmpty()) {
            ctx.respondE("No AI models are available for this guild. Please contact an administrator.");
            return;
        }
        
        // Check if user provided options directly
        String prompt = ctx.getOptions("prompt") != null ? ctx.getOptions("prompt").getAsString() : null;
        String selectedModel = ctx.getOptions("model") != null ? ctx.getOptions("model").getAsString() : null;
        String selectedPrompt = ctx.getOptions("system_prompt") != null ? ctx.getOptions("system_prompt").getAsString() : null;
        
        if (prompt != null && !prompt.isEmpty()) {
            // Handle direct command execution
            processAIRequest(ctx, guildId, userId, prompt, selectedModel, selectedPrompt, availableModels);
        } else {
            // Show modal for interactive input
            showModal(ctx, availableModels);
        }
    }
    
    private void showModal(SlashCommandContext ctx, List<GuildAIConfig.AIModel> availableModels) {
        // Show modal with just the prompt input
        Modal.Builder builder = Modal.create("ai_gpt", "AI Chat");
        
        // Prompt input only
        builder.addComponents(Label.of("Your message", TextInput.create("prompt", TextInputStyle.PARAGRAPH)
                .setMinLength(5)
                .setMaxLength(2000)
                .setRequired(true)
                .setPlaceholder("Enter your message for the AI...")
                .build()));
        
        ctx.getEvent().replyModal(builder.build()).queue((hook -> Bot.waiter.waitForEvent(
                ModalInteractionEvent.class,
                (e) -> e.getModalId().equals("ai_gpt"),
                (e) -> {
                    String prompt = Objects.requireNonNull(e.getValue("prompt")).getAsString();
                    String guildId = ctx.getGuild().getId();
                    
                    // Defer reply since we'll be processing asynchronously
                    e.deferReply().setEphemeral(true).queue();
                    
                    // Process the AI request with default model and system prompt
                    processAIRequestFromModal(e, guildId, ctx.getAuthorId(), prompt, null, null, availableModels);
                },
                5L, TimeUnit.MINUTES,
                () -> {
                }
        )));
    }
    
    private void processAIRequestFromModal(ModalInteractionEvent modalEvent, String guildId, String userId, String prompt, String selectedModel, String selectedPrompt, List<GuildAIConfig.AIModel> availableModels) {
        // Get guild config to access default settings
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
        
        // Use default model if none specified (scenario "gpt" for /gpt threads)
        GuildAIConfig.AIModel selectedAIModel;
        if (selectedModel == null || selectedModel.isEmpty()) {
            String scenarioModelId = config.resolveModelForScenario("gpt");
            selectedAIModel = availableModels.stream()
                .filter(model -> model.id.equals(scenarioModelId))
                .findFirst()
                .orElse(availableModels.stream()
                    .filter(model -> model.id.equals(config.defaultModel))
                    .findFirst()
                    .orElse(availableModels.stream()
                        .filter(model -> model.enabled)
                        .findFirst()
                        .orElse(availableModels.get(0))));
        } else {
            selectedAIModel = availableModels.stream()
                .filter(model -> model.id.equals(selectedModel))
                .findFirst()
                .orElse(availableModels.get(0));
        }
        
        // Use default system prompt if none specified
        String systemPrompt;
        if (selectedPrompt == null || selectedPrompt.isEmpty()) {
            // Use the configured default system prompt
            systemPrompt = modelService.getSystemPrompt(guildId, config.defaultSystemPrompt);
        } else {
            // Get the actual prompt content using the selected prompt ID
            systemPrompt = modelService.getSystemPrompt(guildId, selectedPrompt);
        }
        
        // Update the deferred reply to show thread creation message
        modalEvent.getHook().editOriginal("A new thread will be created momentarily...").queue();
        
        // Create and start a ModernGPTThread with modal event
        ModernGPTThread thread = new ModernGPTThread(modalEvent, prompt, selectedAIModel, systemPrompt, guildId, userId, serviceManager, modelService);
        thread.start();
    }
    
    private void processAIRequest(SlashCommandContext ctx, String guildId, String userId, String prompt, String selectedModel, String selectedPrompt, List<GuildAIConfig.AIModel> availableModels) {
        // Get guild config to access default settings
        GuildAIConfig config = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
        
        // Use default model if none specified (scenario "gpt" for /gpt threads)
        GuildAIConfig.AIModel selectedAIModel;
        if (selectedModel == null || selectedModel.isEmpty()) {
            String scenarioModelId = config.resolveModelForScenario("gpt");
            selectedAIModel = availableModels.stream()
                .filter(model -> model.id.equals(scenarioModelId))
                .findFirst()
                .orElse(availableModels.stream()
                    .filter(model -> model.id.equals(config.defaultModel))
                    .findFirst()
                    .orElse(availableModels.stream()
                        .filter(model -> model.enabled)
                        .findFirst()
                        .orElse(availableModels.get(0))));
        } else {
            selectedAIModel = availableModels.stream()
                .filter(model -> model.id.equals(selectedModel))
                .findFirst()
                .orElse(availableModels.get(0));
        }
        
        // Use default system prompt if none specified
        String systemPrompt;
        if (selectedPrompt == null || selectedPrompt.isEmpty()) {
            // Use the configured default system prompt
            systemPrompt = modelService.getSystemPrompt(guildId, config.defaultSystemPrompt);
        } else {
            // Get the actual prompt content using the selected prompt ID
            systemPrompt = modelService.getSystemPrompt(guildId, selectedPrompt);
        }
        
        // Reply that thread will be created
        ctx.getEvent().reply("A new thread will be created momentarily...").setEphemeral(true).queue();
        
        // Create and start a ModernGPTThread
        ModernGPTThread thread = new ModernGPTThread(ctx, prompt, selectedAIModel, systemPrompt, guildId, userId, serviceManager, modelService);
        thread.start();
    }
    
    @Override
    public String getName() {
        return "ai gpt";
    }
    
    @Override
    public String getHelp() {
        return "Utilizes an AI model to generate responses using OpenRouter. Uses AI credits.";
    }
    
    @Override
    public String category() {
        return "AI";
    }
    
    @Override
    public List<OptionData> getOptions() {
        // Only prompt option, model and system prompt use defaults
        return List.of(
            new OptionData(OptionType.STRING, "prompt", "Your message to the AI", false),
            new OptionData(OptionType.STRING, "model", "AI model to use", false).setAutoComplete(true),
            new OptionData(OptionType.STRING, "system_prompt", "System prompt to use", false).setAutoComplete(true)
        );
    }
}
