package dev.coolbot.bot.services;

import com.theokanning.openai.completion.chat.ChatMessage;
import com.theokanning.openai.completion.chat.SystemMessage;
import com.theokanning.openai.completion.chat.UserMessage;
import dev.coolbot.bot.db.GlobalAiPromptDefaults;
import dev.coolbot.bot.db.dbutils.GlobalAiConfigUtils;
import dev.coolbot.bot.db.dbutils.GlobalAiPromptsUtils;
import dev.coolbot.bot.utils.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pre-step before RAG: decides whether RAG would help for this message and optionally
 * rewrites vague user messages into a search-friendly query via an owner-configurable
 * cheap model (DB-backed, guild-charged). Used by MessageListener, ModernGPTThread,
 * and analytics chat before building the RAG context block.
 */
public final class RagQueryRouter {

    /** Result of routing: whether to run RAG and which query to use for embedding/search. */
    public static final class Result {
        /** If false, skip embedding + vector search and do not inject RAG context. */
        public final boolean useRag;
        /** Query to use for embedding and vector search (may be rewritten by cheap model). */
        public final String searchQuery;

        public Result(boolean useRag, String searchQuery) {
            this.useRag = useRag;
            this.searchQuery = searchQuery != null ? searchQuery.trim() : "";
        }
    }

    private static final int MIN_MESSAGE_LENGTH_FOR_RAG = 12;
    /** Min length to consider for rewrite; shorter messages use normalized text as-is. */
    private static final int MIN_LENGTH_FOR_REWRITE = 40;
    private static final int REWRITE_MAX_TOKENS = 150;
    private static final Set<String> GREETING_AND_CHITCHAT = Set.of(
            "hi", "hey", "hello", "yo", "sup", "what's up", "whats up", "howdy",
            "ok", "okay", "thanks", "thank you", "cool", "nice", "lol", "lmao",
            "yes", "no", "yep", "nope", "idk", "idc", "same", "true", "false"
    );
    private static final Pattern MOSTLY_NON_WORDS = Pattern.compile("^[\\s\\p{P}\\d]+$");
    /** Conversational starters that often make a query vague for search. */
    private static final Set<String> VAGUE_STARTERS = Set.of(
            "can you", "could you", "would you", "i was wondering", "do you know",
            "anyone know", "does anyone", "hey does", "what was", "where did we",
            "did we", "has anyone", "can someone", "could someone"
    );

    private RagQueryRouter() {}

    /**
     * Decide whether RAG would help and return a search query. No rewrite (no guild context).
     * Use {@link #prepare(String, String, String)} when guildId/userId are available for optional model rewrite and tracking.
     */
    public static Result prepare(String userMessage) {
        return prepare(userMessage, null, null);
    }

    /**
     * Decide whether RAG would help and return a search query. When guildId is not null,
     * vague messages are rewritten via the owner-configured cheap model and usage is charged to the guild.
     */
    public static Result prepare(String userMessage, String guildId, String userId) {
        if (userMessage == null || userMessage.isBlank()) {
            return new Result(false, "");
        }
        String trimmed = userMessage.trim();
        boolean useRag = wouldRagHelp(trimmed);
        String searchQuery = resolveSearchQuery(trimmed, guildId, userId);
        if (!useRag) {
            Log.debug("[RagQueryRouter] relevance gate: skip RAG for message length=" + trimmed.length() + " query=" + (trimmed.length() > 50 ? trimmed.substring(0, 50) + "..." : trimmed));
        }
        return new Result(useRag, searchQuery);
    }

    /**
     * Resolve search query: rewrite via cheap model when guild context exists and message is vague; else normalize only.
     */
    private static String resolveSearchQuery(String trimmed, String guildId, String userId) {
        if (guildId != null && userId != null && shouldRewriteWithModel(trimmed)) {
            String rewritten = rewriteWithModel(trimmed, guildId, userId);
            if (rewritten != null && !rewritten.isBlank()) return rewritten;
        }
        return normalizeForSearch(trimmed);
    }

    private static boolean shouldRewriteWithModel(String message) {
        if (message.length() < MIN_LENGTH_FOR_REWRITE) return false;
        String lower = message.toLowerCase();
        return VAGUE_STARTERS.stream().anyMatch(lower::contains);
    }

    /**
     * Call owner-configured cheap model to rewrite vague message into a short search query. Charged to guild.
     */
    private static String rewriteWithModel(String userMessage, String guildId, String userId) {
        String systemPrompt = GlobalAiPromptsUtils.get(GlobalAiPromptDefaults.KEY_RAG_QUERY_REWRITE);
        if (systemPrompt == null || systemPrompt.isBlank()) {
            systemPrompt = GlobalAiPromptDefaults.getDefault(GlobalAiPromptDefaults.KEY_RAG_QUERY_REWRITE);
        }
        if (systemPrompt == null || systemPrompt.isBlank()) return null;
        String modelId = GlobalAiConfigUtils.getRagRewriteModel();
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(new SystemMessage(systemPrompt));
        messages.add(new UserMessage(userMessage));
        try {
            ChatCompletionExecutor executor = new ChatCompletionExecutor();
            ChatCompletionExecutor.Result result = executor.complete(
                    guildId, userId, "rag_rewrite", modelId,
                    messages, 0.3, REWRITE_MAX_TOKENS);
            if (!result.tracked) {
                Log.warn("[RagQueryRouter] rag_rewrite not tracked (insufficient credits?) for guild=" + guildId);
                return null;
            }
            String content = result.content != null ? result.content.trim() : "";
            if (content.isEmpty()) return null;
            return content;
        } catch (Exception e) {
            Log.warn("[RagQueryRouter] rewrite failed: " + e.getMessage());
            return null;
        }
    }

    /**
     * Heuristic: RAG is unlikely to help for very short messages, greetings, or non-question content.
     */
    private static boolean wouldRagHelp(String message) {
        if (message.length() < MIN_MESSAGE_LENGTH_FOR_RAG) return false;
        String lower = message.toLowerCase().trim();
        if (GREETING_AND_CHITCHAT.contains(lower)) return false;
        if (MOSTLY_NON_WORDS.matcher(lower).matches()) return false;
        if (lower.endsWith("?") || lower.contains("what ") || lower.contains("when ") || lower.contains("where ")
                || lower.contains("who ") || lower.contains("why ") || lower.contains("how ")
                || lower.contains("which ") || lower.contains("remember ") || lower.contains("we ")
                || lower.contains("our ") || lower.contains("server ") || lower.contains("channel ")) {
            return true;
        }
        return true;
    }

    /**
     * Normalize the message for semantic search (collapse whitespace, trim).
     * Used when no rewrite is performed (no guild context or message not vague).
     */
    private static String normalizeForSearch(String message) {
        if (message == null) return "";
        return message.replaceAll("\\s+", " ").trim();
    }
}
