package dev.coolbot.bot.services;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.coolbot.bot.db.dbutils.GlobalAiConfigUtils;
import dev.coolbot.bot.utils.Log;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Calls OpenRouter Embeddings API and parses embeddings + usage (total_tokens).
 * Used for RAG indexing and query embedding.
 */
public class EmbeddingService {

    private static final String EMBEDDINGS_URL = "https://openrouter.ai/api/v1/embeddings";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);
    /** Hardcoded embedding model (4096 dimensions). */
    private static final String EMBEDDING_MODEL = "qwen/qwen3-embedding-8b";

    private final HttpClient httpClient;
    private final OpenRouterServiceManager openRouterManager;

    public EmbeddingService() {
        this.httpClient = dev.coolbot.bot.utils.SharedHttp.client();
        this.openRouterManager = new OpenRouterServiceManager();
    }

    /**
     * Result of an embedding call: one vector per input, plus token usage for cost tracking.
     */
    public static class EmbeddingResult {
        private final List<double[]> embeddings;
        private final int totalTokens;
        private final String model;
        private final boolean guildOwned;

        public EmbeddingResult(List<double[]> embeddings, int totalTokens, String model, boolean guildOwned) {
            this.embeddings = embeddings;
            this.totalTokens = totalTokens;
            this.model = model;
            this.guildOwned = guildOwned;
        }

        public List<double[]> getEmbeddings() {
            return embeddings;
        }

        public int getTotalTokens() {
            return totalTokens;
        }

        public boolean isGuildOwned() {
            return guildOwned;
        }

        public String getModel() {
            return model;
        }

        public double[] getFirstEmbedding() {
            return embeddings.isEmpty() ? null : embeddings.get(0);
        }
    }

    /**
     * Embed a single string. Returns one vector and usage.
     */
    public EmbeddingResult embed(String guildId, String model, String input) {
        return embed(guildId, model, List.of(input));
    }

    /**
     * Embed multiple strings in one request. Returns one vector per input and total usage.
     */
    public EmbeddingResult embed(String guildId, String model, List<String> inputs) {
        if (GlobalAiConfigUtils.isAiDisabled(guildId)) {
            Log.info("EmbeddingService: blocked by global AI kill switch for guild " + guildId);
            return null;
        }
        if (inputs == null || inputs.isEmpty()) {
            return new EmbeddingResult(List.of(), 0, model != null ? model : "", false);
        }
        OpenRouterServiceManager.Credential credential = openRouterManager.resolve(guildId);
        String apiKey = credential.key();
        if (apiKey == null || apiKey.isEmpty()) {
            Log.warn("EmbeddingService: No OpenRouter API key for guild " + guildId);
            return null;
        }
        String effectiveModel = model != null && !model.isEmpty()
                ? model
                : EMBEDDING_MODEL;

        JsonObject body = new JsonObject();
        body.addProperty("model", effectiveModel);
        if (inputs.size() == 1) {
            body.addProperty("input", inputs.get(0));
        } else {
            JsonArray arr = new JsonArray();
            for (String s : inputs) {
                arr.add(s);
            }
            body.add("input", arr);
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(EMBEDDINGS_URL))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .timeout(REQUEST_TIMEOUT)
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                Log.error("EmbeddingService: OpenRouter embeddings HTTP " + response.statusCode() + " - " + response.body());
                return null;
            }
            return parseResponse(response.body(), effectiveModel, credential.guildOwned());
        } catch (Exception e) {
            Log.error("EmbeddingService: Failed to call embeddings API: " + e.getMessage());
            Log.logStackTrace(e);
            return null;
        }
    }

    /**
     * Embedding model for all guilds (fixed to qwen3-embedding-8b).
     */
    public static String getEmbeddingModelForGuild(String guildId) {
        return EMBEDDING_MODEL;
    }

    private static EmbeddingResult parseResponse(String json, String model, boolean guildOwned) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonArray data = root.has("data") ? root.getAsJsonArray("data") : new JsonArray();
            List<double[]> embeddings = new ArrayList<>();
            for (JsonElement el : data) {
                JsonObject obj = el.getAsJsonObject();
                JsonArray emb = obj.getAsJsonArray("embedding");
                double[] vec = new double[emb.size()];
                for (int i = 0; i < emb.size(); i++) {
                    vec[i] = emb.get(i).getAsDouble();
                }
                embeddings.add(vec);
            }
            int totalTokens = 0;
            if (root.has("usage") && !root.get("usage").isJsonNull()) {
                JsonObject usage = root.getAsJsonObject("usage");
                if (usage.has("total_tokens")) {
                    totalTokens = usage.get("total_tokens").getAsInt();
                }
            }
            return new EmbeddingResult(embeddings, totalTokens, model, guildOwned);
        } catch (Exception e) {
            Log.error("EmbeddingService: Failed to parse embeddings response: " + e.getMessage());
            return null;
        }
    }
}
