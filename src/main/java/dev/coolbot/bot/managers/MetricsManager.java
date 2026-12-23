package dev.coolbot.bot.managers;

import dev.coolbot.bot.db.dbutils.MetricsUtils;
import dev.coolbot.bot.db.dbutils.MetricsEventUtils;
import dev.coolbot.bot.db.objects.util.MetricsCounter;
import dev.coolbot.bot.db.objects.util.MetricsTimer;
import dev.coolbot.bot.db.objects.util.MetricsGauge;
import dev.coolbot.bot.db.objects.util.MetricsHistogram;
import dev.coolbot.bot.db.objects.metrics.MetricsEvent;
import dev.coolbot.bot.db.objects.metrics.RequestEvent;
import dev.coolbot.bot.db.objects.metrics.DatabaseOperationEvent;
import dev.coolbot.bot.db.objects.metrics.CommandEvent;
import dev.coolbot.bot.services.MetricsHistoryService;
import dev.coolbot.bot.utils.Log;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Main metrics manager that provides a simple API for recording and retrieving metrics
 */
public class MetricsManager {

    // ThreadLocal to prevent recursive metrics recording
    private static final ThreadLocal<Boolean> metricsOperationInProgress = ThreadLocal.withInitial(() -> false);

    // Counter Operations
    public static void incrementCounter(String metricName, String... tags) {
        incrementCounter(metricName, parseTags(tags));
    }

    public static void incrementCounter(String metricName, Map<String, String> tags) {
        // Prevent recursive metrics recording
        if (metricsOperationInProgress.get()) {
            return;
        }

        try {
            metricsOperationInProgress.set(true);
            MetricsUtils.incrementCounter(metricName, tags);
        } catch (Exception e) {
            Log.error("Failed to increment counter " + metricName + ": " + e.getMessage());
        } finally {
            metricsOperationInProgress.set(false);
        }
    }

    public static void incrementCounter(String metricName, Map<String, String> tags, long amount) {
        // Prevent recursive metrics recording
        if (metricsOperationInProgress.get()) {
            return;
        }

        try {
            metricsOperationInProgress.set(true);
            MetricsUtils.incrementCounter(metricName, tags, amount);
        } catch (Exception e) {
            Log.error("Failed to increment counter " + metricName + ": " + e.getMessage());
        } finally {
            metricsOperationInProgress.set(false);
        }
    }

    // Timer Operations
    public static void recordTimer(String metricName, long durationMs, String... tags) {
        recordTimer(metricName, parseTags(tags), durationMs);
    }

    public static void recordTimer(String metricName, Map<String, String> tags, long durationMs) {
        // Prevent recursive metrics recording
        if (metricsOperationInProgress.get()) {
            return;
        }

        try {
            metricsOperationInProgress.set(true);
            MetricsUtils.recordTimer(metricName, tags, durationMs);
        } catch (Exception e) {
            Log.error("Failed to record timer " + metricName + ": " + e.getMessage());
        } finally {
            metricsOperationInProgress.set(false);
        }
    }

    // Gauge Operations
    public static void setGauge(String metricName, double value, String... tags) {
        setGauge(metricName, parseTags(tags), value);
    }

    public static void setGauge(String metricName, Map<String, String> tags, double value) {
        try {
            MetricsUtils.setGaugeValue(metricName, tags, value);
        } catch (Exception e) {
            Log.error("Failed to set gauge " + metricName + ": " + e.getMessage());
        }
    }

    // Histogram Operations (for percentile tracking)
    public static void recordHistogram(String metricName, double value, String... tags) {
        recordHistogram(metricName, value, parseTags(tags));
    }

    public static void recordHistogram(String metricName, double value, Map<String, String> tags) {
        try {
            MetricsHistoryService.recordHistogram(metricName, value, tags);
        } catch (Exception e) {
            Log.error("Failed to record histogram " + metricName + ": " + e.getMessage());
        }
    }

    /**
     * Get a histogram by name for querying percentiles
     */
    public static MetricsHistogram getHistogram(String metricName, Map<String, String> tags) {
        return MetricsHistoryService.getHistogram(metricName, tags);
    }

    // Convenience methods for common metrics
    public static void commandAttempted(String commandName, String category) {
        incrementCounter("command.attempts", Map.of("command", commandName, "category", category));
    }

    public static void commandCompleted(String commandName, String category, long executionTimeMs) {
        incrementCounter("command.success", Map.of("command", commandName, "category", category));
        recordTimer("command.execution_time", Map.of("command", commandName, "category", category, "status", "success"), executionTimeMs);
        // Also record to histogram for percentile tracking
        recordHistogram("command.latency", executionTimeMs, "command", commandName, "category", category);
    }

