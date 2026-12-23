package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.operator.OwnerAuth;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.db.objects.metrics.CommandEvent;
import dev.coolbot.bot.db.objects.metrics.DatabaseOperationEvent;
import dev.coolbot.bot.db.objects.metrics.DiscordPingEvent;
import dev.coolbot.bot.db.objects.metrics.MetricsEvent;
import dev.coolbot.bot.db.objects.metrics.RequestEvent;
import dev.coolbot.bot.db.objects.metrics.SystemMetricsSnapshot;
import dev.coolbot.bot.db.objects.util.MetricsHistogram;
import dev.coolbot.bot.managers.MetricsManager;
import dev.coolbot.bot.services.MetricsHistoryService;
import dev.coolbot.bot.services.SystemMetricsCollector;
import dev.coolbot.bot.utils.VersionUtils;
import dev.coolbot.bot.utils.Log;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Controller for metrics events API endpoints
 */
public class MetricsController {
    private static final String URL_SLUG = "/api/v2";
    
    public MetricsController() {
        // Public status endpoint (no auth required) - register first to avoid route conflicts
        Spark.get(path("/status"), this::handleGetPublicStatus);
        
        Spark.get(path("/metrics/events"), this::handleGetEvents);
        Spark.get(path("/metrics/requests"), this::handleGetRequests);
        Spark.get(path("/metrics/requests/:requestId"), this::handleGetRequestById);
        Spark.get(path("/metrics/database"), this::handleGetDatabaseEvents);
        Spark.get(path("/metrics/commands"), this::handleGetCommands);
        Spark.get(path("/metrics/aggregates"), this::handleGetAggregates);
        Spark.get(path("/metrics/endpoints"), this::handleGetEndpointStats);
        
        // System metrics endpoints
        Spark.get(path("/metrics/system"), this::handleGetSystemMetrics);
        Spark.get(path("/metrics/system/memory"), this::handleGetMemoryMetrics);
        Spark.get(path("/metrics/system/threads"), this::handleGetThreadMetrics);
        Spark.get(path("/metrics/system/gc"), this::handleGetGCMetrics);
        Spark.get(path("/metrics/system/discord"), this::handleGetDiscordMetrics);
        Spark.post(path("/metrics/system/gc"), this::handleTriggerGC);
        
        // Historical metrics endpoints
        Spark.get(path("/metrics/history/snapshots"), this::handleGetSnapshots);
        Spark.get(path("/metrics/history/snapshots/latest"), this::handleGetLatestSnapshots);
        
        // Discord ping history endpoints
        Spark.get(path("/metrics/discord/ping/history"), this::handleGetPingHistory);
        Spark.get(path("/metrics/discord/ping/stats"), this::handleGetPingStats);
        Spark.get(path("/metrics/discord/ping/incidents"), this::handleGetPingIncidents);
        Spark.get(path("/metrics/discord/ping/histogram"), this::handleGetPingHistogram);
        
        // Histogram endpoints
        Spark.get(path("/metrics/histograms"), this::handleGetHistograms);
        Spark.get(path("/metrics/histograms/:name"), this::handleGetHistogramByName);
    }
    
    private String path(String endpoint) {
        return URL_SLUG + endpoint;
    }
    
    /**
     * Check if request is authorized (bot owner only).
     */
    private boolean isAuthorized(Request req) {
        // Only allow bot owner for metrics access
        return OwnerAuth.isBotOwner(req);
    }
    
    /**
     * Parse query parameters for time range and filters
     */
    private Map<String, Object> parseQueryParams(Request req) {
        Map<String, Object> params = new HashMap<>();
        
        // Parse time range
        String startTimeStr = req.queryParams("startTime");
        String endTimeStr = req.queryParams("endTime");
        if (startTimeStr != null) {
            try {
                params.put("startTime", Long.parseLong(startTimeStr));
            } catch (NumberFormatException e) {
                params.put("startTime", null);
            }
        }
        if (endTimeStr != null) {
            try {
                params.put("endTime", Long.parseLong(endTimeStr));
            } catch (NumberFormatException e) {
                params.put("endTime", null);
            }
        }
        
        // Parse limit
        String limitStr = req.queryParams("limit");
        int limit = 100; // Default limit
        if (limitStr != null) {
            try {
                limit = Integer.parseInt(limitStr);
                if (limit < 1) limit = 1;
                if (limit > 1000) limit = 1000; // Max limit
            } catch (NumberFormatException e) {
                // Use default
            }
        }
        params.put("limit", limit);
        
        return params;
    }
    
    /**
     * GET /api/v2/metrics/events - Query all events with filters
     */
    private Object handleGetEvents(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/events", req);
            }
            
            Map<String, Object> queryParams = parseQueryParams(req);
            Long startTime = (Long) queryParams.get("startTime");
            Long endTime = (Long) queryParams.get("endTime");
            int limit = (Integer) queryParams.get("limit");
            
