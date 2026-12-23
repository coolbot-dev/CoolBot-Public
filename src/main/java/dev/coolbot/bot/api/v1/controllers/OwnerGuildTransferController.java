package dev.coolbot.bot.api.v1.controllers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.operator.OwnerAuth;
import dev.coolbot.bot.services.guildtransfer.GuildExportJob;
import dev.coolbot.bot.services.guildtransfer.GuildExportJobStore;
import dev.coolbot.bot.services.guildtransfer.GuildFullExportService;
import dev.coolbot.bot.services.guildtransfer.GuildFullImportService;
import dev.coolbot.bot.utils.Log;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.dv8tion.jda.api.entities.Guild;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Owner-only full guild export/import endpoints.
 */
public class OwnerGuildTransferController {

    private static final String URL_SLUG = "/api/v1";
    private static final String EXPORT_PATH = URL_SLUG + "/owner/guilds/:guildid/full-export";
    private static final String EXPORT_JOB_PATH = URL_SLUG + "/owner/guilds/:guildid/full-export/:jobid";
    private static final String EXPORT_DOWNLOAD_PATH = URL_SLUG + "/owner/guilds/:guildid/full-export/:jobid/download";
    private static final String IMPORT_PATH = URL_SLUG + "/owner/guilds/:guildid/full-import";

    public OwnerGuildTransferController() {
        Spark.post(EXPORT_PATH, this::handleStartExport);
        Spark.get(EXPORT_JOB_PATH, this::handleExportStatus);
        Spark.get(EXPORT_DOWNLOAD_PATH, this::handleExportDownload);
        Spark.post(IMPORT_PATH, this::handleImport);
    }

    private Object handleStartExport(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, EXPORT_PATH, req);
        }
        String guildId = req.params(":guildid");
        if ("raw".equals(req.queryParams("format"))) {
            if (!guildId.matches("[1-9][0-9]{16,19}")) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Invalid Discord guild ID", "guildid", EXPORT_PATH, req);
            }
            return started(req, res, GuildFullExportService.getInstance()
                    .startRawExport(guildId, OwnerAuth.discordUserId(req)));
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Guild not found", "guildid", EXPORT_PATH, req);
        }

        String passphrase = parsePassphrase(req);
        if (passphrase == null || passphrase.length() < 8) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Passphrase must be at least 8 characters", "passphrase", EXPORT_PATH, req);
        }

        GuildExportJob job = GuildFullExportService.getInstance()
                .startExport(guildId, OwnerAuth.discordUserId(req), passphrase.toCharArray());

        return started(req, res, job);
    }

    private Object started(Request req, Response res, GuildExportJob job) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("jobId", job.jobId());
        payload.put("status", job.status().name().toLowerCase());
        res.type("application/json");
        return ApiResponse.success(payload, EXPORT_PATH, req);
    }

    private Object handleExportStatus(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, EXPORT_JOB_PATH, req);
        }
        String guildId = req.params(":guildid");
        String jobId = req.params(":jobid");
        return buildJobResponse(req, res, guildId, jobId, false);
    }

    private Object handleExportDownload(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, EXPORT_DOWNLOAD_PATH, req);
        }
        String guildId = req.params(":guildid");
        String jobId = req.params(":jobid");

        GuildExportJob job = GuildExportJobStore.getInstance().find(jobId).orElse(null);
        if (job == null || !job.guildId().equals(guildId)) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Export job not found", "jobid", EXPORT_DOWNLOAD_PATH, req);
        }
        boolean raw = job.rawFile() != null;
        Path file = raw ? job.rawFile() : job.encryptedFile();
        if (job.status() != GuildExportJob.Status.COMPLETED || file == null) {
            res.status(409);
            return ApiResponse.error("CONFLICT", "Export not ready", "status", EXPORT_DOWNLOAD_PATH, req);
        }

        try {
            String filename = "guild-" + guildId + (raw ? "-raw.zip" : ".coolbot-guild");
            res.type(raw ? "application/zip" : "application/octet-stream");
            res.header("Cache-Control", "no-store");
            res.header("Content-Disposition", "attachment; filename=\"" + filename + "\"");
            res.header("Content-Length", String.valueOf(Files.size(file)));
            Files.copy(file, res.raw().getOutputStream());
            res.raw().getOutputStream().flush();
            if (raw) GuildExportJobStore.getInstance().cleanupJob(job);
            return null;
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Download failed: " + e.getMessage(), null, EXPORT_DOWNLOAD_PATH, req);
        }
    }

    private Object handleImport(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, IMPORT_PATH, req);
        }
        String guildId = req.params(":guildid");
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Guild not found", "guildid", IMPORT_PATH, req);
        }

        try {
            String passphrase = req.headers("X-Guild-Export-Passphrase");
            if (passphrase == null || passphrase.isBlank()) {
                passphrase = req.queryParams("passphrase");
            }
            byte[] fileBytes = readRawBody(req);

            if (passphrase == null || passphrase.length() < 8) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Passphrase must be at least 8 characters", "passphrase", IMPORT_PATH, req);
            }
            if (fileBytes == null || fileBytes.length == 0) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Export file is required", "file", IMPORT_PATH, req);
            }

            Path tempFile = Files.createTempFile("guild-import-", ".coolbot-guild");
            try {
                Files.write(tempFile, fileBytes);
                GuildFullImportService.getInstance().importPackage(guildId, tempFile, passphrase.toCharArray());
            } finally {
                Files.deleteIfExists(tempFile);
            }

            Map<String, Object> payload = Map.of(
                    "guildId", guildId,
                    "imported", true
            );
            res.type("application/json");
            return ApiResponse.success(payload, IMPORT_PATH, req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(400);
            return ApiResponse.error("IMPORT_FAILED", e.getMessage() != null ? e.getMessage() : "Import failed", null, IMPORT_PATH, req);
        }
    }

    static Object buildJobResponse(Request req, Response res, String guildId, String jobId, boolean includePublicDownload) {
        GuildExportJob job = GuildExportJobStore.getInstance().find(jobId).orElse(null);
        if (job == null || !job.guildId().equals(guildId)) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Export job not found", "jobid", EXPORT_JOB_PATH, req);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("jobId", job.jobId());
        payload.put("guildId", job.guildId());
        payload.put("status", job.status().name().toLowerCase());
        payload.put("createdAt", job.createdAt().toString());
        if (job.error() != null) {
            payload.put("error", job.error());
        }
        if (job.status() == GuildExportJob.Status.COMPLETED) {
            payload.put("downloadPath", "/api/v1/owner/guilds/" + guildId + "/full-export/" + jobId + "/download");
            if (includePublicDownload && job.downloadToken() != null) {
                String apiBase = Bot.config != null ? Bot.config.apiURL : "";
                payload.put("publicDownloadUrl", apiBase + "/api/v1/guild-export/download/" + job.downloadToken());
            }
        }
        res.type("application/json");
        return ApiResponse.success(payload, EXPORT_JOB_PATH, req);
    }

    private String parsePassphrase(Request req) {
        String body = req.body();
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonObject json = JsonParser.parseString(body).getAsJsonObject();
            if (json.has("passphrase") && !json.get("passphrase").isJsonNull()) {
                return json.get("passphrase").getAsString();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static byte[] readRawBody(Request req) throws Exception {
        byte[] body = req.bodyAsBytes();
        if (body != null && body.length > 0) {
            return body;
        }
        try (InputStream in = req.raw().getInputStream()) {
            return in.readAllBytes();
        }
    }
}