    public static void commandFailed(String commandName, String category, long executionTimeMs, String errorType) {
        incrementCounter("command.failure", Map.of("command", commandName, "category", category, "error_type", errorType));
        recordTimer("command.execution_time", Map.of("command", commandName, "category", category, "status", "failure"), executionTimeMs);
        // Also record to histogram for percentile tracking
        recordHistogram("command.latency", executionTimeMs, "command", commandName, "category", category);
    }

    public static void apiRequest(String method, String endpoint) {
        incrementCounter("api.requests", Map.of("method", method, "endpoint", endpoint));
    }

    public static void apiResponse(String method, String endpoint, int statusCode, long responseTimeMs) {
        incrementCounter("api.responses", Map.of("method", method, "endpoint", endpoint, "status_code", String.valueOf(statusCode)));
        recordTimer("api.response_time", Map.of("method", method, "endpoint", endpoint, "status_code", String.valueOf(statusCode)), responseTimeMs);
        // Also record to histogram for percentile tracking
        recordHistogram("api.latency", responseTimeMs, "endpoint", endpoint);
    }

    public static void databaseOperation(String operation, String collection, long durationMs, boolean success) {
        String status = success ? "success" : "error";
        incrementCounter("db.operations", Map.of("operation", operation, "collection", collection, "status", status));
        recordTimer("db.query_time", Map.of("operation", operation, "collection", collection), durationMs);
        // Also record to histogram for percentile tracking
        recordHistogram("db.latency", durationMs, "operation", operation, "collection", collection);
    }

    public static void externalApiCall(String service, long durationMs, boolean success, String errorType) {
        String status = success ? "success" : "error";
        incrementCounter("external_api.calls", Map.of("service", service, "status", status));
        if (!success && errorType != null) {
            incrementCounter("external_api.errors", Map.of("service", service, "error_type", errorType));
        }
        recordTimer("external_api.response_time", Map.of("service", service), durationMs);
    }

    // Query methods for dashboard consumption
    public static Map<String, Object> getAllMetrics() {
        Map<String, Object> result = new HashMap<>();
        try {
            List<MetricsCounter> counters = MetricsUtils.getAllCounters();
            List<MetricsTimer> timers = MetricsUtils.getAllTimers();
            List<MetricsGauge> gauges = MetricsUtils.getAllGauges();

            result.put("counters", counters.stream().map(MetricsManager::counterToMap).toList());
            result.put("timers", timers.stream().map(MetricsManager::timerToMap).toList());
            result.put("gauges", gauges.stream().map(MetricsManager::gaugeToMap).toList());
            result.put("timestamp", System.currentTimeMillis());
            result.put("cache_stats", MetricsUtils.getCacheStats());

        } catch (Exception e) {
            Log.error("Failed to retrieve all metrics: " + e.getMessage());
            result.put("error", "Failed to retrieve metrics: " + e.getMessage());
        }
        return result;
    }

    public static Map<String, Object> getMetricsByName(String metricName) {
        Map<String, Object> result = new HashMap<>();
        try {
            List<MetricsCounter> counters = MetricsUtils.getCountersByName(metricName);
            List<MetricsTimer> timers = MetricsUtils.getTimersByName(metricName);

            if (!counters.isEmpty()) {
                result.put("counters", counters.stream().map(MetricsManager::counterToMap).toList());
            }
            if (!timers.isEmpty()) {
                result.put("timers", timers.stream().map(MetricsManager::timerToMap).toList());
            }
            result.put("timestamp", System.currentTimeMillis());

        } catch (Exception e) {
            Log.error("Failed to retrieve metrics for " + metricName + ": " + e.getMessage());
            result.put("error", "Failed to retrieve metrics: " + e.getMessage());
        }
        return result;
    }

    // Utility methods
    public static void cleanupOldMetrics(long maxAgeMs) {
        try {
            MetricsUtils.cleanupOldMetrics(maxAgeMs);
        } catch (Exception e) {
            Log.error("Failed to cleanup old metrics: " + e.getMessage());
        }
    }

    public static void clearCache() {
        try {
            MetricsUtils.clearCache();
        } catch (Exception e) {
            Log.error("Failed to clear metrics cache: " + e.getMessage());
        }
    }

    // Database metrics methods
    public static void databaseRead(String collection, String operation, long responseTimeMs) {
        // Prevent recursive metrics recording
        if (metricsOperationInProgress.get()) {
            Log.debug("Skipping database read metrics due to recursive operation");
            return;
        }

        try {
            metricsOperationInProgress.set(true);
            // Record read operation counter
            incrementCounter("db.reads", "collection", collection, "operation", operation);
            // Record read response time
            recordTimer("db.read_time", Map.of("collection", collection, "operation", operation), responseTimeMs);
        } catch (Exception e) {
            Log.error("Failed to record database read metrics: " + e.getMessage());
        } finally {
            metricsOperationInProgress.set(false);
        }
    }

