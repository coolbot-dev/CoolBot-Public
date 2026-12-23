package dev.coolbot.bot.db.objects;

public enum AuthTokenGrant {
    GPT_4("Usage of the full GPT-4 API"),
    DALL_E_3("Image generation with DALL-E-3"),
    DALL_E_3_TW("DALL-E-3 tall or wide images"),
    SUMMARY;

    private final String description;

    AuthTokenGrant(String description) {
        this.description = description;
    }

    AuthTokenGrant() {
        this.description = "No description provided";
    }
}
