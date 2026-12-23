package dev.coolbot.bot.services;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Optional intent router: classifies the user's message into a fixed set of intents.
 * Used to choose system prompt, tools, or model. Currently heuristic-based; a cheap model
 * call can be added later for better accuracy.
 */
public final class IntentRouter {

    public static final String INTENT_GENERAL = "general";
    public static final String INTENT_ANALYTICS = "analytics";
    public static final String INTENT_KB_DRAFT = "kb_draft";
    public static final String INTENT_IMAGE_REQUEST = "image_request";
    public static final String INTENT_SUMMARIZE = "summarize";

    private static final Set<String> IMAGE_KEYWORDS = Set.of(
            "draw", "generate image", "generate an image", "create image", "create an image",
            "picture of", "image of", "illustrate", "paint", "sketch", "generate image of");
    private static final Set<String> SUMMARIZE_KEYWORDS = Set.of("summarize", "summary", "summarise", "tl;dr", "tldr", "recap");
    private static final Set<String> KB_KEYWORDS = Set.of("write a kb", "kb article", "knowledge base article", "draft an article");
    private static final Set<String> ANALYTICS_KEYWORDS = Set.of("peak activity", "top users", "engagement", "rosters", "attendance", "analytics", "insights", "how many messages");

    private static final Pattern IMAGE_PATTERN = Pattern.compile("\\b(draw|generate\\s+image|create\\s+image|picture\\s+of|image\\s+of)\\b", Pattern.CASE_INSENSITIVE);

    private IntentRouter() {}

    /**
     * Classify the user message into one of the fixed intents. Returns INTENT_GENERAL when unclear.
     */
    public static String getIntent(String userMessage) {
        if (userMessage == null || userMessage.isBlank()) {
            return INTENT_GENERAL;
        }
        String lower = userMessage.trim().toLowerCase(Locale.ROOT);
        if (lower.length() > 2000) {
            lower = lower.substring(0, 2000);
        }

        if (IMAGE_PATTERN.matcher(lower).find() || IMAGE_KEYWORDS.stream().anyMatch(lower::contains)) {
            return INTENT_IMAGE_REQUEST;
        }
        if (SUMMARIZE_KEYWORDS.stream().anyMatch(lower::contains)) {
            return INTENT_SUMMARIZE;
        }
        if (KB_KEYWORDS.stream().anyMatch(lower::contains)) {
            return INTENT_KB_DRAFT;
        }
        if (ANALYTICS_KEYWORDS.stream().anyMatch(lower::contains)) {
            return INTENT_ANALYTICS;
        }
        return INTENT_GENERAL;
    }
}
