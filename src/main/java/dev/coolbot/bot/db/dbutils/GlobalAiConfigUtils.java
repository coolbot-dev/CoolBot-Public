package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

/**
 * Global AI config values (e.g. which model to use for RAG query rewrite).
 * Stored in collection "global_ai_prompts" with _id = config key, content = value.
 * Owner can override via dashboard; hardcoded defaults when missing.
 */
public final class GlobalAiConfigUtils {

    private static final String COLLECTION = "global_ai_prompts";
    /** Key for the cheap model used to rewrite vague RAG queries. Value is OpenRouter model id. */
    public static final String KEY_RAG_REWRITE_MODEL = "rag_rewrite_model";
    /** Default model for RAG query rewrite when not set in DB. */
    public static final String DEFAULT_RAG_REWRITE_MODEL = "qwen/qwen3-32b";
    public static final String AI_DISABLED_MESSAGE = "CoolBot is no longer being actively developed or maintained. AI features have been disabled globally to reduce ongoing costs.";

    private static MongoCollection<Document> getCollection() {
        MongoDatabase db = Bot.database;
        return db != null ? db.getCollection(COLLECTION) : null;
    }

    /**
     * Returns the OpenRouter model id to use for RAG query rewrite. DB value if present, else default.
     */
    public static String getRagRewriteModel() {
        MongoCollection<Document> coll = getCollection();
        if (coll == null) return DEFAULT_RAG_REWRITE_MODEL;
        try {
            Document doc = coll.find(Filters.eq("_id", KEY_RAG_REWRITE_MODEL)).first();
            if (doc != null) {
                String content = doc.getString("content");
                if (content != null && !content.isBlank()) return content.trim();
            }
        } catch (Exception e) {
            Log.warn("GlobalAiConfigUtils.getRagRewriteModel() failed, using default: " + e.getMessage());
        }
        return DEFAULT_RAG_REWRITE_MODEL;
    }

    public static boolean isAiEnabled() {
        return Bot.config == null || Bot.config.isAiFeaturesEnabled();
    }

    public static boolean isAiDisabled(String guildId) {
        return isAiDisabled() && !dev.coolbot.bot.services.GuildOpenRouterCredentials.isConfigured(guildId);
    }

    public static boolean isAiDisabled() {
        return !isAiEnabled();
    }

    public static void throwIfAiDisabled() {
        if (isAiDisabled()) {
            throw new IllegalStateException(AI_DISABLED_MESSAGE);
        }
    }

    /**
     * Sets the model id for RAG query rewrite. No-op if DB unavailable.
     */
    public static void putRagRewriteModel(String modelId) {
        if (modelId != null) modelId = modelId.trim();
        MongoCollection<Document> coll = getCollection();
        if (coll == null) return;
        try {
            long now = System.currentTimeMillis();
            coll.updateOne(
                    Filters.eq("_id", KEY_RAG_REWRITE_MODEL),
                    Updates.combine(
                            Updates.set("content", modelId != null ? modelId : ""),
                            Updates.set("updatedAt", now)
                    ),
                    new com.mongodb.client.model.UpdateOptions().upsert(true)
            );
        } catch (Exception e) {
            Log.warn("GlobalAiConfigUtils.putRagRewriteModel() failed: " + e.getMessage());
        }
    }
}
