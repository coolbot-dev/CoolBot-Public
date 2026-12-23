package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v2.dto.template.XenonTemplateData;
import dev.coolbot.bot.services.template.BackupZipExtract;
import dev.coolbot.bot.services.template.BackupZipService;
import dev.coolbot.bot.services.template.CoolBotConfigApply;
import dev.coolbot.bot.services.template.TemplateApplyService;
import dev.coolbot.bot.services.template.TemplateExportService;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Template/backup export and apply. Requires Manage Server.
 * Export: GET/POST returns Xenon-compatible template JSON.
 * Apply: POST body = Xenon data or wrapper with .data; applies structure (implemented in TemplateApplyService).
 */
public class TemplateController {
    private static final String URL_SLUG = "/api/v2";
    private static final String EXPORT_PATH = "/guilds/:guildid/template/export";
    private static final Gson gson = GsonUtils.getGson();

    private static final String APPLY_PATH = "/guilds/:guildid/template/apply";
    private static final String BACKUP_EXPORT_PATH = "/guilds/:guildid/backup/export";

    public TemplateController() {
        Spark.get(path(EXPORT_PATH), this::handleExport);
        Spark.post(path(EXPORT_PATH), this::handleExport);
        Spark.post(path(APPLY_PATH), this::handleApply);
        Spark.get(path(BACKUP_EXPORT_PATH), this::handleBackupExport);
        Spark.post(path(BACKUP_EXPORT_PATH), this::handleBackupExport);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    /**
     * GET/POST /api/v2/guilds/:guildid/template/export
     * Returns Xenon-compatible template JSON. Optional wrapper: { version, schema, createdAt, sourceGuildId, data }.
     */
    private Object handleExport(Request req, Response res) {
        String guildId = req.params(":guildid");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", path(EXPORT_PATH), req);
        }

        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", path(EXPORT_PATH), req);
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return ApiResponse.error("NOT_FOUND", "Guild not found", "guildid", path(EXPORT_PATH), req);
        }

        Member member = guild.getMemberById(uId);
        if (member == null) {
            return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", path(EXPORT_PATH), req);
        }
        if (!Authz.canManageServer(member)) {
            return ApiResponse.error("FORBIDDEN", "Manage Server permission required", "user", path(EXPORT_PATH), req);
        }

        try {
            XenonTemplateData data = TemplateExportService.exportTemplateOnly(guild);
            boolean wrap = "true".equalsIgnoreCase(req.queryParams("wrap"));
            if (wrap) {
                JsonObject wrapper = new JsonObject();
                wrapper.addProperty("version", 1);
                wrapper.addProperty("schema", "coolbot-template");
                wrapper.addProperty("xenonCompatible", true);
                wrapper.addProperty("createdAt", java.time.Instant.now().toString());
                wrapper.addProperty("sourceGuildId", guildId);
                wrapper.add("data", gson.toJsonTree(data));
                return ApiResponse.success(wrapper, path(EXPORT_PATH), req);
            }
            return ApiResponse.success(data, path(EXPORT_PATH), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Export failed: " + e.getMessage(), null, path(EXPORT_PATH), req);
        }
    }

