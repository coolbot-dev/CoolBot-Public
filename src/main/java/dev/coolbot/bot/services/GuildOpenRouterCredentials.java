package dev.coolbot.bot.services;

import com.google.gson.JsonParser;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.SharedHttp;
import org.bson.Document;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;

import static com.mongodb.client.model.Filters.eq;

public final class GuildOpenRouterCredentials {
    private static final String COLLECTION = "guild_openrouter_credentials";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static SecretKeySpec encryptionKey;

    private GuildOpenRouterCredentials() {}

    private static Document find(String guildId) {
        if (guildId == null || guildId.isBlank() || Bot.database == null) return null;
        return Bot.database.getCollection(COLLECTION).find(eq("_id", guildId)).first();
    }

    public static boolean isConfigured(String guildId) {
        return find(guildId) != null;
    }

    public static String read(String guildId) {
        Document record = find(guildId);
        if (record == null) return null;
        try {
            byte[] nonce = Base64.getDecoder().decode(record.getString("nonce"));
            byte[] encrypted = Base64.getDecoder().decode(record.getString("ciphertext"));
            return new String(cipher(Cipher.DECRYPT_MODE, guildId, nonce).doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("The guild OpenRouter key could not be decrypted.");
        }
    }

    public static boolean save(String guildId, String actorId, String key) throws Exception {
        byte[] nonce = new byte[12];
        RANDOM.nextBytes(nonce);
        byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, guildId, nonce).doFinal(key.getBytes(StandardCharsets.UTF_8));
        HttpRequest check = HttpRequest.newBuilder(URI.create("https://openrouter.ai/api/v1/key"))
                .header("Authorization", "Bearer " + key)
                .timeout(Duration.ofSeconds(15))
                .GET().build();
        var response = SharedHttp.client().send(check, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) return false;
        var details = JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonObject("data");
        if ((details.has("is_management_key") && details.get("is_management_key").getAsBoolean())
                || (details.has("is_provisioning_key") && details.get("is_provisioning_key").getAsBoolean())) {
            return false;
        }

        Document record = new Document("_id", guildId)
                .append("nonce", Base64.getEncoder().encodeToString(nonce))
                .append("ciphertext", Base64.getEncoder().encodeToString(encrypted))
                .append("updatedBy", actorId)
                .append("updatedAt", System.currentTimeMillis());
        Bot.database.getCollection(COLLECTION).replaceOne(eq("_id", guildId), record,
                new com.mongodb.client.model.ReplaceOptions().upsert(true));
        return true;
    }

    public static void remove(String guildId) {
        Bot.database.getCollection(COLLECTION).deleteOne(eq("_id", guildId));
    }

    public static synchronized void initializeEncryptionKey() {
        if (encryptionKey != null) return;

        Path directory = Path.of(Bot.config.getDirectory());
        Path keyFile = directory.resolve(".guild-ai-key");
        Path lockFile = directory.resolve(".guild-ai-key.lock");
        try (var channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.lock()) {
            if (Files.notExists(keyFile, LinkOption.NOFOLLOW_LINKS)) {
                byte[] key = new byte[32];
                RANDOM.nextBytes(key);
                Path temporary = Files.createTempFile(directory, ".guild-ai-key-", ".tmp");
                try {
                    Files.writeString(temporary, Base64.getEncoder().encodeToString(key));
                    Files.move(temporary, keyFile, StandardCopyOption.ATOMIC_MOVE);
                } finally {
                    Files.deleteIfExists(temporary);
                }
            }

            byte[] key = Base64.getDecoder().decode(Files.readString(keyFile).trim());
            if (key.length != 32) throw new IllegalArgumentException("Invalid encryption key length.");
            encryptionKey = new SecretKeySpec(key, "AES");
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException("Could not initialize guild AI key storage.", e);
        }
    }

    private static Cipher cipher(int mode, String guildId, byte[] nonce) throws GeneralSecurityException {
        initializeEncryptionKey();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, encryptionKey, new GCMParameterSpec(128, nonce));
        cipher.updateAAD(guildId.getBytes(StandardCharsets.UTF_8));
        return cipher;
    }
}
