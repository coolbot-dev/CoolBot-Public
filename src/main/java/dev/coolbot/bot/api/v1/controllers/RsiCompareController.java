package dev.coolbot.bot.api.v1.controllers;

import com.google.gson.Gson;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.RsiCompareConfig;
import dev.coolbot.bot.db.objects.RsiCompareReport;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.rsi.RsiCompareConfigService;
import dev.coolbot.bot.services.rsi.RsiCompareReportRepository;
import dev.coolbot.bot.services.rsi.RsiLinkRepository;
import dev.coolbot.bot.services.rsi.RsiMember;
import dev.coolbot.bot.services.rsi.RsiOrgFetcher;
import dev.coolbot.bot.services.rsi.RsiCompareService;
import dev.coolbot.bot.services.rsi.RsiProfileScraper;
import dev.coolbot.bot.services.rsi.RsiUploadTokenRepository;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.RsiCompareDailyRunnable;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.exceptions.HierarchyException;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public class RsiCompareController {

    private static final String URL_SLUG = "/api/v1";
    private static final Gson gson = GsonUtils.getGson();
    private static final String UPLOAD_FROM_EXTENSION_PATH = "/api/v1/guilds/rsi-compare/upload-html-from-extension";
    private final RsiCompareConfigService configService = new RsiCompareConfigService();
    private final RsiCompareReportRepository reportRepo = new RsiCompareReportRepository();
    private final RsiLinkRepository linkRepo = new RsiLinkRepository();
    private final RsiUploadTokenRepository uploadTokenRepo = new RsiUploadTokenRepository();

    public RsiCompareController() {
        Spark.get(path("/guilds/rsi-compare/config"), this::handleGetConfig);
        Spark.post(path("/guilds/rsi-compare/config"), this::handlePostConfig);
        Spark.post(path("/guilds/rsi-compare/upload-html"), this::handleUploadHtml);
        Spark.get(path("/guilds/rsi-compare/upload-token"), this::handleCreateUploadToken);
        Spark.options(UPLOAD_FROM_EXTENSION_PATH, this::handleOptionsUploadFromExtension);
        Spark.post(UPLOAD_FROM_EXTENSION_PATH, this::handleUploadHtmlFromExtension);
        Spark.get(path("/guilds/rsi-compare/reports"), this::handleListReports);
        Spark.get(path("/guilds/rsi-compare/reports/:reportId"), this::handleGetReport);
        Spark.post(path("/guilds/rsi-compare/reports/:reportId/approve-changes"), this::handleApproveChanges);
        Spark.post(path("/guilds/rsi-compare/reports/:reportId/approve-changes/single"), this::handleApproveSingleChangeById);
        Spark.post(path("/guilds/rsi-compare/reports/:reportId/approve-changes/:changeIndex"), this::handleApproveSingleChange);
        Spark.get(path("/guilds/rsi-compare/links"), this::handleGetLinks);
        Spark.get(path("/guilds/rsi-compare/onboarding/fetch"), this::handleOnboardingFetch);
        Spark.get(path("/guilds/rsi-compare/compare"), this::handleCompare);
        Spark.post(path("/guilds/rsi-compare/run"), this::handleRunNow);
        Spark.post(path("/guilds/rsi-compare/action"), this::handleRsiAction);
        Spark.post(path("/guilds/rsi-compare/set-discord-role"), this::handleSetDiscordRole);
    }

    private String path(String p) {
        return URL_SLUG + p;
    }

    private boolean hasRsiComparePermission(Request req, String guildId) {
        String userIdRaw = JwtUtils.extractUserId(req);
        String userId = ParamValidator.convertUserID(userIdRaw);
        if (userId == null || guildId == null) return false;
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return false;
        Member member = guild.getMemberById(userId);
        if (member == null) return false;
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
        if (guildConfig == null) return false;
        GuildFeature feature = guildConfig.getFeature(GuildFeatureType.RSICOMPARE);
        if (!feature.isEnabled()) return false;
        boolean hasManage = Authz.canManageServer(member);
        var viewRoleIds = feature.getOption("view_role").getValues();
        if (viewRoleIds.isEmpty() || viewRoleIds.stream().allMatch(id -> id == null || "DEFAULT_VALUE".equals(id) || "unknown".equals(id))) {
            return hasManage;
        }
        for (String roleId : viewRoleIds) {
            if (roleId == null || "DEFAULT_VALUE".equals(roleId) || "unknown".equals(roleId)) continue;
            Role role = guild.getRoleById(roleId);
            if (Authz.hasRole(member, role)) return true;
        }
        return false;
    }

    private boolean hasRsiCompareManagePermission(Request req, String guildId) {
        String userIdRaw = JwtUtils.extractUserId(req);
        String userId = ParamValidator.convertUserID(userIdRaw);
        if (userId == null || guildId == null) return false;
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return false;
        Member member = guild.getMemberById(userId);
        if (member == null) return false;
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
        if (guildConfig == null) return false;
        GuildFeature feature = guildConfig.getFeature(GuildFeatureType.RSICOMPARE);
        if (!feature.isEnabled()) return false;
        return Authz.canManageServer(member);
    }

    private Object handleGetConfig(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/config"));

        if (!hasRsiComparePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to view RSI Compare config", "permission", path("/guilds/rsi-compare/config"));
        }

        RsiCompareConfig config = configService.get(guildId);
        return ApiResponse.success(config, path("/guilds/rsi-compare/config"), req);
    }

    private Object handlePostConfig(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/config"));

        if (!hasRsiCompareManagePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to update RSI Compare config", "permission", path("/guilds/rsi-compare/config"));
        }

        try {
            RsiCompareConfig config = gson.fromJson(req.body(), RsiCompareConfig.class);
            if (config == null || !guildId.equals(config.getGuildId())) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid config body", "body", path("/guilds/rsi-compare/config"));
            }
            config.setSnowflakeID(guildId);
            // Preserve existing values for any field the dashboard does not send or sends empty (avoid overwriting with null/empty).
            RsiCompareConfig existing = configService.get(guildId);
            if (existing != null) {
                if (config.getStoredHtml() == null || config.getStoredHtml().isBlank()) {
                    config.setStoredHtml(existing.getStoredHtml());
                }
                if (config.getStoredHtmlAt() <= 0 && existing.getStoredHtmlAt() > 0) {
                    config.setStoredHtmlAt(existing.getStoredHtmlAt());
                }
                if (config.getStoredRoster() == null || config.getStoredRoster().isEmpty()) {
                    config.setStoredRoster(existing.getStoredRoster());
                }
                if (config.getStoredRosterAt() <= 0 && existing.getStoredRosterAt() > 0) {
                    config.setStoredRosterAt(existing.getStoredRosterAt());
                }
                if (config.getRankMappings() == null || config.getRankMappings().isEmpty()) {
                    config.setRankMappings(existing.getRankMappings());
                }
                if (config.getLastSuccessfulRunAt() == null && existing.getLastSuccessfulRunAt() != null) {
                    config.setLastSuccessfulRunAt(existing.getLastSuccessfulRunAt());
                }
                // Only preserve when request omitted the key (null); empty map is intentional "clear"
                if (config.getRoleMappings() == null) {
                    config.setRoleMappings(existing.getRoleMappings());
                }
                if (config.getRoleRules() == null) {
                    config.setRoleRules(existing.getRoleRules());
                }
            }
            config.updateSelf();
            configService.updateCache(guildId, config);
            return ApiResponse.success(config, path("/guilds/rsi-compare/config"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to save config", null, path("/guilds/rsi-compare/config"));
        }
    }

    private Object handleUploadHtml(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/upload-html"));

        if (!hasRsiComparePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to upload HTML", "permission", path("/guilds/rsi-compare/upload-html"));
        }

        try {
            String html = req.body();
            if (html == null || html.length() < 100) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid HTML content", "body", path("/guilds/rsi-compare/upload-html"));
            }
            String lower = html.toLowerCase();
            if (!lower.contains("<!doctype") && !lower.contains("<html")) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid HTML: expected HTML document", "body", path("/guilds/rsi-compare/upload-html"));
            }

            RsiCompareConfig config = configService.get(guildId);
            config.setStoredHtml(html);
            config.setStoredHtmlAt(System.currentTimeMillis());
            // Parse once and store computed roster so compare doesn't need to re-parse HTML every time
            List<RsiMember> roster = new RsiCompareService().parseHtmlToRoster(html);
            config.setStoredRoster(roster);
            config.setStoredRosterAt(System.currentTimeMillis());
            config.updateSelf();
            configService.updateCache(guildId, config);

            return ApiResponse.success(Map.of(
                    "success", true,
                    "storedRosterAt", config.getStoredRosterAt(),
                    "storedHtmlAt", config.getStoredHtmlAt()
            ), path("/guilds/rsi-compare/upload-html"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to upload HTML", null, path("/guilds/rsi-compare/upload-html"));
        }
    }

    private Object handleListReports(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/reports"));

        if (!hasRsiComparePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to view reports", "permission", path("/guilds/rsi-compare/reports"));
        }

        // Plan gate: report history requires Basic or above

        List<RsiCompareReport> reports = reportRepo.listByGuild(guildId, 30);
        List<Map<String, Object>> summary = reports.stream()
                .map(r -> Map.<String, Object>of(
                        "reportId", r.getSnowflakeID(),
                        "runAt", r.getRunAt(),
                        "success", r.isSuccess(),
                        "summary", r.getSummary()
                ))
                .toList();
        return ApiResponse.success(summary, path("/guilds/rsi-compare/reports"), req);
    }

    private Object handleGetReport(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        String reportId = req.params(":reportId");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/reports/" + reportId));
        if (reportId == null || reportId.isBlank()) return ApiResponse.error("VALIDATION_ERROR", "reportId required", "reportId", path("/guilds/rsi-compare/reports/" + reportId));

        if (!hasRsiComparePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to view this report", "permission", path("/guilds/rsi-compare/reports/" + reportId));
        }

        // Plan gate: report history requires Basic or above

        RsiCompareReport report = reportRepo.getByReportId(guildId, reportId);
        if (report == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Report not found", "reportId", path("/guilds/rsi-compare/reports/" + reportId));
        }
        return ApiResponse.success(report, path("/guilds/rsi-compare/reports/" + reportId), req);
    }

    private Object handleGetLinks(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/links"));

        if (!hasRsiComparePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to view RSI links", "permission", path("/guilds/rsi-compare/links"));
        }

        var links = linkRepo.getByGuild(guildId).stream()
                .filter(l -> l.isVerified())
                .map(l -> Map.of("discordUserId", l.getDiscordUserId(), "rsiHandle", l.getRsiHandle()))
                .collect(Collectors.toList());
        return ApiResponse.success(links, path("/guilds/rsi-compare/links"), req);
    }

    private Object handleOnboardingFetch(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        String orgSlug = req.queryParamOrDefault("orgSlug", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/onboarding/fetch"));
        if (orgSlug == null || orgSlug.isBlank()) {
            return ApiResponse.error("VALIDATION_ERROR", "orgSlug required", "orgSlug", path("/guilds/rsi-compare/onboarding/fetch"));
        }

        if (!hasRsiComparePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to fetch RSI data", "permission", path("/guilds/rsi-compare/onboarding/fetch"));
        }

        try {
            RsiCompareConfig config = configService.get(guildId);
            // Use same page limit as full fetch so we discover all ranks (up to 50)
            int maxPages = config != null && config.getMaxPages() > 0
                    ? config.getMaxPages()
                    : 50;
            List<RsiMember> members = new RsiOrgFetcher().fetch(orgSlug, maxPages);

            // Deduplicate ranks case-insensitively; use title-case for display (comparison remains case-insensitive elsewhere)
            Map<String, String> rankByNormalized = new LinkedHashMap<>();
            for (String r : members.stream().map(RsiMember::getRank).filter(r -> r != null && !r.isBlank()).distinct().sorted().collect(Collectors.toList())) {
                String normalized = r.trim().toLowerCase();
                rankByNormalized.putIfAbsent(normalized, toTitleCase(normalized));
            }
            var ranks = rankByNormalized.values().stream().sorted(String.CASE_INSENSITIVE_ORDER).collect(Collectors.toList());

            var sampleHandles = members.stream()
                    .limit(10)
                    .map(RsiMember::getHandle)
                    .filter(h -> h != null && !h.isBlank())
                    .collect(Collectors.toList());

            return ApiResponse.success(Map.of(
                    "ranks", ranks,
                    "sampleHandles", sampleHandles,
                    "memberCount", members.size()
            ), path("/guilds/rsi-compare/onboarding/fetch"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to fetch RSI data: " + e.getMessage(), null, path("/guilds/rsi-compare/onboarding/fetch"));
        }
    }

    private Object handleCompare(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/compare"));

        if (!hasRsiComparePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to run RSI Compare", "permission", path("/guilds/rsi-compare/compare"));
        }

        try {
            RsiCompareReport report = new RsiCompareDailyRunnable().runCompareForDisplay(guildId);
            if (report == null) {
                res.status(400);
                return ApiResponse.error("COMPARE_SKIPPED", "Compare skipped: ensure org slug or stored HTML is configured in RSI Compare config.", null, path("/guilds/rsi-compare/compare"));
            }
            RsiCompareConfig config = configService.get(guildId);
            return ApiResponse.success(Map.of(
                    "rows", report.getRows(),
                    "summary", report.getSummary(),
                    "storedRosterAt", config.getStoredRosterAt(),
                    "storedHtmlAt", config.getStoredHtmlAt()
            ), path("/guilds/rsi-compare/compare"), req);
        } catch (Exception e) {
            Log.error("RSI Compare display failed for guild " + guildId + ": " + e.getMessage(), e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Compare failed: " + e.getMessage(), null, path("/guilds/rsi-compare/compare"));
        }
    }

    private Object handleRunNow(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/run"));
        }

        if (!hasRsiComparePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to run RSI Compare", "permission", path("/guilds/rsi-compare/run"));
        }

        // Plan gate: manual run / automation requires Pro

        try {
            RsiCompareReport report = new RsiCompareDailyRunnable().runForGuildNow(guildId);
            if (report == null) {
                res.status(400);
                return ApiResponse.error("RUN_SKIPPED", "Report not run: ensure report channel is set in RSI Compare options and org slug or stored HTML is configured.", null, path("/guilds/rsi-compare/run"));
            }
            return ApiResponse.success(Map.of("reportId", report.getSnowflakeID()), path("/guilds/rsi-compare/run"), req);
        } catch (Exception e) {
            Log.error("RSI Compare run now failed for guild " + guildId + ": " + e.getMessage(), e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Run failed: " + e.getMessage(), null, path("/guilds/rsi-compare/run"));
        }
    }

    private Object handleApproveChanges(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        String reportId = req.params(":reportId");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes"));
        if (reportId == null || reportId.isBlank()) return ApiResponse.error("VALIDATION_ERROR", "reportId required", "reportId", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes"));

        if (!hasRsiCompareManagePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to approve role changes", "permission", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes"));
        }

        // Plan gate: role mapping / applying role changes requires Basic or above

        RsiCompareReport report = reportRepo.getByReportId(guildId, reportId);
        if (report == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Report not found", "reportId", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes"));
        }
        if (report.getPendingRoleChanges().isEmpty()) {
            res.status(400);
            return ApiResponse.error("NO_PENDING", "No pending role changes to apply", null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes"));
        }
        RsiCompareConfig config = configService.get(guildId);
        if (config != null && "lifecycle".equals(config.getSourceOfTruthEffective())) {
            res.status(400);
            return ApiResponse.error("SOURCE_OF_TRUTH_LIFECYCLE", "Role changes are applied by Lifecycle when Lifecycle is source of truth. Use the Lifecycle page to restore or change stages.", null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes"));
        }

        try {
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                res.status(500);
                return ApiResponse.error("INTERNAL_ERROR", "Guild not found", null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes"));
            }
            String actorUserId = extractActorUserId(req);
            RsiCompareService compareService = new RsiCompareService();
            dev.coolbot.bot.services.lifecycle.LifecycleService lifecycleService = new dev.coolbot.bot.services.lifecycle.LifecycleService();
            compareService.setCompareAppliedListener((g, m, roleId, action, actor) -> lifecycleService.emitCompareAppliedSignal(g, m, roleId, action, actor));
            compareService.applyPendingRoleChanges(guild, report, actorUserId);
            report.setPendingRoleChanges(new java.util.ArrayList<>());
            report.updateSelf();
            return ApiResponse.success(Map.of("applied", true), path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes"), req);
        } catch (Exception e) {
            Log.error("RSI Compare approve failed for report " + reportId + ": " + e.getMessage(), e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Approve failed: " + e.getMessage(), null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes"));
        }
    }

    private Object handleApproveSingleChangeById(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        String reportId = req.params(":reportId");
        String userId = req.queryParamOrDefault("userId", null);
        String roleId = req.queryParamOrDefault("roleId", null);
        String action = req.queryParamOrDefault("action", null);

        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/single"));
        }
        if (reportId == null || reportId.isBlank()) {
            return ApiResponse.error("VALIDATION_ERROR", "reportId required", "reportId", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/single"));
        }
        if (userId == null || userId.isBlank()) {
            return ApiResponse.error("VALIDATION_ERROR", "userId required", "userId", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/single"));
        }
        if (roleId == null || roleId.isBlank()) {
            return ApiResponse.error("VALIDATION_ERROR", "roleId required", "roleId", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/single"));
        }
        if (action == null || action.isBlank() || (!"add".equals(action) && !"remove".equals(action))) {
            return ApiResponse.error("VALIDATION_ERROR", "action must be 'add' or 'remove'", "action", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/single"));
        }

        if (!hasRsiCompareManagePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to approve role changes", "permission", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/single"));
        }

        // Plan gate: role mapping requires Basic or above

        RsiCompareReport report = reportRepo.getByReportId(guildId, reportId);
        if (report == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Report not found", "reportId", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/single"));
        }
        if (report.getPendingRoleChanges().isEmpty()) {
            res.status(400);
            return ApiResponse.error("NO_PENDING", "No pending role changes to apply", null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/single"));
        }
        RsiCompareConfig configForSingle = configService.get(guildId);
        if (configForSingle != null && "lifecycle".equals(configForSingle.getSourceOfTruthEffective())) {
            res.status(400);
            return ApiResponse.error("SOURCE_OF_TRUTH_LIFECYCLE", "Role changes are applied by Lifecycle when Lifecycle is source of truth. Use the Lifecycle page to restore or change stages.", null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/single"));
        }

        try {
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                res.status(500);
                return ApiResponse.error("INTERNAL_ERROR", "Guild not found", null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/single"));
            }
            String actorUserId = extractActorUserId(req);
            RsiCompareService compareService = new RsiCompareService();
            dev.coolbot.bot.services.lifecycle.LifecycleService lifecycleService = new dev.coolbot.bot.services.lifecycle.LifecycleService();
            compareService.setCompareAppliedListener((g, m, appliedRoleId, act, actor) -> lifecycleService.emitCompareAppliedSignal(g, m, appliedRoleId, act, actor));
            boolean applied = compareService.applySinglePendingChangeById(guild, report, userId, roleId, action, actorUserId);
            if (!applied) {
                res.status(400);
                return ApiResponse.error("APPLY_FAILED", "Could not apply this change (change not found or member/role unavailable)", null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/single"));
            }
            report.updateSelf();
            return ApiResponse.success(Map.of("applied", true), path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/single"), req);
        } catch (Exception e) {
            Log.error("RSI Compare approve single by id failed for report " + reportId + ": " + e.getMessage(), e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Approve failed: " + e.getMessage(), null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/single"));
        }
    }

    private Object handleApproveSingleChange(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        String reportId = req.params(":reportId");
        String changeIndexParam = req.params(":changeIndex");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/" + changeIndexParam));
        }
        if (reportId == null || reportId.isBlank()) {
            return ApiResponse.error("VALIDATION_ERROR", "reportId required", "reportId", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/" + changeIndexParam));
        }
        int changeIndex;
        try {
            changeIndex = Integer.parseInt(changeIndexParam);
        } catch (NumberFormatException e) {
            return ApiResponse.error("VALIDATION_ERROR", "changeIndex must be a number", "changeIndex", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/" + changeIndexParam));
        }
        if (changeIndex < 0) {
            return ApiResponse.error("VALIDATION_ERROR", "changeIndex must be non-negative", "changeIndex", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/" + changeIndexParam));
        }

        if (!hasRsiCompareManagePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to approve role changes", "permission", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/" + changeIndexParam));
        }

        // Plan gate: role mapping requires Basic or above

        RsiCompareReport report = reportRepo.getByReportId(guildId, reportId);
        if (report == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Report not found", "reportId", path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/" + changeIndexParam));
        }
        if (report.getPendingRoleChanges().isEmpty()) {
            res.status(400);
            return ApiResponse.error("NO_PENDING", "No pending role changes to apply", null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/" + changeIndexParam));
        }
        RsiCompareConfig configForIndex = configService.get(guildId);
        if (configForIndex != null && "lifecycle".equals(configForIndex.getSourceOfTruthEffective())) {
            res.status(400);
            return ApiResponse.error("SOURCE_OF_TRUTH_LIFECYCLE", "Role changes are applied by Lifecycle when Lifecycle is source of truth. Use the Lifecycle page to restore or change stages.", null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/" + changeIndexParam));
        }

        try {
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                res.status(500);
                return ApiResponse.error("INTERNAL_ERROR", "Guild not found", null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/" + changeIndexParam));
            }
            String actorUserId = extractActorUserId(req);
            RsiCompareService compareService = new RsiCompareService();
            dev.coolbot.bot.services.lifecycle.LifecycleService lifecycleService = new dev.coolbot.bot.services.lifecycle.LifecycleService();
            compareService.setCompareAppliedListener((g, m, roleId, act, actor) -> lifecycleService.emitCompareAppliedSignal(g, m, roleId, act, actor));
            boolean applied = compareService.applySinglePendingChange(guild, report, changeIndex, actorUserId);
            if (!applied) {
                res.status(400);
                return ApiResponse.error("APPLY_FAILED", "Could not apply this change (invalid index or member/role not found)", null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/" + changeIndexParam));
            }
            report.updateSelf();
            return ApiResponse.success(Map.of("applied", true), path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/" + changeIndexParam), req);
        } catch (Exception e) {
            Log.error("RSI Compare approve single failed for report " + reportId + " index " + changeIndex + ": " + e.getMessage(), e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Approve failed: " + e.getMessage(), null, path("/guilds/rsi-compare/reports/" + reportId + "/approve-changes/" + changeIndexParam));
        }
    }

    private Object handleCreateUploadToken(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/upload-token"));

        if (!hasRsiComparePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to create upload token", "permission", path("/guilds/rsi-compare/upload-token"));
        }

        RsiCompareConfig config = configService.get(guildId);
        String orgSlug = config != null ? config.getOrgSlug() : null;
        if (orgSlug == null || orgSlug.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Configure org slug in RSI Compare config first", "orgSlug", path("/guilds/rsi-compare/upload-token"));
        }

        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) userId = JwtUtils.extractUserId(req);
        if (userId == null || userId.isBlank()) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "User not identified", null, path("/guilds/rsi-compare/upload-token"));
        }

        String token = uploadTokenRepo.create(userId, guildId, orgSlug);
        long expiresAt = System.currentTimeMillis() + (10 * 60 * 1000); // 10 minutes
        String apiBaseUrl = Bot.config != null && Bot.config.apiURL != null && !Bot.config.apiURL.isBlank()
                ? Bot.config.apiURL
                : "https://api.coolbot.dev";
        return ApiResponse.success(Map.of(
                "token", token,
                "expiresAt", expiresAt,
                "orgSlug", orgSlug,
                "guildId", guildId,
                "apiBaseUrl", apiBaseUrl
        ), path("/guilds/rsi-compare/upload-token"), req);
    }

    private Object handleOptionsUploadFromExtension(Request req, Response res) {
        setCorsForExtension(req, res);
        res.status(204);
        return "";
    }

    private Object handleUploadHtmlFromExtension(Request req, Response res) {
        setCorsForExtension(req, res);

        String token = req.headers("X-RSI-Upload-Token");
        if (token == null || token.isBlank()) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Missing X-RSI-Upload-Token header", null, UPLOAD_FROM_EXTENSION_PATH);
        }

        org.bson.Document doc = uploadTokenRepo.consume(token);
        if (doc == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Token invalid, expired, or already used", null, UPLOAD_FROM_EXTENSION_PATH);
        }

        String guildId = doc.getString("guildId");
        String tokenOrgSlug = doc.getString("orgSlug");
        if (guildId == null || guildId.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Invalid token data", null, UPLOAD_FROM_EXTENSION_PATH);
        }

        String body = req.body();
        if (body == null || body.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Request body required", "body", UPLOAD_FROM_EXTENSION_PATH);
        }

        String html;
        String bodyOrgSlug = null;
        String lower = body.trim().toLowerCase();
        if (lower.startsWith("{")) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> json = gson.fromJson(body, Map.class);
                Object htmlObj = json != null ? json.get("html") : null;
                html = htmlObj != null ? htmlObj.toString() : null;
                Object slugObj = json != null ? json.get("orgSlug") : null;
                bodyOrgSlug = slugObj != null ? slugObj.toString() : null;
            } catch (Exception e) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Invalid JSON body", "body", UPLOAD_FROM_EXTENSION_PATH);
            }
        } else {
            html = body;
        }

        if (html == null || html.length() < 100) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Invalid HTML content", "body", UPLOAD_FROM_EXTENSION_PATH);
        }
        String htmlLower = html.toLowerCase();
        if (!htmlLower.contains("<!doctype") && !htmlLower.contains("<html")) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Invalid HTML: expected HTML document", "body", UPLOAD_FROM_EXTENSION_PATH);
        }

        if (bodyOrgSlug != null && tokenOrgSlug != null && !bodyOrgSlug.trim().equalsIgnoreCase(tokenOrgSlug.trim())) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Org does not match configured org", "orgSlug", UPLOAD_FROM_EXTENSION_PATH);
        }

        RsiCompareConfig config = configService.get(guildId);
        config.setStoredHtml(html);
        config.setStoredHtmlAt(System.currentTimeMillis());
        List<RsiMember> roster = new RsiCompareService().parseHtmlToRoster(html);
        config.setStoredRoster(roster);
        config.setStoredRosterAt(System.currentTimeMillis());
        config.updateSelf();
        configService.updateCache(guildId, config);

        return ApiResponse.success(Map.of("success", true), UPLOAD_FROM_EXTENSION_PATH, req);
    }

    /**
     * Applies an RSI action (set_rank, kick) to the stored computed roster so we don't need to re-fetch HTML.
     * Body: { "action": "set_rank"|"kick", "memberId": string (RSI member id), "rank"?: string (for set_rank), "discordUserId"?: string (for status recompute and WS) }
     */
    private Object handleRsiAction(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/action"));
        }
        if (!hasRsiComparePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to update RSI Compare", "permission", path("/guilds/rsi-compare/action"));
        }
        Map<String, Object> body;
        try {
            body = gson.fromJson(req.body(), Map.class);
        } catch (Exception e) {
            return ApiResponse.error("VALIDATION_ERROR", "Invalid JSON body", null, path("/guilds/rsi-compare/action"));
        }
        if (body == null) {
            return ApiResponse.error("VALIDATION_ERROR", "Request body required", null, path("/guilds/rsi-compare/action"));
        }
        String action = body.get("action") != null ? body.get("action").toString().trim() : null;
        String memberId = body.get("memberId") != null ? body.get("memberId").toString().trim() : null;
        String discordUserId = body.get("discordUserId") != null ? body.get("discordUserId").toString().trim() : null;
        if (action == null || action.isEmpty() || memberId == null || memberId.isEmpty()) {
            return ApiResponse.error("VALIDATION_ERROR", "action and memberId required", null, path("/guilds/rsi-compare/action"));
        }
        RsiCompareConfig config = configService.get(guildId);
        List<RsiMember> roster = config.getStoredRoster();
        if (roster == null || roster.isEmpty()) {
            res.status(400);
            return ApiResponse.error("NO_ROSTER", "No cached roster; upload HTML via extension first", null, path("/guilds/rsi-compare/action"));
        }
        // Enforce Discord role hierarchy: actor must not have a lower role than the target member
        if (discordUserId != null && !discordUserId.isEmpty()) {
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild != null) {
                Member targetMember = guild.getMemberById(discordUserId);
                String actorUserId = extractActorUserId(req);
                if (!actorCanManageTargetMember(req, guild, actorUserId, targetMember)) {
                    res.status(403);
                    return ApiResponse.error("FORBIDDEN", "You cannot set rank or kick a member with a higher role than yours (Discord role hierarchy).", "role_hierarchy", path("/guilds/rsi-compare/action"));
                }
            }
        }
        RsiMember updatedRsiMember = null;
        if ("set_rank".equalsIgnoreCase(action)) {
            String rank = body.get("rank") != null ? body.get("rank").toString().trim() : null;
            if (rank == null || rank.isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "rank required for set_rank", null, path("/guilds/rsi-compare/action"));
            }
            for (RsiMember m : roster) {
                if (memberId.equals(m.getMemberId())) {
                    m.setRank(rank);
                    updatedRsiMember = m;
                    break;
                }
            }
            if (updatedRsiMember == null) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Member not found in cached roster", "memberId", path("/guilds/rsi-compare/action"));
            }
        } else if ("kick".equalsIgnoreCase(action)) {
            boolean removed = roster.removeIf(m -> memberId.equals(m.getMemberId()));
            if (!removed) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Member not found in cached roster", "memberId", path("/guilds/rsi-compare/action"));
            }
        } else {
            return ApiResponse.error("VALIDATION_ERROR", "action must be set_rank or kick", null, path("/guilds/rsi-compare/action"));
        }
        config.setStoredRoster(roster);
        config.setStoredRosterAt(System.currentTimeMillis());
        config.updateSelf();
        configService.updateCache(guildId, config);

        Map<String, Object> responseData = new LinkedHashMap<>();
        responseData.put("success", true);
        responseData.put("action", action);
        String actorUserId = extractActorUserId(req);

        if (discordUserId != null && !discordUserId.isEmpty()) {
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild != null) {
                Member member = guild.getMemberById(discordUserId);
                if ("set_rank".equalsIgnoreCase(action) && member != null && updatedRsiMember != null) {
                    Map<String, String> verifiedHandles = new HashMap<>();
                    for (var link : linkRepo.getByGuild(guildId)) {
                        if (link.isVerified() && link.getRsiHandle() != null) {
                            String sanitized = RsiProfileScraper.sanitizeHandle(link.getRsiHandle());
                            if (sanitized != null) {
                                verifiedHandles.put(link.getDiscordUserId(), sanitized.toLowerCase());
                            }
                        }
                    }
                    dev.coolbot.bot.managers.GuildManager gm = Bot.guildManagers != null ? Bot.guildManagers.get(guildId) : null;
                    RsiCompareService compareService = new RsiCompareService();
                    RsiCompareReport.ReportRow row = compareService.computeRowForMember(guildId, member, updatedRsiMember, config, verifiedHandles, gm);
                    if (row != null) {
                        responseData.put("status", row.getStatus());
                        responseData.put("row", row);
                        RealtimeEvents.publishRsiCompareMemberUpdated(guildId, action, memberId, discordUserId, row.getStatus(), row, actorUserId);
                    } else {
                        RealtimeEvents.publishRsiCompareMemberUpdated(guildId, action, memberId, discordUserId, null, null, actorUserId);
                    }
                } else if ("kick".equalsIgnoreCase(action)) {
                    RealtimeEvents.publishRsiCompareMemberUpdated(guildId, action, memberId, discordUserId, "removed", null, actorUserId);
                }
            }
        }

        return ApiResponse.success(responseData, path("/guilds/rsi-compare/action"), req);
    }

    /**
     * Add or remove a Discord role for a member (e.g. rank role from RSI Compare).
     * Body: { "userId": string, "roleId": string, "action": "add" | "remove" }
     */
    private Object handleSetDiscordRole(Request req, Response res) {
        String guildId = req.queryParamOrDefault("guild", null);
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", path("/guilds/rsi-compare/set-discord-role"));
        }
        if (!hasRsiCompareManagePermission(req, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to set Discord roles", "permission", path("/guilds/rsi-compare/set-discord-role"));
        }

        // Plan gate: role mapping requires Basic or above

        Map<String, Object> body;
        try {
            body = gson.fromJson(req.body(), Map.class);
        } catch (Exception e) {
            return ApiResponse.error("VALIDATION_ERROR", "Invalid JSON body", null, path("/guilds/rsi-compare/set-discord-role"));
        }
        if (body == null) {
            return ApiResponse.error("VALIDATION_ERROR", "Request body required", null, path("/guilds/rsi-compare/set-discord-role"));
        }
        String userId = body.get("userId") != null ? body.get("userId").toString().trim() : null;
        String roleId = body.get("roleId") != null ? body.get("roleId").toString().trim() : null;
        String action = body.get("action") != null ? body.get("action").toString().trim() : null;
        if (userId == null || userId.isEmpty() || roleId == null || roleId.isEmpty() || action == null || action.isEmpty()) {
            return ApiResponse.error("VALIDATION_ERROR", "userId, roleId and action required", null, path("/guilds/rsi-compare/set-discord-role"));
        }
        if (!"add".equals(action) && !"remove".equals(action) && !"set".equals(action)) {
            return ApiResponse.error("VALIDATION_ERROR", "action must be add, remove, or set", null, path("/guilds/rsi-compare/set-discord-role"));
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Guild not found", null, path("/guilds/rsi-compare/set-discord-role"));
        }
        Member member = guild.getMemberById(userId);
        if (member == null || member.getUser().isBot()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Member not found", null, path("/guilds/rsi-compare/set-discord-role"));
        }
        Role role = guild.getRoleById(roleId);
        if (role == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Role not found", null, path("/guilds/rsi-compare/set-discord-role"));
        }
        RsiCompareConfig config = configService.get(guildId);
        java.util.Collection<String> rankRoleIds = config != null ? config.getRoleMappings().values() : java.util.Collections.emptyList();
        boolean isRankRole = rankRoleIds.contains(roleId);
        if (!isRankRole) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "roleId must be a configured RSI rank role", "roleId", path("/guilds/rsi-compare/set-discord-role"));
        }
        String actorUserId = extractActorUserId(req);
        if (!actorCanManageTargetMember(req, guild, actorUserId, member)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You cannot set or remove roles for a member with a higher role than yours (Discord role hierarchy).", "role_hierarchy", path("/guilds/rsi-compare/set-discord-role"));
        }
        try {
            if ("set".equals(action) || "add".equals(action)) {
                // Only one rank role at a time: remove all configured rank roles, then add this one
                for (String rId : rankRoleIds) {
                    if (rId == null || rId.isBlank()) continue;
                    Role r = guild.getRoleById(rId);
                    if (r != null && member.getRoles().contains(r) && !rId.equals(roleId)) {
                        guild.removeRoleFromMember(member, r).complete();
                    }
                }
                if (!member.getRoles().contains(role)) {
                    guild.addRoleToMember(member, role).complete();
                }
            } else {
                if (!member.getRoles().contains(role)) {
                    return ApiResponse.success(Map.of("success", true, "action", "remove", "alreadyMissingRole", true), path("/guilds/rsi-compare/set-discord-role"), req);
                }
                guild.removeRoleFromMember(member, role).complete();
            }
        } catch (HierarchyException | InsufficientPermissionException e) {
            Log.warn("RSI Compare set-discord-role failed: " + e.getMessage());
            res.status(400);
            return ApiResponse.error("APPLY_FAILED", "Cannot apply role: " + e.getMessage(), null, path("/guilds/rsi-compare/set-discord-role"));
        }
        // Capture member state in this thread (JDA already has it). Recompute in background without any JDA calls - getMemberById() in another thread can trigger a slow Discord REST request.
        List<RsiCompareService.MemberSnapshot.RoleInfo> memberRoles = member.getRoles().stream()
                .map(r -> new RsiCompareService.MemberSnapshot.RoleInfo(r.getId(), r.getName(), r.getPosition()))
                .collect(Collectors.toList());
        List<RsiCompareService.MemberSnapshot.RoleInfo> guildRolesList = guild.getRoles().stream()
                .map(r -> new RsiCompareService.MemberSnapshot.RoleInfo(r.getId(), r.getName(), r.getPosition()))
                .collect(Collectors.toList());
        boolean hasInactive = RsiCompareService.hasInactiveRole(guild, member);
        RsiCompareService.MemberSnapshot snapshot = new RsiCompareService.MemberSnapshot(
                member.getId(),
                member.getEffectiveName(),
                member.getUser().getGlobalName(),
                member.getUser().getEffectiveAvatarUrl(),
                memberRoles,
                hasInactive
        );

        Map<String, Object> responseData = new LinkedHashMap<>();
        responseData.put("success", true);
        responseData.put("action", action);

        final String gid = guildId;
        final String uid = userId;
        final String act = action;
        final String actorId = actorUserId;
        final RsiCompareService.MemberSnapshot snap = snapshot;
        final List<RsiCompareService.MemberSnapshot.RoleInfo> guildRoles = guildRolesList;
        CompletableFuture.runAsync(() -> {
            try {
                RsiCompareConfig cfg = configService.get(gid);
                List<RsiMember> roster = cfg != null ? cfg.getStoredRoster() : null;
                if (roster == null || roster.isEmpty()) return;
                Map<String, String> verifiedHandles = new HashMap<>();
                for (var link : linkRepo.getByGuild(gid)) {
                    if (link.isVerified() && link.getRsiHandle() != null) {
                        String sanitized = RsiProfileScraper.sanitizeHandle(link.getRsiHandle());
                        if (sanitized != null) {
                            verifiedHandles.put(link.getDiscordUserId(), sanitized.toLowerCase());
                        }
                    }
                }
                String displayLower = (snap.effectiveName != null ? snap.effectiveName : "").toLowerCase();
                RsiMember rsiMember = null;
                String verifiedHandle = verifiedHandles.get(uid);
                if (verifiedHandle != null) {
                    for (RsiMember r : roster) {
                        if (r.getHandle() != null && r.getHandle().toLowerCase().equals(verifiedHandle)) {
                            rsiMember = r;
                            break;
                        }
                    }
                }
                if (rsiMember == null) {
                    for (RsiMember r : roster) {
                        if (r.getHandle() != null && r.getHandle().toLowerCase().equals(displayLower)) {
                            rsiMember = r;
                            break;
                        }
                    }
                }
                if (rsiMember != null) {
                    RsiCompareService svc = new RsiCompareService();
                    dev.coolbot.bot.managers.GuildManager gm = Bot.guildManagers != null ? Bot.guildManagers.get(gid) : null;
                    RsiCompareReport.ReportRow row = svc.computeRowForMemberFromSnapshot(gid, snap, rsiMember, cfg, verifiedHandles, gm, guildRoles);
                    if (row != null) {
                        RealtimeEvents.publishRsiCompareMemberUpdated(gid, act, rsiMember.getMemberId(), uid, row.getStatus(), row, actorId);
                    }
                }
            } catch (Exception e) {
                Log.warn("RSI Compare set-discord-role recompute failed: " + e.getMessage());
            }
        });

        return ApiResponse.success(responseData, path("/guilds/rsi-compare/set-discord-role"), req);
    }

    private static final String DEFAULT_RSI_EXTENSION_ID = "emjkmeknelneooaicpnmajjjmdlkpbbf";

    private String extractActorUserId(Request req) {
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId != null && !userId.isBlank()) {
            return userId;
        }
        String dashboardUserId = JwtUtils.extractUserId(req);
        if (dashboardUserId == null || dashboardUserId.isBlank()) {
            return null;
        }
        String converted = ParamValidator.convertUserID(dashboardUserId);
        return "invalid".equalsIgnoreCase(converted) ? null : converted;
    }

    /**
     * Returns the highest role position for a member (Discord hierarchy; higher position = higher role).
     * Returns 0 if member is null or has no roles.
     */
    private static int getHighestRolePosition(Member member) {
        if (member == null || member.getRoles().isEmpty()) return 0;
        return member.getRoles().stream()
                .mapToInt(Role::getPosition)
                .max()
                .orElse(0);
    }

    /**
     * Returns true if the actor is allowed to manage the target member (set roles or kick).
     * Rule: actor's highest role position must be >= target's (never allow lower role to set/kick higher role).
     * Bot owners are not exempt from this check.
     */
    private boolean actorCanManageTargetMember(Request req, Guild guild, String actorUserId, Member targetMember) {
        if (targetMember == null) return true;
        if (actorUserId == null || actorUserId.isBlank()) return false;
        if (actorUserId.equals(targetMember.getId())) return true; // can manage self
        Member actor = guild.getMemberById(actorUserId);
        if (actor == null) return false; // actor not in guild (e.g. dashboard-only user with no Discord link)
        int actorHighest = getHighestRolePosition(actor);
        int targetHighest = getHighestRolePosition(targetMember);
        return actorHighest >= targetHighest;
    }

    private void setCorsForExtension(Request req, Response res) {
        String extId = Bot.config != null ? Bot.config.getRsiExtensionId() : null;
        if (extId != null && !extId.isBlank()) {
            res.header("Access-Control-Allow-Origin", "chrome-extension://" + extId.trim());
        } else {
            String origin = req.headers("Origin");
            if (origin != null && origin.startsWith("chrome-extension://")) {
                res.header("Access-Control-Allow-Origin", origin);
            } else {
                res.header("Access-Control-Allow-Origin", "chrome-extension://" + DEFAULT_RSI_EXTENSION_ID);
            }
        }
        res.header("Access-Control-Allow-Methods", "POST, OPTIONS");
        res.header("Access-Control-Allow-Headers", "Content-Type, X-RSI-Upload-Token");
        res.header("Access-Control-Max-Age", "86400");
    }

    /** Title-case for display (e.g. "crew member" -> "Crew Member"). Comparison elsewhere is case-insensitive. */
    private static String toTitleCase(String s) {
        if (s == null || s.isBlank()) return s;
        String normalized = s.trim().toLowerCase().replaceAll("\\s+", " ");
        StringBuilder sb = new StringBuilder();
        boolean cap = true;
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            sb.append(cap ? Character.toUpperCase(c) : c);
            cap = (c == ' ' || c == '\t');
        }
        return sb.toString();
    }
}
