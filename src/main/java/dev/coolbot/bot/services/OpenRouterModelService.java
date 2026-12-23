package dev.coolbot.bot.services;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.GlobalAiModelDefaults;
import dev.coolbot.bot.db.dbutils.OpenRouterModelUtils;
import dev.coolbot.bot.db.objects.OpenRouterModel;
import dev.coolbot.bot.utils.Log;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

/**
 * Service for fetching and managing OpenRouter models.
 */
public class OpenRouterModelService {

    private static final String API_URL = "https://openrouter.ai/api/v1/models";
    /** Baseline: 1x = $1 per 1M tokens. Models cheaper than this get 1.0; pricier scale up (e.g. GPT-4 blended ~$45/1M → 45x). */
    private static final double BASE_COST_PER_1M_TOKENS = 1.0;

    private final HttpClient httpClient;

    public OpenRouterModelService() {
        this.httpClient = dev.coolbot.bot.utils.SharedHttp.client();
    }

    /**
     * Fetch all models from OpenRouter API.
     */
    public List<OpenRouterModel> fetchModelsFromAPI() throws IOException, InterruptedException {
        String apiKey = Bot.config.getOpenRouterAPIKey();
        if (apiKey == null || apiKey.isEmpty()) {
            Log.warn("OpenRouter API key not configured, cannot fetch models");
            throw new IllegalStateException("OpenRouter API key not configured");
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(API_URL))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            Log.error("Failed to fetch models from OpenRouter: HTTP " + response.statusCode() + " - " + response.body());
            throw new IOException("Failed to fetch models from OpenRouter: HTTP " + response.statusCode() +
                                " - " + response.body());
        }