    public static void databaseReadSuccess(String collection, String operation, long responseTimeMs) {
        // Prevent recursive metrics recording
        if (metricsOperationInProgress.get()) {
            return;
        }

        try {
            metricsOperationInProgress.set(true);
            // Record successful read operation
            incrementCounter("db.reads.success", "collection", collection, "operation", operation);
            // Record successful read response time
            recordTimer("db.read_time.success", Map.of("collection", collection, "operation", operation), responseTimeMs);
        } catch (Exception e) {
            Log.error("Failed to record database read success metrics: " + e.getMessage());
        } finally {
            metricsOperationInProgress.set(false);
        }
    }

    public static void databaseReadFailure(String collection, String operation, String errorType) {
        try {
            // Record failed read operation
            incrementCounter("db.reads.failure", "collection", collection, "operation", operation, "error_type", errorType);
        } catch (Exception e) {
            Log.error("Failed to record database read failure metrics: " + e.getMessage());
        }
    }

    public static void databaseWrite(String collection, String operation, long responseTimeMs) {
        // Prevent recursive metrics recording
        if (metricsOperationInProgress.get()) {
            return;
        }

        try {
            metricsOperationInProgress.set(true);
            // Record write operation counter
            incrementCounter("db.writes", "collection", collection, "operation", operation);
            // Record write response time
            recordTimer("db.write_time", Map.of("collection", collection, "operation", operation), responseTimeMs);
        } catch (Exception e) {
            Log.error("Failed to record database write metrics: " + e.getMessage());
        } finally {
            metricsOperationInProgress.set(false);
        }
    }

    public static void databaseWriteSuccess(String collection, String operation, long responseTimeMs) {
        // Prevent recursive metrics recording
        if (metricsOperationInProgress.get()) {
            return;
        }

        try {
            metricsOperationInProgress.set(true);
            // Record successful write operation
            incrementCounter("db.writes.success", "collection", collection, "operation", operation);
            // Record successful write response time
            recordTimer("db.write_time.success", Map.of("collection", collection, "operation", operation), responseTimeMs);
        } catch (Exception e) {
            Log.error("Failed to record database write success metrics: " + e.getMessage());
        } finally {
            metricsOperationInProgress.set(false);
        }
    }

    public static void databaseWriteFailure(String collection, String operation, String errorType) {
        try {
            // Record failed write operation
            incrementCounter("db.writes.failure", "collection", collection, "operation", operation, "error_type", errorType);
        } catch (Exception e) {
            Log.error("Failed to record database write failure metrics: " + e.getMessage());
        }
    }

    public static void databaseDelete(String collection, long responseTimeMs) {
        try {
            // Record delete operation counter
            incrementCounter("db.deletes", "collection", collection);
            // Record delete response time
            recordTimer("db.delete_time", Map.of("collection", collection), responseTimeMs);
        } catch (Exception e) {
            Log.error("Failed to record database delete metrics: " + e.getMessage());
        }
    }

    public static void databaseDeleteSuccess(String collection, long responseTimeMs) {
        try {
            // Record successful delete operation
            incrementCounter("db.deletes.success", "collection", collection);
            // Record successful delete response time
            recordTimer("db.delete_time.success", Map.of("collection", collection), responseTimeMs);
        } catch (Exception e) {
            Log.error("Failed to record database delete success metrics: " + e.getMessage());
        }
    }

    public static void databaseDeleteFailure(String collection, String errorType) {
        try {
            // Record failed delete operation
            incrementCounter("db.deletes.failure", "collection", collection, "error_type", errorType);
        } catch (Exception e) {
            Log.error("Failed to record database delete failure metrics: " + e.getMessage());
        }
    }

    // Helper methods for converting to maps
    private static Map<String, Object> counterToMap(MetricsCounter counter) {
        Map<String, Object> map = new HashMap<>();
        map.put("name", counter.getMetricName());
        map.put("tags", counter.getTags());
        map.put("value", counter.getValue());
        map.put("lastUpdated", counter.getLastUpdated()); // inherited from DBObject
        map.put("createdAt", counter.getCreatedAt());
        return map;
    }

    private static Map<String, Object> timerToMap(MetricsTimer timer) {
        Map<String, Object> map = new HashMap<>();
        map.put("name", timer.getMetricName());
        map.put("tags", timer.getTags());
        map.put("count", timer.getCount());
        map.put("totalTimeMs", timer.getTotalTimeMs());
        map.put("averageTimeMs", timer.getAverageTimeMs());
        map.put("minTimeMs", timer.getMinTimeMs());
        map.put("maxTimeMs", timer.getMaxTimeMs());
        map.put("percentile50", timer.getPercentile(50.0));
        map.put("percentile95", timer.getPercentile(95.0));
        map.put("percentile99", timer.getPercentile(99.0));
        map.put("lastUpdated", timer.getLastUpdated()); // inherited from DBObject
        map.put("createdAt", timer.getCreatedAt());
        return map;
    }

