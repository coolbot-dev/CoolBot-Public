package dev.coolbot.bot.api.v1.controllers;

import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.services.guildtransfer.GuildExportJob;
import dev.coolbot.bot.services.guildtransfer.GuildExportJobStore;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.nio.file.Files;
import java.time.Instant;

/**
 * One-time token download for Discord-triggered guild exports.
 */
public class GuildExportDownloadController {

    private static final String DOWNLOAD_PATH = "/api/v1/guild-export/download/:token";

    public GuildExportDownloadController() {
        Spark.get(DOWNLOAD_PATH, this::handleDownload);
    }

    private Object handleDownload(Request req, Response res) {
        String token = req.params(":token");
        GuildExportJob job = GuildExportJobStore.getInstance().findByDownloadToken(token).orElse(null);
        if (job == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Download link not found or expired", "token", DOWNLOAD_PATH, req);
        }
        if (job.downloadConsumed()) {
            res.status(410);
            return ApiResponse.error("GONE", "Download link already used", "token", DOWNLOAD_PATH, req);
        }
        if (job.downloadTokenExpiresAt() != null && job.downloadTokenExpiresAt().isBefore(Instant.now())) {
            res.status(410);
            return ApiResponse.error("GONE", "Download link expired", "token", DOWNLOAD_PATH, req);
        }
        if (job.status() != GuildExportJob.Status.COMPLETED || job.encryptedFile() == null) {
            res.status(409);
            return ApiResponse.error("CONFLICT", "Export not ready", "status", DOWNLOAD_PATH, req);
        }

        try {
            job.markDownloadConsumed();
            String filename = "guild-" + job.guildId() + ".coolbot-guild";
            res.type("application/octet-stream");
            res.header("Content-Disposition", "attachment; filename=\"" + filename + "\"");
            res.header("Content-Length", String.valueOf(Files.size(job.encryptedFile())));
            Files.copy(job.encryptedFile(), res.raw().getOutputStream());
            res.raw().getOutputStream().flush();
            GuildExportJobStore.getInstance().cleanupJob(job);
            return null;
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Download failed: " + e.getMessage(), null, DOWNLOAD_PATH, req);
        }
    }
}
