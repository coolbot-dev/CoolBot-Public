package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.api.AnalyticsAccess;
import dev.coolbot.bot.services.DefaultFeatureLimits;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEventSchema;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.api.v2.dto.UserAnalyticsSummaryDTO;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.AnalyticsConfig;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.GuildAnalytics;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.analytics.AnalyticsCalculator;
import dev.coolbot.bot.services.analytics.AnalyticsConfigService;
import dev.coolbot.bot.services.analytics.AnalyticsScheduler;
import dev.coolbot.bot.services.analytics.InsightsService;
import dev.coolbot.bot.services.analytics.MemberCompatibilityService;
import dev.coolbot.bot.services.analytics.UserAnalyticsService;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.theokanning.openai.completion.chat.AssistantMessage;
import com.theokanning.openai.completion.chat.ChatMessage;
import com.theokanning.openai.completion.chat.SystemMessage;
import com.theokanning.openai.completion.chat.UserMessage;
import dev.coolbot.bot.db.GlobalAiPromptDefaults;
import dev.coolbot.bot.db.dbutils.GlobalAiConfigUtils;
import dev.coolbot.bot.db.dbutils.GlobalAiPromptsUtils;
import dev.coolbot.bot.db.dbutils.GuildAIConfigUtils;
import dev.coolbot.bot.db.dbutils.GuildEmbeddingUtils;
import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.db.objects.GuildAIConfig;
import dev.coolbot.bot.services.AICreditService;
import dev.coolbot.bot.services.AIUsageTrackingService;
import dev.coolbot.bot.services.ChatCompletionExecutor;
import dev.coolbot.bot.services.EmbeddingService;
import dev.coolbot.bot.services.OpenRouterServiceManager;
import dev.coolbot.bot.services.RagQueryRouter;
import me.xdrop.fuzzywuzzy.FuzzySearch;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import org.bson.Document;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

public class AnalyticsControllerV2 {
    private static final String URL_SLUG = "/api/v2";
    private final AnalyticsConfigService configService = new AnalyticsConfigService();

    private static boolean hasAnyAiCredits(String guildId) {
        try {
            if (dev.coolbot.bot.services.GuildOpenRouterCredentials.isConfigured(guildId)) return true;
            AICreditService.CreditBalance balance = new AICreditService().getCreditBalance(guildId);
            return balance != null && balance.getTotalAvailable() > 0;
        } catch (Exception e) {
            Log.warn("Could not pre-check AI credits for guild " + guildId + ": " + e.getMessage());
            // Fail-open so temporary credit service failures don't block analytics chat.
            return true;
        }
    }

    /**
     * Checks if a member can view analytics data.
     * A member can view if:
     * - They are the bot owner (operator routes only)
     * - view_role is not configured (everyone with MANAGE_SERVER can view)
     * - They have any of the view_role roles
     * - They have MANAGE_SERVER permission (fallback for backward compatibility)
     */
    private boolean canViewAnalytics(Request req, Member member, Guild guild) {
        // All handlers enter through AnalyticsAccess.guard, which limits self reads to user routes.
        return member != null && (member.hasPermission(net.dv8tion.jda.api.Permission.MANAGE_SERVER)
                || member.getId().equals(req.params(":userid")));
    }

    private boolean canViewRoster(Request req, Member member, Guild guild) {
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return false;
        }
        GuildConfig guildConfig = guildManager.getConfig();

        GuildFeature rosterFeature = guildConfig.getFeature(GuildFeatureType.ROSTER);
        if (rosterFeature == null) {
            return false;
        }

        List<String> viewRoleIds = rosterFeature.getOption("view_role").getValues();
        if (viewRoleIds.isEmpty()) {
            return true;
        }

        List<String> allowedRoleIds = new ArrayList<>(viewRoleIds);
        allowedRoleIds.addAll(rosterFeature.getOption("create_role").getValues());
        allowedRoleIds.addAll(rosterFeature.getOption("manage_role").getValues());

