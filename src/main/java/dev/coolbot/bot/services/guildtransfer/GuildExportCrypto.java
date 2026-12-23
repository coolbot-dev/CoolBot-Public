package dev.coolbot.bot.services.guildtransfer;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.security.spec.KeySpec;
import java.util.Arrays;

/**
 * AES-256-GCM encryption for guild export packages.
 * Format: magic "CBGE1" (5) + salt (16) + iv (12) + ciphertext.
 */
public final class GuildExportCrypto {

    public static final byte[] MAGIC = new byte[]{'C', 'B', 'G', 'E', '1'};
    private static final int SALT_LENGTH = 16;
    private static final int IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int KEY_BITS = 256;
    private static final int PBKDF2_ITERATIONS = 100_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private GuildExportCrypto() {
    }

    public static void encryptFile(Path plainZip, Path encryptedOut, char[] passphrase) throws Exception {
        byte[] salt = new byte[SALT_LENGTH];
        byte[] iv = new byte[IV_LENGTH];
        RANDOM.nextBytes(salt);
        RANDOM.nextBytes(iv);

        SecretKey key = deriveKey(passphrase, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));

        try (OutputStream fos = Files.newOutputStream(encryptedOut)) {
            fos.write(MAGIC);
            fos.write(salt);
            fos.write(iv);
            try (InputStream in = Files.newInputStream(plainZip);
                 CipherOutputStream cos = new CipherOutputStream(fos, cipher)) {
                in.transferTo(cos);
            }
        } finally {
            Arrays.fill(passphrase, '\0');
        }
    }

    public static void decryptToFile(Path encryptedIn, Path plainZip, char[] passphrase) throws Exception {
        long fileSize = Files.size(encryptedIn);
        if (fileSize < MAGIC.length + SALT_LENGTH + IV_LENGTH + 1) {
            throw new IOException("Invalid guild export file (too small)");
        }

        try (InputStream in = Files.newInputStream(encryptedIn)) {
            byte[] magic = in.readNBytes(MAGIC.length);
            if (!Arrays.equals(magic, MAGIC)) {
                throw new IOException("Invalid guild export file (bad magic header)");
            }
            byte[] salt = in.readNBytes(SALT_LENGTH);
            byte[] iv = in.readNBytes(IV_LENGTH);

            SecretKey key = deriveKey(passphrase, salt);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));

            try (CipherInputStream cis = new CipherInputStream(in, cipher);
                 OutputStream out = Files.newOutputStream(plainZip)) {
                cis.transferTo(out);
            }
        } catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().toLowerCase().contains("tag")) {
                throw new IOException("Wrong passphrase or corrupted export file", e);
            }
            throw e;
        } finally {
            Arrays.fill(passphrase, '\0');
        }
    }

    private static SecretKey deriveKey(char[] passphrase, byte[] salt) throws Exception {
        KeySpec spec = new PBEKeySpec(passphrase, salt, PBKDF2_ITERATIONS, KEY_BITS);
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        byte[] keyBytes = factory.generateSecret(spec).getEncoded();
        return new SecretKeySpec(keyBytes, "AES");
    }
}
