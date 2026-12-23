package dev.coolbot.bot.interactions.commands.ai;

import com.theokanning.openai.completion.chat.*;
import com.theokanning.openai.completion.chat.ChatCompletionResult;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.db.dbutils.GuildAIConfigUtils;
import dev.coolbot.bot.db.dbutils.GuildEmbeddingUtils;
import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.GlobalAiConfigUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.GuildAIConfig;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.AIModelService;
import dev.coolbot.bot.services.ChatCompletionExecutor;
import dev.coolbot.bot.services.EmbeddingService;
import dev.coolbot.bot.services.OpenRouterServiceManager;
import dev.coolbot.bot.services.AIUsageTrackingService;
import dev.coolbot.bot.services.PendingInputResumer;
import dev.coolbot.bot.services.PendingRosterPublishResumer;
import dev.coolbot.bot.services.PendingRosterPublishStore;
import dev.coolbot.bot.services.PendingUserInputStore;
import dev.coolbot.bot.services.RagQueryRouter;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.concrete.ThreadChannel;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static dev.coolbot.bot.utils.Log.error;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class ModernGPTThread extends Thread implements PendingInputResumer, PendingRosterPublishResumer {
    private final SlashCommandContext ctx;
    private final ModalInteractionEvent modalEvent;
    private final String prompt;
    private final GuildAIConfig.AIModel selectedModel;
    private final String systemPrompt;
    private final String guildId;
    private final String userId;
    private final OpenRouterServiceManager serviceManager;
    private final AIModelService modelService;
    private final AIUsageTrackingService usageTrackingService;
    
    private List<ChatMessage> messages;
    private ThreadChannel threadChannel;
    private final int retention = 50; // Max messages to keep in memory
    private final int timeout = 300; // 5 minutes timeout

    public ModernGPTThread(SlashCommandContext ctx, String prompt, GuildAIConfig.AIModel selectedModel, 
                          String systemPrompt, String guildId, String userId,
                          OpenRouterServiceManager serviceManager, AIModelService modelService) {
        Log.info("ModernGPTThread: Constructor called with systemPrompt: " + systemPrompt);
        this.ctx = ctx;
        this.modalEvent = null;
        this.prompt = prompt;
        this.selectedModel = selectedModel;
        this.systemPrompt = systemPrompt;
        this.guildId = guildId;
        this.userId = userId;
        this.serviceManager = serviceManager;
        this.modelService = modelService;
        this.usageTrackingService = new AIUsageTrackingService();
    }
    
    public ModernGPTThread(ModalInteractionEvent modalEvent, String prompt, GuildAIConfig.AIModel selectedModel, 
                          String systemPrompt, String guildId, String userId,
                          OpenRouterServiceManager serviceManager, AIModelService modelService) {
        Log.info("ModernGPTThread: Modal constructor called with systemPrompt: " + systemPrompt);
        this.ctx = null; // No SlashCommandContext for modal
        this.modalEvent = modalEvent;
        this.prompt = prompt;
        this.selectedModel = selectedModel;
        this.systemPrompt = systemPrompt;
        this.guildId = guildId;
        this.userId = userId;
        this.serviceManager = serviceManager;
        this.modelService = modelService;
        this.usageTrackingService = new AIUsageTrackingService();
    }

    @Override
    public void run() {
        Log.info("ModernGPTThread: run() method started");
        
        TextChannel channel;
        String userEffectiveName;
        String botEffectiveName;
        Member user;
        
        if (ctx != null) {
            // Slash command context
            channel = ctx.getChannel().asTextChannel();
            userEffectiveName = ctx.getMember().getEffectiveName();
            botEffectiveName = ctx.getSelfMember().getEffectiveName();
            user = ctx.getMember();
        } else {
            // Modal interaction context
            channel = modalEvent.getChannel().asTextChannel();
            userEffectiveName = modalEvent.getMember().getEffectiveName();
            botEffectiveName = modalEvent.getGuild().getSelfMember().getEffectiveName();
            user = modalEvent.getMember();
        }
        
        messages = new ArrayList<>();
        String sysPrompt = systemPrompt;
        if (user != null) {
            String tz = UsersUtils.findUserByID(user.getId()).getTimezone();
            if (tz != null && !tz.isBlank()) {
                sysPrompt = sysPrompt + "\n- User's timezone: " + tz + ". When giving times, mention the user's local time when helpful (e.g. \"20:00 UTC (3pm your time)\").";
            }
        }
        messages.add(new SystemMessage(sysPrompt));
        
        // Debug logging
        Log.info("ModernGPTThread: Using system prompt: " + systemPrompt);

        ChatCompletionExecutor.Result result;
        try {
            result = getNextCompletion(prompt, user, List.of(), channel.getId(), null);
        } catch (Exception e) {
            String providerError = ChatCompletionExecutor.getUserVisibleProviderError(e);
            if (ctx != null) {
                ctx.getEvent().getHook().sendMessage(providerError != null ? providerError : "There was an issue with the AI service!").setEphemeral(true).queue();
            } else {
                modalEvent.getHook().sendMessage(providerError != null ? providerError : "There was an issue with the AI service!").setEphemeral(true).queue();
            }
            logStackTrace(e);
            return;
        }

        // Create thread channel
        this.threadChannel = channel.createThreadChannel(userEffectiveName + "'s conversation with " + botEffectiveName)
            .setAutoArchiveDuration(ThreadChannel.AutoArchiveDuration.TIME_1_HOUR)
            .complete();

        // If the model requested user input via modal, send message with button and wait for modal submit
        if (result.pendingUserInput != null) {
            String requestId = PendingUserInputStore.getInstance().put(
                    result.pendingUserInput, threadChannel.getId(), guildId, userId,
                    selectedModel.openRouterId, "gpt", this);
            String pendingText = result.content != null && !result.content.isBlank()
                ? result.content
                : "I need a few details from you.";
            threadChannel.sendMessage(pendingText)
                    .addComponents(ActionRow.of(Button.primary("ai_request_input:" + requestId, "Answer")))
                    .queue();
            return;
        }

        // If the model requested roster publish, show preview and Confirm/Cancel buttons
        if (result.pendingRosterPublish != null) {
            String requestId = PendingRosterPublishStore.getInstance().put(
                    result.pendingRosterPublish, threadChannel.getId(), this);
            String pendingText = result.content != null && !result.content.isBlank()
                ? result.content
                : "I prepared a roster publish preview. Confirm to publish or cancel.";
            threadChannel.sendMessage(pendingText)
                .setEmbeds(EmbedUtils.getBuilder()
                    .setTitle("Roster publish preview")
                    .setDescription(result.pendingRosterPublish.previewText)
                    .setColor(0x3498db)
                    .setFooter("Confirm to publish this roster to the channel, or cancel.")
                .build())
                    .addComponents(ActionRow.of(
                            Button.success("ai_roster_confirm_publish:" + requestId, "Publish"),
                            Button.secondary("ai_roster_cancel_publish:" + requestId, "Cancel")))
                    .queue();
            return;
        }

        // Send initial message with prompt
        threadChannel.sendMessageEmbeds(EmbedUtils.getBuilder()
                .setAuthor(userEffectiveName, user.getEffectiveAvatarUrl(), user.getEffectiveAvatarUrl())
                .setTitle("Model: `" + selectedModel.displayName + "` Prompt:")
                .setDescription("```" + prompt + "```")
                .setFooter("Say \"end\" or \"!end\" at any time to end the chat session")
                .setColor(142)
                .build()).queue();

        try {
            List<ChatMessage> finalMessages = messages;
            String messageToSend = messages.getLast().getTextContent();
            String threadChannelId = threadChannel.getId();

            if (messageToSend.length() < 2000) {
                threadChannel.sendMessage(messageToSend).queue((message1 -> {
                    persistThreadTurnToHistory(guildId, threadChannelId, systemPrompt, messages.get(1), messages.get(2), message1.getId());
                    getNextUserMessage(finalMessages, threadChannel);
                }));
            } else {
                threadChannel.sendMessage(messageToSend.substring(0, 1999)).queue();
                threadChannel.sendMessage(messageToSend.substring(1999)).queue((message1 -> {
                    persistThreadTurnToHistory(guildId, threadChannelId, systemPrompt, messages.get(1), messages.get(2), message1.getId());
                    getNextUserMessage(finalMessages, threadChannel);
                }));
            }
        } catch (Exception e) {
            threadChannel.sendMessage("There was an issue with the AI service!").queue();
            lockThread(threadChannel);
            logStackTrace(e);
        }
    }

    @Override
    public void resumeWithContent(String assistantContent) {
        if (threadChannel == null) return;
        messages.add(new AssistantMessage(assistantContent));
        if (assistantContent != null && assistantContent.length() < 2000) {
            threadChannel.sendMessage(assistantContent).queue(msg -> getNextUserMessage(messages, threadChannel));
        } else {
            String text = assistantContent != null ? assistantContent : "";
            threadChannel.sendMessage(text.length() > 1999 ? text.substring(0, 1999) : text).queue();
            if (text.length() > 1999) {
                threadChannel.sendMessage(text.substring(1999)).queue(msg -> getNextUserMessage(messages, threadChannel));
            } else {
                getNextUserMessage(messages, threadChannel);
            }
        }
    }

    @Override
    public void resumeWithResult(String message) {
        if (threadChannel == null) return;
        messages.add(new AssistantMessage(message));
        threadChannel.sendMessage(message).queue(msg -> getNextUserMessage(messages, threadChannel));
    }

    public ChatCompletionExecutor.Result getNextCompletion(String prompt, Member user, List<String> urls) {
        return getNextCompletion(prompt, user, urls, null, null);
    }

    public ChatCompletionExecutor.Result getNextCompletion(String prompt, Member user, List<String> urls, String channelId, String parentChannelId) {
        String userTimezone = UsersUtils.findUserByID(user.getId()).getTimezone();
        String botContext = "bot_context, user_id=" + user.getId() + ",user_name=" + user.getEffectiveName() + ",unix_timestamp=" + new Date().getTime()
                + (userTimezone != null && !userTimezone.isBlank() ? ", timezone=" + userTimezone + " (use for times in user's local time)" : "");
        ChatMessage message = new UserMessage(botContext + "\n" + prompt, user.getId());

        if (!urls.isEmpty()) {
            message = UserMessage.buildImageMessage(botContext + "\n" + prompt, urls.toArray(new String[0]));
        }

        messages.add(message);

        // RAG: prepend relevant context from indexed channels if embeddings enabled (feature option) and channel or parent (forum) allowed
        if (GuildAIConfigUtils.isEmbeddingsEnabled(guildId) && (channelId != null || parentChannelId != null)) {
            GuildConfig gConfig = GuildsUtils.findGuildByID(guildId);
            if (gConfig != null) {
                GuildFeature aiFeature = gConfig.getFeature(GuildFeatureType.AI);
                if (aiFeature != null) {
                    List<String> ragChannels = aiFeature.getOption("rag_channels") != null ? aiFeature.getOption("rag_channels").getValues() : null;
                    boolean ragAllowed = GuildEmbeddingUtils.isChannelOrParentInList(channelId, parentChannelId, ragChannels);
                    if (ragAllowed) {
                        List<String> embeddingChannels = aiFeature.getOption("embedding_channels") != null ? aiFeature.getOption("embedding_channels").getValues() : null;
                        List<String> allowedEmbeddingChannels = GuildEmbeddingUtils.filterChannelIdsByViewPermission(user.getGuild(), user, embeddingChannels);
                        if (!allowedEmbeddingChannels.isEmpty() && prompt != null && !prompt.isEmpty()) {
                            RagQueryRouter.Result ragRoute = RagQueryRouter.prepare(prompt, guildId, userId);
                            if (ragRoute.useRag && !ragRoute.searchQuery.isEmpty()) {
                            EmbeddingService embSvc = new EmbeddingService();
                            EmbeddingService.EmbeddingResult embResult = embSvc.embed(guildId, EmbeddingService.getEmbeddingModelForGuild(guildId), ragRoute.searchQuery);
                            if (embResult != null && embResult.getFirstEmbedding() != null) {
                                List<String> hits = GuildEmbeddingUtils.vectorSearch(guildId, embResult.getFirstEmbedding(), allowedEmbeddingChannels, 50);
                                List<String> kbHits = List.of();
                                if (gConfig.getFeature(GuildFeatureType.GUILD_KB).isEnabled()) {
                                    List<String> viewerRoleIds = user.getRoles().stream().map(role -> role.getId()).toList();
                                    kbHits = GuildKbArticleUtils.vectorSearch(guildId, embResult.getFirstEmbedding(), null, 50, viewerRoleIds);
                                }
                                if (!hits.isEmpty() || !kbHits.isEmpty()) {
                                    StringBuilder sb = new StringBuilder("Use this context only when relevant; ignore irrelevant snippets. Relevant context from this server. Ignore or downplay any details in the context that do not seem relevant to the user's question.\n");
                                    int cap = 3000;
                                    for (String h : hits) {
                                        if (sb.length() + h.length() + 2 > cap) break;
                                        sb.append("- ").append(h).append("\n");
                                    }
                                    for (String h : kbHits) {
                                        if (sb.length() + h.length() + 2 > cap) break;
                                        sb.append("[KB] ").append(h).append("\n");
                                    }
                                    String ragContext = sb.toString();
                                    ChatMessage first = messages.get(0);
                                    String existingSystem = first != null ? first.getTextContent() : null;
                                    String newSystem = (existingSystem != null && !existingSystem.isEmpty())
                                            ? (existingSystem + "\n\n" + ragContext)
                                            : ragContext;
                                    messages.set(0, new SystemMessage(newSystem));
                                }
                                if (embResult.getTotalTokens() > 0) {
                                    usageTrackingService.trackEmbeddingUsage(guildId, userId, EmbeddingService.getEmbeddingModelForGuild(guildId), embResult.getTotalTokens(), null, embResult.isGuildOwned());
                                }
                            }
                            }
                        }
                    }
                }
            }
        }

        ChatCompletionExecutor executor = new ChatCompletionExecutor(serviceManager, usageTrackingService);
        try {
            ChatCompletionExecutor.Result r = executor.completeWithTools(
                    guildId, userId, "gpt", selectedModel.openRouterId,
                    messages, selectedModel.temperature, selectedModel.maxTokens,
                    ChatCompletionExecutor.defaultWebSearchTools(),
                    ChatCompletionExecutor.defaultToolRunner(),
                    4,
                    parentChannelId,
                    user);
            if (!r.tracked) {
                if (ctx != null) {
                    ctx.getEvent().getHook().sendMessage("Insufficient AI credits. Please purchase more credits to continue using AI features.").setEphemeral(true).queue();
                } else if (modalEvent != null) {
                    modalEvent.getHook().sendMessage("Insufficient AI credits. Please purchase more credits to continue using AI features.").setEphemeral(true).queue();
                }
                throw new RuntimeException("Insufficient credits");
            }
            if (r.pendingUserInput != null) {
                return r;
            }
            if (r.lastMessage != null) {
                messages.add(r.lastMessage);
            } else {
                messages.add(new AssistantMessage(r.content));
            }
            return r;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            Log.error("Chat completion failed: " + e.getMessage());
            logStackTrace(e);
            throw new RuntimeException(e);
        }
    }

    public void getNextUserMessage(List<ChatMessage> messages, ThreadChannel threadChannel) {
        Bot.waiter.waitForEvent(
                MessageReceivedEvent.class,
                (e) -> e.getChannel().getId().equals(threadChannel.getId()) && !e.getAuthor().isBot(),
                (e) -> {
                    if (messages.size() > retention) {
                        messages.remove(1);
                    }
                    try {
                        Message message = e.getMessage();
                        String contentRaw = message.getContentRaw();
                        
                        // Check for end command
                        if (contentRaw.equalsIgnoreCase("end") || contentRaw.equalsIgnoreCase("!end")) {
                            message.reply("Goodbye!").queue();
                            throw new CommandFailedExecutionException();
                        }

                        // Check if this is an image generation request
                        dev.coolbot.bot.services.AIImageGenerationService imageService = new dev.coolbot.bot.services.AIImageGenerationService();
                        if (imageService.isImageGenerationRequest(contentRaw)) {
                            String prompt = imageService.extractImagePrompt(contentRaw);
                            if (prompt != null && !prompt.isEmpty()) {
                                if (!dev.coolbot.bot.services.AIImageGenerationService.isImageGenerationAllowedForGuild(guildId)) {
                                    message.reply("Image generation is not available on your server's current plan. Upgrade under Server settings → Billing in the dashboard.").queue();
                                    getNextUserMessage(messages, threadChannel);
                                    return;
                                }
                                // Generate image
                                var image = imageService.generateImage(
                                    prompt,
                                    "dall-e-2", // Default model
                                    "1024x1024", // Default size
                                    guildId,
                                    userId,
                                    e.getMember().getEffectiveName(),
                                    e.getMember().getEffectiveAvatarUrl()
                                );
                                
                                if (image != null) {
                                    message.replyEmbeds(image.embed()).addFiles(image.uploads()).queue((message1 -> getNextUserMessage(messages, threadChannel)));
                                    return;
                                } else {
                                    message.reply("Failed to generate image. Please check your credits or try again.").queue();
                                    // Continue waiting for next message
                                    getNextUserMessage(messages, threadChannel);
                                    return;
                                }
                            }
                        }

                        // Process AI request (no rate limiting - only credit checks)
                        threadChannel.sendTyping().queue();

                        List<String> urls = new ArrayList<>();
                        message.getAttachments().forEach(att -> {
                            if (att.getUrl().contains("png") || att.getUrl().contains("jpg") || att.getUrl().contains("webp")) {
                                urls.add(att.getUrl());
                            }
                        });

                        String parentId = threadChannel.getParentChannel() != null ? threadChannel.getParentChannel().getId() : null;
                        ChatCompletionExecutor.Result result = getNextCompletion(contentRaw, Objects.requireNonNull(e.getMember()), urls, threadChannel.getId(), parentId);

                        // If the model requested user input via modal, send message with button
                        if (result != null && result.pendingUserInput != null) {
                            String requestId = PendingUserInputStore.getInstance().put(
                                    result.pendingUserInput, threadChannel.getId(), guildId, userId,
                                    selectedModel.openRouterId, "gpt", ModernGPTThread.this);
                            String pendingText = result.content != null && !result.content.isBlank()
                                ? result.content
                                : "I need a few details from you.";
                            message.reply(pendingText)
                                    .addComponents(ActionRow.of(Button.primary("ai_request_input:" + requestId, "Answer")))
                                    .queue();
                            return;
                        }

                        // If the model requested roster publish, show preview and Confirm/Cancel buttons
                        if (result != null && result.pendingRosterPublish != null) {
                            String requestId = PendingRosterPublishStore.getInstance().put(
                                    result.pendingRosterPublish, threadChannel.getId(), ModernGPTThread.this);
                            String pendingText = result.content != null && !result.content.isBlank()
                                ? result.content
                                : "I prepared a roster publish preview. Confirm to publish or cancel.";
                            message.reply(pendingText)
                                    .addEmbeds(EmbedUtils.getBuilder()
                                            .setTitle("Roster publish preview")
                                            .setDescription(result.pendingRosterPublish.previewText)
                                            .setColor(0x3498db)
                                            .setFooter("Confirm to publish this roster to the channel, or cancel.")
                                            .build())
                                    .addComponents(ActionRow.of(
                                            Button.success("ai_roster_confirm_publish:" + requestId, "Publish"),
                                            Button.secondary("ai_roster_cancel_publish:" + requestId, "Cancel")))
                                    .queue();
                            return;
                        }

                        // Send response
                        ChatMessage messageToSend = messages.getLast();
                        String textContent = messageToSend.getTextContent();
                        
                        // Note: Usage tracking is handled in getNextCompletion()
                        // Persist this turn to ai_conversations so thread conversations are logged
                        ChatMessage userMsg = messages.get(messages.size() - 2);
                        ChatMessage assistantMsg = messages.get(messages.size() - 1);

                        if (textContent.length() < 2000) {
                            message.reply(textContent).queue((message1 -> {
                                persistThreadTurnToHistory(guildId, threadChannel.getId(), null, userMsg, assistantMsg, message1.getId());
                                getNextUserMessage(messages, threadChannel);
                            }));
                        } else {
                            message.reply(textContent.substring(0, 1999)).queue();
                            message.reply(textContent.substring(1999)).queue((message1 -> {
                                persistThreadTurnToHistory(guildId, threadChannel.getId(), null, userMsg, assistantMsg, message1.getId());
                                getNextUserMessage(messages, threadChannel);
                            }));
                        }

                    } catch (Exception ex) {
                        if (ex.getClass().equals(CommandFailedExecutionException.class)) {
                            lockThread(threadChannel);
                        } else {
                            error("An error occurred during a GPT session!");
                            logStackTrace(ex);
                            String providerError = ChatCompletionExecutor.getUserVisibleProviderError(ex);
                            threadChannel.sendMessage(providerError != null ? providerError : "The AI service timed out!").queue();
                            lockThread(threadChannel);
                        }
                    }
                },
                timeout, TimeUnit.SECONDS,
                () -> {
                    threadChannel.sendMessage(timeout + " seconds elapsed without any messages in this thread, ending session.").queue();
                    lockThread(threadChannel);
                }
        );
    }

    public void lockThread(ThreadChannel channel) {
        channel.getManager().setLocked(true).queue();
        channel.getManager().setArchived(true).queueAfter(1, TimeUnit.SECONDS, e -> {
            // Clean up any session tracking if needed
        });
    }

    /**
     * Persist a user/assistant turn to ai_conversations so /gpt thread conversations are logged
     * (same collection as @mention conversations, keyed by guildId:threadChannelId).
     */
    private static void persistThreadTurnToHistory(String guildId, String channelId, String systemPrompt,
            ChatMessage userMessage, ChatMessage assistantMessage, String assistantDiscordMessageId) {
        if (Bot.aiConversationHistoryService == null) return;
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            Bot.aiConversationHistoryService.upsertSystemPrompt(guildId, channelId, null, systemPrompt);
        }
        Bot.aiConversationHistoryService.addMessage(guildId, channelId, null, userMessage, assistantMessage, assistantDiscordMessageId);
    }
}
