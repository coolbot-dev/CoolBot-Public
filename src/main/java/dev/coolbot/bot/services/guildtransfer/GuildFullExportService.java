package dev.coolbot.bot.services.guildtransfer;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public final class GuildFullExportService {

    private static final GuildFullExportService INSTANCE = new GuildFullExportService();

    private GuildFullExportService() {
    }

    public static GuildFullExportService getInstance() {
        return INSTANCE;
    }

    public GuildExportJob startExport(String guildId, String requestedByUserId, char[] passphrase) {
        GuildExportJob job = GuildExportJobStore.getInstance().create(guildId, requestedByUserId);
        CompletableFuture.runAsync(() -> runExport(job, passphrase, false));
        return job;
    }

    public GuildExportJob startRawExport(String guildId, String requestedByUserId) {
        GuildExportJob job = GuildExportJobStore.getInstance().create(guildId, requestedByUserId);
        CompletableFuture.runAsync(() -> runExport(job, null, true));
        return job;
    }

    private void runExport(GuildExportJob job, char[] passphrase, boolean raw) {
        job.setStatus(GuildExportJob.Status.RUNNING);
        Path workDir = null;
        try {
            Guild guild = raw ? null : Bot.jda.getGuildById(job.guildId());
            GuildExportContext ctx = GuildExportRegistry.buildContext(job.guildId(), guild);

            workDir = Files.createTempDirectory("coolbot-guild-export-");
            Path zipPath = workDir.resolve("package.zip");
            if (raw) {
                GuildExportZipHelper.writeRawZip(zipPath, ctx);
                job.setRawFile(zipPath);
            } else {
                Path encryptedPath = workDir.resolve("guild-" + job.guildId() + ".coolbot-guild");
                GuildExportZipHelper.writeZip(zipPath, job.guildId(), ctx);
                GuildExportCrypto.encryptFile(zipPath, encryptedPath, passphrase);
                Files.deleteIfExists(zipPath);
                job.setEncryptedFile(encryptedPath);
                GuildExportJobStore.getInstance().assignDownloadToken(job);
            }
            job.setStatus(GuildExportJob.Status.COMPLETED);
            Log.info("[guild-export] completed guildId=" + job.guildId() + " jobId=" + job.jobId());
        } catch (Exception e) {
            job.setError(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            job.setStatus(GuildExportJob.Status.FAILED);
            Log.info("[guild-export] failed guildId=" + job.guildId() + " jobId=" + job.jobId() + " error=" + job.error());
            Log.logStackTrace(e);
            if (workDir != null) {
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
        } finally {
            if (raw) {
                CompletableFuture.delayedExecutor(15, TimeUnit.MINUTES)
                        .execute(() -> GuildExportJobStore.getInstance().cleanupJob(job));
            }
        }
    }
}
