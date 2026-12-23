package dev.coolbot.bot.services;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildAIConfigUtils;
import dev.coolbot.bot.db.dbutils.GlobalAiConfigUtils;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.utils.FileUpload;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Service for generating images through the OpenRouter Images API.
 * Uses the guild OpenRouter credential when configured.
 */
public class AIImageGenerationService {

    private static final String DEFAULT_IMAGE_MODEL = "openai/gpt-image-1";

    public static boolean isImageGenerationAllowedForGuild(String guildId) {
        return guildId != null && !guildId.isBlank() && !GlobalAiConfigUtils.isAiDisabled(guildId);
    }

    public record GeneratedImage(MessageEmbed embed, byte[] attachment, String filename) {
        public List<FileUpload> uploads() {
            return attachment == null ? List.of() : List.of(FileUpload.fromData(attachment, filename));
        }
    }

    public GeneratedImage generateImage(String prompt, String model, String size,
                                      String guildId, String userId, String userName, String userAvatarUrl) {
        String modelId = model;
        if (guildId != null && (modelId == null || !modelId.contains("/"))) {
            modelId = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId).imageModelId;
        }
        if (modelId == null || !modelId.contains("/") || "black-forest-labs/flux-1.1-pro".equals(modelId)) {
            modelId = DEFAULT_IMAGE_MODEL;
        }

        try {
            OpenRouterServiceManager.Credential credential = new OpenRouterServiceManager().resolve(guildId);
            if (credential.key() == null || credential.key().isBlank()) return null;
            JsonObject body = new JsonObject();
            body.addProperty("model", modelId);
            body.addProperty("prompt", prompt);
            body.addProperty("output_format", "png");
            if (size != null) {
                body.addProperty("aspect_ratio", switch (size) {
                    case "1024x1792" -> "2:3";
                    case "1792x1024" -> "3:2";
                    default -> "1:1";
                });
            }

            HttpRequest request = HttpRequest.newBuilder(URI.create(OpenRouterServiceManager.BASE_URL + "images"))
                    .header("Authorization", "Bearer " + credential.key())
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(180))
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
            HttpResponse<String> response = dev.coolbot.bot.utils.SharedHttp.client().send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                Log.warn("OpenRouter image request failed: HTTP " + response.statusCode());
                return null;
            }
            JsonObject result = JsonParser.parseString(response.body()).getAsJsonObject();
            String base64 = result.getAsJsonArray("data").get(0).getAsJsonObject().get("b64_json").getAsString();
            byte[] image = java.util.Base64.getDecoder().decode(base64);
            if (guildId != null && userId != null && !new AIUsageTrackingService()
                    .trackImageUsage(guildId, userId, modelId, UUID.randomUUID().toString(), credential.guildOwned())) {
                return null;
            }

            String filename = UUID.randomUUID() + ".png";
            String cdn = Bot.config.getCdnURL();
            boolean useCdn = Bot.config.isPublicOnInternet && cdn != null && !cdn.isBlank();
            String imageUrl = "attachment://" + filename;
            if (useCdn) {
                Path directory = Path.of(Bot.config.getDirectory(), "Assets", "Dalle");
                Files.createDirectories(directory);
                Files.write(directory.resolve(filename), image);
                imageUrl = cdn + "/dalle/" + filename;
            }

            MessageEmbed embed = EmbedUtils.getBuilder()
                    .setImage(imageUrl)
                    .setDescription(String.format("### Generated using OpenRouter (%s)\nPrompt: ```%s```", modelId, prompt.substring(0, Math.min(prompt.length(), 3000))))
                    .setTitle(userName + "'s image", useCdn ? imageUrl : null)
                    .setColor(142)
                    .setTimestamp(ZonedDateTime.now())
                    .setAuthor(userName, null, userAvatarUrl)
                    .build();
            return new GeneratedImage(embed, useCdn ? null : image, filename);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            Log.warn("OpenRouter image generation failed: " + e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * Check if a message contains an image generation request.
     * Looks for keywords like "generate image", "create image", "dalle", etc.
     * 
     * @param messageContent The message content to check
     * @return true if the message appears to be requesting image generation
     */
    public boolean isImageGenerationRequest(String messageContent) {
        if (messageContent == null || messageContent.trim().isEmpty()) {
            return false;
        }
        
        String lower = messageContent.toLowerCase();
        return lower.contains("generate image") || 
               lower.contains("create image") || 
               lower.contains("make image") ||
               lower.contains("draw image") ||
               lower.contains("/dalle") ||
               lower.contains("dall-e") ||
               lower.startsWith("image:");
    }
    
    /**
     * Extract the prompt from an image generation request.
     * Removes common prefixes like "generate image:", "create image:", etc.
     * 
     * @param messageContent The message content
     * @return The extracted prompt, or null if not found
     */
    public String extractImagePrompt(String messageContent) {
        if (messageContent == null || messageContent.trim().isEmpty()) {
            return null;
        }
        
        String lower = messageContent.toLowerCase();
        String prompt = messageContent;
        
        // Remove common prefixes
        if (lower.startsWith("generate image:")) {
            prompt = messageContent.substring("generate image:".length()).trim();
        } else if (lower.startsWith("create image:")) {
            prompt = messageContent.substring("create image:".length()).trim();
        } else if (lower.startsWith("make image:")) {
            prompt = messageContent.substring("make image:".length()).trim();
        } else if (lower.startsWith("draw image:")) {
            prompt = messageContent.substring("draw image:".length()).trim();
        } else if (lower.startsWith("/dalle")) {
            prompt = messageContent.substring("/dalle".length()).trim();
            // Remove any additional text after space if it's a command format
            if (prompt.contains(" ")) {
                prompt = prompt.substring(prompt.indexOf(" ") + 1).trim();
            }
        } else if (lower.startsWith("image:")) {
            prompt = messageContent.substring("image:".length()).trim();
        } else if (lower.contains("generate image") || lower.contains("create image")) {
            // Extract text after the keyword
            int idx = Math.max(lower.indexOf("generate image"), lower.indexOf("create image"));
            if (idx >= 0) {
                prompt = messageContent.substring(idx + (lower.contains("generate image") ? "generate image".length() : "create image".length())).trim();
                // Remove ":" if present
                if (prompt.startsWith(":")) {
                    prompt = prompt.substring(1).trim();
                }
            }
        }
        
        return prompt.isEmpty() ? null : prompt;
    }
    
}