        for (String roleId : allowedRoleIds) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                continue;
            }
            Role role = guild.getRoleById(roleId);
            if (role != null && member.getRoles().contains(role)) {
                return true;
            }
        }

        return false;
    }

    public AnalyticsControllerV2() {
        Spark.get(path("/analytics/users/:guildid/:userid"), AnalyticsAccess.guard(true, this::handleGetUserAnalytics));
        Spark.get(path("/analytics/users/:guildid"), AnalyticsAccess.guard(false, this::handleListUsers));
        Spark.get(path("/analytics/search/:guildid"), AnalyticsAccess.guard(false, this::handleSearchUsers));
        Spark.get(path("/analytics/guilds/:guildid"), AnalyticsAccess.guard(false, this::handleGetGuildAnalytics));
        Spark.get(path("/analytics/guilds/:guildid/users"), AnalyticsAccess.guard(false, this::handleGetGuildUsers));
        Spark.get(path("/analytics/guilds/:guildid/top"), AnalyticsAccess.guard(false, this::handleGetTopUsers));
        Spark.get(path("/analytics/users/:guildid/:userid/events"), AnalyticsAccess.guard(true, this::handleGetUserEvents));
        Spark.get(path("/analytics/users/:guildid/:userid/sessions"), AnalyticsAccess.guard(true, this::handleGetUserSessions));
        Spark.get(path("/analytics/guilds/:guildid/sessions"), AnalyticsAccess.guard(false, this::handleGetGuildSessions));
        Spark.get(path("/analytics/guilds/:guildid/activities/:activityname"), AnalyticsAccess.guard(false, this::handleGetUsersByActivity));
        Spark.get(path("/analytics/config/:guildid"), AnalyticsAccess.guard(false, this::handleGetConfig));
        Spark.post(path("/analytics/config/:guildid"), AnalyticsAccess.guard(false, this::handleUpdateConfig));
        Spark.post(path("/analytics/guilds/:guildid/aggregate"), AnalyticsAccess.guard(false, this::handleAggregateGuild));
        Spark.get(path("/analytics/guilds/:guildid/leaderboard"), AnalyticsAccess.guard(false, this::handleGetPublicLeaderboard));
        Spark.get(path("/analytics/guilds/:guildid/export/users"), AnalyticsAccess.guard(false, this::handleExportUsersCsv));
        Spark.get(path("/analytics/custom-dashboard/:guildid"), AnalyticsAccess.guard(false, this::handleGetCustomDashboard));
        Spark.put(path("/analytics/custom-dashboard/:guildid"), AnalyticsAccess.guard(false, this::handlePutCustomDashboard));
        Spark.get(path("/analytics/scheduled-report/:guildid"), AnalyticsAccess.guard(false, this::handleGetScheduledReportConfig));
        Spark.put(path("/analytics/scheduled-report/:guildid"), AnalyticsAccess.guard(false, this::handlePutScheduledReportConfig));
        Spark.post(path("/analytics/guilds/:guildid/channels/names"), AnalyticsAccess.guard(false, this::handleBulkChannelNames));
        Spark.get(path("/analytics/guilds/:guildid/insights"), AnalyticsAccess.guard(false, this::handleGetInsights));
        Spark.get(path("/analytics/guilds/:guildid/insights/reports"), AnalyticsAccess.guard(false, this::handleGetInsightsReports));
        Spark.post(path("/analytics/guilds/:guildid/insights/generate-report"), AnalyticsAccess.guard(false, this::handleGenerateInsightsReport));
        Spark.get(path("/analytics/guilds/:guildid/compatibility"), AnalyticsAccess.guard(false, this::handleGetCompatibility));
        Spark.get(path("/analytics/guilds/:guildid/compatibility/:userid"), AnalyticsAccess.guard(false, this::handleGetUserCompatibility));
        // Register more specific path first so Spark matches /chat/stream before /chat
        Spark.post(path("/analytics/guilds/:guildid/chat/stream"), AnalyticsAccess.guard(false, this::handleAnalyticsChatStream));
        Spark.post(path("/analytics/guilds/:guildid/chat"), AnalyticsAccess.guard(false, this::handleAnalyticsChat));
    }

    /**
     * POST /analytics/guilds/:guildid/chat - Chat with AI and full tool access (admin + KB + web search).
     * Body: { "messages": [ { "role": "user"|"assistant"|"system", "content": "..." } ], "modelId": "optional" }.
     * Requires analytics view permission. Uses guild default model if modelId omitted.
     */
    private Object handleAnalyticsChat(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/chat", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/chat", req);
            }
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/chat", req);
            }
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/chat", req);
            }
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid/chat", req);
            }
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
            if (guildConfig == null || !guildConfig.getFeature(GuildFeatureType.AI).isEnabled()) {
                return ApiResponse.error("FORBIDDEN", "AI is not enabled for this guild", "guild", "/analytics/guilds/:guildid/chat", req);
            }
            JsonObject body = JsonParser.parseString(req.body() != null ? req.body() : "{}").getAsJsonObject();
            JsonArray messagesArr = body.has("messages") ? body.getAsJsonArray("messages") : new JsonArray();
            if (messagesArr.isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "messages array is required and must not be empty", "messages", "/analytics/guilds/:guildid/chat", req);
            }
            GuildAIConfig aiConfig = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            String modelIdKey = body.has("modelId") && !body.get("modelId").isJsonNull()
                    ? body.get("modelId").getAsString() : aiConfig.resolveModelForScenario("analytics");
            GuildAIConfig.AIModel model = aiConfig.availableModels != null ? aiConfig.availableModels.get(modelIdKey) : null;
            if (model == null || !model.enabled) {
                model = aiConfig.availableModels != null && aiConfig.availableModels.containsKey(aiConfig.defaultModel)
                        ? aiConfig.availableModels.get(aiConfig.defaultModel) : null;
            }
            if (model == null) {
                return ApiResponse.error("VALIDATION_ERROR", "No enabled AI model configured for this guild", "model", "/analytics/guilds/:guildid/chat", req);
            }
            if (!hasAnyAiCredits(guildId)) {
                res.status(402);
                return ApiResponse.error("INSUFFICIENT_CREDITS", "Insufficient AI credits. An admin can add more in the dashboard.", "credits", "/analytics/guilds/:guildid/chat", req);
            }
            String currentTimeUtc = Instant.now().atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) + " UTC";
            String userTimezone = (body.has("timezone") && !body.get("timezone").isJsonNull()) ? body.get("timezone").getAsString() : null;
            if (userTimezone != null) userTimezone = userTimezone.trim();
            if (userTimezone != null && userTimezone.isEmpty()) userTimezone = null;
            // Dedicated analytics prompt (global_ai_prompts.analytics); time and timezone appended below.
            String basePrompt = GlobalAiPromptsUtils.get(GlobalAiPromptDefaults.KEY_ANALYTICS);
            String systemPrompt;
            if (basePrompt == null || basePrompt.isBlank()) {
                systemPrompt = "";
            } else {
                try {
                    systemPrompt = String.format(basePrompt, currentTimeUtc);
                } catch (Exception e) {
                    // Owner-edited prompt may have wrong %s count; use as-is so analytics still works
                    dev.coolbot.bot.utils.Log.warn("Analytics prompt format failed (use %%s for time), using unformatted: " + e.getMessage());
                    systemPrompt = basePrompt;
                }
            }
            if (userTimezone != null) {
                systemPrompt = systemPrompt + "\n- User's timezone: " + userTimezone + ". When giving times (e.g. peak hours, roster start), mention the user's local time when helpful (e.g. \"20:00 UTC (3pm your time)\").\n";
            }
            if (systemPrompt == null || systemPrompt.isBlank()) {
                String def = GlobalAiPromptDefaults.getDefault(GlobalAiPromptDefaults.KEY_ANALYTICS);
                try {
                    systemPrompt = (def != null ? String.format(def, currentTimeUtc) : "").trim();
                } catch (Exception ignored) { }
                if (systemPrompt.isEmpty()) {
                    systemPrompt = "You are the analytics assistant. Current time (UTC): " + currentTimeUtc + ".";
                }
            }
            // Extract last user message for RAG query (current turn question)
            String ragQuery = null;
            for (int i = messagesArr.size() - 1; i >= 0; i--) {
                JsonObject m = messagesArr.get(i).getAsJsonObject();
                String role = m.has("role") ? m.get("role").getAsString() : "user";
                if ("user".equalsIgnoreCase(role) && m.has("content")) {
                    String content = m.get("content").getAsString();
                    if (content != null && !content.isBlank()) {
                        ragQuery = content;
                        break;
                    }
                }
            }

            // RAG: inject relevant context from indexed server messages (and KB) when embeddings are enabled
            if (ragQuery != null && GuildAIConfigUtils.isEmbeddingsEnabled(guildId)) {
                RagQueryRouter.Result ragRoute = RagQueryRouter.prepare(ragQuery, guildId, uId);
                if (ragRoute.useRag && !ragRoute.searchQuery.isEmpty()) {
                GuildConfig gConfig = GuildsUtils.findGuildByID(guildId);
                if (gConfig != null) {
                    GuildFeature aiFeature = gConfig.getFeature(GuildFeatureType.AI);
                    if (aiFeature != null) {
                        List<String> embeddingChannels = aiFeature.getOption("embedding_channels") != null ? aiFeature.getOption("embedding_channels").getValues() : null;
                        if (embeddingChannels != null && !embeddingChannels.isEmpty()) {
                            EmbeddingService embSvc = new EmbeddingService();
                            EmbeddingService.EmbeddingResult embResult = embSvc.embed(guildId, EmbeddingService.getEmbeddingModelForGuild(guildId), ragRoute.searchQuery);
                                if (embResult != null && embResult.getFirstEmbedding() != null) {
                                List<Document> hitsWithTime = GuildEmbeddingUtils.vectorSearchWithTimestamps(guildId, embResult.getFirstEmbedding(), embeddingChannels, 50);
                                List<String> kbHits = List.of();
                                if (gConfig.getFeature(GuildFeatureType.GUILD_KB).isEnabled()) {
                                    kbHits = GuildKbArticleUtils.vectorSearch(guildId, embResult.getFirstEmbedding(), null, 50);
                                }
                                if (!hitsWithTime.isEmpty() || !kbHits.isEmpty()) {
                                    StringBuilder sb = new StringBuilder("\n\nUse this context only when relevant; ignore irrelevant snippets. Relevant context from this server (use to enhance your response). Current time (UTC): " + currentTimeUtc + ". Each snippet is prefixed with its message date [YYYY-MM-DD HH:mm UTC].\n\n");
                                    int cap = 3500;
                                    for (Document hit : hitsWithTime) {
                                        Object c = hit.get("content");
                                        if (c == null) continue;
                                        String content = c.toString();
                                        String timePrefix;
                                        if (hit.containsKey("createdAt")) {
                                            Object ts = hit.get("createdAt");
                                            if (ts instanceof Number) {
                                                long ms = ((Number) ts).longValue();
                                                timePrefix = "[" + Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) + " UTC] ";
                                            } else {
                                                timePrefix = "[no date] ";
                                            }
                                        } else {
                                            timePrefix = "[no date] ";
                                        }
                                        String line = "- " + timePrefix + content + "\n";
                                        if (sb.length() + line.length() > cap) break;
                                        sb.append(line);
                                    }
                                    for (String h : kbHits) {
                                        if (sb.length() + h.length() + 2 > cap) break;
                                        sb.append("[KB] ").append(h).append("\n");
                                    }
                                    systemPrompt = systemPrompt + sb.toString();
                                }
                                if (embResult.getTotalTokens() > 0) {
                                    new AIUsageTrackingService().trackEmbeddingUsage(guildId, uId, EmbeddingService.getEmbeddingModelForGuild(guildId), embResult.getTotalTokens(), null, embResult.isGuildOwned());
                                }
                            }
                        }
                    }
                }
                }
            }

            if (canViewRoster(req, member, guild)
                ) {
                // Roster timestamps (upcoming + recent past) so the model can correlate message context with when rosters ran
                List<Roster> allRosters = DBUtils.findRostersByServer(guildId);
                long nowMs = System.currentTimeMillis();
                List<Roster> active = allRosters.stream()
                        .filter(r -> r != null && !r.isDraft() && !r.isTemplate())
                        .collect(Collectors.toList());
                List<Roster> upcoming = active.stream().filter(r -> r.getStartTimeMs() >= nowMs).sorted(Comparator.comparingLong(Roster::getStartTimeMs)).limit(5).collect(Collectors.toList());
                List<Roster> past = active.stream().filter(r -> r.getStartTimeMs() < nowMs).sorted(Comparator.comparingLong(Roster::getStartTimeMs).reversed()).limit(10).collect(Collectors.toList());
                if (!upcoming.isEmpty() || !past.isEmpty()) {
                    StringBuilder rosterCtx = new StringBuilder("\n\nRoster timestamps (for temporal context; use to interpret after-action chatter vs upcoming):\n");
                    DateTimeFormatter rosterTimeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC);
                    if (!upcoming.isEmpty()) {
                        rosterCtx.append("Upcoming: ");
                        rosterCtx.append(upcoming.stream()
                                .map(r -> r.getName() + " at " + Instant.ofEpochMilli(r.getStartTimeMs()).atOffset(ZoneOffset.UTC).format(rosterTimeFmt) + " UTC")
                                .collect(Collectors.joining("; ")));
                        rosterCtx.append("\n");
                    }
                    if (!past.isEmpty()) {
                        rosterCtx.append("Recent past: ");
                        rosterCtx.append(past.stream()
                                .map(r -> r.getName() + " at " + Instant.ofEpochMilli(r.getStartTimeMs()).atOffset(ZoneOffset.UTC).format(rosterTimeFmt) + " UTC")
                                .collect(Collectors.joining("; ")));
                        rosterCtx.append("\n");
                    }
                    systemPrompt = systemPrompt + rosterCtx.toString();
                }
            }

            List<ChatMessage> messages = new ArrayList<>();
            messages.add(new SystemMessage(systemPrompt));
            for (int i = 0; i < messagesArr.size(); i++) {
                JsonObject m = messagesArr.get(i).getAsJsonObject();
                String role = m.has("role") ? m.get("role").getAsString() : "user";
                String content = m.has("content") ? m.get("content").getAsString() : "";
                switch (role.toLowerCase()) {
                    case "assistant":
                        messages.add(new AssistantMessage(content));
                        break;
                    default:
                        messages.add(new UserMessage(content, uId));
                        break;
                }
            }
            OpenRouterServiceManager serviceManager = new OpenRouterServiceManager();
            AIUsageTrackingService usageTracking = new AIUsageTrackingService();
            ChatCompletionExecutor executor = new ChatCompletionExecutor(serviceManager, usageTracking);
            ChatCompletionExecutor.Result result = executor.completeWithTools(
                    guildId, uId, "analytics_chat", model.openRouterId,
                    messages, model.temperature, model.maxTokens,
                    ChatCompletionExecutor.defaultWebSearchTools(),
                    ChatCompletionExecutor.defaultToolRunner(),
                    10,
                    null,
                    member,
                    true);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("content", result.content);
            out.put("tracked", result.tracked);
            if (!result.tracked) {
                res.status(402);
                return ApiResponse.error("INSUFFICIENT_CREDITS", "Insufficient AI credits. An admin can add more in the dashboard.", "credits", "/analytics/guilds/:guildid/chat", req);
            }
            return ApiResponse.success(out, "/analytics/guilds/:guildid/chat", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            String providerError = ChatCompletionExecutor.getUserVisibleProviderError(e);
            String message = providerError != null ? providerError : ("Chat failed: " + e.getMessage());
            return ApiResponse.error("INTERNAL_ERROR", message, null, "/analytics/guilds/:guildid/chat", req);
        }
    }

    /**
     * POST /analytics/guilds/:guildid/chat/stream - Same as chat but streams SSE events so the UI can show "thinking" / "calling tools".
     * Events: thinking, tool_call, tool_result, done. Body and auth same as non-stream chat.
     */
    private Object handleAnalyticsChatStream(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/chat/stream", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/chat/stream", req);
            }
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/chat/stream", req);
            }
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/chat/stream", req);
            }
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid/chat/stream", req);
            }
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
            if (guildConfig == null || !guildConfig.getFeature(GuildFeatureType.AI).isEnabled()) {
                return ApiResponse.error("FORBIDDEN", "AI is not enabled for this guild", "guild", "/analytics/guilds/:guildid/chat/stream", req);
            }
            JsonObject body = JsonParser.parseString(req.body() != null ? req.body() : "{}").getAsJsonObject();
            JsonArray messagesArr = body.has("messages") ? body.getAsJsonArray("messages") : new JsonArray();
            if (messagesArr.isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "messages array is required and must not be empty", "messages", "/analytics/guilds/:guildid/chat/stream", req);
            }
            GuildAIConfig aiConfig = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            String modelIdKey = body.has("modelId") && !body.get("modelId").isJsonNull()
                    ? body.get("modelId").getAsString() : aiConfig.resolveModelForScenario("analytics");
            GuildAIConfig.AIModel model = aiConfig.availableModels != null ? aiConfig.availableModels.get(modelIdKey) : null;
            if (model == null || !model.enabled) {
                model = aiConfig.availableModels != null && aiConfig.availableModels.containsKey(aiConfig.defaultModel)
                        ? aiConfig.availableModels.get(aiConfig.defaultModel) : null;
            }
            if (model == null) {
                return ApiResponse.error("VALIDATION_ERROR", "No enabled AI model configured for this guild", "model", "/analytics/guilds/:guildid/chat/stream", req);
            }
            if (!hasAnyAiCredits(guildId)) {
                res.status(402);
                return ApiResponse.error("INSUFFICIENT_CREDITS", "Insufficient AI credits. An admin can add more in the dashboard.", "credits", "/analytics/guilds/:guildid/chat/stream", req);
            }

            res.type("text/event-stream");
            res.header("Cache-Control", "no-cache");
            res.header("Connection", "keep-alive");
            OutputStream out = res.raw().getOutputStream();
            PrintWriter writer = new PrintWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8), false);
            String wsRequestId = UUID.randomUUID().toString();

            ChatCompletionExecutor.ProgressListener progressListener = new ChatCompletionExecutor.ProgressListener() {
                @Override
                public void onThinking() {
                    writer.print("event: thinking\n");
                    writer.print("data: {}\n\n");
                    writer.flush();

                    RealtimeEvents.publishAiChatProgress(
                            uId,
                            guildId,
                            "analytics",
                            wsRequestId,
                            RealtimeEventSchema.AiPhase.THINKING,
                            null,
                            null,
                            null
                    );
                }
                @Override
                public void onToolCall(String toolName) {
                    writer.print("event: tool_call\n");
                    writer.print("data: " + GsonUtils.getGson().toJson(Collections.singletonMap("name", toolName)) + "\n\n");
                    writer.flush();

                    RealtimeEvents.publishAiChatProgress(
                            uId,
                            guildId,
                            "analytics",
                            wsRequestId,
                            RealtimeEventSchema.AiPhase.TOOL_CALL,
                            toolName,
                            null,
                            null
                    );
                }
                @Override
                public void onToolResult(String toolName, int resultLength) {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("name", toolName);
                    data.put("length", resultLength);
                    writer.print("event: tool_result\n");
                    writer.print("data: " + GsonUtils.getGson().toJson(data) + "\n\n");
                    writer.flush();

                    RealtimeEvents.publishAiChatProgress(
                            uId,
                            guildId,
                            "analytics",
                            wsRequestId,
                            RealtimeEventSchema.AiPhase.TOOL_RESULT,
                            toolName,
                            resultLength,
                            null
                    );
                }
                @Override
                public void onDone(String finalContent) {
                    writer.print("event: done\n");
                    writer.print("data: " + GsonUtils.getGson().toJson(Collections.singletonMap("content", finalContent != null ? finalContent : "")) + "\n\n");
                    writer.flush();

                    RealtimeEvents.publishAiChatProgress(
                            uId,
                            guildId,
                            "analytics",
                            wsRequestId,
                            RealtimeEventSchema.AiPhase.DONE,
                            null,
                            null,
                            finalContent != null ? finalContent : ""
                    );
                }
            };

            String currentTimeUtc = Instant.now().atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) + " UTC";
            String userTimezone = (body.has("timezone") && !body.get("timezone").isJsonNull()) ? body.get("timezone").getAsString() : null;
            if (userTimezone != null) userTimezone = userTimezone.trim();
            if (userTimezone != null && userTimezone.isEmpty()) userTimezone = null;
            String basePrompt = GlobalAiPromptsUtils.get(GlobalAiPromptDefaults.KEY_ANALYTICS);
            String systemPrompt = basePrompt != null ? String.format(basePrompt, currentTimeUtc) : "";
            if (userTimezone != null) {
                systemPrompt = systemPrompt + "\n- User's timezone: " + userTimezone + ". When giving times (e.g. peak hours, roster start), mention the user's local time when helpful (e.g. \"20:00 UTC (3pm your time)\").\n";
            }
            String ragQuery = null;
            for (int i = messagesArr.size() - 1; i >= 0; i--) {
                JsonObject m = messagesArr.get(i).getAsJsonObject();
                String role = m.has("role") ? m.get("role").getAsString() : "user";
                if ("user".equalsIgnoreCase(role) && m.has("content")) {
                    String content = m.get("content").getAsString();
                    if (content != null && !content.isBlank()) {
                        ragQuery = content;
                        break;
                    }
                }
            }
            if (ragQuery != null && GuildAIConfigUtils.isEmbeddingsEnabled(guildId)) {
                RagQueryRouter.Result ragRoute = RagQueryRouter.prepare(ragQuery, guildId, uId);
                if (ragRoute.useRag && !ragRoute.searchQuery.isEmpty()) {
                GuildConfig gConfig = GuildsUtils.findGuildByID(guildId);
                if (gConfig != null) {
                    GuildFeature aiFeature = gConfig.getFeature(GuildFeatureType.AI);
                    if (aiFeature != null) {
                        List<String> embeddingChannels = aiFeature.getOption("embedding_channels") != null ? aiFeature.getOption("embedding_channels").getValues() : null;
                        if (embeddingChannels != null && !embeddingChannels.isEmpty()) {
                            EmbeddingService embSvc = new EmbeddingService();
                            EmbeddingService.EmbeddingResult embResult = embSvc.embed(guildId, EmbeddingService.getEmbeddingModelForGuild(guildId), ragRoute.searchQuery);
                            if (embResult != null && embResult.getFirstEmbedding() != null) {
                                List<Document> hitsWithTime = GuildEmbeddingUtils.vectorSearchWithTimestamps(guildId, embResult.getFirstEmbedding(), embeddingChannels, 50);
                                List<String> kbHits = List.of();
                                if (gConfig.getFeature(GuildFeatureType.GUILD_KB).isEnabled()) {
                                    kbHits = GuildKbArticleUtils.vectorSearch(guildId, embResult.getFirstEmbedding(), null, 50);
                                }
                                if (!hitsWithTime.isEmpty() || !kbHits.isEmpty()) {
                                    StringBuilder sb = new StringBuilder("\n\nUse this context only when relevant; ignore irrelevant snippets. Relevant context from this server (use to enhance your response). Current time (UTC): " + currentTimeUtc + ". Each snippet is prefixed with its message date [YYYY-MM-DD HH:mm UTC].\n\n");
                                    int cap = 3500;
                                    for (Document hit : hitsWithTime) {
                                        Object c = hit.get("content");
                                        if (c == null) continue;
                                        String content = c.toString();
                                        String timePrefix;
                                        if (hit.containsKey("createdAt")) {
                                            Object ts = hit.get("createdAt");
                                            if (ts instanceof Number) {
                                                long ms = ((Number) ts).longValue();
                                                timePrefix = "[" + Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) + " UTC] ";
                                            } else {
                                                timePrefix = "[no date] ";
                                            }
                                        } else {
                                            timePrefix = "[no date] ";
                                        }
                                        String line = "- " + timePrefix + content + "\n";
                                        if (sb.length() + line.length() > cap) break;
                                        sb.append(line);
                                    }
                                    for (String h : kbHits) {
                                        if (sb.length() + h.length() + 2 > cap) break;
                                        sb.append("[KB] ").append(h).append("\n");
                                    }
                                    systemPrompt = systemPrompt + sb.toString();
                                }
                                if (embResult.getTotalTokens() > 0) {
                                    new AIUsageTrackingService().trackEmbeddingUsage(guildId, uId, EmbeddingService.getEmbeddingModelForGuild(guildId), embResult.getTotalTokens(), null, embResult.isGuildOwned());
                                }
                            }
                        }
                    }
                }
                }
            }
            if (canViewRoster(req, member, guild)
                ) {
                List<Roster> allRosters = DBUtils.findRostersByServer(guildId);
                long nowMs = System.currentTimeMillis();
                List<Roster> active = allRosters.stream()
                        .filter(r -> r != null && !r.isDraft() && !r.isTemplate())
                        .collect(Collectors.toList());
                List<Roster> upcoming = active.stream().filter(r -> r.getStartTimeMs() >= nowMs).sorted(Comparator.comparingLong(Roster::getStartTimeMs)).limit(5).collect(Collectors.toList());
                List<Roster> past = active.stream().filter(r -> r.getStartTimeMs() < nowMs).sorted(Comparator.comparingLong(Roster::getStartTimeMs).reversed()).limit(10).collect(Collectors.toList());
                if (!upcoming.isEmpty() || !past.isEmpty()) {
                    StringBuilder rosterCtx = new StringBuilder("\n\nRoster timestamps (for temporal context; use to interpret after-action chatter vs upcoming):\n");
                    DateTimeFormatter rosterTimeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC);
                    if (!upcoming.isEmpty()) {
                        rosterCtx.append("Upcoming: ");
                        rosterCtx.append(upcoming.stream()
                                .map(r -> r.getName() + " at " + Instant.ofEpochMilli(r.getStartTimeMs()).atOffset(ZoneOffset.UTC).format(rosterTimeFmt) + " UTC")
                                .collect(Collectors.joining("; ")));
                        rosterCtx.append("\n");
                    }
                    if (!past.isEmpty()) {
                        rosterCtx.append("Recent past: ");
                        rosterCtx.append(past.stream()
                                .map(r -> r.getName() + " at " + Instant.ofEpochMilli(r.getStartTimeMs()).atOffset(ZoneOffset.UTC).format(rosterTimeFmt) + " UTC")
                                .collect(Collectors.joining("; ")));
                        rosterCtx.append("\n");
                    }
                    systemPrompt = systemPrompt + rosterCtx.toString();
                }
            }
            List<ChatMessage> messages = new ArrayList<>();
            messages.add(new SystemMessage(systemPrompt));
            for (int i = 0; i < messagesArr.size(); i++) {
                JsonObject m = messagesArr.get(i).getAsJsonObject();
                String role = m.has("role") ? m.get("role").getAsString() : "user";
                String content = m.has("content") ? m.get("content").getAsString() : "";
                switch (role.toLowerCase()) {
                    case "assistant":
                        messages.add(new AssistantMessage(content));
                        break;
                    default:
                        messages.add(new UserMessage(content, uId));
                        break;
                }
            }
            OpenRouterServiceManager serviceManager = new OpenRouterServiceManager();
            AIUsageTrackingService usageTracking = new AIUsageTrackingService();
            ChatCompletionExecutor executor = new ChatCompletionExecutor(serviceManager, usageTracking);
            ChatCompletionExecutor.Result result = executor.completeWithTools(
                    guildId, uId, "analytics_chat", model.openRouterId,
                    messages, model.temperature, model.maxTokens,
                    ChatCompletionExecutor.defaultWebSearchTools(),
                    ChatCompletionExecutor.defaultToolRunner(),
                    10,
                    null,
                    member,
                    true,
                    progressListener);
            if (!result.tracked) {
                writer.print("event: error\n");
                writer.print("data: " + GsonUtils.getGson().toJson(Collections.singletonMap("message", "Insufficient AI credits. An admin can add more in the dashboard.")) + "\n\n");
                writer.flush();
            }
            writer.flush();
            return null;
        } catch (Exception e) {
            Log.logStackTrace(e);
            String providerError = ChatCompletionExecutor.getUserVisibleProviderError(e);
            String message = providerError != null ? providerError : ("Chat failed: " + e.getMessage());
            return ApiResponse.error("INTERNAL_ERROR", message, null, "/analytics/guilds/:guildid/chat/stream", req);
        }
    }

    private Object handleGetUserAnalytics(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            String userId = req.params(":userid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            ParamValidationResult targetCheck = ParamValidator.requireSnowflake(userId, "Target User ID");
            
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/users/:guildid/:userid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/users/:guildid/:userid", req);
            }
            if (!targetCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", targetCheck.getError(), "userid", "/analytics/users/:guildid/:userid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/users/:guildid/:userid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/users/:guildid/:userid", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/users/:guildid/:userid", req);
            }


            // Get cached UserAnalytics from GuildManager
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/users/:guildid/:userid", req);
            }
            
            UserAnalytics ua = guildManager.getUserAnalytics(userId);
            GuildAnalytics.MemberEvent joinAttribution =
                    UserAnalyticsService.getMemberJoinAttribution(guildManager, userId);
            if (ua == null && joinAttribution == null) {
                return ApiResponse.error("NOT_FOUND", "User analytics not found", "userid", "/analytics/users/:guildid/:userid", req);
            }

            Document doc;
            if (ua != null) {
                String json = GsonUtils.toJson(ua);
                doc = Document.parse(json);
            } else {
                doc = new Document();
                doc.put("userId", userId);
                doc.put("guildId", guildId);
            }

            if (joinAttribution != null) {
                doc.put("joinAttribution", Document.parse(GsonUtils.toJson(joinAttribution)));
            }

            // Enrich with member data
            try {
                var discordMember = guild.getMemberById(userId);
                if (discordMember != null) {
                    APIMember apiMember = new APIMember(discordMember);
                    Document memberDoc = Document.parse(GsonUtils.toJson(apiMember));
                    doc.put("member", memberDoc);
                }
            } catch (Exception e) {
                // Member not found or error retrieving - continue without member data
            }
            
            return ApiResponse.success(doc, "/analytics/users/:guildid/:userid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve user analytics", null, "/analytics/users/:guildid/:userid", req);
        }
    }

    private Object handleListUsers(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/users/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/users/:guildid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/users/:guildid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/users/:guildid", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/users/:guildid", req);
            }


            // Parse query parameters
            int page = ParamValidator.getInt(req, "page", 1, 1, Integer.MAX_VALUE);
            int pageSize = ParamValidator.getInt(req, "pageSize", 50, 1, 200);
            String sort = ParamValidator.getString(req, "sort", "updated");
            String order = ParamValidator.getString(req, "order", "desc");
            
            // Get cached UserAnalytics from GuildManager
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/users/:guildid", req);
            }
            
            // Get all user analytics for this guild
            List<UserAnalyticsSummaryDTO> allResults = new ArrayList<>();
            for (String key : guildManager.getUserAnalyticsKeys()) {
                String userId = key.split(":")[0];
                UserAnalytics ua = guildManager.getUserAnalytics(userId);
                if (ua == null) continue;
                
                // Apply score filters
                String minScoreStr = req.queryParams("minScore");
                String maxScoreStr = req.queryParams("maxScore");
                boolean include = true;
                
                if (minScoreStr != null) {
                    try {
                        if (ua.getEngagementScore() < Double.parseDouble(minScoreStr)) {
                            include = false;
                        }
                    } catch (Exception ignored) {}
                }
                if (maxScoreStr != null && include) {
                    try {
                        if (ua.getEngagementScore() > Double.parseDouble(maxScoreStr)) {
                            include = false;
                        }
                    } catch (Exception ignored) {}
                }
                
                if (include) {
                    allResults.add(new UserAnalyticsSummaryDTO(ua));
                }
            }
            
            // Sort based on the sort parameter
            sortResults(allResults, sort, order);
            
            // Apply pagination after sorting
            int start = (page - 1) * pageSize;
            int end = Math.min(start + pageSize, allResults.size());
            List<UserAnalyticsSummaryDTO> pageResults = allResults.subList(start, end);
            
            Map<String, Object> envelope = Map.of(
                "items", pageResults,
                "page", page,
                "pageSize", pageSize,
                "total", allResults.size(),
                "hasMore", end < allResults.size()
            );
            
            return ApiResponse.success(envelope, "/analytics/users/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to list user analytics", null, "/analytics/users/:guildid", req);
        }
    }

    private Object handleSearchUsers(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            String query = req.queryParamOrDefault("q", null);
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/search/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/search/:guildid", req);
            }
            
            if (query == null || query.trim().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Query parameter 'q' is required", "q", "/analytics/search/:guildid", req);
            }
            
            String limitStr = req.queryParamOrDefault("limit", "10");
            String minScoreStr = req.queryParamOrDefault("minScore", "70");
            
            int limit;
            int minScore;
            try {
                // Keep search limit bounded to reduce expensive fuzzy matching work per request
                limit = Math.max(1, Math.min(Integer.parseInt(limitStr), 50));
                minScore = Math.max(0, Math.min(Integer.parseInt(minScoreStr), 100));
            } catch (NumberFormatException e) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid numeric parameter", null, "/analytics/search/:guildid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/search/:guildid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/search/:guildid", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/search/:guildid", req);
            }


            // For short queries, require stricter matching (exact substring or very high fuzzy score)
            int effectiveMinScore = minScore;
            if (query.trim().length() <= 3) {
                // Short queries need exact substring match OR very high fuzzy score (85+)
                effectiveMinScore = Math.max(minScore, 85);
            }
            
            // Perform a single bounded fuzzy search pass and use that set for both results and total
            int searchPoolSize = limit * 3;
            List<Member> matchingMembers = performFuzzyMemberSearch(guild, query, searchPoolSize, effectiveMinScore);
            int totalMatches = matchingMembers.size();
            
            // Get analytics data for matching members from cache
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            List<Map<String, Object>> results = new ArrayList<>();
            
            for (Member m : matchingMembers) {
                try {
                    Map<String, Object> result = new HashMap<>();
                    result.put("member", new APIMember(m));
                    
                    // Get analytics from cache
                    if (guildManager != null) {
                        UserAnalytics ua = guildManager.getUserAnalytics(m.getId());
                        if (ua != null) {
                            result.put("analytics", Map.of(
                                "engagementScore", ua.getEngagementScore(),
                                "avgMessagesPerDay", ua.getAvgMessagesPerDay(),
                                "avgVoiceMinutesPerDay", ua.getAvgVoiceMinutesPerDay(),
                                "consistencyPercent", ua.getConsistencyPercent(),
                                "lastUpdated", ua.getLastUpdatedIso()
                            ));
                        } else {
                            result.put("analytics", createEmptyAnalytics());
                        }
                    } else {
                        result.put("analytics", createEmptyAnalytics());
                    }
                    
                    results.add(result);
                    if (results.size() >= limit) break; // Limit final results
                } catch (Exception e) {
                    Log.warn("Failed to fetch analytics for member " + m.getId() + ": " + e.getMessage());
                }
            }
            
            Map<String, Object> response = Map.of(
                "results", results,
                "total", totalMatches, // Return total matches found (before limiting results)
                "query", query,
                "guildId", guildId,
                "minScore", minScore
            );
            
            return ApiResponse.success(response, "/analytics/search/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to search users: " + e.getMessage(), null, "/analytics/search/:guildid", req);
        }
    }

    private Object handleGetGuildAnalytics(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid", req);
            }

            // Get cached GuildAnalytics from GuildManager
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid", req);
            }
            
            dev.coolbot.bot.db.objects.GuildAnalytics ga = guildManager.getGuildAnalytics();
            if (ga == null) {
                return ApiResponse.error("NOT_FOUND", "Guild analytics not found", "guild", "/analytics/guilds/:guildid", req);
            }
            
            // Convert GuildAnalytics to Document for API response
            String json = GsonUtils.toJson(ga);
            Document doc = Document.parse(json);
            
            return ApiResponse.success(doc, "/analytics/guilds/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve guild analytics", null, "/analytics/guilds/:guildid", req);
        }
    }

    private Object handleGetGuildUsers(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/users", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/users", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/users", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/users", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid/users", req);
            }


            // Parse query parameters
            int page = ParamValidator.getInt(req, "page", 1, 1, Integer.MAX_VALUE);
            int pageSize = ParamValidator.getInt(req, "pageSize", 50, 1, 200);
            String sort = ParamValidator.getString(req, "sort", "updated");
            String order = ParamValidator.getString(req, "order", "desc");
            
            // Get cached UserAnalytics from GuildManager
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/users", req);
            }
            
            // Get all user analytics for this guild
            List<UserAnalyticsSummaryDTO> allResults = new ArrayList<>();
            for (String key : guildManager.getUserAnalyticsKeys()) {
                String userId = key.split(":")[0];
                UserAnalytics ua = guildManager.getUserAnalytics(userId);
                if (ua == null) continue;
                
                // Apply score filters
                String minScoreStr = req.queryParams("minScore");
                String maxScoreStr = req.queryParams("maxScore");
                boolean include = true;
                
                if (minScoreStr != null) {
                    try {
                        if (ua.getEngagementScore() < Double.parseDouble(minScoreStr)) {
                            include = false;
                        }
                    } catch (Exception ignored) {}
                }
                if (maxScoreStr != null && include) {
                    try {
                        if (ua.getEngagementScore() > Double.parseDouble(maxScoreStr)) {
                            include = false;
                        }
                    } catch (Exception ignored) {}
                }
                
                if (include) {
                    allResults.add(new UserAnalyticsSummaryDTO(ua));
                }
            }
            
            // Sort based on the sort parameter
            sortResults(allResults, sort, order);
            
            // Apply pagination after sorting
            int start = (page - 1) * pageSize;
            int end = Math.min(start + pageSize, allResults.size());
            List<UserAnalyticsSummaryDTO> pageResults = allResults.subList(start, end);
            
            // Enrich with APIMember data
            List<Map<String, Object>> items = new ArrayList<>();
            for (UserAnalyticsSummaryDTO dto : pageResults) {
                Map<String, Object> row = new HashMap<>();
                row.put("userId", dto.getUserId());
                row.put("guildId", dto.getGuildId());
                row.put("snowflakeID", dto.getSnowflakeID());
                row.put("engagementScore", dto.getEngagementScore());
                row.put("avgMessagesPerDay", dto.getAvgMessagesPerDay());
                row.put("avgVoiceMinutesPerDay", dto.getAvgVoiceMinutesPerDay());
                row.put("consistencyPercent", dto.getConsistencyPercent());
                row.put("lastUpdated", dto.getLastUpdated());
                
                String userId = dto.getUserId();
                if (guild != null && userId != null) {
                    try {
                        var discordMember = guild.getMemberById(userId);
                        if (discordMember != null) {
                            APIMember apiMember = new APIMember(discordMember);
                            row.put("member", apiMember);
                        }
                    } catch (Exception e) {
                        // Member not found or error retrieving
                    }
                }
                items.add(row);
            }
            
            Map<String, Object> envelope = Map.of(
                "items", items,
                "page", page,
                "pageSize", pageSize,
                "total", allResults.size(),
                "hasMore", end < allResults.size()
            );
            
            return ApiResponse.success(envelope, "/analytics/guilds/:guildid/users", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve guild users analytics", null, "/analytics/guilds/:guildid/users", req);
        }
    }

    private Object handleGetTopUsers(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/top", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/top", req);
            }
            
            int limit = ParamValidator.getInt(req, "limit", 10, 1, 100);
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/top", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/top", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid/top", req);
            }


            // Get cached UserAnalytics from GuildManager
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/top", req);
            }
            
            // Get all user analytics for this guild
            List<UserAnalyticsSummaryDTO> allResults = new ArrayList<>();
            for (String key : guildManager.getUserAnalyticsKeys()) {
                String userId = key.split(":")[0];
                UserAnalytics ua = guildManager.getUserAnalytics(userId);
                if (ua == null || ua.getEngagementScore() <= 0.0) continue;
                
                allResults.add(new UserAnalyticsSummaryDTO(ua));
            }
            
            // Sort by engagement score descending
            allResults.sort((a, b) -> Double.compare(b.getEngagementScore(), a.getEngagementScore()));
            
            // Take only the requested limit
            List<UserAnalyticsSummaryDTO> list = allResults.stream().limit(limit).collect(Collectors.toList());
            
            // Create a map with numbered positions and enrich with member data
            Map<String, Object> users = new LinkedHashMap<>();
            for (int i = 0; i < list.size(); i++) {
                UserAnalyticsSummaryDTO dto = list.get(i);
                Map<String, Object> userData = new HashMap<>();
                userData.put("position", i + 1);
                userData.put("userId", dto.getUserId());
                userData.put("guildId", dto.getGuildId());
                userData.put("snowflakeID", dto.getSnowflakeID());
                userData.put("engagementScore", dto.getEngagementScore());
                userData.put("avgMessagesPerDay", dto.getAvgMessagesPerDay());
                userData.put("avgVoiceMinutesPerDay", dto.getAvgVoiceMinutesPerDay());
                userData.put("consistencyPercent", dto.getConsistencyPercent());
                userData.put("lastUpdated", dto.getLastUpdated());
                
                // Enrich with APIMember data
                String userId = dto.getUserId();
                if (guild != null && userId != null) {
                    try {
                        var discordMember = guild.getMemberById(userId);
                        if (discordMember != null) {
                            APIMember apiMember = new APIMember(discordMember);
                            userData.put("member", apiMember);
                        }
                    } catch (Exception e) {
                        // Member not found or error retrieving
                    }
                }
                
                users.put(String.valueOf(i + 1), userData);
            }
            
            Map<String, Object> result = Map.of(
                "guildId", guildId,
                "limit", limit,
                "totalUsers", allResults.size(),
                "users", users
            );
            
            return ApiResponse.success(result, "/analytics/guilds/:guildid/top", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve top users", null, "/analytics/guilds/:guildid/top", req);
        }
    }

    private Object handleGetUserEvents(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            String userId = req.params(":userid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            ParamValidationResult targetCheck = ParamValidator.requireSnowflake(userId, "Target User ID");
            
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/users/:guildid/:userid/events", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/users/:guildid/:userid/events", req);
            }
            if (!targetCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", targetCheck.getError(), "userid", "/analytics/users/:guildid/:userid/events", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/users/:guildid/:userid/events", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/users/:guildid/:userid/events", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/users/:guildid/:userid/events", req);
            }


            // Get from cache
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/users/:guildid/:userid/events", req);
            }
            
            UserAnalytics ua = guildManager.getUserAnalytics(userId);
            if (ua == null) {
                return ApiResponse.error("NOT_FOUND", "User analytics not found", "userid", "/analytics/users/:guildid/:userid/events", req);
            }
            
            List<?> events = ua.getEventsRecent();
            return ApiResponse.success(events != null ? events : List.of(), "/analytics/users/:guildid/:userid/events", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve user events", null, "/analytics/users/:guildid/:userid/events", req);
        }
    }

    private Object handleGetUserSessions(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            String userId = req.params(":userid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            ParamValidationResult targetCheck = ParamValidator.requireSnowflake(userId, "Target User ID");
            
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/users/:guildid/:userid/sessions", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/users/:guildid/:userid/sessions", req);
            }
            if (!targetCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", targetCheck.getError(), "userid", "/analytics/users/:guildid/:userid/sessions", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/users/:guildid/:userid/sessions", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/users/:guildid/:userid/sessions", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/users/:guildid/:userid/sessions", req);
            }


            // Get from cache
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/users/:guildid/:userid/sessions", req);
            }
            
            UserAnalytics ua = guildManager.getUserAnalytics(userId);
            if (ua == null) {
                return ApiResponse.error("NOT_FOUND", "User analytics not found", "userid", "/analytics/users/:guildid/:userid/sessions", req);
            }
            
            List<UserAnalytics.ActivitySessionEntry> sessions = ua.getActivitySessionsRecent();
            if (sessions == null) {
                sessions = new ArrayList<>();
            }
            
            return ApiResponse.success(Map.of("sessions", sessions, "count", sessions.size()), "/analytics/users/:guildid/:userid/sessions", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve user sessions", null, "/analytics/users/:guildid/:userid/sessions", req);
        }
    }

    private Object handleGetGuildSessions(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/sessions", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/sessions", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/sessions", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/sessions", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid/sessions", req);
            }


            // Parse pagination parameters
            int page = ParamValidator.getInt(req, "page", 1, 1, Integer.MAX_VALUE);
            int pageSize = ParamValidator.getInt(req, "pageSize", 50, 1, 200);
            
            // Get all user analytics for this guild from cache
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/sessions", req);
            }
            
            List<Map<String, Object>> allSessions = new ArrayList<>();
            for (String key : guildManager.getUserAnalyticsKeys()) {
                String userId = key.split(":")[0];
                UserAnalytics ua = guildManager.getUserAnalytics(userId);
                if (ua == null) continue;
                
                List<UserAnalytics.ActivitySessionEntry> userSessions = ua.getActivitySessionsRecent();
                if (userSessions != null) {
                    for (UserAnalytics.ActivitySessionEntry session : userSessions) {
                        Map<String, Object> sessionDoc = new HashMap<>();
                        sessionDoc.put("userId", userId);
                        sessionDoc.put("guildId", guildId);
                        sessionDoc.put("activityName", session.getActivityName());
                        sessionDoc.put("activityType", session.getActivityType());
                        sessionDoc.put("details", session.getDetails());
                        sessionDoc.put("state", session.getState());
                        sessionDoc.put("startTime", session.getStartTime());
                        sessionDoc.put("endTime", session.getEndTime());
                        sessionDoc.put("durationSeconds", session.getDurationSeconds());
                        allSessions.add(sessionDoc);
                    }
                }
            }
            
            // Sort by start time (newest first)
            allSessions.sort((a, b) -> {
                String timeA = (String) a.get("startTime");
                String timeB = (String) b.get("startTime");
                if (timeA == null && timeB == null) return 0;
                if (timeA == null) return 1;
                if (timeB == null) return -1;
                return timeB.compareTo(timeA);
            });
            
            // Paginate
            int start = (page - 1) * pageSize;
            int end = Math.min(start + pageSize, allSessions.size());
            List<Map<String, Object>> pageSessions = allSessions.subList(start, end);
            
            Map<String, Object> envelope = Map.of(
                "sessions", pageSessions,
                "page", page,
                "pageSize", pageSize,
                "total", allSessions.size(),
                "hasMore", end < allSessions.size()
            );
            
            return ApiResponse.success(envelope, "/analytics/guilds/:guildid/sessions", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve guild sessions", null, "/analytics/guilds/:guildid/sessions", req);
        }
    }

    private Object handleGetUsersByActivity(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            String activityName = req.params(":activityname");
            
            // URL decode activity name
            if (activityName != null) {
                try {
                    activityName = URLDecoder.decode(activityName, StandardCharsets.UTF_8);
                } catch (Exception e) {
                    // If decode fails, use original value
                }
            }
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/activities/:activityname", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/activities/:activityname", req);
            }
            
            if (activityName == null || activityName.isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Activity name is required", "activityname", "/analytics/guilds/:guildid/activities/:activityname", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/activities/:activityname", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/activities/:activityname", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid/activities/:activityname", req);
            }

            // Parse optional time parameters
            String startTime = req.queryParams("startTime");
            String endTime = req.queryParams("endTime");
            
            // Default to 7 days ago if no start time provided
            if (startTime == null) {
                startTime = Instant.now().minus(7, java.time.temporal.ChronoUnit.DAYS).toString();
            }
            if (endTime == null) {
                endTime = Instant.now().toString();
            }
            
            // Parse pagination parameters
            int page = ParamValidator.getInt(req, "page", 1, 1, Integer.MAX_VALUE);
            int pageSize = ParamValidator.getInt(req, "pageSize", 50, 1, 200);
            
            // Parse time parameters
            Instant startInstant, endInstant;
            try {
                startInstant = Instant.parse(startTime);
                endInstant = Instant.parse(endTime);
            } catch (Exception e) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid time format. Use ISO-8601 format", "time", "/analytics/guilds/:guildid/activities/:activityname", req);
            }
            
            // Get all user analytics for this guild from cache
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/activities/:activityname", req);
            }
            
            List<Map<String, Object>> matchingUsers = new ArrayList<>();
            
            for (String key : guildManager.getUserAnalyticsKeys()) {
                String userId = key.split(":")[0];
                UserAnalytics ua = guildManager.getUserAnalytics(userId);
                if (ua == null) continue;
                
                List<UserAnalytics.ActivitySessionEntry> sessions = ua.getActivitySessionsRecent();
                if (sessions == null) continue;
                
                List<Map<String, Object>> userMatchingSessions = new ArrayList<>();
                
                for (UserAnalytics.ActivitySessionEntry session : sessions) {
                    String sessionActivityName = session.getActivityName();
                    String sessionActivityType = session.getActivityType();
                    String sessionStartTime = session.getStartTime();
                    String sessionEndTime = session.getEndTime();
                    
                    // Skip Spotify listening activities
                    if ("Spotify".equalsIgnoreCase(sessionActivityName) && "LISTENING".equals(sessionActivityType)) {
                        continue;
                    }
                    
                    if (sessionActivityName == null || !sessionActivityName.equalsIgnoreCase(activityName)) {
                        continue;
                    }
                    
                    // Check if session overlaps with the time range
                    try {
                        Instant sessionStart = Instant.parse(sessionStartTime);
                        Instant sessionEnd = sessionEndTime != null ?
                            Instant.parse(sessionEndTime) : Instant.now();
                        
                        // Check if session overlaps with our time range
                        if (sessionStart.isBefore(endInstant) && sessionEnd.isAfter(startInstant)) {
                            Map<String, Object> sessionDoc = new HashMap<>();
                            sessionDoc.put("activityName", sessionActivityName);
                            sessionDoc.put("activityType", sessionActivityType);
                            sessionDoc.put("startTime", sessionStartTime);
                            sessionDoc.put("endTime", sessionEndTime);
                            sessionDoc.put("durationSeconds", session.getDurationSeconds());
                            userMatchingSessions.add(sessionDoc);
                        }
                    } catch (Exception e) {
                        // Skip invalid timestamps
                        continue;
                    }
                }
                
                if (!userMatchingSessions.isEmpty()) {
                    Map<String, Object> userData = new HashMap<>();
                    userData.put("userId", userId);
                    userData.put("guildId", guildId);
                    userData.put("matchingSessions", userMatchingSessions);
                    userData.put("sessionCount", userMatchingSessions.size());
                    
                    // Enrich with member data
                    try {
                        var discordMember = guild.getMemberById(userId);
                        if (discordMember != null) {
                            APIMember apiMember = new APIMember(discordMember);
                            userData.put("member", apiMember);
                        }
                    } catch (Exception e) {
                        // Member not found or error retrieving
                    }
                    
                    matchingUsers.add(userData);
                }
            }
            
            // Sort by session count (descending)
            matchingUsers.sort((a, b) -> Integer.compare(
                (Integer) b.get("sessionCount"),
                (Integer) a.get("sessionCount")
            ));
            
            // Paginate
            int start = (page - 1) * pageSize;
            int end = Math.min(start + pageSize, matchingUsers.size());
            List<Map<String, Object>> pageUsers = matchingUsers.subList(start, end);
            
            Map<String, Object> envelope = Map.of(
                "users", pageUsers,
                "activityName", activityName,
                "timeRange", Map.of(
                    "startTime", startTime,
                    "endTime", endTime
                ),
                "page", page,
                "pageSize", pageSize,
                "total", matchingUsers.size(),
                "hasMore", end < matchingUsers.size()
            );
            
            return ApiResponse.success(envelope, "/analytics/guilds/:guildid/activities/:activityname", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to query users by activity", null, "/analytics/guilds/:guildid/activities/:activityname", req);
        }
    }

    private Object handleGetConfig(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/config/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/config/:guildid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/config/:guildid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/config/:guildid", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/config/:guildid", req);
            }
            
            // Get config from service (will create default if missing)
            AnalyticsConfig cfg = configService.get(guildId);
            applyPlanRetentionLimits(guildId, cfg);
            
            // Convert to Document for API response
            String json = GsonUtils.toJson(cfg);
            Document doc = Document.parse(json);
            if (false
                ) {
                doc.put("customDashboardLayoutJson", null);
            }
            doc.put("planMaxRetentionDays", DefaultFeatureLimits.ANALYTICS_RETENTION_DAYS);
            
            return ApiResponse.success(doc, "/analytics/config/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve analytics config", null, "/analytics/config/:guildid", req);
        }
    }

    private Object handleUpdateConfig(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/config/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/config/:guildid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/config/:guildid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/config/:guildid", req);
            }
            
            // Check manage permission (update requires manage)
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to update analytics config", "user", "/analytics/config/:guildid", req);
            }
            
            // Get existing config from service
            AnalyticsConfig existingConfig = configService.get(guildId);
            
            // Parse updated config from request body
            AnalyticsConfig updatedConfig = GsonUtils.getGson().fromJson(req.body(), AnalyticsConfig.class);
            
            // Validate guild ID matches
            if (!updatedConfig.getGuildId().equals(guildId)) {
                return ApiResponse.error("VALIDATION_ERROR", "Guild ID mismatch", "guildid", "/analytics/config/:guildid", req);
            }
            
            var settings = JsonParser.parseString(req.body()).getAsJsonObject();
            for (String key : AnalyticsAccess.SETTINGS) {
                if (!settings.has(key)) continue;
                var value = settings.get(key);
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                        || !AnalyticsAccess.valid(key, value.getAsNumber())) {
                    res.status(400);
                    return ApiResponse.error("VALIDATION_ERROR", "Invalid analytics setting", key, req.pathInfo(), req);
                }
            }
            copyConfigFields(updatedConfig, existingConfig, settings.keySet());
            applyPlanRetentionLimits(guildId, existingConfig);
            
            // Update timestamp
            setUpdatedAt(existingConfig, Instant.now().toString());
            
            // Save to database
            existingConfig.updateSelf();

            RealtimeEvents.publishAnalyticsConfigUpdated(guildId, uId);
            
            // Update cache immediately with the modified object (since we modified it in-place)
            // The existingConfig object is already the cached object, but we ensure cache is updated
            configService.updateCache(guildId, existingConfig);
            
            // Convert to Document for API response
            String json = GsonUtils.toJson(existingConfig);
            Document doc = Document.parse(json);
            doc.put("planMaxRetentionDays", DefaultFeatureLimits.ANALYTICS_RETENTION_DAYS);
            
            return ApiResponse.success(doc, "/analytics/config/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update analytics config: " + e.getMessage(), null, "/analytics/config/:guildid", req);
        }
    }
    
    private void copyConfigFields(AnalyticsConfig source, AnalyticsConfig target, java.util.Set<String> supplied) {
        try {
            Field[] fields = AnalyticsConfig.class.getDeclaredFields();
            for (Field field : fields) {
                if (!supplied.contains(field.getName()) || !AnalyticsAccess.SETTINGS.contains(field.getName())) continue;
                field.setAccessible(true);
                Object value = field.get(source);
                field.set(target, value);
            }
        } catch (Exception e) {
            Log.error("Failed to copy config fields: " + e.getMessage(), e);
            throw new RuntimeException("Failed to copy config fields", e);
        }
    }
    
    private void setUpdatedAt(AnalyticsConfig config, String timestamp) {
        try {
            Field field = AnalyticsConfig.class.getDeclaredField("updatedAt");
            field.setAccessible(true);
            field.set(config, timestamp);
        } catch (Exception e) {
            Log.error("Failed to set updatedAt: " + e.getMessage(), e);
            throw new RuntimeException("Failed to set updatedAt", e);
        }
    }

    private void applyPlanRetentionLimits(String guildId, AnalyticsConfig config) {
        if (guildId == null || config == null) {
            return;
        }

        int maxDays = DefaultFeatureLimits.ANALYTICS_RETENTION_DAYS;
        if (config.getRetentionWindowDays() > maxDays) config.setRetentionWindowDays(maxDays);
        if (config.getDailyResolutionDays() > maxDays) config.setDailyResolutionDays(maxDays);
        if (config.getHourlyResolutionDays() > maxDays) config.setHourlyResolutionDays(maxDays);
        if (config.getActivitySessionRetentionDays() > maxDays) config.setActivitySessionRetentionDays(maxDays);
        if (config.getScoreHistoryDays() > maxDays) config.setScoreHistoryDays(maxDays);
        if (config.getGuildMetricsHistoryDays() > maxDays) config.setGuildMetricsHistoryDays(maxDays);
        if (config.getChannelMetricsHistoryDays() > maxDays) config.setChannelMetricsHistoryDays(maxDays);
        if (config.getRoleMetricsHistoryDays() > maxDays) config.setRoleMetricsHistoryDays(maxDays);
    }

    private Object handleAggregateGuild(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/aggregate", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/aggregate", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/aggregate", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/aggregate", req);
            }
            
            // Check manage permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to trigger aggregation", "user", "/analytics/guilds/:guildid/aggregate", req);
            }


            // Trigger aggregation (async)
            new dev.coolbot.bot.services.analytics.GuildAnalyticsService().aggregateGuild(guildId);
            
            return ApiResponse.success(Map.of("queued", true), "/analytics/guilds/:guildid/aggregate", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to trigger aggregation", null, "/analytics/guilds/:guildid/aggregate", req);
        }
    }

    // Helper methods

    private void sortResults(List<UserAnalyticsSummaryDTO> results, String sort, String order) {
        if ("score".equalsIgnoreCase(sort)) {
            results.sort((a, b) -> {
                double scoreA = a.getEngagementScore();
                double scoreB = b.getEngagementScore();
                return "desc".equalsIgnoreCase(order) ? Double.compare(scoreB, scoreA) : Double.compare(scoreA, scoreB);
            });
        } else if ("messages".equalsIgnoreCase(sort)) {
            results.sort((a, b) -> {
                double msgA = a.getAvgMessagesPerDay();
                double msgB = b.getAvgMessagesPerDay();
                return "desc".equalsIgnoreCase(order) ? Double.compare(msgB, msgA) : Double.compare(msgA, msgB);
            });
        } else if ("voice".equalsIgnoreCase(sort)) {
            results.sort((a, b) -> {
                double voiceA = a.getAvgVoiceMinutesPerDay();
                double voiceB = b.getAvgVoiceMinutesPerDay();
                return "desc".equalsIgnoreCase(order) ? Double.compare(voiceB, voiceA) : Double.compare(voiceA, voiceB);
            });
        } else if ("consistency".equalsIgnoreCase(sort)) {
            results.sort((a, b) -> {
                double consA = a.getConsistencyPercent();
                double consB = b.getConsistencyPercent();
                return "desc".equalsIgnoreCase(order) ? Double.compare(consB, consA) : Double.compare(consA, consB);
            });
        } else {
            // Default to lastUpdated
            results.sort((a, b) -> {
                String timeA = a.getLastUpdated();
                String timeB = b.getLastUpdated();
                if (timeA == null && timeB == null) return 0;
                if (timeA == null) return 1;
                if (timeB == null) return -1;
                return "desc".equalsIgnoreCase(order) ? timeB.compareTo(timeA) : timeA.compareTo(timeB);
            });
        }
    }

    private List<Member> performFuzzyMemberSearch(Guild guild, String query, int limit, int minScore) {
        String searchQuery = query.toLowerCase().trim();
        List<Member> members = guild.getMembers();

        return members.stream()
            .map(member -> {
                String username = member.getUser().getName().toLowerCase();
                String nickname = member.getNickname();
                String displayName = nickname != null ? nickname.toLowerCase() : username;

                // First, check for exact substring matches (highest priority)
                boolean usernameContains = username.contains(searchQuery);
                boolean displayNameContains = displayName.contains(searchQuery);
                
                if (usernameContains || displayNameContains) {
                    // Exact substring match gets a high score (95-100 depending on position)
                    // If it starts with the query, give it 100, otherwise 95
                    // Exact matches always pass minScore check (they get special flag via high score)
                    int exactScore = (username.startsWith(searchQuery) || displayName.startsWith(searchQuery)) ? 100 : 95;
                    return new MemberScore(member, exactScore);
                }

                // Only use fuzzy matching if no exact substring match
                // Use FuzzyWuzzy to calculate similarity scores
                int usernameScore = FuzzySearch.ratio(searchQuery, username);
                int displayNameScore = FuzzySearch.ratio(searchQuery, displayName);

                // Also check partial matches for better results
                int usernamePartialScore = FuzzySearch.partialRatio(searchQuery, username);
                int displayNamePartialScore = FuzzySearch.partialRatio(searchQuery, displayName);

                // Take the highest score
                int maxScore = Math.max(
                    Math.max(usernameScore, displayNameScore),
                    Math.max(usernamePartialScore, displayNamePartialScore)
                );

                return new MemberScore(member, maxScore);
            })
            .filter(score -> score.score >= minScore)
            .sorted((a, b) -> {
                // Sort by score descending, then alphabetically by username for same scores
                int scoreCompare = Integer.compare(b.score, a.score);
                if (scoreCompare != 0) return scoreCompare;
                return a.member.getUser().getName().compareToIgnoreCase(b.member.getUser().getName());
            })
            .limit(limit)
            .map(score -> score.member)
            .collect(Collectors.toList());
    }

    private Map<String, Object> createEmptyAnalytics() {
        return Map.of(
            "engagementScore", 0.0,
            "avgMessagesPerDay", 0.0,
            "avgVoiceMinutesPerDay", 0.0,
            "consistencyPercent", 0.0,
            "lastUpdated", null
        );
    }

    private Object handleGetPublicLeaderboard(Request req, Response res) {
        try {
            String guildId = req.params(":guildid");
            
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/leaderboard", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/leaderboard", req);
            }
            
            // Check if analytics feature is enabled (public endpoint, no auth required)
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/leaderboard", req);
            }
            
            GuildConfig guildConfig = guildManager.getConfig();
            GuildFeature analyticsFeature = guildConfig.getFeature(GuildFeatureType.ANALYTICS);
            
            if (!analyticsFeature.isEnabled()) {
                return ApiResponse.error("FORBIDDEN", "Analytics is not enabled for this guild", "guild", "/analytics/guilds/:guildid/leaderboard", req);
            }
            
            // Get top users for role feature option
            String topUsersForRoleStr = analyticsFeature.getOption("top_users_for_role").getValue();
            int topUsersForRole = 0;
            if (topUsersForRoleStr != null && !topUsersForRoleStr.equals("DEFAULT_VALUE") && !topUsersForRoleStr.equals("unknown") && !topUsersForRoleStr.isEmpty()) {
                try {
                    topUsersForRole = Integer.parseInt(topUsersForRoleStr);
                } catch (NumberFormatException e) {
                    // Invalid value, default to 0
                    topUsersForRole = 0;
                }
            }
            
            // Get analytics config for retention window and scoring
            AnalyticsConfig cfg = configService.get(guildId);
            if (cfg == null) {
                cfg = new AnalyticsConfig(guildId);
            }
            applyPlanRetentionLimits(guildId, cfg);

            int retentionWindowDays = cfg.getRetentionWindowDays();
            
            // Calculate cutoff date for 30-day window (or configured retention window)
            java.time.ZonedDateTime now = java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC);
            java.time.LocalDate cutoffDate = now.toLocalDate().minusDays(retentionWindowDays);
            
            // Build roster map for retention-window roster bonus: collect roster IDs from in-window sessions
            Set<String> rosterIdsInWindow = new HashSet<>();
            for (String key : guildManager.getUserAnalyticsKeys()) {
                String uid = key.split(":")[0];
                UserAnalytics u = guildManager.getUserAnalytics(uid);
                if (u == null || u.getAttendedRosters() == null) continue;
                for (UserAnalytics.RosterSessionEntry session : u.getAttendedRosters()) {
                    String dateSource = session.getRosterStartTime();
                    if (dateSource == null || dateSource.isEmpty()) {
                        dateSource = session.getUserJoinTime();
                    }
                    if (dateSource == null || dateSource.isEmpty()) continue;
                    try {
                        if (!java.time.ZonedDateTime.parse(dateSource).toLocalDate().isBefore(cutoffDate)) {
                            if (session.getRosterId() != null && !session.getRosterId().isEmpty()) {
                                rosterIdsInWindow.add(session.getRosterId());
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
            Map<String, Roster> rosterMap = new HashMap<>();
            for (String rosterId : rosterIdsInWindow) {
                DBUtils.findRosterByID(rosterId).ifPresent(r -> rosterMap.put(rosterId, r));
            }
            
            // Get all user analytics for this guild and aggregate totals within retention window
            List<Map<String, Object>> leaderboardEntries = new ArrayList<>();
            
            for (String key : guildManager.getUserAnalyticsKeys()) {
                String userId = key.split(":")[0];
                UserAnalytics ua = guildManager.getUserAnalytics(userId);
                if (ua == null || ua.getEngagementScore() <= 0.0) continue;
                
                // Calculate totals within retention window (same logic as engagement score)
                long totalBasic = 0;
                long totalMsg = 0;
                long totalRich = 0;
                long totalReactions = 0;
                AnalyticsCalculator.VoiceScoreTotals voiceTotalsLb = new AnalyticsCalculator.VoiceScoreTotals();
                long totalConnectedVoiceSecondsLb = 0;
                
                // Process daily buckets for messages and reactions
                Map<String, UserAnalytics.BucketCounts> dailyBuckets = ua.getDailyBuckets();
                if (dailyBuckets != null) {
                    for (Map.Entry<String, UserAnalytics.BucketCounts> entry : dailyBuckets.entrySet()) {
                        String dayKey = entry.getKey();
                        try {
                            java.time.LocalDate dayDate = java.time.LocalDate.parse(dayKey);
                            if (dayDate.isBefore(cutoffDate)) continue;
                        } catch (Exception e) {
                            continue;
                        }
                        UserAnalytics.BucketCounts bucket = entry.getValue();
                        if (bucket == null) continue;
                        totalBasic += bucket.getBasic();
                        totalMsg += bucket.getMsg();
                        totalRich += bucket.getRich();
                        totalReactions += bucket.getReactions();
                    }
                }
                
                // Process hourly buckets for voice data
                Map<String, UserAnalytics.BucketCounts> hourlyBuckets = ua.getHourlyBuckets();
                if (hourlyBuckets != null) {
                    for (Map.Entry<String, UserAnalytics.BucketCounts> entry : hourlyBuckets.entrySet()) {
                        String hourKey = entry.getKey();
                        try {
                            java.time.ZonedDateTime hourTime = java.time.ZonedDateTime.parse(hourKey.replace("Z", ":00Z"));
                            if (hourTime.toLocalDate().isBefore(cutoffDate)) continue;
                            UserAnalytics.BucketCounts counts = entry.getValue();
                            if (counts == null) continue;
                            AnalyticsCalculator.accumulateVoiceTotalsForScore(counts, voiceTotalsLb);
                            totalConnectedVoiceSecondsLb += counts.getTotalStandardVoiceSeconds() + counts.getTotalRosterVoiceSeconds();
                        } catch (Exception e) {
                            continue;
                        }
                    }
                }
                
                // Roster bonus only for sessions within the retention window
                double rosterBonusPoints = AnalyticsScheduler.computeRosterBonusForRetentionWindow(ua, cutoffDate, rosterMap, cfg);
                
                // Score = windowed activity score + windowed roster bonus (consistent with retention)
                double score = AnalyticsCalculator.computeEngagementScoreRaw(
                    cfg, totalBasic, totalMsg, totalRich, totalReactions, voiceTotalsLb,
                    0.0, 0.0, null, null) + rosterBonusPoints;
                if (score <= 0.0) continue;
                
                long totalMessages = totalBasic + totalMsg + totalRich;
                double totalVoiceHours = totalConnectedVoiceSecondsLb / 3600.0;
                
                Member discordMember = guild.getMemberById(userId);
                if (discordMember == null) continue;
                
                APIMember apiMember = new APIMember(discordMember);
                
                Map<String, Object> entry = new HashMap<>();
                entry.put("userId", userId);
                entry.put("score", Math.round(score * 100.0) / 100.0);
                entry.put("totalMessages", totalMessages);
                entry.put("totalReactions", totalReactions);
                entry.put("totalVoiceHours", Math.round(totalVoiceHours * 100.0) / 100.0);
                entry.put("rosterBonusPoints", Math.round(rosterBonusPoints * 100.0) / 100.0);
                entry.put("member", apiMember);
                
                leaderboardEntries.add(entry);
            }
            
            // Sort by score descending
            leaderboardEntries.sort((a, b) -> {
                Double scoreA = (Double) a.get("score");
                Double scoreB = (Double) b.get("score");
                return scoreB.compareTo(scoreA);
            });
            
            // Add position numbers to all entries
            for (int i = 0; i < leaderboardEntries.size(); i++) {
                leaderboardEntries.get(i).put("position", i + 1);
            }
            
            Map<String, Object> result = new HashMap<>();
            result.put("guildId", guildId);
            result.put("guildName", guild.getName());
            result.put("totalUsers", leaderboardEntries.size());
            result.put("retentionWindowDays", retentionWindowDays);
            result.put("topUsersForRole", topUsersForRole > 0 ? topUsersForRole : null);
            result.put("entries", leaderboardEntries);
            
            return ApiResponse.success(result, "/analytics/guilds/:guildid/leaderboard", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve public leaderboard: " + e.getMessage(), null, "/analytics/guilds/:guildid/leaderboard", req);
        }
    }

    private Object handleBulkChannelNames(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/channels/names", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/channels/names", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/channels/names", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/channels/names", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid/channels/names", req);
            }
            
            // Parse channel IDs from request body
            String[] channelIds = GsonUtils.fromJson(req.body(), String[].class);
            if (channelIds == null || channelIds.length == 0) {
                return ApiResponse.error("VALIDATION_ERROR", "Channel IDs array is required", null, "/analytics/guilds/:guildid/channels/names", req);
            }
            
            // Build map of channelId -> channelName
            Map<String, String> channelNames = new HashMap<>();
            for (String channelId : channelIds) {
                if (channelId == null || channelId.trim().isEmpty()) {
                    continue;
                }
                
                net.dv8tion.jda.api.entities.channel.middleman.GuildChannel channel = guild.getGuildChannelById(channelId);
                if (channel != null) {
                    channelNames.put(channelId, channel.getName());
                } else {
                    // If channel not found, use a placeholder
                    channelNames.put(channelId, "Unknown Channel");
                }
            }
            
            return ApiResponse.success(channelNames, "/analytics/guilds/:guildid/channels/names", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve channel names: " + e.getMessage(), null, "/analytics/guilds/:guildid/channels/names", req);
        }
    }

    private Object handleGetInsights(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/insights", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/insights", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/insights", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/insights", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid/insights", req);
            }


            // Generate insights
            InsightsService insightsService = new InsightsService();
            Map<String, Object> insights = insightsService.generateInsights(guildId);
            
            return ApiResponse.success(insights, "/analytics/guilds/:guildid/insights", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to generate insights: " + e.getMessage(), null, "/analytics/guilds/:guildid/insights", req);
        }
    }

    private Object handleGetInsightsReports(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            String reportType = req.queryParams("type"); // Optional: "WEEKLY" or "MONTHLY"
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/insights/reports", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/insights/reports", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/insights/reports", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/insights/reports", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid/insights/reports", req);
            }


            // Get reports
            InsightsService insightsService = new InsightsService();
            List<dev.coolbot.bot.db.objects.InsightsReport> reports = insightsService.getReports(guildId, reportType);
            
            // Convert to list of maps for API response
            List<Map<String, Object>> reportList = new ArrayList<>();
            for (dev.coolbot.bot.db.objects.InsightsReport report : reports) {
                Map<String, Object> reportMap = new HashMap<>();
                reportMap.put("id", report.getSnowflakeID());
                reportMap.put("guildId", report.getGuildId());
                reportMap.put("reportType", report.getReportType());
                reportMap.put("periodStart", report.getPeriodStart());
                reportMap.put("periodEnd", report.getPeriodEnd());
                reportMap.put("generatedAt", report.getGeneratedAt());
                reportMap.put("status", report.getStatus());
                reportMap.put("insightsData", report.getInsightsData());
                reportList.add(reportMap);
            }
            
            return ApiResponse.success(reportList, "/analytics/guilds/:guildid/insights/reports", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve reports: " + e.getMessage(), null, "/analytics/guilds/:guildid/insights/reports", req);
        }
    }

    private Object handleGenerateInsightsReport(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            // Parse request body for report type
            String body = req.body();
            String reportType = "WEEKLY"; // Default
            if (body != null && !body.isEmpty()) {
                try {
                    JsonObject json = JsonParser.parseString(body).getAsJsonObject();
                    if (json.has("type")) {
                        reportType = json.get("type").getAsString();
                    }
                } catch (Exception e) {
                    // Use default
                }
            }
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/insights/generate-report", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/insights/generate-report", req);
            }
            
            if (!reportType.equals("WEEKLY") && !reportType.equals("MONTHLY")) {
                return ApiResponse.error("VALIDATION_ERROR", "Report type must be WEEKLY or MONTHLY", "type", "/analytics/guilds/:guildid/insights/generate-report", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/insights/generate-report", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/insights/generate-report", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid/insights/generate-report", req);
            }

            // Generate report
            InsightsService insightsService = new InsightsService();
            dev.coolbot.bot.db.objects.InsightsReport report;
            if ("MONTHLY".equals(reportType)) {
                report = insightsService.generateMonthlyReport(guildId);
            } else {
                report = insightsService.generateWeeklyReport(guildId);
            }
            
            if (report == null) {
                return ApiResponse.error("INTERNAL_ERROR", "Failed to generate report", null, "/analytics/guilds/:guildid/insights/generate-report", req);
            }
            
            // Convert to map for API response
            Map<String, Object> reportMap = new HashMap<>();
            reportMap.put("id", report.getSnowflakeID());
            reportMap.put("guildId", report.getGuildId());
            reportMap.put("reportType", report.getReportType());
            reportMap.put("periodStart", report.getPeriodStart());
            reportMap.put("periodEnd", report.getPeriodEnd());
            reportMap.put("generatedAt", report.getGeneratedAt());
            reportMap.put("status", report.getStatus());
            reportMap.put("insightsData", report.getInsightsData());
            
            return ApiResponse.success(reportMap, "/analytics/guilds/:guildid/insights/generate-report", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to generate report: " + e.getMessage(), null, "/analytics/guilds/:guildid/insights/generate-report", req);
        }
    }

    private Object handleGetCompatibility(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/compatibility", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/compatibility", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/compatibility", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/compatibility", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid/compatibility", req);
            }


            // Calculate compatibility matrix
            MemberCompatibilityService compatibilityService = new MemberCompatibilityService();
            Map<String, Map<String, Double>> matrix = compatibilityService.calculateCompatibilityMatrix(guildId);
            
            return ApiResponse.success(matrix, "/analytics/guilds/:guildid/compatibility", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to calculate compatibility: " + e.getMessage(), null, "/analytics/guilds/:guildid/compatibility", req);
        }
    }

    private Object handleGetUserCompatibility(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            String targetUserId = req.params(":userid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            ParamValidationResult targetCheck = ParamValidator.requireSnowflake(targetUserId, "Target User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/compatibility/:userid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/compatibility/:userid", req);
            }
            if (!targetCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", targetCheck.getError(), "userid", "/analytics/guilds/:guildid/compatibility/:userid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/compatibility/:userid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/compatibility/:userid", req);
            }
            
            // Check view permission
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid/compatibility/:userid", req);
            }

            // Get top compatible members for the target user
            MemberCompatibilityService compatibilityService = new MemberCompatibilityService();
            List<Map<String, Object>> compatible = compatibilityService.getTopCompatibleMembers(guildId, targetUserId, 20);
            
            Map<String, Object> result = new HashMap<>();
            result.put("userId", targetUserId);
            result.put("compatibleMembers", compatible);
            
            return ApiResponse.success(result, "/analytics/guilds/:guildid/compatibility/:userid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to get user compatibility: " + e.getMessage(), null, "/analytics/guilds/:guildid/compatibility/:userid", req);
        }
    }

    private Object handleExportUsersCsv(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");

            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/guilds/:guildid/export/users", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/guilds/:guildid/export/users", req);
            }

            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/export/users", req);
            }

            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/guilds/:guildid/export/users", req);
            }

            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view analytics", "user", "/analytics/guilds/:guildid/export/users", req);
            }


            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/guilds/:guildid/export/users", req);
            }

            StringBuilder sb = new StringBuilder();
            sb.append("userId,engagementScore,avgMessagesPerDay,avgVoiceMinutesPerDay,consistencyPercent,lastUpdated\n");
            for (String key : guildManager.getUserAnalyticsKeys()) {
                String userId = key.split(":")[0];
                UserAnalytics ua = guildManager.getUserAnalytics(userId);
                if (ua == null) {
                    continue;
                }
                sb.append(analyticsCsvCell(userId)).append(',');
                sb.append(ua.getEngagementScore()).append(',');
                sb.append(ua.getAvgMessagesPerDay()).append(',');
                sb.append(ua.getAvgVoiceMinutesPerDay()).append(',');
                sb.append(ua.getConsistencyPercent()).append(',');
                sb.append(analyticsCsvCell(ua.getLastUpdatedIso()));
                sb.append('\n');
            }

            res.type("text/csv; charset=UTF-8");
            res.header("Content-Disposition", "attachment; filename=\"analytics-users-" + guildId + ".csv\"");
            return sb.toString();
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to export analytics: " + e.getMessage(), null, "/analytics/guilds/:guildid/export/users", req);
        }
    }

    private static String analyticsCsvCell(String value) {
        if (value == null) {
            return "\"\"";
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private Object handleGetCustomDashboard(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/custom-dashboard/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/custom-dashboard/:guildid", req);
            }
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/custom-dashboard/:guildid", req);
            }
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/custom-dashboard/:guildid", req);
            }
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions", "user", "/analytics/custom-dashboard/:guildid", req);
            }
            AnalyticsConfig cfg = configService.get(guildId);
            String layout = cfg.getCustomDashboardLayoutJson();
            return ApiResponse.success(Map.of("layoutJson", layout != null ? layout : ""), "/analytics/custom-dashboard/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to load custom dashboard", null, "/analytics/custom-dashboard/:guildid", req);
        }
    }

    private Object handlePutCustomDashboard(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/custom-dashboard/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/custom-dashboard/:guildid", req);
            }
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/custom-dashboard/:guildid", req);
            }
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/custom-dashboard/:guildid", req);
            }
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions", "user", "/analytics/custom-dashboard/:guildid", req);
            }
            JsonObject body = req.body() != null && !req.body().isEmpty()
                ? JsonParser.parseString(req.body()).getAsJsonObject()
                : new JsonObject();
            String layout = body.has("layoutJson") && !body.get("layoutJson").isJsonNull() ? body.get("layoutJson").getAsString() : "";
            if (layout.length() > 262144) {
                return ApiResponse.error("VALIDATION_ERROR", "layoutJson exceeds maximum size (256KB)", "layoutJson", "/analytics/custom-dashboard/:guildid", req);
            }
            AnalyticsConfig cfg = configService.get(guildId);
            cfg.setCustomDashboardLayoutJson(layout.isEmpty() ? null : layout);
            setUpdatedAt(cfg, Instant.now().toString());
            cfg.updateSelf();
            configService.updateCache(guildId, cfg);
            return ApiResponse.success(Map.of("ok", true), "/analytics/custom-dashboard/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to save custom dashboard", null, "/analytics/custom-dashboard/:guildid", req);
        }
    }

    private Object handleGetScheduledReportConfig(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/scheduled-report/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/scheduled-report/:guildid", req);
            }
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/scheduled-report/:guildid", req);
            }
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/scheduled-report/:guildid", req);
            }
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions", "user", "/analytics/scheduled-report/:guildid", req);
            }
            AnalyticsConfig cfg = configService.get(guildId);
            Map<String, Object> payload = new LinkedHashMap<>();
            return ApiResponse.success(payload, "/analytics/scheduled-report/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to load scheduled report config", null, "/analytics/scheduled-report/:guildid", req);
        }
    }

    private Object handlePutScheduledReportConfig(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/analytics/scheduled-report/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/analytics/scheduled-report/:guildid", req);
            }
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/analytics/scheduled-report/:guildid", req);
            }
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/analytics/scheduled-report/:guildid", req);
            }
            if (!canViewAnalytics(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions", "user", "/analytics/scheduled-report/:guildid", req);
            }
            JsonObject body = req.body() != null && !req.body().isEmpty()
                ? JsonParser.parseString(req.body()).getAsJsonObject()
                : new JsonObject();
            AnalyticsConfig cfg = configService.get(guildId);
            if (body.has("enabled") && !body.get("enabled").isJsonNull()) {
                cfg.setScheduledAnalyticsReportEnabled(body.get("enabled").getAsBoolean());
            }
            if (body.has("channelId") && !body.get("channelId").isJsonNull()) {
                String ch = body.get("channelId").getAsString().trim();
                cfg.setScheduledAnalyticsReportChannelId(ch.isEmpty() ? null : ch);
            }
            if (body.has("intervalDays") && !body.get("intervalDays").isJsonNull()) {
                cfg.setScheduledAnalyticsReportIntervalDays(body.get("intervalDays").getAsInt());
            }
            setUpdatedAt(cfg, Instant.now().toString());
            cfg.updateSelf();
            configService.updateCache(guildId, cfg);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("enabled", cfg.isScheduledAnalyticsReportEnabled());
            payload.put("channelId", cfg.getScheduledAnalyticsReportChannelId());
            payload.put("intervalDays", cfg.getScheduledAnalyticsReportIntervalDays());
            payload.put("lastPostedAt", cfg.getLastScheduledAnalyticsReportAt());
            return ApiResponse.success(payload, "/analytics/scheduled-report/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to save scheduled report config", null, "/analytics/scheduled-report/:guildid", req);
        }
    }

    private String path(String endpoint) {
        return URL_SLUG + endpoint;
    }

    private static class MemberScore {
        final Member member;
        final int score;

        MemberScore(Member member, int score) {
            this.member = member;
            this.score = score;
        }
    }
}
