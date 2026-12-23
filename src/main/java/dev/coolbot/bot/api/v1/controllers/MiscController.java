package dev.coolbot.bot.api.v1.controllers;

import com.google.gson.Gson;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.VersionUtils;
import dev.coolbot.bot.BotVar;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.dataobject.FeatureMetadata;
import dev.coolbot.bot.api.v1.middleware.BotProtectionMiddleware;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.managers.MetricsManager;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.CommandExportData;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import spark.Request;
import spark.Response;
import spark.Spark;

// Import for extended OS bean (may not be available on all JVMs)
import java.lang.management.ManagementFactory;

import java.util.*;

public class MiscController {
    private static final String URL_SLUG = "/api/v1";
    private static final Gson gson = GsonUtils.getGson();
    
    // Cache feature metadata JSON string since it never changes at runtime
    private static final String FEATURE_METADATA_CACHE;
    
    static {
        // Build feature metadata once at class initialization
        Map<String, FeatureMetadata> data = new HashMap<>();
        for (GuildFeatureType value : GuildFeatureType.values()) {
            data.put(value.toString(), new FeatureMetadata(value));
        }
        FEATURE_METADATA_CACHE = gson.toJson(data);
    }

    public MiscController() {
        Spark.get(path("/commands"), this::handleGetCommands);
        Spark.get(path("/convert_id"), this::handleConvertId);
        Spark.get(path("/test"), (req, res) -> getStatusJson());
        Spark.get(path(""), (req, res) -> getStatusJson());
        Spark.get(path("/exhang_open_time"), this::getHangarTime);
        Spark.get(path("/feature_metadata"), this::handleGetFeatureMetadata);
        Spark.post(path("/batch"), this::handleBatch);
        Spark.get(path("/health"), this::handleHealth);
        Spark.get(path("/metrics"), this::handleMetrics);
        Spark.get(path("/metrics/:name"), this::handleMetricsByName);
        Spark.get(path("/system/info"), this::handleSystemInfo);
        Spark.delete(path("/metrics/cleanup"), this::handleMetricsCleanup);
        Spark.post(path("/metrics/cache/clear"), this::handleMetricsCacheClear);
        
        // Bot protection endpoints (owner-only would be ideal but keeping simple for now)
        Spark.get(path("/bot-protection/stats"), this::handleBotProtectionStats);
    }

    private Object handleGetFeatureMetadata(Request req, Response res){
        // Return pre-computed cached response
        return FEATURE_METADATA_CACHE;
    }

    private Object handleGetCommands(Request req, Response res) {
        try {
            Map<String, CommandExportData.CategoryExportData> map = new HashMap<>();
            Bot.globalInteractionsManager.slashCommandHandler.getCommands().stream().filter(CommandBase::isShowInHelp).forEach(command -> {
                map.computeIfAbsent(command.category(), k -> new CommandExportData.CategoryExportData(command.category()));
                map.put(command.category(), map.get(command.category()).addCommand(new CommandExportData(command)));
            });
            return gson.toJson(map.values());
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
        return 500;
    }

    private Object handleConvertId(Request req, Response res) {
        try {
            String dashId = JwtUtils.extractUserId(req);
            if (dashId == null || dashId.trim().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "User parameter is required", "user", "/convert_id", req);
            }

            String discordId = ParamValidator.convertUserID(dashId);
            if (discordId == null || discordId.equals("invalid")) {
                return ApiResponse.error("NOT_FOUND", "Could not find Discord ID for user", "user", "/convert_id", req);
            }

            return ApiResponse.success(discordId, "/convert_id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to convert user ID", null, "/convert_id", req);
        }
    }
    private Object getHangarTime(Request req, Response res) {
        Map<String, Object> map = Map.of("SC_HANGAR_OPEN_TIME", Bot.config.getVar(BotVar.VarType.SC_HANGAR_OPEN_TIME).getValue(),
                "SC_HANGAR_AVAILABLE", Bot.config.getVar(BotVar.VarType.SC_HANGAR_AVAILABLE).getValue());
        return gson.toJson(map);
    }

