package dev.coolbot.bot.utils;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Arrays;

/** New values require a dedicated, independently generated 32-byte key. */
public final class AESUtil {
    private static final String PREFIX = "gcm1:";
    private static final SecureRandom RANDOM = new SecureRandom();
    private final SecretKeySpec key;

    public AESUtil() {
        this(System.getenv("COOLBOT_ENCRYPTION_KEY"));
    }

    AESUtil(String encoded) {
        if (encoded == null) throw new IllegalStateException("Missing COOLBOT_ENCRYPTION_KEY");
        byte[] bytes = Base64.getDecoder().decode(encoded);
        if (bytes.length != 32) throw new IllegalArgumentException("Expected a 32-byte encryption key");
        key = new SecretKeySpec(bytes, "AES");
        Arrays.fill(bytes, (byte) 0);
    }

    private Cipher cipher(int mode, byte[] iv) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, iv));
        cipher.updateAAD(PREFIX.getBytes(StandardCharsets.US_ASCII));
        return cipher;
    }

    public String encrypt(String text) {
        try {
            byte[] iv = new byte[12];
            RANDOM.nextBytes(iv);
            byte[] data = cipher(Cipher.ENCRYPT_MODE, iv).doFinal(text.getBytes(StandardCharsets.UTF_8));
            byte[] packet = Arrays.copyOf(iv, iv.length + data.length);
            System.arraycopy(data, 0, packet, iv.length, data.length);
            return PREFIX + Base64.getEncoder().encodeToString(packet);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Encryption failed", e);
        }
    }

    public String decrypt(String text) {
        if (!text.startsWith(PREFIX)) throw new IllegalArgumentException("Unsupported ciphertext version");
        byte[] data = Base64.getDecoder().decode(text.substring(PREFIX.length()));
        if (data.length < 28) throw new IllegalArgumentException("Invalid ciphertext");
        try {
            return new String(cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(data, 12))
                    .doFinal(data, 12, data.length - 12), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Cannot authenticate ciphertext", e);
        }
    }

    /** Offline conversion only. The caller must retain a backup and validate legacy plaintext. */
    public String migrateLegacy(String value, String legacyBearer) throws GeneralSecurityException {
        if (value.startsWith(PREFIX)) {
            decrypt(value);
            return value;
        }
        if (legacyBearer == null || legacyBearer.isBlank()) throw new IllegalArgumentException("Missing legacy key");
        var legacy = Cipher.getInstance("AES/ECB/PKCS5Padding");
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(legacyBearer.getBytes(StandardCharsets.UTF_8));
        legacy.init(Cipher.DECRYPT_MODE, new SecretKeySpec(digest, "AES"));
        return encrypt(new String(legacy.doFinal(Base64.getDecoder().decode(value)), StandardCharsets.UTF_8));
    }
}
