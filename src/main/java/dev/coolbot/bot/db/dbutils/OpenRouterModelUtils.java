package dev.coolbot.bot.db.dbutils;

import com.google.gson.Gson;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.OpenRouterModel;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;

/**
 * Utility class for managing OpenRouter models in the database.
 */
public class OpenRouterModelUtils {

    private static final String COLLECTION_NAME = "openrouter_models";

    /**
     * Get all active models.
     */
    public static List<OpenRouterModel> getAllActiveModels() {
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION_NAME);
        List<OpenRouterModel> models = new ArrayList<>();

        Gson gson = GsonUtils.getGson();
        for (Document doc : collection.find(Filters.eq("isActive", true))) {
            try {
                OpenRouterModel model = (OpenRouterModel) gson.fromJson(doc.toJson(), OpenRouterModel.class);
                models.add(model);
            } catch (Exception e) {
                Log.warn("Failed to deserialize OpenRouterModel: " + e.getMessage());
            }
        }

        return models;
    }

    /**
     * Get a specific model by ID.
     * Tries _id first, then the "id" field (in case documents were stored with auto _id).
     */
    public static OpenRouterModel getModelById(String id) {
        if (id == null) return null;
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION_NAME);

        Document doc = collection.find(Filters.eq("_id", id)).first();
        if (doc == null) {
            doc = collection.find(Filters.eq("id", id)).first();
        }
        if (doc == null) {
            return null;
        }

        try {
            Gson gson = GsonUtils.getGson();
            return (OpenRouterModel) gson.fromJson(doc.toJson(), OpenRouterModel.class);
        } catch (Exception e) {
            Log.warn("Failed to deserialize OpenRouterModel: " + e.getMessage());
            return null;
        }
    }

    /**
     * Save or update a model.
     */
    public static void saveModel(OpenRouterModel model) {
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION_NAME);

        Gson gson = GsonUtils.getGson();
        Document doc = Document.parse(gson.toJson(model));
        collection.replaceOne(
            Filters.eq("_id", model.getSnowflakeID()),
            doc,
            new ReplaceOptions().upsert(true)
        );
    }

    /**
     * Deactivate a model (mark as not active).
     */
    public static void deactivateModel(String id) {
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION_NAME);

        collection.updateOne(
            Filters.eq("_id", id),
            new Document("$set", new Document("isActive", false).append("lastUpdated", System.currentTimeMillis()))
        );
    }

    /**
     * Get models that haven't been updated in the last 24 hours (for cleanup).
     */
    public static List<OpenRouterModel> getStaleModels() {
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION_NAME);
        long oneDayAgo = System.currentTimeMillis() - (24 * 60 * 60 * 1000);

        List<OpenRouterModel> staleModels = new ArrayList<>();
        Gson gson = GsonUtils.getGson();
        for (Document doc : collection.find(Filters.lt("lastUpdated", oneDayAgo))) {
            try {
                OpenRouterModel model = (OpenRouterModel) gson.fromJson(doc.toJson(), OpenRouterModel.class);
                staleModels.add(model);
            } catch (Exception e) {
                Log.warn("Failed to deserialize stale OpenRouterModel: " + e.getMessage());
            }
        }

        return staleModels;
    }

    /**
     * Get text-to-text models only (exclude image models, etc.).
     */
    public static List<OpenRouterModel> getTextToTextModels() {
        List<OpenRouterModel> allModels = getAllActiveModels();
        List<OpenRouterModel> textModels = new ArrayList<>();

        for (OpenRouterModel model : allModels) {
            if (model.architecture != null &&
                "text->text".equals(model.architecture.modality) &&
                model.architecture.inputModalities != null &&
                model.architecture.inputModalities.contains("text") &&
                model.architecture.outputModalities != null &&
                model.architecture.outputModalities.contains("text")) {
                textModels.add(model);
            }
        }

        return textModels;
    }

    /** Required for AI features that use tool calls (e.g. workflows, RAG). */
    private static final String PARAM_TOOLS = "tools";
    private static final String PARAM_TOOL_CHOICE = "tool_choice";

    /**
     * Get active models that support tool calls (supportedParameters includes both "tools" and "tool_choice").
     * Use this for the AI config model choice so users only see models that work with tool-using features.
     */
    public static List<OpenRouterModel> getModelsWithToolSupport() {
        List<OpenRouterModel> allModels = getAllActiveModels();
        List<OpenRouterModel> toolModels = new ArrayList<>();
        for (OpenRouterModel model : allModels) {
            if (supportsToolCalls(model)) {
                toolModels.add(model);
            }
        }
        return toolModels;
    }

    /**
     * True if the model's supportedParameters includes both "tools" and "tool_choice".
     */
    public static boolean supportsToolCalls(OpenRouterModel model) {
        if (model == null || model.supportedParameters == null || model.supportedParameters.isEmpty()) {
            return false;
        }
        return model.supportedParameters.contains(PARAM_TOOLS) && model.supportedParameters.contains(PARAM_TOOL_CHOICE);
    }
}