    // --- Utility Methods (copied from API_V1 for now) ---
    private String path(String path) {
        return URL_SLUG + path;
    }
    private String getStatusJson() {
        return String.format("{ \"state\" : \"ONLINE\", \"info\" : \"bot_v=%s time=%s api_v=%s\" }", dev.coolbot.bot.utils.VersionUtils.getDisplayVersion(), new Date().getTime(), "1");
    }
    /**
     * Handle batch API requests to reduce round trips
     * Expected request body format:
     * {
     *   "requests": [
     *     {"method": "GET", "endpoint": "/guilds/guild", "params": {"guild": "123", "user": "456"}},
     *     {"method": "GET", "endpoint": "/users/config", "params": {"user": "456"}}
     *   ]
     * }
     */
    private Object handleBatch(Request req, Response res) {
        try {
            Map<String, Object> batchRequest = gson.fromJson(req.body(), Map.class);
            List<Map<String, Object>> requests = (List<Map<String, Object>>) batchRequest.get("requests");

            if (requests == null || requests.isEmpty() || requests.size() > 10) {
                return ApiResponse.error("VALIDATION_ERROR",
                    "Batch requests must contain 1-10 requests",
                    "requests", "/batch");
            }

            String actor = req.attribute("_discordUserId");
            String dashboardId = req.attribute("_userId");
            for (var item : requests) {
                var params = item.get("params") instanceof Map<?, ?> map ? map : Map.of();
                Object claimed = params.get("user");
                if (actor == null || (claimed != null && !actor.equals(claimed) && !claimed.equals(dashboardId))
                        || ("/guilds/guild".equals(item.get("endpoint"))
                            && !dev.coolbot.bot.api.AnalyticsAccess.allowed(req, (String) params.get("guild"), actor))) {
                    res.status(403);
                    return ApiResponse.error("FORBIDDEN", "Invalid batch identity or guild", null, "/batch");
                }
            }
            List<Map<String, Object>> responses = new ArrayList<>();

            for (Map<String, Object> request : requests) {
                String method = (String) request.get("method");
                String endpoint = (String) request.get("endpoint");
                Map<String, Object> params = (Map<String, Object>) request.get("params");

                try {
                    // For now, only support GET requests to avoid complexity
                    if (!"GET".equalsIgnoreCase(method)) {
                        responses.add(Map.of(
                            "endpoint", endpoint,
                            "success", false,
                            "error", "Only GET requests are supported in batch mode"
                        ));
                        continue;
                    }

                    // Simple endpoint routing for common cases
                    Object result = handleBatchEndpoint(endpoint, params, req);
                    responses.add(Map.of(
                        "endpoint", endpoint,
                        "success", true,
                        "data", result
                    ));

                } catch (Exception e) {
                    Log.logStackTrace(e);
                    responses.add(Map.of(
                        "endpoint", endpoint,
                        "success", false,
                        "error", e.getMessage()
                    ));
                }
            }

            return ApiResponse.success(responses, "/batch");
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to process batch request", null, "/batch");
        }
    }

    /**
     * Handle individual batch endpoint requests
     */
    private Object handleBatchEndpoint(String endpoint, Map<String, Object> params, Request originalReq) throws Exception {
        switch (endpoint) {
            case "/guilds/guild":
                return handleGetGuildBatch(params, originalReq);
            case "/users/config":
                return handleGetUserConfigBatch(params, originalReq);
            case "/users/istrackr":
                return handleIsTrackrBatch(params, originalReq);
            default:
                throw new IllegalArgumentException("Unsupported batch endpoint: " + endpoint);
        }
    }

    private Object handleGetGuildBatch(Map<String, Object> params, Request originalReq) throws Exception {
        String guildId = (String) params.get("guild");
        String userId = originalReq.attribute("_discordUserId");

        if (guildId == null || userId == null) {
            throw new IllegalArgumentException("guild and user parameters required");
        }

        // Reuse existing logic from GuildController
        // This is a simplified version - in production you'd want to refactor to share code
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            throw new IllegalArgumentException(guildCheck.getError());
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            throw new IllegalArgumentException("Unable to find guild (" + guildId + ")");
        }

        String normalizedUserId = ParamValidator.convertUserID(userId);
        Member member = guild.getMemberById(normalizedUserId);
        if (member == null) {
            throw new IllegalArgumentException("User is not a member of this guild");
        }