            String eventType = req.queryParams("eventType");
            String endpoint = req.queryParams("endpoint");
            String collection = req.queryParams("collection");
            String commandName = req.queryParams("commandName");
            String userId = req.queryParams("userId");
            String guildId = req.queryParams("guildId");
            
            // Convert userId if it's a dash ID
            if (userId != null) {
                userId = ParamValidator.convertUserID(userId);
                if ("invalid".equals(userId)) {
                    userId = null;
                }
            }
            
            List<MetricsEvent> events = MetricsManager.getAllEvents(eventType, startTime, endTime, 
                                                                    endpoint, collection, commandName, 
                                                                    userId, guildId, limit);
            
            Map<String, Object> response = new HashMap<>();
            response.put("events", events);
            response.put("count", events.size());
            response.put("limit", limit);
            
            return ApiResponse.success(response, "/metrics/events", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve events", null, "/metrics/events", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/requests - Query request events
     */
    private Object handleGetRequests(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/requests", req);
            }
            
            Map<String, Object> queryParams = parseQueryParams(req);
            Long startTime = (Long) queryParams.get("startTime");
            Long endTime = (Long) queryParams.get("endTime");
            int limit = (Integer) queryParams.get("limit");
            
            String endpoint = req.queryParams("endpoint");
            String userId = req.queryParams("userId");
            
            // Convert userId if it's a dash ID
            if (userId != null) {
                userId = ParamValidator.convertUserID(userId);
                if ("invalid".equals(userId)) {
                    userId = null;
                }
            }
            
            List<RequestEvent> events = MetricsManager.getRequestEvents(startTime, endTime, endpoint, userId, limit);
            
            Map<String, Object> response = new HashMap<>();
            response.put("events", events);
            response.put("count", events.size());
            response.put("limit", limit);
            
            return ApiResponse.success(response, "/metrics/requests", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve request events", null, "/metrics/requests", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/database - Query database operation events
     */
    private Object handleGetDatabaseEvents(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/database", req);
            }
            
            Map<String, Object> queryParams = parseQueryParams(req);
            Long startTime = (Long) queryParams.get("startTime");
            Long endTime = (Long) queryParams.get("endTime");
            int limit = (Integer) queryParams.get("limit");
            
            String collection = req.queryParams("collection");
            
            List<DatabaseOperationEvent> events = MetricsManager.getDatabaseEvents(startTime, endTime, collection, limit);
            
            Map<String, Object> response = new HashMap<>();
            response.put("events", events);
            response.put("count", events.size());
            response.put("limit", limit);
            
            return ApiResponse.success(response, "/metrics/database", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve database events", null, "/metrics/database", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/commands - Query command events
     */
    private Object handleGetCommands(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/commands", req);
            }
            
            Map<String, Object> queryParams = parseQueryParams(req);
            Long startTime = (Long) queryParams.get("startTime");
            Long endTime = (Long) queryParams.get("endTime");
            int limit = (Integer) queryParams.get("limit");
            
            String commandName = req.queryParams("commandName");
            String userId = req.queryParams("userId");
            String guildId = req.queryParams("guildId");
            
            // Convert userId if it's a dash ID
            if (userId != null) {
                userId = ParamValidator.convertUserID(userId);
                if ("invalid".equals(userId)) {
                    userId = null;
                }
            }
            
            List<CommandEvent> events = MetricsManager.getCommandEvents(startTime, endTime, commandName, userId, guildId, limit);
            
            Map<String, Object> response = new HashMap<>();
            response.put("events", events);
            response.put("count", events.size());
            response.put("limit", limit);
            
            return ApiResponse.success(response, "/metrics/commands", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve command events", null, "/metrics/commands", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/aggregates - Compute aggregates from events
     */
    private Object handleGetAggregates(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/aggregates", req);
            }
            
            Map<String, Object> queryParams = parseQueryParams(req);
            Long startTime = (Long) queryParams.get("startTime");
            Long endTime = (Long) queryParams.get("endTime");
            
            String eventType = req.queryParams("eventType");
            String endpoint = req.queryParams("endpoint");
            String collection = req.queryParams("collection");
            String commandName = req.queryParams("commandName");
            
            // Get events for aggregation
            List<MetricsEvent> events = MetricsManager.getAllEvents(eventType, startTime, endTime, 
                                                                    endpoint, collection, commandName, 
                                                                    null, null, 10000); // Large limit for aggregation
            
            // Compute aggregates
            Map<String, Object> aggregates = computeAggregates(events, eventType);
            
            return ApiResponse.success(aggregates, "/metrics/aggregates", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to compute aggregates", null, "/metrics/aggregates", req);
        }
    }
    
    /**
     * Compute aggregates from events
     */
    private Map<String, Object> computeAggregates(List<MetricsEvent> events, String eventType) {
        Map<String, Object> aggregates = new HashMap<>();
        
        if (events.isEmpty()) {
            aggregates.put("count", 0);
            return aggregates;
        }
        
        aggregates.put("count", events.size());
        aggregates.put("eventType", eventType != null ? eventType : "ALL");
        
        // Compute statistics based on event type
        if (eventType == null || "REQUEST".equals(eventType)) {
            computeRequestAggregates(events, aggregates);
        }
        if (eventType == null || "DATABASE_OPERATION".equals(eventType)) {
            computeDatabaseAggregates(events, aggregates);
        }
        if (eventType == null || "COMMAND".equals(eventType)) {
            computeCommandAggregates(events, aggregates);
        }
        
        return aggregates;
    }
    
    private void computeRequestAggregates(List<MetricsEvent> events, Map<String, Object> aggregates) {
        List<RequestEvent> requestEvents = events.stream()
            .filter(e -> e instanceof RequestEvent)
            .map(e -> (RequestEvent) e)
            .toList();
        
        if (requestEvents.isEmpty()) {
            return;
        }
        
        Map<String, Object> requestStats = new HashMap<>();
        requestStats.put("total", requestEvents.size());
        
        long totalTime = 0;
        long minTime = Long.MAX_VALUE;
        long maxTime = 0;
        int successCount = 0;
        int errorCount = 0;
        
        // Group by endpoint for per-endpoint stats
        Map<String, List<RequestEvent>> eventsByEndpoint = new HashMap<>();
        
        for (RequestEvent event : requestEvents) {
            long execTime = event.getExecutionTimeMs();
            totalTime += execTime;
            if (execTime < minTime) minTime = execTime;
            if (execTime > maxTime) maxTime = execTime;
            if (event.isSuccess()) {
                successCount++;
            } else {
                errorCount++;
            }
            
            // Group by normalized endpoint
            String endpoint = event.getNormalizedEndpoint() != null ? event.getNormalizedEndpoint() : event.getEndpoint();
            if (endpoint == null) {
                endpoint = "unknown";
            }
            eventsByEndpoint.computeIfAbsent(endpoint, k -> new ArrayList<>()).add(event);
        }
        
        requestStats.put("avgExecutionTimeMs", requestEvents.size() > 0 ? (double) totalTime / requestEvents.size() : 0);
        requestStats.put("minExecutionTimeMs", minTime == Long.MAX_VALUE ? 0 : minTime);
        requestStats.put("maxExecutionTimeMs", maxTime);
        requestStats.put("successCount", successCount);
        requestStats.put("errorCount", errorCount);
        requestStats.put("successRate", requestEvents.size() > 0 ? (double) successCount / requestEvents.size() : 0);
        
        // Compute per-endpoint statistics
        List<Map<String, Object>> endpointStats = new ArrayList<>();
        for (Map.Entry<String, List<RequestEvent>> entry : eventsByEndpoint.entrySet()) {
            Map<String, Object> endpointStat = computeEndpointStats(entry.getKey(), entry.getValue());
            endpointStats.add(endpointStat);
        }
        
        // Sort by total requests (descending)
        endpointStats.sort((a, b) -> {
            Integer totalA = (Integer) a.get("total");
            Integer totalB = (Integer) b.get("total");
            return totalB.compareTo(totalA);
        });
        
        requestStats.put("endpoints", endpointStats);
        aggregates.put("requests", requestStats);
    }
    
    private void computeDatabaseAggregates(List<MetricsEvent> events, Map<String, Object> aggregates) {
        List<DatabaseOperationEvent> dbEvents = events.stream()
            .filter(e -> e instanceof DatabaseOperationEvent)
            .map(e -> (DatabaseOperationEvent) e)
            .toList();
        
        if (dbEvents.isEmpty()) {
            return;
        }
        
        Map<String, Object> dbStats = new HashMap<>();
        dbStats.put("total", dbEvents.size());
        
        long totalTime = 0;
        long minTime = Long.MAX_VALUE;
        long maxTime = 0;
        int successCount = 0;
        int errorCount = 0;
        
        for (DatabaseOperationEvent event : dbEvents) {
            long execTime = event.getExecutionTimeMs();
            totalTime += execTime;
            if (execTime < minTime) minTime = execTime;
            if (execTime > maxTime) maxTime = execTime;
            if (event.isSuccess()) {
                successCount++;
            } else {
                errorCount++;
            }
        }
        
        dbStats.put("avgExecutionTimeMs", dbEvents.size() > 0 ? (double) totalTime / dbEvents.size() : 0);
        dbStats.put("minExecutionTimeMs", minTime == Long.MAX_VALUE ? 0 : minTime);
        dbStats.put("maxExecutionTimeMs", maxTime);
        dbStats.put("successCount", successCount);
        dbStats.put("errorCount", errorCount);
        dbStats.put("successRate", dbEvents.size() > 0 ? (double) successCount / dbEvents.size() : 0);
        
        aggregates.put("database", dbStats);
    }
    
    private void computeCommandAggregates(List<MetricsEvent> events, Map<String, Object> aggregates) {
        List<CommandEvent> commandEvents = events.stream()
            .filter(e -> e instanceof CommandEvent)
            .map(e -> (CommandEvent) e)
            .toList();
        
        if (commandEvents.isEmpty()) {
            return;
        }
        
        Map<String, Object> commandStats = new HashMap<>();
        commandStats.put("total", commandEvents.size());
        
        long totalTime = 0;
        long minTime = Long.MAX_VALUE;
        long maxTime = 0;
        int successCount = 0;
        int errorCount = 0;
        
        for (CommandEvent event : commandEvents) {
            long execTime = event.getExecutionTimeMs();
            totalTime += execTime;
            if (execTime < minTime) minTime = execTime;
            if (execTime > maxTime) maxTime = execTime;
            if (event.isSuccess()) {
                successCount++;
            } else {
                errorCount++;
            }
        }
        
        commandStats.put("avgExecutionTimeMs", commandEvents.size() > 0 ? (double) totalTime / commandEvents.size() : 0);
        commandStats.put("minExecutionTimeMs", minTime == Long.MAX_VALUE ? 0 : minTime);
        commandStats.put("maxExecutionTimeMs", maxTime);
        commandStats.put("successCount", successCount);
        commandStats.put("errorCount", errorCount);
        commandStats.put("successRate", commandEvents.size() > 0 ? (double) successCount / commandEvents.size() : 0);
        
        aggregates.put("commands", commandStats);
    }
    
    /**
     * GET /api/v2/metrics/requests/:requestId - Get a single request by ID
     */
    private Object handleGetRequestById(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/requests/:requestId", req);
            }
            
            String requestId = req.params(":requestId");
            if (requestId == null || requestId.isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Request ID is required", "requestId", "/metrics/requests/:requestId", req);
            }
            
            // Find the specific request by eventId
            MetricsEvent event = MetricsManager.getEventById(requestId);
            
            if (event == null || !(event instanceof RequestEvent)) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Request not found", "requestId", "/metrics/requests/:requestId", req);
            }
            
            RequestEvent requestEvent = (RequestEvent) event;
            return ApiResponse.success(requestEvent, "/metrics/requests/:requestId", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve request", null, "/metrics/requests/:requestId", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/endpoints - Get per-endpoint statistics
     */
    private Object handleGetEndpointStats(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/endpoints", req);
            }
            
            Map<String, Object> queryParams = parseQueryParams(req);
            Long startTime = (Long) queryParams.get("startTime");
            Long endTime = (Long) queryParams.get("endTime");
            
            // Get all request events
            List<RequestEvent> requestEvents = MetricsManager.getRequestEvents(startTime, endTime, null, null, 10000);
            
            // Group by normalized endpoint
            Map<String, List<RequestEvent>> eventsByEndpoint = new HashMap<>();
            for (RequestEvent event : requestEvents) {
                String endpoint = event.getNormalizedEndpoint() != null ? event.getNormalizedEndpoint() : event.getEndpoint();
                if (endpoint == null) {
                    endpoint = "unknown";
                }
                eventsByEndpoint.computeIfAbsent(endpoint, k -> new ArrayList<>()).add(event);
            }
            
            // Compute statistics per endpoint
            List<Map<String, Object>> endpointStats = new ArrayList<>();
            for (Map.Entry<String, List<RequestEvent>> entry : eventsByEndpoint.entrySet()) {
                String endpoint = entry.getKey();
                List<RequestEvent> events = entry.getValue();
                
                Map<String, Object> stats = computeEndpointStats(endpoint, events);
                endpointStats.add(stats);
            }
            
            // Sort by total requests (descending)
            endpointStats.sort((a, b) -> {
                Integer totalA = (Integer) a.get("total");
                Integer totalB = (Integer) b.get("total");
                return totalB.compareTo(totalA);
            });
            
            Map<String, Object> response = new HashMap<>();
            response.put("endpoints", endpointStats);
            response.put("count", endpointStats.size());
            
            return ApiResponse.success(response, "/metrics/endpoints", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to compute endpoint statistics", null, "/metrics/endpoints", req);
        }
    }
    
    /**
     * Compute statistics for a specific endpoint
     */
    private Map<String, Object> computeEndpointStats(String endpoint, List<RequestEvent> events) {
        Map<String, Object> stats = new HashMap<>();
        stats.put("endpoint", endpoint);
        stats.put("total", events.size());
        
        long totalTime = 0;
        long minTime = Long.MAX_VALUE;
        long maxTime = 0;
        int successCount = 0;
        int errorCount = 0;
        
        // Group by method
        Map<String, Integer> methodCounts = new HashMap<>();
        Map<String, Integer> statusCodeCounts = new HashMap<>();
        
        for (RequestEvent event : events) {
            long execTime = event.getExecutionTimeMs();
            totalTime += execTime;
            if (execTime < minTime) minTime = execTime;
            if (execTime > maxTime) maxTime = execTime;
            
            if (event.isSuccess()) {
                successCount++;
            } else {
                errorCount++;
            }
            
            // Count by method
            String method = event.getMethod() != null ? event.getMethod() : "UNKNOWN";
            methodCounts.put(method, methodCounts.getOrDefault(method, 0) + 1);
            
            // Count by status code
            String statusCode = event.getResponseCode() != null ? String.valueOf(event.getResponseCode()) : "unknown";
            statusCodeCounts.put(statusCode, statusCodeCounts.getOrDefault(statusCode, 0) + 1);
        }
        
        stats.put("avgExecutionTimeMs", events.size() > 0 ? (double) totalTime / events.size() : 0);
        stats.put("minExecutionTimeMs", minTime == Long.MAX_VALUE ? 0 : minTime);
        stats.put("maxExecutionTimeMs", maxTime);
        stats.put("successCount", successCount);
        stats.put("errorCount", errorCount);
        stats.put("successRate", events.size() > 0 ? (double) successCount / events.size() : 0);
        stats.put("methodCounts", methodCounts);
        stats.put("statusCodeCounts", statusCodeCounts);
        
        return stats;
    }
    
    // ==================== System Metrics Endpoints ====================
    
    /**
     * GET /api/v2/metrics/system - Get complete system metrics snapshot
     */
    private Object handleGetSystemMetrics(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/system", req);
            }
            
            Map<String, Object> snapshot = SystemMetricsCollector.getSnapshot();
            return ApiResponse.success(snapshot, "/metrics/system", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve system metrics", null, "/metrics/system", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/system/memory - Get detailed memory metrics
     */
    private Object handleGetMemoryMetrics(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/system/memory", req);
            }
            
            Map<String, Object> snapshot = SystemMetricsCollector.getSnapshot();
            Map<String, Object> response = new HashMap<>();
            
            // Include memory info from snapshot
            if (snapshot.containsKey("memory")) {
                response.put("memory", snapshot.get("memory"));
            }
            
            // Include detailed memory pools
            response.put("memoryPools", SystemMetricsCollector.getMemoryPools());
            response.put("timestamp", System.currentTimeMillis());
            
            return ApiResponse.success(response, "/metrics/system/memory", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve memory metrics", null, "/metrics/system/memory", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/system/threads - Get detailed thread metrics
     */
    private Object handleGetThreadMetrics(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/system/threads", req);
            }
            
            // Check if detailed view is requested
            String detailed = req.queryParams("detailed");
            boolean includeDetails = "true".equalsIgnoreCase(detailed);
            
            Map<String, Object> response = new HashMap<>();
            
            // Basic thread info from snapshot
            Map<String, Object> snapshot = SystemMetricsCollector.getSnapshot();
            if (snapshot.containsKey("threads")) {
                response.put("summary", snapshot.get("threads"));
            }
            
            // Detailed thread list if requested
            if (includeDetails) {
                response.put("threads", SystemMetricsCollector.getThreadDetails());
            }
            
            response.put("timestamp", System.currentTimeMillis());
            
            return ApiResponse.success(response, "/metrics/system/threads", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve thread metrics", null, "/metrics/system/threads", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/system/gc - Get garbage collection metrics
     */
    private Object handleGetGCMetrics(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/system/gc", req);
            }
            
            Map<String, Object> snapshot = SystemMetricsCollector.getSnapshot();
            Map<String, Object> response = new HashMap<>();
            
            if (snapshot.containsKey("garbageCollectors")) {
                response.put("collectors", snapshot.get("garbageCollectors"));
            }
            
            // Include memory info for context
            if (snapshot.containsKey("memory")) {
                response.put("memory", snapshot.get("memory"));
            }
            
            response.put("timestamp", System.currentTimeMillis());
            
            return ApiResponse.success(response, "/metrics/system/gc", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve GC metrics", null, "/metrics/system/gc", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/system/discord - Get Discord/JDA-specific metrics
     */
    private Object handleGetDiscordMetrics(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/system/discord", req);
            }
            
            Map<String, Object> snapshot = SystemMetricsCollector.getSnapshot();
            Map<String, Object> response = new HashMap<>();
            
            if (snapshot.containsKey("discord")) {
                response.put("discord", snapshot.get("discord"));
            } else {
                response.put("discord", Map.of("error", "Discord metrics not available"));
            }
            
            response.put("timestamp", System.currentTimeMillis());
            
            return ApiResponse.success(response, "/metrics/system/discord", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve Discord metrics", null, "/metrics/system/discord", req);
        }
    }
    
    /**
     * POST /api/v2/metrics/system/gc - Trigger garbage collection
     */
    private Object handleTriggerGC(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required to trigger GC", null, "/metrics/system/gc", req);
            }
            
            // Get memory before GC
            Runtime runtime = Runtime.getRuntime();
            long usedBefore = runtime.totalMemory() - runtime.freeMemory();
            
            // Trigger GC
            SystemMetricsCollector.triggerGC();
            
            // Wait a moment for GC to complete
            Thread.sleep(100);
            
            // Get memory after GC
            long usedAfter = runtime.totalMemory() - runtime.freeMemory();
            long freedBytes = usedBefore - usedAfter;
            
            Map<String, Object> response = new HashMap<>();
            response.put("message", "Garbage collection triggered");
            response.put("usedMemoryBefore", usedBefore);
            response.put("usedMemoryAfter", usedAfter);
            response.put("freedBytes", freedBytes);
            response.put("freedMB", freedBytes / (1024.0 * 1024.0));
            response.put("timestamp", System.currentTimeMillis());
            
            return ApiResponse.success(response, "/metrics/system/gc", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to trigger GC", null, "/metrics/system/gc", req);
        }
    }
    
    // ==================== Historical Metrics Endpoints ====================
    
    /**
     * GET /api/v2/metrics/history/snapshots - Get historical system metrics snapshots
     * Query params: startTime, endTime, limit (default 100)
     */
    private Object handleGetSnapshots(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/history/snapshots", req);
            }
            
            Map<String, Object> queryParams = parseQueryParams(req);
            Long startTime = (Long) queryParams.get("startTime");
            Long endTime = (Long) queryParams.get("endTime");
            int limit = (Integer) queryParams.get("limit");
            
            // Default to last hour if no time range specified
            if (startTime == null) {
                startTime = System.currentTimeMillis() - (60 * 60 * 1000); // 1 hour ago
            }
            if (endTime == null) {
                endTime = System.currentTimeMillis();
            }
            
            List<SystemMetricsSnapshot> snapshots = MetricsHistoryService.getSnapshots(startTime, endTime, limit);
            
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("snapshots", snapshots.stream().map(SystemMetricsSnapshot::toMap).toList());
            response.put("count", snapshots.size());
            response.put("startTime", startTime);
            response.put("endTime", endTime);
            response.put("timestamp", System.currentTimeMillis());
            
            return ApiResponse.success(response, "/metrics/history/snapshots", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve snapshots", null, "/metrics/history/snapshots", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/history/snapshots/latest - Get the latest N snapshots
     * Query params: limit (default 60 = last hour at 1/min)
     */
    private Object handleGetLatestSnapshots(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/history/snapshots/latest", req);
            }
            
            String limitStr = req.queryParams("limit");
            int limit = 60; // Default: last hour
            if (limitStr != null) {
                try {
                    limit = Integer.parseInt(limitStr);
                    if (limit < 1) limit = 1;
                    if (limit > 1440) limit = 1440; // Max: 24 hours
                } catch (NumberFormatException ignored) {}
            }
            
            List<SystemMetricsSnapshot> snapshots = MetricsHistoryService.getLatestSnapshots(limit);
            
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("snapshots", snapshots.stream().map(SystemMetricsSnapshot::toMap).toList());
            response.put("count", snapshots.size());
            response.put("timestamp", System.currentTimeMillis());
            
            return ApiResponse.success(response, "/metrics/history/snapshots/latest", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve latest snapshots", null, "/metrics/history/snapshots/latest", req);
        }
    }
    
    // ==================== Discord Ping History Endpoints ====================
    
    /**
     * GET /api/v2/metrics/discord/ping/history - Get Discord ping history
     * Query params: startTime, endTime, shardId (optional), limit
     */
    private Object handleGetPingHistory(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/discord/ping/history", req);
            }
            
            Map<String, Object> queryParams = parseQueryParams(req);
            Long startTime = (Long) queryParams.get("startTime");
            Long endTime = (Long) queryParams.get("endTime");
            int limit = (Integer) queryParams.get("limit");
            
            // Default to last hour
            if (startTime == null) {
                startTime = System.currentTimeMillis() - (60 * 60 * 1000);
            }
            if (endTime == null) {
                endTime = System.currentTimeMillis();
            }
            
            // Optional shard filter
            Integer shardId = null;
            String shardIdStr = req.queryParams("shardId");
            if (shardIdStr != null) {
                try {
                    shardId = Integer.parseInt(shardIdStr);
                } catch (NumberFormatException ignored) {}
            }
            
            List<DiscordPingEvent> events = MetricsHistoryService.getPingEvents(startTime, endTime, shardId, limit);
            
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("events", events.stream().map(DiscordPingEvent::toMap).toList());
            response.put("count", events.size());
            response.put("shardId", shardId);
            response.put("startTime", startTime);
            response.put("endTime", endTime);
            response.put("timestamp", System.currentTimeMillis());
            
            return ApiResponse.success(response, "/metrics/discord/ping/history", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve ping history", null, "/metrics/discord/ping/history", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/discord/ping/stats - Get Discord ping statistics
     * Query params: startTime, endTime, shardId (optional)
     */
    private Object handleGetPingStats(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/discord/ping/stats", req);
            }
            
            Map<String, Object> queryParams = parseQueryParams(req);
            Long startTime = (Long) queryParams.get("startTime");
            Long endTime = (Long) queryParams.get("endTime");
            
            // Default to last hour
            if (startTime == null) {
                startTime = System.currentTimeMillis() - (60 * 60 * 1000);
            }
            if (endTime == null) {
                endTime = System.currentTimeMillis();
            }
            
            // Optional shard filter
            Integer shardId = null;
            String shardIdStr = req.queryParams("shardId");
            if (shardIdStr != null) {
                try {
                    shardId = Integer.parseInt(shardIdStr);
                } catch (NumberFormatException ignored) {}
            }
            
            Map<String, Object> stats = MetricsHistoryService.getPingStatistics(startTime, endTime, shardId);
            stats.put("timestamp", System.currentTimeMillis());
            
            return ApiResponse.success(stats, "/metrics/discord/ping/stats", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve ping stats", null, "/metrics/discord/ping/stats", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/discord/ping/incidents - Get high latency incidents
     * Query params: startTime, endTime, limit
     * Use this to show users when Discord is having issues
     */
    private Object handleGetPingIncidents(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/discord/ping/incidents", req);
            }
            
            Map<String, Object> queryParams = parseQueryParams(req);
            Long startTime = (Long) queryParams.get("startTime");
            Long endTime = (Long) queryParams.get("endTime");
            int limit = (Integer) queryParams.get("limit");
            
            // Default to last 24 hours for incidents
            if (startTime == null) {
                startTime = System.currentTimeMillis() - (24 * 60 * 60 * 1000);
            }
            if (endTime == null) {
                endTime = System.currentTimeMillis();
            }
            
            List<DiscordPingEvent> incidents = MetricsHistoryService.getHighLatencyEvents(startTime, endTime, limit);
            
            // Group incidents by severity
            Map<String, List<Map<String, Object>>> byCategory = new LinkedHashMap<>();
            byCategory.put("critical", new ArrayList<>());
            byCategory.put("very_high", new ArrayList<>());
            byCategory.put("high", new ArrayList<>());
            
            for (DiscordPingEvent event : incidents) {
                Map<String, Object> eventMap = event.toMap();
                if (event.isCriticalLatency()) {
                    byCategory.get("critical").add(eventMap);
                } else if (event.isVeryHighLatency()) {
                    byCategory.get("very_high").add(eventMap);
                } else {
                    byCategory.get("high").add(eventMap);
                }
            }
            
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("totalIncidents", incidents.size());
            response.put("criticalCount", byCategory.get("critical").size());
            response.put("veryHighCount", byCategory.get("very_high").size());
            response.put("highCount", byCategory.get("high").size());
            response.put("incidentsByCategory", byCategory);
            response.put("startTime", startTime);
            response.put("endTime", endTime);
            response.put("timestamp", System.currentTimeMillis());
            
            // Add a human-readable status
            String status;
            if (!byCategory.get("critical").isEmpty()) {
                status = "Discord is experiencing critical latency issues";
            } else if (!byCategory.get("very_high").isEmpty()) {
                status = "Discord is experiencing elevated latency";
            } else if (!byCategory.get("high").isEmpty()) {
                status = "Discord is experiencing minor latency spikes";
            } else {
                status = "Discord latency is normal";
            }
            response.put("status", status);
            
            return ApiResponse.success(response, "/metrics/discord/ping/incidents", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve ping incidents", null, "/metrics/discord/ping/incidents", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/discord/ping/histogram - Get ping histogram with percentiles
     * Query params: shardId (optional, omit for aggregate)
     */
    private Object handleGetPingHistogram(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/discord/ping/histogram", req);
            }
            
            // Optional shard filter
            Integer shardId = null;
            String shardIdStr = req.queryParams("shardId");
            if (shardIdStr != null) {
                try {
                    shardId = Integer.parseInt(shardIdStr);
                } catch (NumberFormatException ignored) {}
            }
            
            MetricsHistogram histogram;
            if (shardId != null) {
                histogram = MetricsHistoryService.getShardPingHistogram(shardId);
            } else {
                histogram = MetricsHistoryService.getAllShardsPingHistogram();
            }
            
            Map<String, Object> response = new LinkedHashMap<>();
            
            if (histogram != null) {
                response.put("histogram", histogram.toMap());
            } else {
                response.put("histogram", null);
                response.put("message", "No histogram data available yet");
            }
            
            response.put("shardId", shardId);
            response.put("timestamp", System.currentTimeMillis());
            
            return ApiResponse.success(response, "/metrics/discord/ping/histogram", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve ping histogram", null, "/metrics/discord/ping/histogram", req);
        }
    }
    
    // ==================== Histogram Endpoints ====================
    
    /**
     * GET /api/v2/metrics/histograms - Get all histograms
     */
    private Object handleGetHistograms(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/histograms", req);
            }
            
            Map<String, MetricsHistogram> histograms = MetricsHistoryService.getAllHistograms();
            
            List<Map<String, Object>> histogramList = new ArrayList<>();
            for (MetricsHistogram histogram : histograms.values()) {
                histogramList.add(histogram.toMap());
            }
            
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("histograms", histogramList);
            response.put("count", histogramList.size());
            response.put("timestamp", System.currentTimeMillis());
            
            return ApiResponse.success(response, "/metrics/histograms", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve histograms", null, "/metrics/histograms", req);
        }
    }
    
    /**
     * GET /api/v2/metrics/histograms/:name - Get a specific histogram by name
     */
    private Object handleGetHistogramByName(Request req, Response res) {
        try {
            if (!isAuthorized(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/metrics/histograms/:name", req);
            }
            
            String name = req.params(":name");
            if (name == null || name.isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Histogram name is required", "name", "/metrics/histograms/:name", req);
            }
            
            // URL decode the name
            name = java.net.URLDecoder.decode(name, java.nio.charset.StandardCharsets.UTF_8);
            
            MetricsHistogram histogram = MetricsHistoryService.getHistogram(name, null);
            
            Map<String, Object> response = new LinkedHashMap<>();
            
            if (histogram != null) {
                response.put("histogram", histogram.toMap());
            } else {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Histogram not found: " + name, "name", "/metrics/histograms/:name", req);
            }
            
            response.put("timestamp", System.currentTimeMillis());
            
            return ApiResponse.success(response, "/metrics/histograms/:name", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve histogram", null, "/metrics/histograms/:name", req);
        }
    }
    
    /**
     * GET /api/v2/status - Public status endpoint (no auth required)
     * Returns bot status, ping metrics, user/guild counts, memory, and ping history
     */
    private Object handleGetPublicStatus(Request req, Response res) {
        try {
            Map<String, Object> status = new HashMap<>();
            status.put("timestamp", System.currentTimeMillis());
            VersionUtils.putVersionFields(status);
            
            // Discord connectivity
            long gatewayPing = -1;
            long websocketPing = -1;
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
                        // Gateway ping and WebSocket ping are the same in JDA (getGatewayPing returns WebSocket ping)
                        // But we track them separately for clarity and future extensibility
                        gatewayPing = Bot.jda.getGatewayPing();
                        websocketPing = Bot.jda.getGatewayPing();  // Same value, but tracked separately
                        guildCount = Bot.jda.getGuilds().size();
                        
                        // Calculate total unique users across all guilds
                        java.util.Set<String> uniqueUsers = new java.util.HashSet<>();
                        for (dev.coolbot.bot.managers.GuildManager manager : Bot.guildManagers.values()) {
                            for (net.dv8tion.jda.api.entities.Member member : manager.getMembers()) {
                                uniqueUsers.add(member.getId());
                            }
                        }
                        totalUsers = uniqueUsers.size();
                        
                        // Avoid active REST ping requests on this public endpoint.
                        // Use monitor average to prevent outbound call amplification from unauthenticated traffic.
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
            Map<String, Object> pingMap = new HashMap<>();
            pingMap.put("gateway", gatewayPing);
            pingMap.put("websocket", websocketPing);
            pingMap.put("rest", restPing != null ? restPing : -1);
            discord.put("ping", pingMap);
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
            
            // Get ping history (last 24 hours)
            try {
                long now = System.currentTimeMillis();
                long oneDayAgo = now - (24 * 60 * 60 * 1000);
                List<DiscordPingEvent> pingEvents = MetricsHistoryService.getPingEvents(oneDayAgo, now, null, 1000);
                
                List<Map<String, Object>> pingHistory = new ArrayList<>();
                for (DiscordPingEvent event : pingEvents) {
                    pingHistory.add(event.toMap());
                }
                status.put("pingHistory", pingHistory);
            } catch (Exception e) {
                // Ping history not available - that's okay
                status.put("pingHistory", new ArrayList<>());
            }
            
            return ApiResponse.success(status, "/status", req);
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve status", null, "/status", req);
        }
    }
}
