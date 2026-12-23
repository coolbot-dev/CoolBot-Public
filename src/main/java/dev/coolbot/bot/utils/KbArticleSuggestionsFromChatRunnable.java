package dev.coolbot.bot.utils;

import com.theokanning.openai.completion.chat.ChatMessage;
import com.theokanning.openai.completion.chat.SystemMessage;
import com.theokanning.openai.completion.chat.UserMessage;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildAIConfigUtils;
import dev.coolbot.bot.db.dbutils.GuildEmbeddingUtils;
import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.ChatCompletionExecutor;
import dev.coolbot.bot.services.KbDraftGenerator;
import org.bson.Document;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.regex.Pattern;

/**
 * Scheduled runnable that suggests KB articles from vectorized chat messages.
 * Only suggests when a question (or similar gist) appears 3+ times (clustered by embedding similarity),
 * and only when we can generate a substantive draft using RAG (server messages + KB) and web search.
 * Writes to guild_kb_cues → suggestions for GET /guilds/kb/suggestions.
 */
public class KbArticleSuggestionsFromChatRunnable implements Runnable {

    private static final long LOOKBACK_MS = 7L * 24 * 60 * 60 * 1000;
    private static final int MAX_MESSAGES_PER_GUILD = 500;
    /** Max suggestions to store; we only add when cluster size >= 3 and draft is substantive. */
    private static final int MAX_SUGGESTIONS = 15;
    private static final double KB_MATCH_THRESHOLD = 0.65;
    /** Min similar messages (including self) to treat as recurring question. */
    private static final int MIN_SIMILAR_COUNT = 3;
    /** Similarity score from vector search to count as "same gist". */
    private static final double SIMILAR_SCORE_THRESHOLD = 0.80;
    /** When picking one rep per cluster, skip candidate if too similar to an already-picked rep. */
    private static final double CLUSTER_DEDUPE_THRESHOLD = 0.95;
    private static final int MIN_CONTENT_LENGTH = 15;
    private static final int TITLE_MAX_LENGTH = 100;
    private static final int MIN_TEXT_AFTER_STRIP = 10;

    private static final Pattern URL_PATTERN = Pattern.compile("https?://\\S+", Pattern.CASE_INSENSITIVE);
    private static final Pattern DISCORD_MENTION_PATTERN = Pattern.compile("<@!?\\d+>|<@&\\d+>|<#\\d+>");

    private static final String[] QUESTION_PHRASES = {
        "how do i", "how do you", "how to", "how can i", "how can we",
        "what is", "what are", "what does", "what do ", "what's the",
        "where can i", "where do i", "where is", "where are", "where's",
        "can i ", "can we ", "could you", "could i ",
        "why does", "why is", "why are", "why do ",
        "when does", "when is", "when do ", "when's",
        "is there", "are there", "does anyone", "do we need",
        "which ", "who do ", "who is ", "who can ",
        "do i need", "should i ", "will there", "is it possible",
        "does the", "do the ", "is the ", "are the "
    };

    @Override
    public void run() {
        if (Bot.jda == null) return;
        for (net.dv8tion.jda.api.entities.Guild guild : Bot.jda.getGuilds()) {
            try {
                runForGuild(guild.getId());
            } catch (Exception e) {
                Log.error("KB suggestions from chat failed for guild " + guild.getId() + ": " + e.getMessage(), e);
            }
        }
    }

