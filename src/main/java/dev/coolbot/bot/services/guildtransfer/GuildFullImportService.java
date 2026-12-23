package dev.coolbot.bot.services.guildtransfer;

import dev.coolbot.bot.utils.Log;

import java.nio.file.Files;
import java.nio.file.Path;

public final class GuildFullImportService {

    private static final GuildFullImportService INSTANCE = new GuildFullImportService();

    private GuildFullImportService() {
    }

    public static GuildFullImportService getInstance() {
        return INSTANCE;
    }

    public void importPackage(String guildId, Path encryptedFile, char[] passphrase) throws Exception {
        Path workDir = Files.createTempDirectory("coolbot-guild-import-");
        try {
            Path zipPath = workDir.resolve("package.zip");
            GuildExportCrypto.decryptToFile(encryptedFile, zipPath, passphrase);

            Path extractedDir = workDir.resolve("extracted");
            GuildExportZipHelper.extractZip(zipPath, extractedDir);
            GuildExportZipHelper.importFromExtractedDir(extractedDir, guildId);
            Log.info("[guild-import] completed guildId=" + guildId);
        } finally {
            try {
                Files.walk(workDir)
                        .sorted(java.util.Comparator.reverseOrder())
                        .forEach(path -> {
                            try {
                                Files.deleteIfExists(path);
                            } catch (Exception ignored) {
                            }
                        });
            } catch (Exception ignored) {
            }
        }
    }
}