        return new dev.coolbot.bot.api.v1.dataobject.APIRichGuild(guild, member);
    }

    private Object handleGetUserConfigBatch(Map<String, Object> params, Request originalReq) throws Exception {
        String userId = originalReq.attribute("_discordUserId");

        if (userId == null) {
            throw new IllegalArgumentException("user parameter required");
        }

        // Reuse existing logic
        String id = ParamValidator.convertUserID(userId);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(id, "User ID");
        if (!userCheck.isOk()) {
            throw new IllegalArgumentException(userCheck.getError());
        }

        dev.coolbot.bot.db.objects.UserConfig userConfig = dev.coolbot.bot.db.dbutils.UsersUtils.findUserByID(id);
        if (userConfig == null) {
            throw new IllegalArgumentException("User not found");
        }

        Map<String, Object> view = new HashMap<>();
        view.put("snowflakeID", id);
        view.put("alerts", userConfig.isAlerts());
        view.put("protect", userConfig.isProtect());
        view.put("timezone", userConfig.getTimezone());
        view.put("todos", userConfig.getTodos());
        return view;
    }

    private Object handleIsTrackrBatch(Map<String, Object> params, Request originalReq) throws Exception {
        String userId = originalReq.attribute("_discordUserId");

        if (userId == null) {
            throw new IllegalArgumentException("user parameter required");
        }

        String id = ParamValidator.convertUserID(userId);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(id, "User ID");
        if (!userCheck.isOk()) {
            throw new IllegalArgumentException(userCheck.getError());
        }

        dev.coolbot.bot.db.objects.UserConfig userConfig = dev.coolbot.bot.db.dbutils.UsersUtils.findUserByID(id);
        if (userConfig == null) {
            throw new IllegalArgumentException("User not found");
        }

        return userConfig.getTrackrToken() != null;
    }

    /**
     * Health check endpoint providing system status and metrics
     */
    private Object handleHealth(Request req, Response res) {
        Map<String, Object> health = new HashMap<>();

        // Basic system info
        health.put("status", "healthy");
        health.put("timestamp", System.currentTimeMillis());
        VersionUtils.putVersionFields(health);

        // Database connectivity check
        boolean dbHealthy = checkDatabaseHealth();
        health.put("database", Map.of(
            "status", dbHealthy ? "healthy" : "unhealthy",
            "connectionPool", getDatabaseConnectionInfo()
        ));

        // JDA/Discord connectivity - with null safety
        String discordStatus = "unknown";
        boolean discordHealthy = false;
        int guildCount = 0;
        long ping = -1;

        try {
            if (Bot.jda != null) {
                discordStatus = Bot.jda.getStatus().toString();
                discordHealthy = Bot.jda.getStatus() == net.dv8tion.jda.api.JDA.Status.CONNECTED;
                if (discordHealthy) {
                    guildCount = Bot.jda.getGuilds().size();
                    ping = Bot.jda.getGatewayPing();
                }
            } else {
                discordStatus = "not_initialized";
            }
        } catch (Exception e) {
            discordStatus = "error: " + e.getMessage();
        }

        // Get Discord API latency statistics
        Map<String, Object> discordHealth = new HashMap<>();
        discordHealth.put("status", discordHealthy ? "healthy" : "degraded");
        discordHealth.put("guilds", guildCount);
        discordHealth.put("ping", ping);
        discordHealth.put("jda_status", discordStatus);
        
        try {
            Map<String, Object> latencyStats = dev.coolbot.bot.utils.DiscordApiLatencyMonitor.getLatencyStats();
            discordHealth.put("api_latency", latencyStats);
        } catch (Exception e) {
            // Ignore latency stats errors
        }
        
        health.put("discord", discordHealth);
        health.put("database", dev.coolbot.bot.utils.DbHealth.isHealthy() ? "healthy" : "unavailable");

        // Application metrics - with null safety
        long uptime = 0;
        try {
            uptime = (Bot.startTime > 0) ? System.currentTimeMillis() - Bot.startTime : 0;
        } catch (Exception e) {
            // startTime might not be initialized yet
        }

        health.put("application", Map.of(
            "uptime_ms", uptime,
            "active_threads", Thread.activeCount(),
            "available_processors", Runtime.getRuntime().availableProcessors(),
            "bot_initialized", Bot.startTime > 0
        ));

        // Memory usage
        Runtime runtime = Runtime.getRuntime();
        long totalMemory = runtime.totalMemory();
        long freeMemory = runtime.freeMemory();
        long maxMemory = runtime.maxMemory();
        long usedMemory = totalMemory - freeMemory;

        // Calculate percentages correctly
        double heapUsagePercent = (usedMemory * 100.0) / totalMemory;
        double maxUsagePercent = maxMemory > 0 ? (usedMemory * 100.0) / maxMemory : 0;

        health.put("memory", Map.of(
            "used_mb", usedMemory / 1024 / 1024,
            "free_mb", freeMemory / 1024 / 1024,
            "heap_allocated_mb", totalMemory / 1024 / 1024,
            "heap_max_mb", maxMemory / 1024 / 1024,
            "heap_usage_percent", Math.round(heapUsagePercent * 100.0) / 100.0,
            "max_heap_usage_percent", Math.round(maxUsagePercent * 100.0) / 100.0
        ));

        // Recent metrics summary (last 5 minutes) - with safety checks
        try {
            Map<String, Object> recentMetrics = getRecentMetricsSummary();
            if (recentMetrics != null && !recentMetrics.isEmpty()) {
                health.put("metrics", recentMetrics);
            } else {
                health.put("metrics", Map.of(
                    "status", "not_initialized",
                    "message", "Metrics system not yet initialized"
                ));
            }
        } catch (Exception e) {
            health.put("metrics", Map.of(
                "status", "error",
                "error", "Failed to load metrics: " + e.getMessage()
            ));
        }

        return ApiResponse.success(health, "/health");
    }

    /**
     * Public status endpoint - returns bot status information
     */
    private Object handleStatus(Request req, Response res) {
        Map<String, Object> status = new HashMap<>();
        status.put("timestamp", System.currentTimeMillis());
        VersionUtils.putVersionFields(status);
        
        // Discord connectivity
        long gatewayPing = -1;
        Long restPing = null;
        int guildCount = 0;
        int totalUsers = 0;
        String discordStatus = "unknown";
        boolean discordConnected = false;
        
        try {
            if (Bot.jda != null) {
                discordStatus = Bot.jda.getStatus().toString();
                discordConnected = Bot.jda.getStatus() == net.dv8tion.jda.api.JDA.Status.CONNECTED;
                if (discordConnected) {
                    gatewayPing = Bot.jda.getGatewayPing();
                    guildCount = Bot.jda.getGuilds().size();
                    
                    // Calculate total unique users across all guilds
                    Set<String> uniqueUsers = new HashSet<>();
                    for (dev.coolbot.bot.managers.GuildManager manager : Bot.guildManagers.values()) {
                        for (net.dv8tion.jda.api.entities.Member member : manager.getMembers()) {
                            uniqueUsers.add(member.getId());
                        }
                    }
                    totalUsers = uniqueUsers.size();
                    
                    // Get REST API ping
                    try {
                        double avgRestPing = dev.coolbot.bot.utils.DiscordApiLatencyMonitor.getAverageLatency();
                        if (avgRestPing > 0) {
                            restPing = (long) avgRestPing;
                        }
                    } catch (Exception e) {
                        // REST ping not available
                    }
                }
            }
        } catch (Exception e) {
            discordStatus = "error: " + e.getMessage();
        }
        
        Map<String, Object> discord = new HashMap<>();
        discord.put("connected", discordConnected);
        discord.put("status", discordStatus);
        discord.put("guilds", guildCount);
        discord.put("users", totalUsers);
        discord.put("ping", Map.of(
            "gateway", gatewayPing,
            "websocket", gatewayPing,  // WebSocket ping is same as gateway ping
            "rest", restPing != null ? restPing : -1
        ));
        status.put("discord", discord);
        
        // Memory usage
        Runtime runtime = Runtime.getRuntime();
        long totalMemory = runtime.totalMemory();
        long freeMemory = runtime.freeMemory();
        long maxMemory = runtime.maxMemory();
        long usedMemory = totalMemory - freeMemory;
        
        Map<String, Object> memory = new HashMap<>();
        memory.put("used", usedMemory);
        memory.put("total", totalMemory);
        memory.put("max", maxMemory);
        memory.put("usedPercent", totalMemory > 0 ? (usedMemory * 100.0 / totalMemory) : 0);
        memory.put("maxPercent", maxMemory > 0 ? (usedMemory * 100.0 / maxMemory) : 0);
        status.put("memory", memory);
        
        // Overall status
        String overallStatus = "offline";
        if (discordConnected) {
            overallStatus = "online";
        } else if (Bot.jda != null) {
            overallStatus = "connecting";
        }
        status.put("status", overallStatus);
        
        return ApiResponse.success(status, "/status");
    }

    /**
     * Get a summary of metrics for health check (all-time data)
     */
    private Map<String, Object> getRecentMetricsSummary() {
        Map<String, Object> summary = new HashMap<>();
        // Using all-time metrics data for error rate calculation

        try {
            // Get recent command metrics
            Map<String, Object> commandMetrics = MetricsManager.getMetricsByName("command");
            if (commandMetrics != null && commandMetrics.containsKey("counters")) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> counters = (List<Map<String, Object>>) commandMetrics.get("counters");
                if (counters != null) {
                    long commandsExecuted = counters.stream()
                        .filter(c -> c != null && "command.attempts".equals(c.get("name")))
                        .mapToLong(c -> {
                            Object value = c.getOrDefault("value", 0L);
                            return value instanceof Number ? ((Number) value).longValue() : 0L;
                        })
                        .sum();
                    summary.put("commands_executed_recent", commandsExecuted);
                }
            }

            // Get API metrics (all-time data)
            Map<String, Object> apiMetrics = MetricsManager.getMetricsByName("api");
            if (apiMetrics != null && apiMetrics.containsKey("counters")) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> counters = (List<Map<String, Object>>) apiMetrics.get("counters");
                Log.info("Found " + (counters != null ? counters.size() : "null") + " API counters");
                if (counters != null) {
                    long apiRequests = counters.stream()
                        .filter(c -> c != null && "api.requests".equals(c.get("name")))
                        .mapToLong(c -> {
                            Object value = c.getOrDefault("value", 0L);
                            return value instanceof Number ? ((Number) value).longValue() : 0L;
                        })
                        .sum();
                    summary.put("api_requests_recent", apiRequests);
                    
                    // Calculate error rate from API responses (all-time data)
                    long totalResponses = 0;
                    long errorResponses = 0;
                    
                    Log.info("Processing " + counters.size() + " counters for error rate calculation");
                    for (Map<String, Object> counter : counters) {
                        if (counter != null) {
                            String counterName = (String) counter.get("name");
                            Log.info("Counter: " + counterName + " = " + counter.get("value"));
                            
                            if ("api.responses".equals(counterName)) {
                                @SuppressWarnings("unchecked")
                                Map<String, Object> tags = (Map<String, Object>) counter.get("tags");
                                if (tags != null && tags.containsKey("status_code")) {
                                    String statusCode = (String) tags.get("status_code");
                                    long count = counter.getOrDefault("value", 0L) instanceof Number ? 
                                        ((Number) counter.getOrDefault("value", 0L)).longValue() : 0L;
                                    
                                    Log.info("  -> Status: " + statusCode + ", Count: " + count);
                                    totalResponses += count;
                                    
                                    // Consider 4xx and 5xx status codes as errors, plus our custom 999 code
                                    if ("999".equals(statusCode) || 
                                        (statusCode.startsWith("4") || statusCode.startsWith("5"))) {
                                        errorResponses += count;
                                        Log.info("  -> ERROR DETECTED! Total errors now: " + errorResponses);
                                    }
                                }
                            }
                        }
                    }
                    
                    summary.put("api_responses_recent", totalResponses);
                    summary.put("api_errors_recent", errorResponses);
                    
                    if (totalResponses > 0) {
                        double errorRate = (errorResponses * 100.0) / totalResponses;
                        double roundedRate = Math.round(errorRate * 100.0) / 100.0;
                        summary.put("api_error_rate_percent", roundedRate);
                        Log.info("API Error Rate (all-time): " + errorResponses + "/" + totalResponses + " = " + roundedRate + "%");
                    } else {
                        summary.put("api_error_rate_percent", 0.0);
                    }
                }
            }

            summary.put("metrics_collection_status", "active");

        } catch (Exception e) {
            Log.error("Exception in getRecentMetricsSummary: " + e.getMessage(), e);
            summary.put("metrics_collection_status", "error");
            summary.put("error", "Metrics system not fully initialized: " + e.getMessage());
        }

        return summary;
    }

    /**
     * Check database health by performing a simple query
     */
    private boolean checkDatabaseHealth() {
        try {
            if (Bot.mongoClient == null || Bot.database == null) {
                return false; // Database not initialized yet
            }
            // Simple ping to check connectivity
            Bot.database.runCommand(new org.bson.Document("ping", 1));
            return true;
        } catch (Exception e) {
            Log.error("Database health check failed: " + e.getMessage());
            return false;
        }
    }

    /**
     * Get database connection pool information
     */
    private Map<String, Object> getDatabaseConnectionInfo() {
        Map<String, Object> info = new HashMap<>();
        try {
            if (Bot.mongoClient != null) {
                // In a real implementation, you'd get actual pool stats
                // For now, we'll return basic info
                info.put("configured", true);
                info.put("poolSize", "5-20"); // From our configuration
            } else {
                info.put("configured", false);
            }
        } catch (Exception e) {
            info.put("error", e.getMessage());
        }
        return info;
    }

    /**
     * Get all metrics data
     */
    private Object handleMetrics(Request req, Response res) {
        try {
            String format = req.queryParamOrDefault("format", "json");
            boolean includeTimestamps = Boolean.parseBoolean(req.queryParamOrDefault("timestamps", "true"));
            String type = req.queryParamOrDefault("type", "all"); // all, counters, timers, gauges

            Map<String, Object> metrics = MetricsManager.getAllMetrics();

            // Calculate API error rates per endpoint
            try {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> counters = (List<Map<String, Object>>) metrics.get("counters");
                if (counters != null) {
                    // Map to store endpoint statistics: endpoint -> {total, errors}
                    Map<String, Map<String, Long>> endpointStats = new HashMap<>();
                    
                    for (Map<String, Object> counter : counters) {
                        if (counter != null && "api.responses".equals(counter.get("name"))) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> tags = (Map<String, Object>) counter.get("tags");
                            if (tags != null && tags.containsKey("status_code") && tags.containsKey("endpoint")) {
                                String statusCode = (String) tags.get("status_code");
                                String endpoint = (String) tags.get("endpoint");
                                long count = counter.getOrDefault("value", 0L) instanceof Number ? 
                                    ((Number) counter.getOrDefault("value", 0L)).longValue() : 0L;
                                
                                // Initialize endpoint stats if not exists
                                endpointStats.computeIfAbsent(endpoint, k -> {
                                    Map<String, Long> stats = new HashMap<>();
                                    stats.put("total", 0L);
                                    stats.put("errors", 0L);
                                    return stats;
                                });
                                
                                // Add to total responses
                                endpointStats.get(endpoint).put("total", 
                                    endpointStats.get(endpoint).get("total") + count);
                                
                                // Add to errors if it's an error status code
                                if ("999".equals(statusCode) || 
                                    (statusCode.startsWith("4") || statusCode.startsWith("5"))) {
                                    endpointStats.get(endpoint).put("errors", 
                                        endpointStats.get(endpoint).get("errors") + count);
                                }
                            }
                        }
                    }
                    
                    // Calculate error rates per endpoint
                    Map<String, Object> perEndpointStats = new HashMap<>();
                    long totalResponses = 0;
                    long totalErrors = 0;
                    
                    for (Map.Entry<String, Map<String, Long>> entry : endpointStats.entrySet()) {
                        String endpoint = entry.getKey();
                        Map<String, Long> stats = entry.getValue();
                        long endpointTotal = stats.get("total");
                        long endpointErrors = stats.get("errors");
                        
                        totalResponses += endpointTotal;
                        totalErrors += endpointErrors;
                        
                        Map<String, Object> endpointData = new HashMap<>();
                        endpointData.put("total_responses", endpointTotal);
                        endpointData.put("error_responses", endpointErrors);
                        
                        if (endpointTotal > 0) {
                            double errorRate = (endpointErrors * 100.0) / endpointTotal;
                            double roundedRate = Math.round(errorRate * 100.0) / 100.0;
                            endpointData.put("error_rate_percent", roundedRate);
                        } else {
                            endpointData.put("error_rate_percent", 0.0);
                        }
                        
                        perEndpointStats.put(endpoint, endpointData);
                    }
                    
                    // Add overall stats
                    Map<String, Object> overallStats = new HashMap<>();
                    overallStats.put("total_responses", totalResponses);
                    overallStats.put("error_responses", totalErrors);
                    if (totalResponses > 0) {
                        double errorRate = (totalErrors * 100.0) / totalResponses;
                        double roundedRate = Math.round(errorRate * 100.0) / 100.0;
                        overallStats.put("error_rate_percent", roundedRate);
                    } else {
                        overallStats.put("error_rate_percent", 0.0);
                    }
                    
                    Map<String, Object> apiStats = new HashMap<>();
                    apiStats.put("overall", overallStats);
                    apiStats.put("per_endpoint", perEndpointStats);
                    metrics.put("api_error_stats", apiStats);
                }
            } catch (Exception e) {
                Log.error("Failed to calculate API error rate: " + e.getMessage());
            }

            if (!includeTimestamps) {
                metrics.remove("timestamp");
            }

            // Filter by type if specified
            if (!"all".equals(type)) {
                metrics.keySet().removeIf(key -> !key.equals(type) && !key.equals("timestamp") && !key.equals("cache_stats") && !key.equals("api_error_stats"));
            }

            if ("json".equals(format)) {
                return ApiResponse.success(metrics, "/metrics");
            } else {
                return ApiResponse.error("UNSUPPORTED_FORMAT", "Only JSON format is supported", "format", "/metrics");
            }

        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve metrics", null, "/metrics");
        }
    }

    /**
     * Get metrics by name
     */
    private Object handleMetricsByName(Request req, Response res) {
        try {
            String metricName = req.params(":name");
            if (metricName == null || metricName.trim().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Metric name is required", "name", "/metrics/:name");
            }

            Map<String, Object> metrics = MetricsManager.getMetricsByName(metricName);

            if (metrics.isEmpty() || metrics.containsKey("error")) {
                return ApiResponse.error("NOT_FOUND", "No metrics found for name: " + metricName, "name", "/metrics/:name");
            }

            return ApiResponse.success(metrics, "/metrics/" + metricName);

        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve metrics for name: " + req.params(":name"), null, "/metrics/:name");
        }
    }

    /**
     * Clean up old metrics data
     */
    private Object handleMetricsCleanup(Request req, Response res) {
        try {
            // Default to 30 days if not specified
            long maxAgeHours = Long.parseLong(req.queryParamOrDefault("max_age_hours", "720")); // 30 days
            long maxAgeMs = maxAgeHours * 60 * 60 * 1000;

            MetricsManager.cleanupOldMetrics(maxAgeMs);

            Map<String, Object> result = new HashMap<>();
            result.put("message", "Metrics cleanup completed");
            result.put("max_age_hours", maxAgeHours);
            result.put("cutoff_timestamp", System.currentTimeMillis() - maxAgeMs);

            return ApiResponse.success(result, "/metrics/cleanup");

        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to cleanup metrics", null, "/metrics/cleanup");
        }
    }

    /**
     * Clear metrics cache
     */
    private Object handleMetricsCacheClear(Request req, Response res) {
        try {
            MetricsManager.clearCache();

            Map<String, Object> result = new HashMap<>();
            result.put("message", "Metrics cache cleared successfully");

            return ApiResponse.success(result, "/metrics/cache/clear");

        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to clear metrics cache", null, "/metrics/cache/clear");
        }
    }







    /**
     * Get detailed system information including accurate memory metrics
     */
    private Object handleSystemInfo(Request req, Response res) {
        try {
            Runtime runtime = Runtime.getRuntime();
            Map<String, Object> systemInfo = new HashMap<>();

            // JVM Memory Information
            long totalMemory = runtime.totalMemory();
            long freeMemory = runtime.freeMemory();
            long maxMemory = runtime.maxMemory();
            long usedMemory = totalMemory - freeMemory;

            systemInfo.put("jvm", Map.of(
                "java_version", System.getProperty("java.version"),
                "java_vendor", System.getProperty("java.vendor"),
                "jvm_name", System.getProperty("java.vm.name"),
                "jvm_version", System.getProperty("java.vm.version"),
                "os_name", System.getProperty("os.name"),
                "os_version", System.getProperty("os.version"),
                "os_arch", System.getProperty("os.arch"),
                "available_processors", runtime.availableProcessors(),
                "active_threads", Thread.activeCount()
            ));

            // Memory Information (detailed and accurate)
            systemInfo.put("memory", Map.of(
                "heap_used_bytes", usedMemory,
                "heap_used_mb", usedMemory / 1024.0 / 1024.0,
                "heap_free_bytes", freeMemory,
                "heap_free_mb", freeMemory / 1024.0 / 1024.0,
                "heap_allocated_bytes", totalMemory,
                "heap_allocated_mb", totalMemory / 1024.0 / 1024.0,
                "heap_max_bytes", maxMemory,
                "heap_max_mb", maxMemory / 1024.0 / 1024.0,
                "heap_usage_percent", Math.round((usedMemory * 100.0) / totalMemory * 100.0) / 100.0,
                "max_heap_usage_percent", maxMemory > 0 ?
                    Math.round((usedMemory * 100.0) / maxMemory * 100.0) / 100.0 : 0.0
            ));

            // Application Information
            systemInfo.put("application", Map.of(
                "name", Bot.config != null ? Bot.config.getBotDisplayName() : "CoolBot",
                "version", VersionUtils.getPrefixedVersion(),
                "versionDisplay", VersionUtils.getDisplayVersion(),
                "uptime_ms", System.currentTimeMillis() - Bot.startTime,
                "uptime_hours", (System.currentTimeMillis() - Bot.startTime) / 1000.0 / 60.0 / 60.0,
                "connected_guilds", Bot.jda != null ? Bot.jda.getGuilds().size() : 0,
                "discord_ping", Bot.jda != null ? Bot.jda.getGatewayPing() : -1,
                "discord_status", Bot.jda != null ? Bot.jda.getStatus().toString() : "unknown"
            ));

            // Database Information
            systemInfo.put("database", Map.of(
                "type", "MongoDB",
                "healthy", checkDatabaseHealth(),
                "connection_url", Bot.config.getDatabaseURL(),
                "database_name", Bot.config.getDatabaseName()
            ));

            // System Resources
            java.lang.management.OperatingSystemMXBean osBean =
                java.lang.management.ManagementFactory.getOperatingSystemMXBean();
            systemInfo.put("system", Map.of(
                "system_load_average", osBean.getSystemLoadAverage(),
                "process_cpu_time", java.lang.management.ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime(),
                "total_physical_memory", getTotalPhysicalMemory(),
                "free_physical_memory", getFreePhysicalMemory()
            ));

            // Timestamp
            systemInfo.put("timestamp", System.currentTimeMillis());

            return ApiResponse.success(systemInfo, "/system/info");

        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve system information", null, "/system/info");
        }
    }

    /**
     * Get total physical memory (if available)
     */
    private long getTotalPhysicalMemory() {
        try {
            com.sun.management.OperatingSystemMXBean osBean =
                (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
            return osBean.getTotalPhysicalMemorySize();
        } catch (Exception e) {
            return -1; // Not available on all platforms
        }
    }

    /**
     * Get free physical memory (if available)
     */
    private long getFreePhysicalMemory() {
        try {
            com.sun.management.OperatingSystemMXBean osBean =
                (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
            return osBean.getFreePhysicalMemorySize();
        } catch (Exception e) {
            return -1; // Not available on all platforms
        }
    }

    /**
     * Get bot protection statistics
     */
    private Object handleBotProtectionStats(Request req, Response res) {
        try {
            Map<String, Object> stats = BotProtectionMiddleware.getStats();
            return ApiResponse.success(stats, "/bot-protection/stats");
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve bot protection stats", null, "/bot-protection/stats", req);
        }
    }
} 
