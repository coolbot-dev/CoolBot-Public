package dev.coolbot.bot.services;

import dev.coolbot.bot.db.dbutils.GuildAIConfigUtils;
import dev.coolbot.bot.db.dbutils.GuildEmbeddingUtils;
import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;

import java.util.ArrayList;
import java.util.List;

/**
 * Generates KB article drafts using RAG (server messages + existing KB) and web search.
 * Used by the generate-draft API and by the KB suggestions runnable.
 */
public final class KbDraftGenerator {

    /**
     * Result of draft generation.
     */
    public static final class DraftResult {
        public final String body;
        public final boolean tracked;

        public DraftResult(String body, boolean tracked) {
            this.body = body != null ? body.trim() : "";
            this.tracked = tracked;
        }
    }

    /**
     * Generate a KB article draft for the given query using server RAG and web search.
     *
     * @param guildId guild ID
     * @param query   topic or question to write about
     * @param userId  user ID for usage tracking
     * @param feature feature name for usage tracking (e.g. "kb_draft" or "kb_suggestions")
     * @return draft body and whether usage was tracked; body may be empty on failure
     */
    public static DraftResult generate(String guildId, String query, String userId, String feature) {
        if (guildId == null || query == null || query.isBlank()) {
            return new DraftResult("", false);
        }
        query = query.trim();
        try {
            String model = EmbeddingService.getEmbeddingModelForGuild(guildId);
            EmbeddingService embSvc = new EmbeddingService();
            EmbeddingService.EmbeddingResult embResult = embSvc.embed(guildId, model, query);
            if (embResult == null || embResult.getFirstEmbedding() == null) {
                return new DraftResult("", false);
            }
            double[] embedding = embResult.getFirstEmbedding();
            List<String> messageSnippets = new ArrayList<>();
            GuildConfig gConfig = GuildsUtils.findGuildByID(guildId);
            if (gConfig != null) {
                GuildFeature aiFeature = gConfig.getFeature(GuildFeatureType.AI);
                if (aiFeature != null) {
                    FeatureOption channelsOpt = aiFeature.getOption("embedding_channels");
                    if (channelsOpt != null) {
                        List<String> channelIds = channelsOpt.getValues();
                        if (channelIds != null && !channelIds.isEmpty()) {
                            messageSnippets = GuildEmbeddingUtils.vectorSearch(guildId, embedding, channelIds, 50);
                        }
                    }
                }
            }
            List<String> kbSnippets = GuildKbArticleUtils.vectorSearch(guildId, embedding, null, 50);
            StringBuilder context = new StringBuilder();
            if (!messageSnippets.isEmpty()) {
                context.append("Relevant messages from this server. Ignore details that do not seem relevant to the user's query.\n");
                int cap = 4000;
                for (String s : messageSnippets) {
                    if (context.length() + s.length() + 2 > cap) break;
                    context.append("- ").append(s).append("\n");
                }
            }
            if (!kbSnippets.isEmpty()) {
                if (context.length() > 0) context.append("\n");
                context.append("Relevant knowledge base articles. Ignore details that do not seem relevant to the user's query.\n");
                int cap = 4000;
                for (String s : kbSnippets) {
                    if (context.length() + s.length() + 2 > cap) break;
                    context.append("- ").append(s).append("\n");
                }
            }
            String contextStr = context.toString();
            if (contextStr.isEmpty()) contextStr = "(No indexed context for this server.)";

            var aiConfig = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            String scenarioModelId = aiConfig.resolveModelForScenario("kb_draft");
            var defaultAIModel = aiConfig.availableModels != null ? aiConfig.availableModels.get(scenarioModelId) : null;
            if (defaultAIModel == null && aiConfig.availableModels != null) {
                defaultAIModel = aiConfig.availableModels.get(aiConfig.defaultModel);
            }
            String openRouterModelId = defaultAIModel != null ? defaultAIModel.openRouterId : "openai/gpt-3.5-turbo";

            String template = dev.coolbot.bot.db.dbutils.GlobalAiPromptsUtils.get(dev.coolbot.bot.db.GlobalAiPromptDefaults.KEY_KB_DRAFT);
            String systemPrompt = (template != null ? template : "").replace("{query}", query != null ? query : "");
            List<com.theokanning.openai.completion.chat.ChatMessage> messages = new ArrayList<>();
            messages.add(new com.theokanning.openai.completion.chat.SystemMessage(systemPrompt));
            messages.add(new com.theokanning.openai.completion.chat.UserMessage("Context from this server:\n" + contextStr + "\n\nWrite a KB article about: " + query + ". You may call web_search or fetch_page first if needed, then output the article."));

            ChatCompletionExecutor executor = new ChatCompletionExecutor();
            ChatCompletionExecutor.Result result = executor.completeWithTools(
                    guildId, userId, feature, openRouterModelId,
                    messages, 0.3, 2000,
                    ChatCompletionExecutor.defaultWebSearchTools(),
                    ChatCompletionExecutor.defaultToolRunner(),
                    6);

            String body = result.content != null ? result.content.trim() : "";
            return new DraftResult(body, result.tracked);
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.warn("KbDraftGenerator failed for guild " + guildId + ": " + e.getMessage());
            return new DraftResult("", false);
        }
    }

    /** Minimum body length to consider the draft "answerable". */
    public static final int MIN_SUBSTANTIVE_BODY_LENGTH = 120;

    /** Phrases that indicate the model could not answer (case-insensitive). */
    private static final String[] UNANSWERABLE_PHRASES = {
        "i cannot", "i can't", "i don't have", "i do not have",
        "not enough information", "no relevant", "no information",
        "cannot find", "could not find", "unable to find",
        "i'm not sure", "i am not sure", "i don't know", "i do not know"
    };

    /**
     * True if the draft body looks like we could actually answer the question (substantive, not a refusal).
     */
    public static boolean isSubstantiveDraft(String body) {
        if (body == null || body.length() < MIN_SUBSTANTIVE_BODY_LENGTH) return false;
        String lower = body.toLowerCase();
        for (String phrase : UNANSWERABLE_PHRASES) {
            if (lower.contains(phrase)) return false;
        }
        return true;
    }
}