    public void runForGuild(String guildId) {
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
        if (guildConfig == null) return;
        GuildFeature kbFeature = guildConfig.getFeature(GuildFeatureType.GUILD_KB);
        if (kbFeature == null || !kbFeature.isEnabled()) return;
        GuildFeature aiFeature = guildConfig.getFeature(GuildFeatureType.AI);
        if (aiFeature == null || !aiFeature.isEnabled()) return;
        if (!GuildAIConfigUtils.isEmbeddingsEnabled(guildId)) return;
        FeatureOption channelsOpt = aiFeature.getOption("embedding_channels");
        if (channelsOpt == null) return;
        List<String> channelIds = channelsOpt.getValues();
        if (channelIds == null || channelIds.isEmpty()) return;

        long sinceMs = System.currentTimeMillis() - LOOKBACK_MS;
        List<Document> messages = GuildEmbeddingUtils.listRecentWithEmbedding(guildId, channelIds, sinceMs, MAX_MESSAGES_PER_GUILD);
        if (messages.isEmpty()) return;

        Set<String> seenNormalized = new HashSet<>();
        List<Candidate> candidates = new ArrayList<>();

        for (Document doc : messages) {
            String content = doc.getString("content");
            if (content == null || content.trim().length() < MIN_CONTENT_LENGTH) continue;
            content = content.trim();
            if (!looksLikeQuestionOrDocRequest(content)) continue;
            if (isLowSignalContent(content)) continue;

            String normalized = content.toLowerCase().replaceAll("\\s+", " ").trim();
            if (normalized.length() > TITLE_MAX_LENGTH) normalized = normalized.substring(0, TITLE_MAX_LENGTH);
            if (seenNormalized.contains(normalized)) continue;

            @SuppressWarnings("unchecked")
            List<Number> embeddingList = (List<Number>) doc.get("embedding");
            if (embeddingList == null || embeddingList.isEmpty()) continue;

            double[] embedding = new double[embeddingList.size()];
            for (int i = 0; i < embeddingList.size(); i++) {
                embedding[i] = embeddingList.get(i).doubleValue();
            }

            Double bestScore = GuildKbArticleUtils.getBestArticleScore(guildId, embedding);
            if (bestScore != null && bestScore >= KB_MATCH_THRESHOLD) continue;

            seenNormalized.add(normalized);
            int similarCount = countSimilar(guildId, channelIds, embedding);
            if (similarCount < MIN_SIMILAR_COUNT) continue;

            candidates.add(new Candidate(content, embedding, similarCount));
        }

        candidates.sort((a, b) -> Integer.compare(b.similarCount, a.similarCount));

        List<Candidate> representatives = new ArrayList<>();
        for (Candidate c : candidates) {
            if (representatives.size() >= MAX_SUGGESTIONS) break;
            boolean tooSimilarToExisting = false;
            for (Candidate rep : representatives) {
                if (cosineSimilarity(c.embedding, rep.embedding) >= CLUSTER_DEDUPE_THRESHOLD) {
                    tooSimilarToExisting = true;
                    break;
                }
            }
            if (!tooSimilarToExisting) representatives.add(c);
        }

        List<Map<String, Object>> suggestions = new ArrayList<>();
        for (Candidate rep : representatives) {
            KbDraftGenerator.DraftResult draft = KbDraftGenerator.generate(guildId, rep.question, "0", "kb_suggestions");
            if (!draft.tracked || !KbDraftGenerator.isSubstantiveDraft(draft.body)) continue;

            String generatedTitle = rep.question.length() > TITLE_MAX_LENGTH ? rep.question.substring(0, TITLE_MAX_LENGTH).trim() + "…" : rep.question;
            try {
                String title = generateTitleOnly(guildId, rep.question);
                if (title != null && !title.isBlank()) generatedTitle = title.trim();
            } catch (Exception e) {
                Log.warn("KB suggestion title gen failed for guild " + guildId + ": " + e.getMessage());
            }
            String slug = GuildKbArticleUtils.slugify(generatedTitle);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("question", rep.question);
            entry.put("title", generatedTitle);
            entry.put("body", draft.body);
            entry.put("reason", "Asked " + rep.similarCount + "+ times (similar questions); draft from server context + web");
            entry.put("slug", slug);
            suggestions.add(entry);
        }

        Map<String, Object> cues = guildConfig.getStorage("guild_kb_cues");
        cues.put("suggestions", suggestions);
        guildConfig.updateSelf();
    }

    private static int countSimilar(String guildId, List<String> channelIds, double[] embedding) {
        List<Document> hits = GuildEmbeddingUtils.vectorSearchWithScores(guildId, embedding, channelIds, 200);
        int count = 0;
        for (Document d : hits) {
            Object s = d.get("score");
            if (s instanceof Number && ((Number) s).doubleValue() >= SIMILAR_SCORE_THRESHOLD) {
                count++;
            }
        }
        return count;
    }

    private static double cosineSimilarity(double[] a, double[] b) {
        if (a == null || b == null || a.length != b.length) return 0;
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        if (normA == 0 || normB == 0) return 0;
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private static boolean looksLikeQuestionOrDocRequest(String content) {
        if (content == null || content.isEmpty()) return false;
        String trimmed = content.trim();
        if (trimmed.endsWith("?")) return true;
        String lower = trimmed.toLowerCase();
        for (String phrase : QUESTION_PHRASES) {
            if (lower.contains(phrase)) return true;
        }
        return false;
    }

    private static boolean isLowSignalContent(String content) {
        if (content == null) return true;
        String withoutUrls = URL_PATTERN.matcher(content).replaceAll(" ").trim();
        String withoutMentions = DISCORD_MENTION_PATTERN.matcher(withoutUrls).replaceAll(" ").trim();
        String cleaned = withoutMentions.replaceAll("\\s+", " ").trim();
        if (cleaned.length() < MIN_TEXT_AFTER_STRIP) return true;
        if (cleaned.length() < MIN_CONTENT_LENGTH) return true;
        return false;
    }

    private static String generateTitleOnly(String guildId, String question) {
        var aiConfig = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
        var defaultAIModel = aiConfig.availableModels != null ? aiConfig.availableModels.get(aiConfig.defaultModel) : null;
        String openRouterModelId = defaultAIModel != null ? defaultAIModel.openRouterId : "openai/gpt-3.5-turbo";
        List<ChatMessage> messages = new ArrayList<>();
        String titlePrompt = dev.coolbot.bot.db.dbutils.GlobalAiPromptsUtils.get(dev.coolbot.bot.db.GlobalAiPromptDefaults.KEY_KB_ARTICLE_TITLE);
        messages.add(new SystemMessage(titlePrompt != null ? titlePrompt : "Given this question, reply with only a short KB article title (one line, no quotes):"));
        messages.add(new UserMessage(question));
        ChatCompletionExecutor executor = new ChatCompletionExecutor();
        ChatCompletionExecutor.Result result = executor.complete(guildId, "0", "kb_suggestions", openRouterModelId, messages, 0.3, 80);
        if (!result.tracked || result.content == null) return null;
        return result.content.trim();
    }

    private static final class Candidate {
        final String question;
        final double[] embedding;
        final int similarCount;

        Candidate(String question, double[] embedding, int similarCount) {
            this.question = question;
            this.embedding = embedding;
            this.similarCount = similarCount;
        }
    }
}