        List<OpenRouterModel> models = parseModelsFromResponse(response.body());
        return models;
    }

    /**
     * Parse the JSON response into OpenRouterModel objects.
     */
    private List<OpenRouterModel> parseModelsFromResponse(String jsonResponse) {
        List<OpenRouterModel> models = new ArrayList<>();

        try {
            JsonObject root = JsonParser.parseString(jsonResponse).getAsJsonObject();
            JsonArray data = root.getAsJsonArray("data");

            int totalModels = data.size();
            int parsedModels = 0;
            int failedModels = 0;

            for (JsonElement element : data) {
                JsonObject modelJson = element.getAsJsonObject();
                OpenRouterModel model = parseModelFromJson(modelJson);
                if (model != null) {
                    models.add(model);
                    parsedModels++;
                } else {
                    failedModels++;
                }
            }

        } catch (Exception e) {
            Log.error("Failed to parse OpenRouter models response: " + e.getMessage());
        }

        return models;
    }

    /**
     * Parse a single model from JSON.
     */
    private OpenRouterModel parseModelFromJson(JsonObject json) {
        try {
            // Get required ID field
            if (!json.has("id") || json.get("id").isJsonNull()) {
                Log.debug("Skipping model without ID");
                return null;
            }
            String id = json.get("id").getAsString();
            OpenRouterModel model = new OpenRouterModel(id);

            // Optional string fields
            model.canonicalSlug = getStringSafely(json, "canonical_slug");
            model.name = getStringSafely(json, "name");
            model.description = getStringSafely(json, "description");

            // Optional long field
            if (json.has("created") && !json.get("created").isJsonNull()) {
                try {
                    model.created = json.get("created").getAsLong();
                } catch (Exception e) {
                    Log.debug("Invalid created timestamp for model " + id + ": " + e.getMessage());
                    model.created = System.currentTimeMillis() / 1000; // Fallback
                }
            }

            // Optional int field
            if (json.has("context_length") && !json.get("context_length").isJsonNull()) {
                try {
                    model.contextLength = json.get("context_length").getAsInt();
                } catch (Exception e) {
                    Log.debug("Invalid context_length for model " + id + ": " + e.getMessage());
                    model.contextLength = 4096; // Fallback
                }
            }

            // Parse pricing (required for multiplier calculation)
            if (json.has("pricing") && !json.get("pricing").isJsonNull()) {
                try {
                    JsonObject pricingJson = json.getAsJsonObject("pricing");
                    OpenRouterModel.Pricing pricing = new OpenRouterModel.Pricing();

                    // Required pricing fields - use defaults if missing
                    pricing.prompt = getStringSafely(pricingJson, "prompt") != null ?
                        pricingJson.get("prompt").getAsString() : "0.000001";
                    pricing.completion = getStringSafely(pricingJson, "completion") != null ?
                        pricingJson.get("completion").getAsString() : "0.000001";
                    pricing.request = getStringSafely(pricingJson, "request") != null ?
                        pricingJson.get("request").getAsString() : "0";
                    pricing.image = getStringSafely(pricingJson, "image") != null ?
                        pricingJson.get("image").getAsString() : "0";

                    model.pricing = pricing;

                    // Calculate multiplier based on pricing
                    model.calculatedMultiplier = calculateMultiplier(pricing);
                } catch (Exception e) {
                    Log.debug("Failed to parse pricing for model " + id + ": " + e.getMessage());
                    // Create default pricing
                    OpenRouterModel.Pricing pricing = new OpenRouterModel.Pricing();
                    pricing.prompt = "0.000001";
                    pricing.completion = "0.000001";
                    pricing.request = "0";
                    pricing.image = "0";
                    model.pricing = pricing;
                    model.calculatedMultiplier = 1.0; // Default multiplier
                }
            } else {
                // No pricing info - create defaults
                Log.debug("No pricing info for model " + id + ", using defaults");
                OpenRouterModel.Pricing pricing = new OpenRouterModel.Pricing();
                pricing.prompt = "0.000001";
                pricing.completion = "0.000001";
                pricing.request = "0";
                pricing.image = "0";
                model.pricing = pricing;
                model.calculatedMultiplier = 1.0;
            }

            // Parse architecture (optional)
            if (json.has("architecture") && !json.get("architecture").isJsonNull()) {
                try {
                    JsonObject archJson = json.getAsJsonObject("architecture");
                    OpenRouterModel.Architecture arch = new OpenRouterModel.Architecture();
                    arch.modality = getStringSafely(archJson, "modality");
                    arch.tokenizer = getStringSafely(archJson, "tokenizer");
                    arch.instructType = getStringSafely(archJson, "instruct_type");

                    // Parse modality arrays
                    if (archJson.has("input_modalities") && !archJson.get("input_modalities").isJsonNull()) {
                        arch.inputModalities = parseStringArray(archJson.getAsJsonArray("input_modalities"));
                    }
                    if (archJson.has("output_modalities") && !archJson.get("output_modalities").isJsonNull()) {
                        arch.outputModalities = parseStringArray(archJson.getAsJsonArray("output_modalities"));
                    }

                    model.architecture = arch;
                } catch (Exception e) {
                    Log.debug("Failed to parse architecture for model " + id + ": " + e.getMessage());
                }
            }

            // Parse top provider (optional)
            if (json.has("top_provider") && !json.get("top_provider").isJsonNull()) {
                try {
                    JsonObject providerJson = json.getAsJsonObject("top_provider");
                    OpenRouterModel.TopProvider provider = new OpenRouterModel.TopProvider();

                    if (providerJson.has("is_moderated") && !providerJson.get("is_moderated").isJsonNull()) {
                        provider.isModerated = providerJson.get("is_moderated").getAsBoolean();
                    }
                    if (providerJson.has("context_length") && !providerJson.get("context_length").isJsonNull()) {
                        provider.contextLength = providerJson.get("context_length").getAsInt();
                    }
                    if (providerJson.has("max_completion_tokens") && !providerJson.get("max_completion_tokens").isJsonNull()) {
                        provider.maxCompletionTokens = providerJson.get("max_completion_tokens").getAsInt();
                    }

                    model.topProvider = provider;
                } catch (Exception e) {
                    Log.debug("Failed to parse top_provider for model " + id + ": " + e.getMessage());
                }
            }

            // Parse supported parameters (optional)
            if (json.has("supported_parameters") && !json.get("supported_parameters").isJsonNull()) {
                try {
                    model.supportedParameters = parseStringArray(json.getAsJsonArray("supported_parameters"));
                } catch (Exception e) {
                    Log.debug("Failed to parse supported_parameters for model " + id + ": " + e.getMessage());
                }
            }

            model.lastUpdated = System.currentTimeMillis();
            model.isActive = true;

            return model;

        } catch (Exception e) {
            // Try to get the model ID for better error reporting
            String modelId = "unknown";
            try {
                if (json.has("id") && !json.get("id").isJsonNull()) {
                    modelId = json.get("id").getAsString();
                }
            } catch (Exception idException) {
                // Ignore
            }

            Log.error("Failed to parse model '" + modelId + "' from JSON: " + e.getMessage());
            // Log the raw JSON for debugging (truncated)
            String jsonStr = json.toString();
            Log.debug("Failed model JSON (" + modelId + "): " + jsonStr.substring(0, Math.min(500, jsonStr.length())));
            return null;
        }
    }

    /** Threshold below which we treat pricing as free (e.g. OpenRouter free-tier models). */
    private static final double FREE_PRICING_THRESHOLD_PER_1M = 0.0001;

    /**
     * Calculate multiplier based on pricing.
     * Baseline: 1x = $1 per 1M tokens (effective cost at 3:1 input:output ratio).
     * Multiplier = effective $/1M / baseline; can be below 1 for cheaper models.
     * Rounded to nearest 0.25; free models return 0.
     */
    private double calculateMultiplier(OpenRouterModel.Pricing pricing) {
        if (pricing == null) {
            return 1.0;
        }

        double costPer1MTokens = pricing.getCostPer1MTokens();

        // Free / zero-cost models (e.g. openrouter-free): do not charge credits
        if (costPer1MTokens <= FREE_PRICING_THRESHOLD_PER_1M) {
            return 0.0;
        }

        // Ratio to baseline ($1/1M); no floor at 1.0 so cheap models get < 1x
        double ratio = costPer1MTokens / BASE_COST_PER_1M_TOKENS;
        return Math.round(ratio * 4.0) / 4.0;
    }

    /**
     * Test multiplier calculation with sample pricing (3:1 input:output, baseline $1/1M).
     * Used for debugging and verification.
     */
    public void testMultiplierCalculation() {
        OpenRouterModel.Pricing highPricing = new OpenRouterModel.Pricing();
        highPricing.prompt = "0.00003";
        highPricing.completion = "0.00006";
        Log.info("High-cost model multiplier test: " + calculateMultiplier(highPricing));

        OpenRouterModel.Pricing midPricing = new OpenRouterModel.Pricing();
        midPricing.prompt = "0.000001";
        midPricing.completion = "0.000005";
        Log.info("Mid-cost model ($1 in / $5 out per 1M) multiplier test: " + calculateMultiplier(midPricing));

        OpenRouterModel.Pricing cheapPricing = new OpenRouterModel.Pricing();
        cheapPricing.prompt = "0.0000002";
        cheapPricing.completion = "0.0000005";
        Log.info("Cheap model ($0.2 in / $0.5 out per 1M) multiplier test: " + calculateMultiplier(cheapPricing));
    }

    /**
     * Update the model database with fetched models.
     */
    public void updateModelsInDatabase(List<OpenRouterModel> fetchedModels) {
        int added = 0;
        int updated = 0;
        int deactivated = 0;

        // If no models were fetched, don't deactivate existing ones
        if (fetchedModels.isEmpty()) {
            Log.warn("No models fetched from OpenRouter - keeping existing models active");
            return;
        }

        // Mark all existing models as potentially inactive
        List<OpenRouterModel> existingModels = OpenRouterModelUtils.getAllActiveModels();
        for (OpenRouterModel existing : existingModels) {
            existing.isActive = false;
            OpenRouterModelUtils.saveModel(existing);
        }

        // Update or add fetched models
        for (OpenRouterModel fetched : fetchedModels) {
            OpenRouterModel existing = OpenRouterModelUtils.getModelById(fetched.id);

            if (existing == null) {
                // New model
                OpenRouterModelUtils.saveModel(fetched);
                added++;
            } else {
                // Update existing model
                existing.canonicalSlug = fetched.canonicalSlug;
                existing.name = fetched.name;
                existing.created = fetched.created;
                existing.pricing = fetched.pricing;
                existing.contextLength = fetched.contextLength;
                existing.architecture = fetched.architecture;
                existing.topProvider = fetched.topProvider;
                existing.perRequestLimits = fetched.perRequestLimits;
                existing.supportedParameters = fetched.supportedParameters;
                existing.defaultParameters = fetched.defaultParameters;
                existing.description = fetched.description;
                existing.expirationDate = fetched.expirationDate;
                existing.calculatedMultiplier = fetched.calculatedMultiplier;
                existing.isActive = true;
                existing.lastUpdated = fetched.lastUpdated;

                OpenRouterModelUtils.saveModel(existing);
                updated++;
            }
        }
    }

    /**
     * Update AIModelCostConfig with calculated multipliers.
     */
    public void updateCostConfigMultipliers() {
        List<OpenRouterModel> textModels = OpenRouterModelUtils.getTextToTextModels();

        for (OpenRouterModel model : textModels) {
            AIModelCostConfig.setMultiplier(model.id, model.calculatedMultiplier);
            // Also set canonical slug if different
            if (!model.id.equals(model.canonicalSlug)) {
                AIModelCostConfig.setMultiplier(model.canonicalSlug, model.calculatedMultiplier);
            }
        }
    }

    /**
     * Ensure some default models exist in the database.
     * This provides fallbacks if OpenRouter sync fails.
     */
    public void ensureDefaultModelsExist() {
        List<OpenRouterModel> existingModels = OpenRouterModelUtils.getAllActiveModels();

        if (existingModels.isEmpty()) {
            Log.info("No OpenRouter models found - adding default models for development");

            for (GlobalAiModelDefaults.Model model : GlobalAiModelDefaults.models()) {
                addDefaultModel(model);
            }

            Log.info("Added default OpenRouter models to database");
        } else {
            Log.info("Found " + existingModels.size() + " existing OpenRouter models");
        }
    }

    private void addDefaultModel(GlobalAiModelDefaults.Model defaultModel) {
        OpenRouterModel model = new OpenRouterModel(defaultModel.openRouterId);
        model.canonicalSlug = defaultModel.openRouterId;
        model.name = defaultModel.displayName;
        model.created = System.currentTimeMillis() / 1000; // Current time
        model.contextLength = 4096;
        model.description = "Default model - pricing may not be accurate";

        // Create pricing
        OpenRouterModel.Pricing pricing = new OpenRouterModel.Pricing();
        pricing.prompt = "0." + String.format("%06d", (int)(defaultModel.promptCost * 1000000));
        pricing.completion = "0." + String.format("%06d", (int)(defaultModel.completionCost * 1000000));
        pricing.request = "0";
        pricing.image = "0";
        model.pricing = pricing;

        // Default models are used for chat/tools; mark as supporting tool calls
        model.supportedParameters = new ArrayList<>();
        model.supportedParameters.add("tools");
        model.supportedParameters.add("tool_choice");

        // Set multiplier
        model.calculatedMultiplier = defaultModel.costMultiplier;
        model.isActive = true;
        model.lastUpdated = System.currentTimeMillis();

        OpenRouterModelUtils.saveModel(model);
    }

    // Helper methods
    private String getStringSafely(JsonObject json, String key) {
        return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : null;
    }

    private List<String> parseStringArray(JsonArray array) {
        List<String> list = new ArrayList<>();
        if (array != null) {
            for (JsonElement element : array) {
                list.add(element.getAsString());
            }
        }
        return list;
    }
}