package dev.coolbot.bot.services.guildtransfer;

import java.nio.file.Path;
import java.time.Instant;

public final class GuildExportJob {

    public enum Status {
        PENDING,
        RUNNING,
        COMPLETED,
        FAILED
    }

    private final String jobId;
    private final String guildId;
    private final String requestedByUserId;
    private final Instant createdAt;
    private volatile Status status;
    private volatile String error;
    private volatile Path encryptedFile;
    private volatile Path rawFile;
    private volatile String downloadToken;
    private volatile Instant downloadTokenExpiresAt;
    private volatile boolean downloadConsumed;

    public GuildExportJob(String jobId, String guildId, String requestedByUserId) {
        this.jobId = jobId;
        this.guildId = guildId;
        this.requestedByUserId = requestedByUserId;
        this.createdAt = Instant.now();
        this.status = Status.PENDING;
    }

    public String jobId() {
        return jobId;
    }

    public String guildId() {
        return guildId;
    }

    public String requestedByUserId() {
        return requestedByUserId;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Status status() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public String error() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public Path rawFile() {
        return rawFile;
    }

    void setRawFile(Path rawFile) {
        this.rawFile = rawFile;
    }

    public Path encryptedFile() {
        return encryptedFile;
    }

    public void setEncryptedFile(Path encryptedFile) {
        this.encryptedFile = encryptedFile;
    }

    public String downloadToken() {
        return downloadToken;
    }

    public void setDownloadToken(String downloadToken, Instant expiresAt) {
        this.downloadToken = downloadToken;
        this.downloadTokenExpiresAt = expiresAt;
    }

    public Instant downloadTokenExpiresAt() {
        return downloadTokenExpiresAt;
    }

    public boolean downloadConsumed() {
        return downloadConsumed;
    }

    public void markDownloadConsumed() {
        this.downloadConsumed = true;
    }
}
