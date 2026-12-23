package dev.coolbot.bot.services.guildtransfer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class GuildExportJobStore {

    private static final GuildExportJobStore INSTANCE = new GuildExportJobStore();
    private static final long DOWNLOAD_TOKEN_TTL_SECONDS = 3600;

    private final Map<String, GuildExportJob> jobsById = new ConcurrentHashMap<>();
    private final Map<String, String> jobIdByDownloadToken = new ConcurrentHashMap<>();

    private GuildExportJobStore() {
    }

    public static GuildExportJobStore getInstance() {
        return INSTANCE;
    }

    public GuildExportJob create(String guildId, String requestedByUserId) {
        String jobId = UUID.randomUUID().toString();
        GuildExportJob job = new GuildExportJob(jobId, guildId, requestedByUserId);
        jobsById.put(jobId, job);
        return job;
    }

    public Optional<GuildExportJob> find(String jobId) {
        return Optional.ofNullable(jobsById.get(jobId));
    }

    public Optional<GuildExportJob> latestFor(String guildId, String userId) {
        return jobsById.values().stream().filter(job -> job.guildId().equals(guildId) && job.requestedByUserId().equals(userId))
            .max(java.util.Comparator.comparing(GuildExportJob::createdAt));
    }

    public Optional<GuildExportJob> findByDownloadToken(String token) {
        String jobId = jobIdByDownloadToken.get(token);
        if (jobId == null) {
            return Optional.empty();
        }
        return find(jobId);
    }

    public void assignDownloadToken(GuildExportJob job) {
        String token = UUID.randomUUID().toString().replace("-", "");
        job.setDownloadToken(token, Instant.now().plusSeconds(DOWNLOAD_TOKEN_TTL_SECONDS));
        jobIdByDownloadToken.put(token, job.jobId());
    }

    public void cleanupJob(GuildExportJob job) {
        if (job.downloadToken() != null) {
            jobIdByDownloadToken.remove(job.downloadToken());
        }
        Path file = job.rawFile() != null ? job.rawFile() : job.encryptedFile();
        if (file != null) {
            try {
                Files.deleteIfExists(file);
                Path parent = file.getParent();
                if (parent != null) {
                    Files.deleteIfExists(parent);
                }
            } catch (Exception ignored) {
            }
        }
        jobsById.remove(job.jobId());
    }
}