    private static Map<String, Object> gaugeToMap(MetricsGauge gauge) {
        Map<String, Object> map = new HashMap<>();
        map.put("name", gauge.getMetricName());
        map.put("tags", gauge.getTags());
        map.put("value", gauge.getValue());
        map.put("lastUpdated", gauge.getLastUpdated()); // inherited from DBObject
        map.put("createdAt", gauge.getCreatedAt());
        return map;
    }

    private static Map<String, String> parseTags(String... tags) {
        Map<String, String> tagMap = new HashMap<>();
        for (int i = 0; i < tags.length; i += 2) {
            if (i + 1 < tags.length) {
                tagMap.put(tags[i], tags[i + 1]);
            }
        }
        return tagMap;
    }

    // Event Storage Methods
    
    /**
     * Store a request event asynchronously
     */
    public static void storeRequestEvent(RequestEvent event) {
        if (event == null) {
            return;
        }
        
        try {
            MetricsEventUtils.storeEvent(event);
        } catch (Exception e) {
            Log.error("Failed to store request event: " + e.getMessage());
        }
    }
    
    /**
     * Database operation events are intentionally disabled.
     *
     * Per-operation Mongo command logging creates one metrics_events document for
     * nearly every database call and can dominate collection storage.
     */
    public static void storeDatabaseEvent(DatabaseOperationEvent event) {
        return;
    }
    
    /**
     * Store a command event asynchronously
     */
    public static void storeCommandEvent(CommandEvent event) {
        if (event == null) {
            return;
        }
        
        try {
            MetricsEventUtils.storeEvent(event);
        } catch (Exception e) {
            Log.error("Failed to store command event: " + e.getMessage());
        }
    }
    
    // Event Query Methods
    
    /**
     * Query request events with filters
     */
    public static List<RequestEvent> getRequestEvents(Long startTime, Long endTime, String endpoint, 
                                                       String userId, int limit) {
        try {
            List<MetricsEvent> events = MetricsEventUtils.queryEvents("REQUEST", startTime, endTime, 
                                                                      endpoint, null, null, userId, null, limit);
            return events.stream()
                .filter(e -> e instanceof RequestEvent)
                .map(e -> (RequestEvent) e)
                .toList();
        } catch (Exception e) {
            Log.error("Failed to query request events: " + e.getMessage());
            return List.of();
        }
    }
    
    /**
     * Query database operation events with filters
     */
    public static List<DatabaseOperationEvent> getDatabaseEvents(Long startTime, Long endTime, 
                                                                  String collection, int limit) {
        try {
            List<MetricsEvent> events = MetricsEventUtils.queryEvents("DATABASE_OPERATION", startTime, endTime, 
                                                                      null, collection, null, null, null, limit);
            return events.stream()
                .filter(e -> e instanceof DatabaseOperationEvent)
                .map(e -> (DatabaseOperationEvent) e)
                .toList();
        } catch (Exception e) {
            Log.error("Failed to query database events: " + e.getMessage());
            return List.of();
        }
    }
    
    /**
     * Query command events with filters
     */
    public static List<CommandEvent> getCommandEvents(Long startTime, Long endTime, String commandName, 
                                                       String userId, String guildId, int limit) {
        try {
            List<MetricsEvent> events = MetricsEventUtils.queryEvents("COMMAND", startTime, endTime, 
                                                                      null, null, commandName, userId, guildId, limit);
            return events.stream()
                .filter(e -> e instanceof CommandEvent)
                .map(e -> (CommandEvent) e)
                .toList();
        } catch (Exception e) {
            Log.error("Failed to query command events: " + e.getMessage());
            return List.of();
        }
    }
    
    /**
     * Query all events with filters
     */
    public static List<MetricsEvent> getAllEvents(String eventType, Long startTime, Long endTime, 
                                                   String endpoint, String collection, String commandName,
                                                   String userId, String guildId, int limit) {
        try {
            return MetricsEventUtils.queryEvents(eventType, startTime, endTime, endpoint, collection, 
                                                commandName, userId, guildId, limit);
        } catch (Exception e) {
            Log.error("Failed to query events: " + e.getMessage());
            return List.of();
        }
    }
    
    /**
     * Find a single event by eventId
     */
    public static MetricsEvent getEventById(String eventId) {
        try {
            return MetricsEventUtils.findEventById(eventId);
        } catch (Exception e) {
            Log.error("Failed to find event by ID: " + e.getMessage());
            return null;
        }
    }
}
