package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.GlobalAiPromptDefaults;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

/**
 * Global AI system prompts stored in collection "global_ai_prompts".
 * Documents: { _id: key (String), content: String, updatedAt: long }.
 * Owner can edit via owner dashboard; no recompile needed. Falls back to in-code defaults when missing.
 * Safe for prod: null Bot.database or Mongo errors fall back to in-code defaults for get/getAll; put/reset no-op on failure.
 */
public final class GlobalAiPromptsUtils {

    private static final String COLLECTION = "global_ai_prompts";

    private static MongoCollection<Document> getCollection() {
        MongoDatabase db = Bot.database;
        return db != null ? db.getCollection(COLLECTION) : null;
    }

    /**
     * Returns the system prompt for the given key. Uses DB value if present, otherwise in-code default.
     * If DB is unavailable or key is null/blank, returns default or null without throwing.
     */
    public static String get(String key) {
        if (key == null || key.isBlank()) return GlobalAiPromptDefaults.getDefault(key);
        MongoCollection<Document> coll = getCollection();
        if (coll == null) return GlobalAiPromptDefaults.getDefault(key);
        try {
            Document doc = coll.find(Filters.eq("_id", key)).first();
            if (doc != null) {
                String content = doc.getString("content");
                if (content != null && !content.isBlank()) return content;
            }
        } catch (Exception e) {
            Log.warn("GlobalAiPromptsUtils.get(" + key + ") DB read failed, using default: " + e.getMessage());
        }
        return GlobalAiPromptDefaults.getDefault(key);
    }

    /**
     * Returns all prompts: DB values merged with defaults (DB overrides). Map key = prompt key, value = content.
     * If DB is unavailable, returns only in-code defaults.
     */
    public static java.util.Map<String, String> getAll() {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        for (String key : GlobalAiPromptDefaults.knownKeys()) {
            out.put(key, get(key));
        }
        MongoCollection<Document> coll = getCollection();
        if (coll != null) {
            try {
                for (Document doc : coll.find()) {
                    Object id = doc.get("_id");
                    if (id instanceof String && !out.containsKey(id)) {
                        String content = doc.getString("content");
                        out.put((String) id, content != null ? content : GlobalAiPromptDefaults.getDefault((String) id));
                    }
                }
            } catch (Exception e) {
                Log.warn("GlobalAiPromptsUtils.getAll() DB read failed: " + e.getMessage());
            }
        }
        return out;
    }

    /**
     * Sets the content for a prompt key. No-op if DB unavailable or key null/blank.
     */
    public static void put(String key, String content) {
        if (key == null || key.isBlank()) return;
        MongoCollection<Document> coll = getCollection();
        if (coll == null) return;
        try {
            long now = System.currentTimeMillis();
            coll.updateOne(
                    Filters.eq("_id", key),
                    Updates.combine(
                            Updates.set("content", content != null ? content : ""),
                            Updates.set("updatedAt", now)
                    ),
                    new com.mongodb.client.model.UpdateOptions().upsert(true)
            );
        } catch (Exception e) {
            Log.warn("GlobalAiPromptsUtils.put(" + key + ") failed: " + e.getMessage());
        }
    }

    /**
     * Resets a key to the in-code default by removing it from the DB. No-op if DB unavailable or key null/blank.
     */
    public static void resetToDefault(String key) {
        if (key == null || key.isBlank()) return;
        MongoCollection<Document> coll = getCollection();
        if (coll == null) return;
        try {
            coll.deleteOne(Filters.eq("_id", key));
        } catch (Exception e) {
            Log.warn("GlobalAiPromptsUtils.resetToDefault(" + key + ") failed: " + e.getMessage());
        }
    }
}
