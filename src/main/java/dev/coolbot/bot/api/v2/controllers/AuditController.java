package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.services.DefaultFeatureLimits;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.db.objects.GuildAuditEntry;
import dev.coolbot.bot.services.GuildAuditService;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class AuditController {
    private static final String URL_SLUG = "/api/v2";
    private static final String LIST_PATH = "/guilds/:guildid/audit";

    public AuditController() {
        Spark.get(path(LIST_PATH), this::handleList);
        Spark.get(path(LIST_PATH + "/export"), this::handleExportCsv);
    }

    private Object handleList(Request req, Response res) {
        String guildId = req.params(":guildid");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", path(LIST_PATH), req);
        }

        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", path(LIST_PATH), req);
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return ApiResponse.error("NOT_FOUND", "Unable to find guild (" + guildId + ")", "guildid", path(LIST_PATH), req);
        }

        Member member = guild.getMemberById(uId);
        if (member == null) {
            return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", path(LIST_PATH), req);
        }
        if (!Authz.canManageServer(member)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Viewing the audit log requires the Manage Server permission", "permission", path(LIST_PATH), req);
        }

        Long before = parseLong(req.queryParams("before"));
        Integer limit = parseInteger(req.queryParams("limit"));
        String entityType = req.queryParams("entityType");
        String entityId = req.queryParams("entityId");
        String actorUserId = req.queryParams("actorUserId");
        String action = req.queryParams("action");
        String source = req.queryParams("source");

        List<GuildAuditEntry> entries = GuildAuditService.list(
            guildId,
            before,
            limit,
            entityType,
            entityId,
            actorUserId,
            action,
            source
        );

        int retentionDays = DefaultFeatureLimits.AUDIT_RETENTION_DAYS;
        long cutoff = System.currentTimeMillis() - (retentionDays * 24L * 60L * 60L * 1000L);
        entries = entries.stream().filter(entry -> entry != null && entry.getCreatedAt() >= cutoff).toList();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("entries", entries);
        data.put("guildId", guildId);
        data.put("limit", limit == null ? 100 : Math.max(1, Math.min(200, limit)));
        data.put("hasMore", entries.size() == (limit == null ? 100 : Math.max(1, Math.min(200, limit))));
        data.put("retentionDays", retentionDays);
        if (!entries.isEmpty()) {
            data.put("nextBefore", entries.get(entries.size() - 1).getCreatedAt());
        }

        return ApiResponse.success(data, path(LIST_PATH), req);
    }

    private Object handleExportCsv(Request req, Response res) {
        String guildId = req.params(":guildid");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", path(LIST_PATH + "/export"), req);
        }

        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", path(LIST_PATH + "/export"), req);
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return ApiResponse.error("NOT_FOUND", "Unable to find guild (" + guildId + ")", "guildid", path(LIST_PATH + "/export"), req);
        }

        net.dv8tion.jda.api.entities.Member member = guild.getMemberById(uId);
        if (member == null) {
            return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", path(LIST_PATH + "/export"), req);
        }
        if (!Authz.canManageServer(member)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Exporting the audit log requires the Manage Server permission", "permission", path(LIST_PATH + "/export"), req);
        }


        Long before = parseLong(req.queryParams("before"));
        Integer limit = parseInteger(req.queryParams("limit"));
        String entityType = req.queryParams("entityType");
        String entityId = req.queryParams("entityId");
        String actorUserId = req.queryParams("actorUserId");
        String action = req.queryParams("action");
        String source = req.queryParams("source");

        List<GuildAuditEntry> entries = GuildAuditService.listForExport(
            guildId,
            before,
            limit,
            entityType,
            entityId,
            actorUserId,
            action,
            source
        );

        int retentionDays = DefaultFeatureLimits.AUDIT_RETENTION_DAYS;
        long cutoff = System.currentTimeMillis() - (retentionDays * 24L * 60L * 60L * 1000L);
        entries = entries.stream().filter(entry -> entry != null && entry.getCreatedAt() >= cutoff).toList();

        String csv = buildAuditCsv(entries);
        res.type("text/csv; charset=UTF-8");
        res.header("Content-Disposition", "attachment; filename=\"guild-" + guildId + "-audit.csv\"");
        return csv;
    }

    private static String buildAuditCsv(List<GuildAuditEntry> entries) {
        StringBuilder sb = new StringBuilder();
        sb.append("id,createdAt,guildId,entityType,entityId,entityLabel,action,actorUserId,actorKind,source,changesJson,metadataJson\n");
        for (GuildAuditEntry e : entries) {
            if (e == null) {
                continue;
            }
            sb.append(csvCell(e.getSnowflakeID()));
            sb.append(',');
            sb.append(e.getCreatedAt());
            sb.append(',');
            sb.append(csvCell(e.getGuildId()));
            sb.append(',');
            sb.append(csvCell(e.getEntityType()));
            sb.append(',');
            sb.append(csvCell(e.getEntityId()));
            sb.append(',');
            sb.append(csvCell(e.getEntityLabel()));
            sb.append(',');
            sb.append(csvCell(e.getAction()));
            sb.append(',');
            sb.append(csvCell(e.getActorUserId()));
            sb.append(',');
            sb.append(csvCell(e.getActorKind()));
            sb.append(',');
            sb.append(csvCell(e.getSource()));
            sb.append(',');
            sb.append(csvCell(GsonUtils.toJson(e.getChanges())));
            sb.append(',');
            sb.append(csvCell(GsonUtils.toJson(e.getMetadata())));
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String csvCell(String value) {
        if (value == null) {
            return "\"\"";
        }
        String v = value.replace("\"", "\"\"");
        return "\"" + v + "\"";
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    private static Long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Integer parseInteger(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception ignored) {
            return null;
        }
    }
}
