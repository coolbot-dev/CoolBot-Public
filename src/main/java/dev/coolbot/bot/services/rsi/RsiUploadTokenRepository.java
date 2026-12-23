package dev.coolbot.bot.services.rsi;

import dev.coolbot.bot.Bot;
import org.bson.Document;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Updates.set;

/**
 * One-time tokens for RSI roster upload from the Chrome extension.
 * Collection: rsi_upload_tokens
 */
public class RsiUploadTokenRepository {

    private static final String COLLECTION = "rsi_upload_tokens";
    private static final int TOKEN_BYTES = 32;
    private static final long EXPIRY_MINUTES = 10;
    private static final SecureRandom RNG = new SecureRandom();

    /**
     * Creates a token for the given user/guild/org. Caller must have already verified orgSlug is set in config.
     */
    public String create(String userId, String guildId, String orgSlug) {
        String token = HexFormat.of().formatHex(RNG.generateSeed(TOKEN_BYTES));
        long now = System.currentTimeMillis();
        long expiresAt = now + TimeUnit.MINUTES.toMillis(EXPIRY_MINUTES);
        Document doc = new Document()
                .append("token", token)
                .append("userId", userId)
                .append("guildId", guildId)
                .append("orgSlug", orgSlug != null ? orgSlug : "")
                .append("expiresAt", expiresAt)
                .append("usedAt", null);
        Bot.database.getCollection(COLLECTION).insertOne(doc);
        return token;
    }

    /**
     * Consumes the token if valid (not expired, not used). Returns the document or null.
     */
    public Document consume(String token) {
        if (token == null || token.isBlank()) return null;
        long now = System.currentTimeMillis();
        return Bot.database.getCollection(COLLECTION).findOneAndUpdate(
                and(
                        eq("token", token.trim()),
                        eq("usedAt", null),
                        new Document("expiresAt", new Document("$gt", now))
                ),
                set("usedAt", now)
        );
    }
}
