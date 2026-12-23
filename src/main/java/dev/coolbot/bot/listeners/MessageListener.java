package dev.coolbot.bot.listeners;

import com.theokanning.openai.completion.chat.*;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.dbutils.*;
import dev.coolbot.bot.db.objects.*;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import dev.coolbot.bot.managers.workflow.WorkflowExecutor;
import dev.coolbot.bot.managers.workflow.WorkflowService;
import dev.coolbot.bot.managers.guild.guildsync.GuildSyncMessage;
import dev.coolbot.bot.services.AIModelService;
import dev.coolbot.bot.services.ChatCompletionExecutor;
import dev.coolbot.bot.services.AIUsageTrackingService;
import dev.coolbot.bot.services.EmbeddingService;
import dev.coolbot.bot.services.GuildAIRouter;
import dev.coolbot.bot.services.OpenRouterServiceManager;
import dev.coolbot.bot.services.PendingRosterPublishStore;
import dev.coolbot.bot.services.PendingUserInputStore;
import dev.coolbot.bot.services.RagQueryRouter;
import dev.coolbot.bot.services.TicketService;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.*;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.message.MessageDeleteEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;
import org.jetbrains.annotations.NotNull;

import java.awt.*;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static dev.coolbot.bot.utils.Log.logInfo;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class MessageListener extends CBGenericListener {

    private static final int MAX_PROMPT_HISTORY_MESSAGES = 12; // 6 user/assistant pairs for mention replies
    private static final int MAX_PROMPT_HISTORY_CHARS_PER_MESSAGE = 1200;
    private static final int MAX_MENTION_RAG_CONTEXT_CHARS = 1500;

    public MessageListener() {
        super();
    }

    /**
     * Handles the process of receiving a message event.
     *
     * @param event The message received event.
     */
    public void onMessageReceived(MessageReceivedEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        User author = event.getAuthor();
        Message message = event.getMessage();
        MessageChannelUnion channel = event.getChannel();
        if(!event.isFromGuild()){
            return;
        }
        Guild guild = event.getGuild();
        if (event.isFromGuild()) {
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
            Member member = event.getMember();
            // TICKETS HANDLING BELOW
            var ticketOpt = TicketsUtils.findTicketByIdOptional(channel.getId());
            if (ticketOpt.isPresent()) {
                Ticket ticket = ticketOpt.get();
                Role ticketsRole = TicketService.resolveManagerRole(ticket, guild);
                String memberId = member.getId();
                String botId = Bot.jda.getSelfUser().getId();
                Log.debug("Ticket channel detected. ChannelID=" + channel.getId() + ", status=" + ticket.getStatus());

                boolean isInitiatorFirstMessage = ticket.getStatus() == Ticket.TicketStatus.WAITING_FIRST_RESPONSE
                        && !memberId.equals(botId)
                        && memberId.equals(ticket.getInitatiorID());

                if (isInitiatorFirstMessage) {
                    Log.debug("First response for ticket (from opener). Setting subject and sending thank you message.");
                    ticket.setSubject(message.getContentRaw());
                    var firstResponseTemplate = TicketService.resolveFirstResponseTemplate(ticket, ticketsRole);
                    TicketService.queueMessageTemplate(channel.asTextChannel(), firstResponseTemplate, java.util.List.of());
                    UsersUtils.getConfig(memberId).getStorage().removeStartedTicket(guild.getId(), ticket.getCategoryId()).updateSelf();
                    channel.asTextChannel().getManager().putMemberPermissionOverride(Long.parseLong(memberId), List.of(Permission.MESSAGE_HISTORY, Permission.VIEW_CHANNEL), List.of(Permission.MESSAGE_SEND, Permission.MESSAGE_ADD_REACTION, Permission.MESSAGE_ATTACH_FILES, Permission.MESSAGE_EMBED_LINKS)).queue();
                    ticket.setStatus(Ticket.TicketStatus.WAITING_STAFF_RESPONSE);
                } else if (!ticket.getStatus().equals(Ticket.TicketStatus.WAITING_FIRST_RESPONSE) || !author.getId().equals(botId)) {
                    Log.debug("Ticket not in WAITING_FIRST_RESPONSE or not self user. Checking user/staff roles.");
                    if (ticket.isUser(memberId)) {
                        Log.debug("Ticket user detected. Setting status to WAITING_STAFF_RESPONSE.");
                        ticket.setStatus(Ticket.TicketStatus.WAITING_STAFF_RESPONSE);
                    } else if (ticket.isStaff(memberId)) {
                        Log.debug("Ticket staff detected. Setting status to WAITING_USER_RESPONSE.");
                        ticket.setStatus(Ticket.TicketStatus.WAITING_USER_RESPONSE);
                    } else if (ticketsRole != null && member.getRoles().stream().anyMatch(r -> r.getId().equals(ticketsRole.getId()))) {
                        ticket.addStaff(memberId, member.getEffectiveName());
                        ticket.setStatus(Ticket.TicketStatus.WAITING_USER_RESPONSE);
                    } else {
                        ticket.addUser(memberId, member.getEffectiveName());
                        ticket.setStatus(Ticket.TicketStatus.WAITING_STAFF_RESPONSE);
                    }
                }

                Log.debug("Adding message to ticket and updating.");
                ticket.addMessage(new Ticket.TicketMessage(message.getId(), memberId, message.getTimeCreated(), member.getAvatarUrl(), message.getContentRaw(), message.getAttachments()));
                Ticket.TicketActivitySide activitySide = (ticketsRole != null && member.getRoles().stream().anyMatch(r -> r.getId().equals(ticketsRole.getId()))) || ticket.isStaff(memberId)
                        ? Ticket.TicketActivitySide.STAFF
                        : Ticket.TicketActivitySide.USER;
                ticket.touchActivity(memberId, activitySide);
                ticket.updateSelf();
                TicketService.publishTicketUpdated(ticket, "message_added", memberId, true);
            }
            if(message.isWebhookMessage() || message.getAuthor().isBot()){
                return;
            }
            // Message content workflow trigger (case-insensitive match on trigger_strings)
            handleMessageContentWorkflows(event);
            // GRAMMAR CORRECTION HANDLING BELOW
            String correction = handleGrammarCorrection(channel, message.getContentRaw());
            if (correction != null) {
                //message.reply(correction).queue();
            }
            GuildMessageUtils.upsertFromDiscordMessage(message, event.getMember());

            // Increase the count of messages sent by that member in that guild && LEVELING HANDLING
            try {
                GuildsUtils.addGuildMessageToUserByID(guild.getId(), author.getId());
            } catch (Exception e) {
                logStackTrace(e, guild, "MessageListener - Message Count");
            }
            indexMessageForRagIfEnabled(event, guildConfig);
            GuildFeature landminesFeature = guildConfig.getFeature(GuildFeatureType.LANDMINES);
            if (landminesFeature.isEnabled()) {
                handleLandminesFeature(guild, channel, member, message, landminesFeature);
            }
            // COUNTING HANDLING BELOW
            GuildFeature counting = guildConfig.getFeature(GuildFeatureType.COUNTING);
            if (counting.enabled && channel.getId().equals(counting.getOption("channel").getValue())) {
                var count = CountingExpression.parse(message.getContentRaw());
                if (count.isEmpty()) return;
                var previous = event.getChannel().getHistoryBefore(message.getId(), 1).complete().getRetrievedHistory();
                if (previous.isEmpty() || !previous.getFirst().getAuthor().getId().equals(event.getAuthor().getId())) {
                    try {
                        int i = count.getAsInt();
                        Log.debug("Counting: i=" + i + ", expected=" + (guildConfig.count + 1));
                        if (i == guildConfig.count + 1) {
                            message.addReaction(Emoji.fromUnicode("\u2705")).queue();
                            guildConfig.count = i;
                            guildConfig.updateSelf(false);
                        } else if (i == guildConfig.count) {
                            message.addReaction(Emoji.fromUnicode("\u274C")).queue();
                            channel.sendMessage(author.getAsMention() + " RUINED IT AT **" + guildConfig.count + "**!!! **(Can't count same number twice in a row)** start over at **1**.").queue();
                            guildConfig.count = 0;
                            guildConfig.updateSelf(false);
                            return;
                        } else {
                            message.addReaction(Emoji.fromUnicode("\u274C")).queue();
                            channel.sendMessage(author.getAsMention() + " RUINED IT AT **" + guildConfig.count + "**!!! **(Wrong number)** start over at **1**.").queue();
                            guildConfig.count = 0;
                            guildConfig.updateSelf(false);
                            return;
                        }
                    } catch (Exception e) {
                        Log.log(LogLevel.ERROR, "There was an error while handling counting!");
                        logStackTrace(e, guild, "MessageListener - Counting");
                    }
                }
            }
            // GUILD SYNC HANDLING BELOW
            try {
                if (guildConfig.syncConfig.enabledSyncChannels.get(channel.getId()) != null) {
                    Log.debug("Guild sync enabled for channel. Handling sync message.");
                    try {
                        Bot.syncManager.handle(new GuildSyncMessage(message));
                    } catch (Exception e) {
                        logStackTrace(e, guild, "MessageListener - GuildSync");
                    }
                }
            } catch (NullPointerException e) {
                logInfo(e.getMessage());
            }
        }
        // MESSAGE BASED COMMAND HANDLING BELOW
        String prefix = Bot.config.getPrefix();
        if (event.isFromGuild()) {
            prefix = GuildsUtils.getGuildPrefixByID(guild.getId());
        }
        String raw = message.getContentRaw();
        
        // Check for reply to bot message (before @mention check)
        boolean isReplyToBot = false;
        Message referencedMessage = message.getReferencedMessage();
        if (referencedMessage != null && referencedMessage.getAuthor().getId().equals(event.getJDA().getSelfUser().getId())) {
            isReplyToBot = true;
        }
        
        // Handle @mention or reply to bot
        boolean isMention = raw.contains("<@" + event.getJDA().getSelfUser().getId() + ">");
        if (isMention || isReplyToBot) {
            if(!event.isFromGuild()){
                return;
            }
            
            // Handle AI chat request (unified for @mentions and replies)
            handleAIChatRequest(event, isReplyToBot);
        }
    }

    private void indexMessageForRagIfEnabled(MessageReceivedEvent event, GuildConfig guildConfig) {
        Guild guild = event.getGuild();
        GuildFeature aiFeature = guildConfig.getFeature(GuildFeatureType.AI);
        if (GlobalAiConfigUtils.isAiDisabled(guild.getId()) || aiFeature == null || !aiFeature.isEnabled()
                || !GuildAIConfigUtils.isEmbeddingsEnabled(guild.getId())) {
            return;
        }

        FeatureOption embeddingChannelsOpt = aiFeature.getOption("embedding_channels");
        if (embeddingChannelsOpt == null) {
            return;
        }

        MessageChannelUnion channel = event.getChannel();
        String parentChannelId = (channel.getType() == ChannelType.GUILD_PUBLIC_THREAD || channel.getType() == ChannelType.GUILD_PRIVATE_THREAD)
                ? channel.asThreadChannel().getParentChannel().getId() : null;
        if (!GuildEmbeddingUtils.isChannelOrParentInList(channel.getId(), parentChannelId, embeddingChannelsOpt.getValues())) {
            return;
        }

        Message message = event.getMessage();
        String content = message.getContentRaw();
        String prefix = GuildsUtils.getGuildPrefixByID(guild.getId());
        boolean isCommand = content != null && (content.startsWith("/") || (prefix != null && !prefix.isEmpty() && content.startsWith(prefix)));
        if (content == null || content.length() < 10 || content.trim().isEmpty() || isCommand) {
            return;
        }

        String guildId = guild.getId();
        String channelId = channel.getId();
        String messageId = event.getMessageId();
        String authorId = event.getAuthor().getId();
        String model = EmbeddingService.getEmbeddingModelForGuild(guildId);
        Bot.scheduler.execute(() -> indexMessageForRag(guildId, channelId, parentChannelId, messageId, content, authorId, model));
    }

    private void indexMessageForRag(String guildId, String channelId, String parentChannelId, String messageId,
                                    String content, String authorId, String model) {
        try {
            if (GuildEmbeddingUtils.isIndexed(messageId)) {
                return;
            }

            EmbeddingService.EmbeddingResult result = new EmbeddingService().embed(guildId, model, content);
            if (result == null || result.getFirstEmbedding() == null) {
                return;
            }

            GuildEmbeddingUtils.upsert(guildId, channelId, parentChannelId, messageId, content, result.getFirstEmbedding(), System.currentTimeMillis());
            if (result.getTotalTokens() > 0) {
                new AIUsageTrackingService().trackEmbeddingUsage(guildId, authorId, model, result.getTotalTokens(), messageId, result.isGuildOwned());
            }
        } catch (Exception e) {
            Log.error("MessageListener: embedding index failed | guildId=" + guildId
                    + " channelId=" + channelId
                    + " messageId=" + messageId
                    + " userId=" + authorId
                    + " error=" + e.getMessage());
        }
    }
    
    /**
     * Dispatches message-content workflows when the message contains any configured trigger string (case-insensitive).
     */
    private void handleMessageContentWorkflows(MessageReceivedEvent event) {
        if (event == null || !event.isFromGuild()) {
            return;
        }
        Guild guild = event.getGuild();
        if (guild == null) {
            return;
        }
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return;
        }
        WorkflowService workflowService = new WorkflowService();
        // Skip entirely if this guild has no message-content workflows (avoids loading all workflows)
        if (!workflowService.hasMessageContentWorkflows(guild.getId())) {
            return;
        }
        java.util.List<Workflow> workflows = workflowService.getWorkflowsByGuild(guild.getId());
        if (workflows == null || workflows.isEmpty()) {
            return;
        }
        String rawContent = event.getMessage().getContentRaw();
        String contentLower = rawContent != null ? rawContent.toLowerCase() : "";
        for (Workflow workflow : workflows) {
            if (workflow.getType() != Workflow.WorkflowType.MESSAGE_CONTENT || !workflow.isActive()) {
                continue;
            }
            if (workflow.getNodes() == null) {
                continue;
            }
            Workflow.WorkflowNode startNode = workflow.getNodes().stream()
                    .filter(n -> "message_content_start".equals(n.getType()))
                    .findFirst()
                    .orElse(null);
            if (startNode == null || startNode.getData() == null) {
                continue;
            }
            String triggerMode = String.valueOf(startNode.getData().getOrDefault("trigger_mode", "contains_any"));
            boolean matched = "any_message".equalsIgnoreCase(triggerMode);
            if (!matched) {
                Object triggerStringsObj = startNode.getData().get("trigger_strings");
                if (!(triggerStringsObj instanceof List)) {
                    continue;
                }
                @SuppressWarnings("unchecked")
                List<?> triggerStrings = (List<?>) triggerStringsObj;
                for (Object o : triggerStrings) {
                    if (o instanceof String) {
                        String triggerStr = ((String) o).trim();
                        if (!triggerStr.isEmpty() && contentLower.contains(triggerStr.toLowerCase())) {
                            matched = true;
                            break;
                        }
                    }
                }
            }
            if (!matched) {
                continue;
            }

            List<String> requiredRoles = workflow.getRequiredRoles();
            if (requiredRoles != null && !requiredRoles.isEmpty()) {
                Member member = event.getMember();
                boolean hasRequiredRole = member != null
                        && requiredRoles.stream().anyMatch(roleId -> member.getRoles().stream().anyMatch(r -> r.getId().equals(roleId)));
                if (!hasRequiredRole) {
                    continue;
                }
            }

            try {
                WorkflowExecutionContext context = WorkflowExecutionContext.createForMessage(event, workflow, guildManager);
                new WorkflowExecutor().execute(workflow, context);
            } catch (Exception e) {
                Log.error("Message content workflow execution failed | guildId=" + guild.getId()
                        + " guildName=\"" + guild.getName() + "\""
                        + " channelId=" + event.getChannel().getId()
                        + " messageId=" + event.getMessageId()
                        + " userId=" + event.getAuthor().getId()
                        + " workflowId=" + workflow.getSnowflakeID()
                        + " error=" + e.getMessage(), e);
            }
        }
    }
    
    /**
     * Handles AI chat requests from @mentions or replies to bot messages.
     * 
     * @param event The message received event
     * @param isReply Whether this is a reply to a bot message (false = @mention)
     */
    private void handleAIChatRequest(MessageReceivedEvent event, boolean isReply) {
        Message message = event.getMessage();
        MessageChannelUnion channel = event.getChannel();
        Guild guild = event.getGuild();
        User author = event.getAuthor();

        if (GlobalAiConfigUtils.isAiDisabled(guild.getId())) {
            channel.sendMessage(GlobalAiConfigUtils.AI_DISABLED_MESSAGE).queue();
            return;
        }

        GuildConfig gConfig = GuildsUtils.findGuildByID(guild.getId());
        if (gConfig == null) {
            return;
        }
        GuildFeature aiFeature = gConfig.getFeature(GuildFeatureType.AI);
        if (aiFeature == null || !aiFeature.isEnabled()) {
            channel.sendMessage("AI chat isn't enabled for this server. An admin can enable it in **Server Settings → Edit** (AI feature).").queue();
            return;
        }

        GuildAIConfig guildAIConfig = GuildAIConfigUtils.getOrCreateGuildAIConfig(guild.getId());
        OpenRouterServiceManager serviceManager = new OpenRouterServiceManager();

        GuildAIRouter.Route aiRoute = new GuildAIRouter().routeMentionOrReply(guild.getId(), channel.getId(), message.getContentRaw());
        String modelId = guildAIConfig.resolveModelForScenario(aiRoute.getScenario());
        GuildAIConfig.AIModel aiModel = guildAIConfig.availableModels != null ? guildAIConfig.availableModels.get(modelId) : null;
        if (aiModel == null || !aiModel.enabled) {
            aiModel = guildAIConfig.availableModels != null ? guildAIConfig.availableModels.get(guildAIConfig.defaultModel) : null;
        }
        if (aiModel == null && guildAIConfig.availableModels != null && !guildAIConfig.availableModels.isEmpty()) {
            aiModel = guildAIConfig.availableModels.values().stream().filter(m -> m != null && m.enabled).findFirst().orElse(null);
        }
        List<ChatMessage> messages = new ArrayList<>();
        boolean adminChannel = aiRoute.isAdminChannel();

        // RAG: fetch relevant context from indexed channels if embeddings enabled (feature option) and channel or parent (forum) allowed
        String ragContext = null;
        if (!adminChannel && GuildAIConfigUtils.isEmbeddingsEnabled(guild.getId())) {
            if (aiFeature != null) {
                    List<String> ragChannels = aiFeature.getOption("rag_channels") != null ? aiFeature.getOption("rag_channels").getValues() : null;
                    String parentChannelId = (channel.getType() == ChannelType.GUILD_PUBLIC_THREAD || channel.getType() == ChannelType.GUILD_PRIVATE_THREAD)
                            ? channel.asThreadChannel().getParentChannel().getId() : null;
                    boolean ragAllowed = GuildEmbeddingUtils.isChannelOrParentInList(channel.getId(), parentChannelId, ragChannels);
                    if (ragAllowed) {
                        List<String> embeddingChannels = aiFeature.getOption("embedding_channels") != null ? aiFeature.getOption("embedding_channels").getValues() : null;
                        List<String> allowedEmbeddingChannels = GuildEmbeddingUtils.filterChannelIdsByViewPermission(guild, event.getMember(), embeddingChannels);
                        if (!allowedEmbeddingChannels.isEmpty()) {
                            String toEmbed = message.getContentRaw();
                            RagQueryRouter.Result ragRoute = RagQueryRouter.prepare(toEmbed != null ? toEmbed : "", guild.getId(), author.getId());
                            if (ragRoute.useRag && !ragRoute.searchQuery.isEmpty()) {
                                EmbeddingService embSvc = new EmbeddingService();
                                EmbeddingService.EmbeddingResult embResult = embSvc.embed(guild.getId(), EmbeddingService.getEmbeddingModelForGuild(guild.getId()), ragRoute.searchQuery);
                                if (embResult != null && embResult.getFirstEmbedding() != null) {
                                    List<String> hits = GuildEmbeddingUtils.vectorSearch(guild.getId(), embResult.getFirstEmbedding(), allowedEmbeddingChannels, 50);
                                    List<String> kbHits = List.of();
                                    if (gConfig.getFeature(GuildFeatureType.GUILD_KB).isEnabled()) {
                                        List<String> viewerRoleIds = event.getMember() != null
                                                ? event.getMember().getRoles().stream().map(role -> role.getId()).toList()
                                                : List.of();
                                        kbHits = GuildKbArticleUtils.vectorSearch(guild.getId(), embResult.getFirstEmbedding(), null, 50, viewerRoleIds);
                                    }
                                    if (!hits.isEmpty() || !kbHits.isEmpty()) {
                                        StringBuilder sb = new StringBuilder("Use this context only when relevant; ignore irrelevant snippets. Relevant context from this server. Ignore or downplay any details in the context that do not seem relevant to the user's question.\n");
                                        int cap = MAX_MENTION_RAG_CONTEXT_CHARS;
                                        for (String h : hits) {
                                            if (sb.length() + h.length() + 2 > cap) break;
                                            sb.append("- ").append(h).append("\n");
                                        }
                                        for (String h : kbHits) {
                                            if (sb.length() + h.length() + 2 > cap) break;
                                            sb.append("[KB] ").append(h).append("\n");
                                        }
                                        ragContext = sb.toString();
                                    }
                                    if (embResult.getTotalTokens() > 0) {
                                        new AIUsageTrackingService().trackEmbeddingUsage(guild.getId(), author.getId(), EmbeddingService.getEmbeddingModelForGuild(guild.getId()), embResult.getTotalTokens(), null, embResult.isGuildOwned());
                                    }
                            }
                            }
                        }
                    }
            }
        }

        // System message (short admin agent prompt in admin channels; mention_reply otherwise).
        String basePrompt;
        if (aiRoute.useAdminPrompt()) {
            basePrompt = dev.coolbot.bot.db.dbutils.GlobalAiPromptsUtils.get(dev.coolbot.bot.db.GlobalAiPromptDefaults.KEY_ADMIN_CHANNEL_AGENT);
            if (basePrompt == null || basePrompt.isBlank()) {
                basePrompt = dev.coolbot.bot.db.GlobalAiPromptDefaults.getDefault(dev.coolbot.bot.db.GlobalAiPromptDefaults.KEY_ADMIN_CHANNEL_AGENT);
            }
        } else {
            basePrompt = dev.coolbot.bot.db.dbutils.GlobalAiPromptsUtils.get(dev.coolbot.bot.db.GlobalAiPromptDefaults.KEY_MENTION_REPLY);
            if (basePrompt == null || basePrompt.isBlank()) {
                basePrompt = dev.coolbot.bot.db.GlobalAiPromptDefaults.getDefault(dev.coolbot.bot.db.GlobalAiPromptDefaults.KEY_MENTION_REPLY);
            }
        }
        String systemText = basePrompt != null ? basePrompt : "";
        if (ragContext != null && !ragContext.isEmpty()) {
            systemText = systemText + "\n\n" + ragContext;
        }
        String userTimezone = UsersUtils.findUserByID(author.getId()).getTimezone();
        if (userTimezone != null && !userTimezone.isBlank()) {
            systemText = systemText + "\n- User's timezone: " + userTimezone + ". When giving times (e.g. peak hours, roster start), mention the user's local time when helpful (e.g. \"20:00 UTC (3pm your time)\").";
        }
        messages.add(new SystemMessage(systemText));

        // Retrieve conversation history only when explicitly replying to a previous bot message.
        // Plain @mentions in a channel start a fresh conversation key.
        String conversationKey = guild.getId() + ":" + channel.getId();
        boolean continueConversation = false;
        if (Bot.aiConversationHistoryService != null) {
            String referencedBotMessageId = (isReply && message.getReferencedMessage() != null)
                    ? message.getReferencedMessage().getId()
                    : null;
            continueConversation = referencedBotMessageId != null && !referencedBotMessageId.isBlank();
            if (continueConversation) {
                conversationKey = Bot.aiConversationHistoryService.resolveConversationKey(guild.getId(), channel.getId(), referencedBotMessageId);
            } else {
                conversationKey = guild.getId() + ":" + channel.getId() + ":" + message.getId();
            }
            Bot.aiConversationHistoryService.upsertSystemPrompt(guild.getId(), channel.getId(), conversationKey, systemText);
            if (continueConversation) {
                List<ChatMessage> history = Bot.aiConversationHistoryService.getHistoryByConversationKey(conversationKey);
                if (!history.isEmpty()) {
                    List<ChatMessage> compactHistory = compactHistoryForPrompt(history, adminChannel);
                    messages.addAll(compactHistory);
                    Log.info("Loaded " + history.size() + " history messages (using " + compactHistory.size()
                            + " compacted) for conversation history key=" + conversationKey);
                }
            }
        }
        
        // Add referenced message if present (and not already in history)
        Message referencedMessage = message.getReferencedMessage();
        String context = "bot_context:{u=%s,t=%d,z=%s}\n";
        if (referencedMessage != null && !isReply) {
            // Only add referenced message if it's not a reply to bot (to avoid duplication)
            String referencedContent = referencedMessage.getContentRaw();
            String referencedTimezone = null;
            try {
                referencedTimezone = UsersUtils.findUserByID(referencedMessage.getAuthor().getId()).getTimezone();
            } catch (Exception ignored) {}
            if (referencedTimezone == null || referencedTimezone.isBlank()) referencedTimezone = "unknown";
            referencedContent = String.format(
                    context,
                    referencedMessage.getAuthor().getId(),
                    referencedMessage.getTimeCreated().toEpochSecond(),
                    referencedTimezone) + referencedContent;
            messages.add(new UserMessage(referencedContent));
        }
        
        // Process file attachments (images)
        List<String> imageUrls = new ArrayList<>();
        message.getAttachments().forEach(attachment -> {
            String url = attachment.getUrl();
            String contentType = attachment.getContentType();
            // Check for image types
            if (contentType != null && (contentType.startsWith("image/") || url.contains(".png") || url.contains(".jpg") || 
                    url.contains(".jpeg") || url.contains(".webp") || url.contains(".gif"))) {
                imageUrls.add(url);
            }
        });
        
        // Check if this is an image generation request
        dev.coolbot.bot.services.AIImageGenerationService imageService = new dev.coolbot.bot.services.AIImageGenerationService();
        if (imageService.isImageGenerationRequest(message.getContentRaw())) {
            String prompt = imageService.extractImagePrompt(message.getContentRaw());
            if (prompt != null && !prompt.isEmpty()) {
                if (!dev.coolbot.bot.services.AIImageGenerationService.isImageGenerationAllowedForGuild(guild.getId())) {
                    message.reply("Image generation is not available on your server's current plan. Upgrade under Server settings → Billing in the dashboard.").queue();
                    return;
                }
                // Generate image
                var image = imageService.generateImage(
                    prompt,
                    "dall-e-2", // Default model
                    "1024x1024", // Default size
                    guild.getId(),
                    author.getId(),
                    author.getName(),
                    author.getAvatarUrl()
                );
                
                if (image != null) {
                    message.replyEmbeds(image.embed()).addFiles(image.uploads()).queue();
                    return;
                } else {
                    message.reply("Failed to generate image. Please check your credits or try again.").queue();
                    return;
                }
            }
        }
        
        // Add current user message (with image attachments if present)
        String userMessageContent = String.format(
                context,
                message.getAuthor().getId(),
                message.getTimeCreated().toEpochSecond(),
                (userTimezone != null && !userTimezone.isBlank()) ? userTimezone : "unknown") + message.getContentRaw();
        
        ChatMessage userMessage;
        if (!imageUrls.isEmpty()) {
            // Use image message if attachments present
            userMessage = UserMessage.buildImageMessage(userMessageContent, imageUrls.toArray(new String[0]));
        } else {
            userMessage = new UserMessage(userMessageContent);
        }
        messages.add(userMessage);
        
        channel.sendTyping().queue();
        ChatCompletionExecutor executor = new ChatCompletionExecutor();
        ChatCompletionExecutor.Result r;
        try {
            Log.info("[MessageListener] AI mention/reply start guild=" + guild.getId()
                + " channel=" + channel.getId()
                + " user=" + author.getId()
                + " isReply=" + isReply
                + " intent=" + aiRoute.getIntent()
                + " scenario=" + aiRoute.getScenario());
            r = executor.completeWithTools(
                    guild.getId(), author.getId(), aiRoute.getScenario(), aiModel.openRouterId,
                    messages, aiModel.temperature, aiModel.maxTokens,
                    ChatCompletionExecutor.defaultWebSearchTools(),
                    ChatCompletionExecutor.defaultToolRunner(),
                    4,
                    channel.getId(),
                    event.getMember());
            Log.info("[MessageListener] AI mention/reply success guild=" + guild.getId()
                + " channel=" + channel.getId()
                + " user=" + author.getId()
                + " tracked=" + r.tracked
                + " contentLength=" + (r.content != null ? r.content.length() : 0)
                + " requestId=" + r.requestId);
        } catch (Exception e) {
            Log.error("AI chat completion failed: " + e.getMessage());
            logStackTrace(e);
            String providerError = ChatCompletionExecutor.getUserVisibleProviderError(e);
            message.reply(providerError != null ? providerError : "Failed to get AI response. Please try again.").queue();
            return;
        }
        if (!r.tracked) {
            message.reply("Insufficient AI credits. Please purchase more credits to continue using AI features.").queue();
            return;
        }

        ChatMessage lastUserMessage = messages.get(messages.size() - 1);
        String finalConversationKey = conversationKey;

        if (r.pendingUserInput != null) {
            String pendingText = r.content != null && !r.content.isBlank()
                ? r.content
                : "I need a few details from you before I can continue.";

            if (Bot.aiConversationHistoryService != null) {
                Bot.aiConversationHistoryService.addMessage(
                    guild.getId(),
                    channel.getId(),
                    finalConversationKey,
                    lastUserMessage,
                    new AssistantMessage(pendingText),
                    null);
            }

            String requestId = PendingUserInputStore.getInstance().put(
                r.pendingUserInput,
                channel.getId(),
                guild.getId(),
                author.getId(),
                aiModel.openRouterId,
                aiRoute.getScenario(),
                assistantContent -> {
                String out = (assistantContent != null && !assistantContent.isBlank())
                    ? assistantContent
                    : "I couldn't generate a follow-up response. Please try again.";
                if (Bot.aiConversationHistoryService != null) {
                    Bot.aiConversationHistoryService.addMessage(
                        guild.getId(),
                        channel.getId(),
                        finalConversationKey,
                        new UserMessage("User submitted requested input via modal."),
                        new AssistantMessage(out),
                        null);
                }
                channel.sendMessage(out).queue(sent -> {
                    if (Bot.aiConversationHistoryService != null) {
                        Bot.aiConversationHistoryService.linkAssistantMessageToConversation(
                            sent.getId(), finalConversationKey, guild.getId(), channel.getId());
                    }
                });
                });
            message.reply(pendingText)
                .addComponents(ActionRow.of(Button.primary("ai_request_input:" + requestId, "Answer")))
                .queue(sent -> {
                    if (Bot.aiConversationHistoryService != null) {
                        Bot.aiConversationHistoryService.linkAssistantMessageToConversation(
                            sent.getId(), finalConversationKey, guild.getId(), channel.getId());
                    }
                });
            return;
        }

        if (r.pendingRosterPublish != null) {
            String pendingText = r.content != null && !r.content.isBlank()
                ? r.content
                : "I prepared a roster publish preview. Confirm to publish or cancel.";

            if (Bot.aiConversationHistoryService != null) {
                Bot.aiConversationHistoryService.addMessage(
                    guild.getId(),
                    channel.getId(),
                    finalConversationKey,
                    lastUserMessage,
                    new AssistantMessage(pendingText),
                    null);
            }

            String requestId = PendingRosterPublishStore.getInstance().put(
                r.pendingRosterPublish,
                channel.getId(),
                outcome -> {
                    String out = outcome != null ? outcome : "Done.";
                    if (Bot.aiConversationHistoryService != null) {
                        Bot.aiConversationHistoryService.addMessage(
                            guild.getId(),
                            channel.getId(),
                            finalConversationKey,
                            new UserMessage("User completed roster publish confirmation."),
                            new AssistantMessage(out),
                            null);
                    }
                    channel.sendMessage(out).queue(sent -> {
                        if (Bot.aiConversationHistoryService != null) {
                            Bot.aiConversationHistoryService.linkAssistantMessageToConversation(
                                sent.getId(), finalConversationKey, guild.getId(), channel.getId());
                        }
                    });
                });
            message.reply(pendingText)
                .addEmbeds(EmbedUtils.getBuilder()
                    .setTitle("Roster publish preview")
                    .setDescription(r.pendingRosterPublish.previewText)
                    .setColor(0x3498db)
                    .setFooter("Confirm to publish this roster to the channel, or cancel.")
                    .build())
                .addComponents(ActionRow.of(
                    Button.success("ai_roster_confirm_publish:" + requestId, "Publish"),
                    Button.secondary("ai_roster_cancel_publish:" + requestId, "Cancel")))
                .queue(sent -> {
                    if (Bot.aiConversationHistoryService != null) {
                        Bot.aiConversationHistoryService.linkAssistantMessageToConversation(
                            sent.getId(), finalConversationKey, guild.getId(), channel.getId());
                    }
                });
            return;
        }

        ChatMessage assistantForHistory = r.lastMessage != null ? r.lastMessage : new AssistantMessage(r.content);

        // Persist conversation immediately so it's tracked even if the Discord reply fails or callback errors
        if (Bot.aiConversationHistoryService != null) {
            Bot.aiConversationHistoryService.addMessage(
                    guild.getId(),
                    channel.getId(),
                    finalConversationKey,
                    lastUserMessage,
                    assistantForHistory,
                    null);
        }

        message.reply(r.content).queue(
                sent -> {
                    if (Bot.aiConversationHistoryService != null) {
                        Bot.aiConversationHistoryService.linkAssistantMessageToConversation(
                                sent.getId(), finalConversationKey, guild.getId(), channel.getId());
                    }
                },
                error -> Log.warn("Failed to send AI mention reply message: " + error.getMessage()));
    }

    /**
     * Handles grammar correction by detecting common homophone mistakes.
     * Returns the correct word if a mistake is found, null otherwise.
     */
    private String handleGrammarCorrection(MessageChannelUnion channel, String messageContent) {
        if (messageContent == null || messageContent.trim().isEmpty()) {
            return null;
        }
        
        // Skip if message is too short (less than 3 words)
        String[] words = messageContent.trim().split("\\s+");
        if (words.length < 3) {
            return null;
        }
        
        String lowerContent = messageContent.toLowerCase();
        String[] lowerWords = lowerContent.split("\\s+");
        
        // Check each word position for mistakes
        for (int i = 0; i < lowerWords.length - 1; i++) {
            String word = lowerWords[i];
            String nextWord = lowerWords[i + 1];
            
            // Helper checks (inline)
            boolean looksLikeVerb = nextWord.length() >= 3 && 
                (nextWord.endsWith("ing") || nextWord.endsWith("ed") || nextWord.endsWith("es") || 
                 (nextWord.endsWith("s") && !nextWord.endsWith("ss") && !nextWord.endsWith("us")));
            
            boolean looksLikeNoun = false;
            if (i > 0) {
                String prev = lowerWords[i - 1];
                // Common determiners indicate a noun follows
                if (prev.matches("\\b(the|a|an|this|that|these|those|my|your|his|her|its|our|their|some|any|each|every|all|both|few|many|most|other|another|such|what|which|whose)\\b")) {
                    looksLikeNoun = true;
                }
            }
            if (!looksLikeNoun) {
                // Common noun endings
                looksLikeNoun = nextWord.endsWith("tion") || nextWord.endsWith("sion") || 
                               nextWord.endsWith("ness") || nextWord.endsWith("ment") || 
                               nextWord.endsWith("ity") || nextWord.endsWith("er") || 
                               nextWord.endsWith("or") || nextWord.endsWith("ist") || 
                               nextWord.endsWith("ism");
            }
            
            // there/their/they're patterns
            if (word.equals("there")) {
                // "there" + verb (especially -ing like "rebranding") = should be "they're"
                if (looksLikeVerb) {
                    return "they're";
                }
                // "there" + noun = should be "their"
                if (looksLikeNoun) {
                    return "their";
                }
                // "there" + common noun words
                if (nextWord.matches("\\b(car|house|home|room|door|window|wall|floor|ceiling|roof|bed|chair|table|desk|computer|laptop|phone|keyboard|mouse|screen|monitor|tv|radio|speaker|headphone|microphone|camera|picture|photo|image|video|movie|film|show|series|episode|season|book|novel|story|tale|poem|song|music|album|artist|band|singer|musician|actor|actress|director|producer|writer|author|poet|painter|sculptor|artist|designer|architect|engineer|scientist|doctor|nurse|teacher|student|professor|researcher|scholar|expert|specialist|professional|worker|employee|employer|boss|manager|supervisor|director|executive|president|vice|secretary|assistant|helper|volunteer|intern|trainee|apprentice|beginner|novice|amateur|master|veteran|name|idea|plan|project|task|job|work|business|company|organization|team|group|person|people|man|woman|child|children|boy|girl|friend|family|parent|mother|father|sister|brother|son|daughter|wife|husband|partner|colleague|neighbor|stranger|enemy|ally|foe|rival|competitor|opponent|adversary|champion|hero|villain|protagonist|antagonist|character|personality|traits|qualities|features|characteristics|attributes|properties|elements|components|parts|pieces|sections|segments|divisions|categories|types|kinds|sorts|varieties|classes|groups|sets|collections|assemblies|gatherings|meetings|conferences|seminars|workshops|lectures|presentations|speeches|talks|discussions|conversations|dialogues|monologues|interviews|debates|arguments|disputes|conflicts|disagreements|agreements|compromises|settlements|resolutions|solutions|answers|responses|replies|reactions|feedback|comments|remarks|observations|notes|records|documents|files|folders|directories|paths|routes|ways|methods|approaches|strategies|tactics|techniques|procedures|processes|systems|structures|frameworks|models|designs|plans|schemes|programs|applications|software|hardware|equipment|tools|instruments|devices|machines|engines|motors|generators|transformers|converters|adapters|connectors|wires|cables|chords|strings|keys|buttons|switches|controls|handles|knobs|dials|gauges|meters|sensors|detectors|scanners|readers|writers|printers|displays|screens|monitors|projectors|cameras|recorders|players|speakers|headphones|microphones|amplifiers|receivers|transmitters|antennas|satellites|radios|televisions|computers|laptops|tablets|phones|smartphones|watches|clocks|timers|alarms|reminders|notifications|messages|emails|letters|postcards|packages|boxes|containers|bags|sacks|pouches|pockets|wallets|purses|handbags|backpacks|suitcases|luggage|bags|cases|covers|wrappers|envelopes|folders|binders|notebooks|journals|diaries|calendars|schedules|timetables|agendas|programs|itineraries|routes|maps|charts|graphs|diagrams|illustrations|drawings|sketches|paintings|pictures|photos|images|videos|movies|films|shows|series|episodes|seasons|books|novels|stories|tales|poems|songs|music|albums|artists|bands|singers|musicians|actors|actresses|directors|producers|writers|authors|poets|painters|sculptors|artists|designers|architects|engineers|scientists|doctors|nurses|teachers|students|professors|researchers|scholars|experts|specialists|professionals|workers|employees|employers|bosses|managers|supervisors|directors|executives|presidents|vices|secretaries|assistants|helpers|volunteers|interns|trainees|apprentices|beginners|novices|amateurs|masters|veterans)\\b")) {
                    return "their";
                }
            }
            if (word.equals("their")) {
                // "their" + verb = should be "they're"
                if (looksLikeVerb) {
                    return "they're";
                }
            }
            if (word.equals("they're") || word.equals("theyre")) {
                // "they're" + noun = should be "their"
                if (looksLikeNoun || nextWord.matches("\\b(car|house|home|room|door|window|wall|floor|ceiling|roof|bed|chair|table|desk|computer|laptop|phone|keyboard|mouse|screen|monitor|tv|radio|speaker|headphone|microphone|camera|picture|photo|image|video|movie|film|show|series|episode|season|book|novel|story|tale|poem|song|music|album|artist|band|singer|musician|actor|actress|director|producer|writer|author|poet|painter|sculptor|artist|designer|architect|engineer|scientist|doctor|nurse|teacher|student|professor|researcher|scholar|expert|specialist|professional|worker|employee|employer|boss|manager|supervisor|director|executive|president|vice|secretary|assistant|helper|volunteer|intern|trainee|apprentice|beginner|novice|amateur|master|veteran|name|idea|plan|project|task|job|work|business|company|organization|team|group|person|people|man|woman|child|children|boy|girl|friend|family|parent|mother|father|sister|brother|son|daughter|wife|husband|partner|colleague|neighbor|stranger|enemy|ally|foe|rival|competitor|opponent|adversary|champion|hero|villain|protagonist|antagonist|character|personality|traits|qualities|features|characteristics|attributes|properties|elements|components|parts|pieces|sections|segments|divisions|categories|types|kinds|sorts|varieties|classes|groups|sets|collections|assemblies|gatherings|meetings|conferences|seminars|workshops|lectures|presentations|speeches|talks|discussions|conversations|dialogues|monologues|interviews|debates|arguments|disputes|conflicts|disagreements|agreements|compromises|settlements|resolutions|solutions|answers|responses|replies|reactions|feedback|comments|remarks|observations|notes|records|documents|files|folders|directories|paths|routes|ways|methods|approaches|strategies|tactics|techniques|procedures|processes|systems|structures|frameworks|models|designs|plans|schemes|programs|applications|software|hardware|equipment|tools|instruments|devices|machines|engines|motors|generators|transformers|converters|adapters|connectors|wires|cables|chords|strings|keys|buttons|switches|controls|handles|knobs|dials|gauges|meters|sensors|detectors|scanners|readers|writers|printers|displays|screens|monitors|projectors|cameras|recorders|players|speakers|headphones|microphones|amplifiers|receivers|transmitters|antennas|satellites|radios|televisions|computers|laptops|tablets|phones|smartphones|watches|clocks|timers|alarms|reminders|notifications|messages|emails|letters|postcards|packages|boxes|containers|bags|sacks|pouches|pockets|wallets|purses|handbags|backpacks|suitcases|luggage|bags|cases|covers|wrappers|envelopes|folders|binders|notebooks|journals|diaries|calendars|schedules|timetables|agendas|programs|itineraries|routes|maps|charts|graphs|diagrams|illustrations|drawings|sketches|paintings|pictures|photos|images|videos|movies|films|shows|series|episodes|seasons|books|novels|stories|tales|poems|songs|music|albums|artists|bands|singers|musicians|actors|actresses|directors|producers|writers|authors|poets|painters|sculptors|artists|designers|architects|engineers|scientists|doctors|nurses|teachers|students|professors|researchers|scholars|experts|specialists|professionals|workers|employees|employers|bosses|managers|supervisors|directors|executives|presidents|vices|secretaries|assistants|helpers|volunteers|interns|trainees|apprentices|beginners|novices|amateurs|masters|veterans)\\b")) {
                    return "their";
                }
            }
            
            // to/too/two patterns
            if (word.equals("to")) {
                // "to" + adjective = should be "too"
                if (nextWord.matches("\\b(much|many|big|small|long|short|fast|slow|high|low|wide|narrow|thick|thin|heavy|light|strong|weak|hard|soft|rough|smooth|sharp|dull|bright|dark|loud|quiet|hot|cold|warm|cool|wet|dry|clean|dirty|new|old|young|fresh|stale|sweet|sour|bitter|salty|spicy|mild|rich|poor|full|empty|open|closed|free|busy|calm|excited|happy|sad|angry|peaceful|noisy|silent|still|moving|alive|dead|real|fake|true|false|right|wrong|correct|incorrect|good|bad|nice|mean|kind|cruel|gentle|harsh|polite|rude|civilized|wild|tame|domestic|foreign|local|distant|near|far|close|remote|accessible|inaccessible|available|unavailable|possible|impossible|probable|improbable|likely|unlikely|certain|uncertain|sure|unsure|confident|insecure|secure|safe|dangerous|risky|vulnerable|protected|exposed|hidden|visible|obvious|subtle|clear|unclear|vague|specific|general|particular|common|rare|usual|unusual|normal|abnormal|typical|atypical|standard|non-standard|regular|irregular|ordinary|extraordinary|special|unique)\\b")) {
                    return "too";
                }
                // "me to", "you to", etc. = should be "too"
                if (i > 0 && lowerWords[i - 1].matches("\\b(me|you|him|her|us|them|it)\\b")) {
                    return "too";
                }
            }
            if (word.equals("too")) {
                // "too" + noun (especially plural) = might be "two"
                if (looksLikeNoun && nextWord.endsWith("s")) {
                    return "two";
                }
            }
            
            // your/you're patterns
            if (word.equals("your")) {
                // "your" + verb = should be "you're"
                if (looksLikeVerb) {
                    return "you're";
                }
            }
            if (word.equals("you're") || word.equals("youre")) {
                // "you're" + noun = should be "your"
                if (looksLikeNoun || nextWord.matches("\\b(car|house|home|room|door|window|wall|floor|ceiling|roof|bed|chair|table|desk|computer|laptop|phone|keyboard|mouse|screen|monitor|tv|radio|speaker|headphone|microphone|camera|picture|photo|image|video|movie|film|show|series|episode|season|book|novel|story|tale|poem|song|music|album|artist|band|singer|musician|actor|actress|director|producer|writer|author|poet|painter|sculptor|artist|designer|architect|engineer|scientist|doctor|nurse|teacher|student|professor|researcher|scholar|expert|specialist|professional|worker|employee|employer|boss|manager|supervisor|director|executive|president|vice|secretary|assistant|helper|volunteer|intern|trainee|apprentice|beginner|novice|amateur|master|veteran|name|idea|plan|project|task|job|work|business|company|organization|team|group|person|people|man|woman|child|children|boy|girl|friend|family|parent|mother|father|sister|brother|son|daughter|wife|husband|partner|colleague|neighbor|stranger|enemy|ally|foe|rival|competitor|opponent|adversary|champion|hero|villain|protagonist|antagonist|character|personality|traits|qualities|features|characteristics|attributes|properties|elements|components|parts|pieces|sections|segments|divisions|categories|types|kinds|sorts|varieties|classes|groups|sets|collections|assemblies|gatherings|meetings|conferences|seminars|workshops|lectures|presentations|speeches|talks|discussions|conversations|dialogues|monologues|interviews|debates|arguments|disputes|conflicts|disagreements|agreements|compromises|settlements|resolutions|solutions|answers|responses|replies|reactions|feedback|comments|remarks|observations|notes|records|documents|files|folders|directories|paths|routes|ways|methods|approaches|strategies|tactics|techniques|procedures|processes|systems|structures|frameworks|models|designs|plans|schemes|programs|applications|software|hardware|equipment|tools|instruments|devices|machines|engines|motors|generators|transformers|converters|adapters|connectors|wires|cables|chords|strings|keys|buttons|switches|controls|handles|knobs|dials|gauges|meters|sensors|detectors|scanners|readers|writers|printers|displays|screens|monitors|projectors|cameras|recorders|players|speakers|headphones|microphones|amplifiers|receivers|transmitters|antennas|satellites|radios|televisions|computers|laptops|tablets|phones|smartphones|watches|clocks|timers|alarms|reminders|notifications|messages|emails|letters|postcards|packages|boxes|containers|bags|sacks|pouches|pockets|wallets|purses|handbags|backpacks|suitcases|luggage|bags|cases|covers|wrappers|envelopes|folders|binders|notebooks|journals|diaries|calendars|schedules|timetables|agendas|programs|itineraries|routes|maps|charts|graphs|diagrams|illustrations|drawings|sketches|paintings|pictures|photos|images|videos|movies|films|shows|series|episodes|seasons|books|novels|stories|tales|poems|songs|music|albums|artists|bands|singers|musicians|actors|actresses|directors|producers|writers|authors|poets|painters|sculptors|artists|designers|architects|engineers|scientists|doctors|nurses|teachers|students|professors|researchers|scholars|experts|specialists|professionals|workers|employees|employers|bosses|managers|supervisors|directors|executives|presidents|vices|secretaries|assistants|helpers|volunteers|interns|trainees|apprentices|beginners|novices|amateurs|masters|veterans)\\b")) {
                    return "your";
                }
            }
            
            // its/it's patterns
            if (word.equals("its")) {
                // "its" + verb = should be "it's"
                if (looksLikeVerb) {
                    return "it's";
                }
            }
            if (word.equals("it's")) {
                // "it's" + noun = should be "its"
                if (looksLikeNoun || nextWord.matches("\\b(car|house|home|room|door|window|wall|floor|ceiling|roof|bed|chair|table|desk|computer|laptop|phone|keyboard|mouse|screen|monitor|tv|radio|speaker|headphone|microphone|camera|picture|photo|image|video|movie|film|show|series|episode|season|book|novel|story|tale|poem|song|music|album|artist|band|singer|musician|actor|actress|director|producer|writer|author|poet|painter|sculptor|artist|designer|architect|engineer|scientist|doctor|nurse|teacher|student|professor|researcher|scholar|expert|specialist|professional|worker|employee|employer|boss|manager|supervisor|director|executive|president|vice|secretary|assistant|helper|volunteer|intern|trainee|apprentice|beginner|novice|amateur|master|veteran|name|idea|plan|project|task|job|work|business|company|organization|team|group|person|people|man|woman|child|children|boy|girl|friend|family|parent|mother|father|sister|brother|son|daughter|wife|husband|partner|colleague|neighbor|stranger|enemy|ally|foe|rival|competitor|opponent|adversary|champion|hero|villain|protagonist|antagonist|character|personality|traits|qualities|features|characteristics|attributes|properties|elements|components|parts|pieces|sections|segments|divisions|categories|types|kinds|sorts|varieties|classes|groups|sets|collections|assemblies|gatherings|meetings|conferences|seminars|workshops|lectures|presentations|speeches|talks|discussions|conversations|dialogues|monologues|interviews|debates|arguments|disputes|conflicts|disagreements|agreements|compromises|settlements|resolutions|solutions|answers|responses|replies|reactions|feedback|comments|remarks|observations|notes|records|documents|files|folders|directories|paths|routes|ways|methods|approaches|strategies|tactics|techniques|procedures|processes|systems|structures|frameworks|models|designs|plans|schemes|programs|applications|software|hardware|equipment|tools|instruments|devices|machines|engines|motors|generators|transformers|converters|adapters|connectors|wires|cables|chords|strings|keys|buttons|switches|controls|handles|knobs|dials|gauges|meters|sensors|detectors|scanners|readers|writers|printers|displays|screens|monitors|projectors|cameras|recorders|players|speakers|headphones|microphones|amplifiers|receivers|transmitters|antennas|satellites|radios|televisions|computers|laptops|tablets|phones|smartphones|watches|clocks|timers|alarms|reminders|notifications|messages|emails|letters|postcards|packages|boxes|containers|bags|sacks|pouches|pockets|wallets|purses|handbags|backpacks|suitcases|luggage|bags|cases|covers|wrappers|envelopes|folders|binders|notebooks|journals|diaries|calendars|schedules|timetables|agendas|programs|itineraries|routes|maps|charts|graphs|diagrams|illustrations|drawings|sketches|paintings|pictures|photos|images|videos|movies|films|shows|series|episodes|seasons|books|novels|stories|tales|poems|songs|music|albums|artists|bands|singers|musicians|actors|actresses|directors|producers|writers|authors|poets|painters|sculptors|artists|designers|architects|engineers|scientists|doctors|nurses|teachers|students|professors|researchers|scholars|experts|specialists|professionals|workers|employees|employers|bosses|managers|supervisors|directors|executives|presidents|vices|secretaries|assistants|helpers|volunteers|interns|trainees|apprentices|beginners|novices|amateurs|masters|veterans)\\b")) {
                    return "its";
                }
            }
            
            // affect/effect patterns
            if (word.equals("affect") && i > 0 && lowerWords[i - 1].matches("\\b(the|an|a)\\b")) {
                return "effect";
            }
            if (word.equals("effect") && looksLikeVerb) {
                return "affect";
            }
            
            // then/than patterns
            if (word.equals("then") && i > 0 && lowerWords[i - 1].matches("\\b(more|less|better|worse|bigger|smaller|larger|taller|shorter|faster|slower|higher|lower|wider|narrower|thicker|thinner|heavier|lighter|stronger|weaker|harder|softer|rougher|smoother|sharper|duller|brighter|darker|louder|quieter|hotter|colder|warmer|cooler|wetter|drier|cleaner|dirtier|newer|older|younger|fresher|staler|sweeter|sourer|bitterer|saltier|spicier|milder|richer|poorer|fuller|emptier)\\b")) {
                return "than";
            }
        }
        
        return null;
    }

    private void handleLandminesFeature(Guild guild, MessageChannelUnion channel, Member member, Message message, GuildFeature landmines) {
        if (member == null || !landmines.isEnabled()) {
            return;
        }

        String channelId = channel.getId();
        if (isIdImmune(landmines.getOption("immune_channels"), channelId)) {
            return;
        }

        if (member.getRoles().stream().map(Role::getId).anyMatch(roleId -> isIdImmune(landmines.getOption("immune_roles"), roleId))) {
            return;
        }

        int chancePercent = getOptionValueAsInt(landmines.getOption("chance_percent"), 5);
        if (chancePercent <= 0 || ThreadLocalRandom.current().nextInt(100) + 1 >= chancePercent) {
            return;
        }

        Member selfMember = guild.getSelfMember();
        if (selfMember == null || !selfMember.hasPermission(Permission.MODERATE_MEMBERS) || !selfMember.canInteract(member)) {
            if (dev.coolbot.bot.utils.LogThrottle.shouldLog("landmines-timeout:" + guild.getId())) {
                Log.warn(String.format("Landmines: Missing permissions to timeout %s in guild %s", member.getId(), guild.getId()));
            }
            return;
        }

        int timeoutDurationSeconds = Math.max(0, landmines.getOption("timeout_duration").getValueAsInt());
        Log.debug(String.format("Landmines: Calculated timeout duration for guild %s: %d seconds", guild.getId(), timeoutDurationSeconds));
        String notification = timeoutDurationSeconds > 0
                ? String.format("💥💥💥 %s stepped on a landmine! They have been timed out for %d seconds.", member.getAsMention(), timeoutDurationSeconds)
                : String.format("💥💥💥 %s stepped on a landmine!", member.getAsMention());

        if (timeoutDurationSeconds > 0) {
            // Check if member is already timed out to prevent duration stacking from rapid messages
            if (member.isTimedOut()) {
                Log.debug(String.format("Landmines: Skipping timeout for %s in guild %s - already timed out", member.getId(), guild.getId()));
                return;
            }
            
            // Calculate timeout end time using message timestamp from Discord to avoid system clock issues
            OffsetDateTime messageTime = message.getTimeCreated();
            OffsetDateTime timeoutUntil = messageTime.plusSeconds(timeoutDurationSeconds);
            Log.debug(String.format("Landmines: Setting timeout for %s in guild %s from message time %s until %s (duration: %ds)", 
                    member.getId(), guild.getId(), messageTime, timeoutUntil, timeoutDurationSeconds));
            member.timeoutUntil(timeoutUntil)
                    .reason("Stepped on a landmine. End: " + timeoutUntil.toString())
                    .queue(
                            success -> {
                                channel.sendMessage(notification).queue(msg -> {
                                    Log.format(LogLevel.DEBUG, "Member object %s in %s has timeout end date of %s", member.getId(), guild.getId(), msg.getGuild().getMemberById(member.getId()).getTimeOutEnd());

                                });
                                Log.debug(String.format("Landmines: Successfully applied timeout to %s in guild %s", member.getId(), guild.getId()));

                            },
                            error -> {
                                Log.log(LogLevel.ERROR, "Landmines: Failed to apply timeout - " + error.getMessage());
                                if (error instanceof Exception) {
                                    logStackTrace((Exception) error, guild, "MessageListener - Landmines");
                                }
                            }
                    );
        } else {
            channel.sendMessage(notification).queue();
        }
    }

    private boolean isIdImmune(FeatureOption option, String id) {
        if (option == null || id == null) {
            return false;
        }
        for (String value : option.getValues()) {
            if (isValidConfigValue(value) && id.equals(value)) {
                return true;
            }
        }
        return false;
    }

    private boolean isValidConfigValue(String value) {
        return value != null && !value.isBlank() && !"DEFAULT_VALUE".equalsIgnoreCase(value) && !"unknown".equalsIgnoreCase(value);
    }

    private int getOptionValueAsInt(FeatureOption option, int defaultValue) {
        if (option == null) {
            return defaultValue;
        }
        String value = option.getValue();
        if (!isValidConfigValue(value)) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    private static List<ChatMessage> compactHistoryForPrompt(List<ChatMessage> history, boolean adminChannel) {
        List<ChatMessage> out = new ArrayList<>();
        if (history == null || history.isEmpty()) return out;
        int maxMessages = adminChannel ? 8 : MAX_PROMPT_HISTORY_MESSAGES;
        int maxCharsPerMessage = adminChannel ? 900 : MAX_PROMPT_HISTORY_CHARS_PER_MESSAGE;
        int from = Math.max(0, history.size() - maxMessages);
        for (int i = from; i < history.size(); i++) {
            ChatMessage msg = history.get(i);
            if (msg == null) continue;
            String text = safeMessageText(msg);
            if (text == null || text.isBlank()) continue;
            String contextUserId = extractContextUserId(text);
            String contextTime = extractContextTime(text);
            String contextTimezone = extractContextTimezone(text);
            text = stripBotContextPrefix(text).trim();
            if (msg instanceof UserMessage && contextUserId != null && !contextUserId.isBlank()) {
                StringBuilder prefix = new StringBuilder("u:").append(contextUserId);
                if (contextTime != null && !contextTime.isBlank()) {
                    prefix.append(" t:").append(contextTime);
                }
                if (contextTimezone != null && !contextTimezone.isBlank()) {
                    prefix.append(" z:").append(contextTimezone);
                }
                text = prefix.append(" | ").append(text).toString();
            }
            if (text.length() > maxCharsPerMessage) {
                text = text.substring(0, maxCharsPerMessage) + "...";
            }
            if (msg instanceof AssistantMessage) {
                out.add(new AssistantMessage(text));
            } else if (msg instanceof SystemMessage) {
                out.add(new SystemMessage(text));
            } else {
                out.add(new UserMessage(text));
            }
        }
        return out;
    }

    private static String safeMessageText(ChatMessage msg) {
        try {
            return msg.getTextContent();
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String stripBotContextPrefix(String text) {
        if (text == null || text.isBlank()) return "";
        return text.replaceFirst("^bot_context:\\{[^\\n]*}\\n", "");
    }

    private static String extractContextUserId(String text) {
        return extractContextValue(text, "u", "user_id");
    }

    private static String extractContextTime(String text) {
        return extractContextValue(text, "t", "time_sent");
    }

    private static String extractContextTimezone(String text) {
        return extractContextValue(text, "z", "timezone");
    }

    private static String extractContextValue(String text, String shortKey, String longKey) {
        if (text == null || text.isBlank()) return null;
        if (!text.startsWith("bot_context:{")) return null;
        int end = text.indexOf("}\n");
        if (end < 0) return null;
        String payload = text.substring("bot_context:{".length(), end);
        for (String segment : payload.split(",")) {
            String part = segment != null ? segment.trim() : "";
            if (part.startsWith(shortKey + "=")) return part.substring((shortKey + "=").length()).trim();
            if (part.startsWith(longKey + "=")) return part.substring((longKey + "=").length()).trim();
        }
        return null;
    }

    @Override
    public void onMessageDelete(@NotNull MessageDeleteEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        Optional<Roster> rosterByID = DBUtils.findRosterByMsgID(event.getMessageId());
        rosterByID.ifPresent(roster -> {

            if(roster.isEnded()){
                return;
            }
            Log.debug("Roster found for deleted message. Setting draft true and updating.");
            roster.setDraft(true).setMessageID(null).setChannelID(null).updateSelf();
            RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "updated", "", roster);

        });
        
        Optional<CustomEmbed> embedByID = DBUtils.findEmbedByMsgID(event.getMessageId());
        embedByID.ifPresent(embed -> {
            Log.debug("Embed found for deleted message. Setting draft true and updating.");
            embed.setDraft(true).setMessageID(null).setChannelID(null).updateSelf();
        });

        // Handle CustomComponentsV2 message deletions
        Optional<CustomComponentsV2> componentsV2ByID = DBUtils.findComponentsV2ByMsgID(event.getMessageId());
        componentsV2ByID.ifPresent(componentsV2 -> {
            Log.debug("ComponentsV2 found for deleted message. Setting draft true and updating.");
            componentsV2.setDraft(true).setMessageID(null).setChannelID(null).updateSelf();
        });

        try {
            GuildMessageUtils.markGuildMessageDeleted(event.getMessageId(), "unknown");
        } catch (Exception ignored) {
            // Keep delete listeners resilient.
        }
    }
}