    /**
     * POST /api/v2/guilds/:guildid/template/apply
     * Body: Xenon data or wrapper with .data; or raw zip bytes (extract template.json). Requires Manage Server.
     */
    private Object handleApply(Request req, Response res) {
        String guildId = req.params(":guildid");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", path(APPLY_PATH), req);
        }

        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", path(APPLY_PATH), req);
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return ApiResponse.error("NOT_FOUND", "Guild not found", "guildid", path(APPLY_PATH), req);
        }

        Member member = guild.getMemberById(uId);
        if (member == null) {
            return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", path(APPLY_PATH), req);
        }
        if (!Authz.canManageServer(member)) {
            return ApiResponse.error("FORBIDDEN", "Manage Server permission required", "user", path(APPLY_PATH), req);
        }

        try {
            XenonTemplateData data = null;
            String contentType = req.contentType();
            if (contentType != null && contentType.toLowerCase().contains("application/zip")) {
                byte[] zipBytes = readRawBody(req);
                if (zipBytes == null || zipBytes.length < 4) {
                    return ApiResponse.error("VALIDATION_ERROR", "Request body is required", "body", path(APPLY_PATH), req);
                }
                BackupZipExtract.Extracted extracted = BackupZipExtract.fromZip(zipBytes);
                data = extracted.template;
                if (data == null) {
                    return ApiResponse.error("VALIDATION_ERROR", "Zip must contain template.json or valid template JSON", "body", path(APPLY_PATH), req);
                }
                TemplateApplyService.ApplyResult applyResult = TemplateApplyService.apply(guild, data);
                boolean applyCoolBot = "true".equalsIgnoreCase(req.queryParams("applyCoolBot"));
                if (applyCoolBot && !extracted.coolbotFiles.isEmpty()) {
                    Map<String, String> oldChannelIdToNew = buildOldChannelIdToNew(extracted.channelIdToTemplateId, applyResult.newChannelIdByTemplateId);
                    Map<String, String> oldRoleIdToNew = buildOldRoleIdToNew(extracted.roleIdToTemplateId, applyResult.newRoleIdByTemplateId);
                    CoolBotConfigApply.apply(guild.getId(), extracted.coolbotFiles, oldChannelIdToNew, oldRoleIdToNew);
                }
                Map<String, Object> zipResult = new HashMap<>();
                zipResult.put("channelsDeleted", applyResult.channelsDeleted);
                zipResult.put("channelsCreated", applyResult.channelsCreated);
                zipResult.put("rolesDeleted", applyResult.rolesDeleted);
                zipResult.put("rolesCreated", applyResult.rolesCreated);
                zipResult.put("settingsUpdated", applyResult.settingsUpdated);
                if (!applyResult.errors.isEmpty()) zipResult.put("errors", applyResult.errors);
                return ApiResponse.success(zipResult, path(APPLY_PATH), req);
            } else {
                String body = req.body();
                if (body == null || body.isBlank()) {
                    return ApiResponse.error("VALIDATION_ERROR", "Request body is required", "body", path(APPLY_PATH), req);
                }
                com.google.gson.JsonElement parsed = gson.fromJson(body, com.google.gson.JsonElement.class);
                if (parsed != null && parsed.isJsonObject()) {
                    com.google.gson.JsonObject obj = parsed.getAsJsonObject();
                    if (obj.has("data")) {
                        data = gson.fromJson(obj.get("data"), XenonTemplateData.class);
                    } else {
                        data = gson.fromJson(body, XenonTemplateData.class);
                    }
                }
            }
            if (data == null || data.getRoles() == null || data.getChannels() == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid template: roles and channels required", "body", path(APPLY_PATH), req);
            }
            TemplateApplyService.ApplyResult applyResult = TemplateApplyService.apply(guild, data);
            Map<String, Object> result = new HashMap<>();
            result.put("channelsDeleted", applyResult.channelsDeleted);
            result.put("channelsCreated", applyResult.channelsCreated);
            result.put("rolesDeleted", applyResult.rolesDeleted);
            result.put("rolesCreated", applyResult.rolesCreated);
            result.put("settingsUpdated", applyResult.settingsUpdated);
            if (!applyResult.errors.isEmpty()) {
                result.put("errors", applyResult.errors);
            }
            return ApiResponse.success(result, path(APPLY_PATH), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Apply failed: " + e.getMessage(), null, path(APPLY_PATH), req);
        }
    }

    /** Build map from backup Discord channel ID -> new guild channel ID using backup id_mapping + apply result. */
    private static Map<String, String> buildOldChannelIdToNew(Map<String, Integer> channelIdToTemplateId, Map<Integer, String> newChannelIdByTemplateId) {
        Map<String, String> out = new HashMap<>();
        if (channelIdToTemplateId == null || newChannelIdByTemplateId == null) return out;
        for (Map.Entry<String, Integer> e : channelIdToTemplateId.entrySet()) {
            String newId = newChannelIdByTemplateId.get(e.getValue());
            if (newId != null) out.put(e.getKey(), newId);
        }
        return out;
    }

    /** Build map from backup Discord role ID -> new guild role ID using backup id_mapping + apply result. */
    private static Map<String, String> buildOldRoleIdToNew(Map<String, Integer> roleIdToTemplateId, Map<Integer, String> newRoleIdByTemplateId) {
        Map<String, String> out = new HashMap<>();
        if (roleIdToTemplateId == null || newRoleIdByTemplateId == null) return out;
        for (Map.Entry<String, Integer> e : roleIdToTemplateId.entrySet()) {
            String newId = newRoleIdByTemplateId.get(e.getValue());
            if (newId != null) out.put(e.getKey(), newId);
        }
        return out;
    }

    /**
     * GET/POST /api/v2/guilds/:guildid/backup/export
     * Returns full backup zip (template.json + coolbot/*.json). Requires Manage Server.
     */
    private Object handleBackupExport(Request req, Response res) {
        String guildId = req.params(":guildid");
        Log.info("[backup/export] request guildId=" + guildId);

        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            Log.info("[backup/export] validation failed: " + guildCheck.getError());
            res.status(400);
            res.type("application/json");
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", path(BACKUP_EXPORT_PATH), req);
        }

        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) {
            Log.info("[backup/export] user validation failed: " + userCheck.getError());
            res.status(400);
            res.type("application/json");
            return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", path(BACKUP_EXPORT_PATH), req);
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            Log.info("[backup/export] guild not found: " + guildId);
            res.status(404);
            res.type("application/json");
            return ApiResponse.error("NOT_FOUND", "Guild not found", "guildid", path(BACKUP_EXPORT_PATH), req);
        }

        Member member = guild.getMemberById(uId);
        if (member == null) {
            Log.info("[backup/export] forbidden: user not in guild");
            res.status(403);
            res.type("application/json");
            return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", path(BACKUP_EXPORT_PATH), req);
        }
        if (!Authz.canManageServer(member)) {
            Log.info("[backup/export] forbidden: no Manage Server permission");
            res.status(403);
            res.type("application/json");
            return ApiResponse.error("FORBIDDEN", "Manage Server permission required", "user", path(BACKUP_EXPORT_PATH), req);
        }

        try {
            Log.info("[backup/export] building zip for guild " + guildId);
            byte[] zipBytes = BackupZipService.buildZip(guild);
            String filename = "server-backup-" + guildId + "-" + System.currentTimeMillis() + ".zip";
            res.type("application/zip");
            res.header("Content-Disposition", "attachment; filename=\"" + filename + "\"");
            res.header("Content-Length", String.valueOf(zipBytes.length));
            res.raw().getOutputStream().write(zipBytes);
            res.raw().getOutputStream().flush();
            Log.info("[backup/export] success guildId=" + guildId + " zipBytes=" + zipBytes.length);
            return null;
        } catch (Exception e) {
            Log.info("[backup/export] failed guildId=" + guildId + " error=" + e.getMessage());
            Log.logStackTrace(e);
            res.status(500);
            res.type("application/json");
            return ApiResponse.error("INTERNAL_ERROR", "Backup export failed: " + e.getMessage(), null, path(BACKUP_EXPORT_PATH), req);
        }
    }

    private static byte[] readRawBody(Request req) {
        try (InputStream in = req.raw().getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        } catch (Exception e) {
            Log.logStackTrace(e);
            return null;
        }
    }
}
