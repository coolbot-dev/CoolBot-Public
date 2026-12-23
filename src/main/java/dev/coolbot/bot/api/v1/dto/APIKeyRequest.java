package dev.coolbot.bot.api.v1.dto;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;

public class APIKeyRequest {
    @NotBlank
    @Pattern(regexp = "sk-or-[a-zA-Z0-9]{48}", message = "Invalid OpenRouter API key format")
    private String apiKey;
    
    public String getApiKey() {
        return apiKey;
    }
    
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }
}
