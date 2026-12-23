package dev.coolbot.bot.services;

import com.theokanning.openai.service.OpenAiService;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GlobalAiConfigUtils;

import java.time.Duration;

public class OpenRouterServiceManager {
    public static final String BASE_URL = "https://openrouter.ai/api/v1/";

    public record Credential(String key, boolean guildOwned) {
        @Override
        public String toString() {
            return guildOwned ? "guild OpenRouter credential" : "managed OpenRouter credential";
        }
    }

    public Credential resolve(String guildId) {
        String guildKey = GuildOpenRouterCredentials.read(guildId);
        if (guildKey != null) return new Credential(guildKey, true);
        GlobalAiConfigUtils.throwIfAiDisabled();
        return new Credential(Bot.config.getOpenRouterAPIKey(), false);
    }

    public OpenAiService getService(String guildId) {
        return getService(resolve(guildId));
    }

    public OpenAiService getService(Credential credential) {
        return new OpenAiService(credential.key(), Duration.ofSeconds(120), BASE_URL);
    }
}
