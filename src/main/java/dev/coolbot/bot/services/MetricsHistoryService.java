package dev.coolbot.bot.services;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.FindIterable;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Sorts;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.metrics.DiscordPingEvent;
import dev.coolbot.bot.db.objects.metrics.SystemMetricsSnapshot;
import dev.coolbot.bot.db.objects.util.MetricsHistogram;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.JDA;
import org.bson.Document;

import java.lang.management.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Service for storing historical system metrics and Discord ping data.
 * Provides time-series data for dashboard visualization.
 */
public class MetricsHistoryService {
    
    private static final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "MetricsHistoryService");
        t.setDaemon(true);
        return t;
    });
    
    // Collection names
    private static final String SNAPSHOTS_COLLECTION = "metrics_snapshots";
    private static final String PING_EVENTS_COLLECTION = "discord_ping_events";
    private static final String HISTOGRAMS_COLLECTION = "metrics_histograms";
    
    // In-memory histograms for various metrics
    private static final Map<String, MetricsHistogram> histograms = new ConcurrentHashMap<>();
    
    // Previous GC values for delta calculation
    private static long previousTotalGcCollections = 0;
    private static long previousTotalGcTime = 0;
    
    // Snapshot interval (default: 1 minute)
    private static final int SNAPSHOT_INTERVAL_SECONDS = 60;
    
    // Ping collection interval (default: 30 seconds)
    private static final int PING_INTERVAL_SECONDS = 30;
    
    // Retention periods
    private static final long SNAPSHOT_RETENTION_HOURS = 168; // 7 days
    private static final long PING_RETENTION_HOURS = 24;       // 24 hours (high resolution)
    
    private static volatile boolean initialized = false;
    
    static {
        initialize();
    }
    
    /**
     * Initialize the service
     */
    public static synchronized void initialize() {
        if (initialized) return;
        
        try {
            createCollectionsAndIndexes();
            
            // Schedule snapshot collection every minute
            scheduler.scheduleAtFixedRate(
                MetricsHistoryService::collectAndStoreSnapshot,
                30, SNAPSHOT_INTERVAL_SECONDS, TimeUnit.SECONDS
            );
            
            // Schedule ping collection every 30 seconds
            scheduler.scheduleAtFixedRate(
                MetricsHistoryService::collectAndStorePings,
                15, PING_INTERVAL_SECONDS, TimeUnit.SECONDS
            );
            
            // Schedule histogram persistence every 5 minutes
            scheduler.scheduleAtFixedRate(
                MetricsHistoryService::persistHistograms,
                5, 5, TimeUnit.MINUTES
            );
            
            // Schedule cleanup every hour
            scheduler.scheduleAtFixedRate(
                MetricsHistoryService::cleanupOldData,
                1, 1, TimeUnit.HOURS
            );
            
            initialized = true;
            Log.info("MetricsHistoryService initialized - snapshots every " + SNAPSHOT_INTERVAL_SECONDS + 
                     "s, pings every " + PING_INTERVAL_SECONDS + "s");
            
        } catch (Exception e) {
            Log.error("Failed to initialize MetricsHistoryService: " + e.getMessage());
        }
    }
    
    private static void createCollectionsAndIndexes() {
        try {
            // Snapshots collection
            MongoCollection<Document> snapshots = Bot.database.getCollection(SNAPSHOTS_COLLECTION);
            snapshots.createIndex(Indexes.descending("timestamp"));
            snapshots.createIndex(Indexes.ascending("timestamp")); // For range queries
            
            // Ping events collection
            MongoCollection<Document> pings = Bot.database.getCollection(PING_EVENTS_COLLECTION);
            pings.createIndex(Indexes.descending("timestamp"));
            pings.createIndex(Indexes.compoundIndex(
                Indexes.ascending("shardId"),
                Indexes.descending("timestamp")
            ));
            pings.createIndex(Indexes.ascending("isHighLatency"));
            pings.createIndex(Indexes.ascending("isCriticalLatency"));
            
            // Histograms collection
            MongoCollection<Document> histogramsCol = Bot.database.getCollection(HISTOGRAMS_COLLECTION);
            histogramsCol.createIndex(Indexes.ascending("metricName"));
            
            Log.info("MetricsHistoryService collections and indexes created");
            
        } catch (Exception e) {
            Log.error("Failed to create metrics history indexes: " + e.getMessage());
        }
    }
    
    // ==================== Snapshot Collection ====================
    
    /**
     * Collect and store a system metrics snapshot
     */
    public static void collectAndStoreSnapshot() {
        try {
            SystemMetricsSnapshot snapshot = createSnapshot();
            storeSnapshot(snapshot);
        } catch (Exception e) {
            Log.error("Failed to collect/store snapshot: " + e.getMessage());
        }
    }
    
    /**
     * Create a snapshot of current system state
     */
    public static SystemMetricsSnapshot createSnapshot() {
        SystemMetricsSnapshot snapshot = new SystemMetricsSnapshot();
        
        try {
            // Memory
            MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();
            MemoryUsage heapUsage = memoryBean.getHeapMemoryUsage();
            MemoryUsage nonHeapUsage = memoryBean.getNonHeapMemoryUsage();
            
            snapshot.setHeapUsed(heapUsage.getUsed())
                    .setHeapMax(heapUsage.getMax())
                    .setHeapCommitted(heapUsage.getCommitted())
                    .setHeapUsagePercent(heapUsage.getMax() > 0 
                        ? (double) heapUsage.getUsed() / heapUsage.getMax() * 100 : 0)
                    .setNonHeapUsed(nonHeapUsage.getUsed())
                    .setNonHeapCommitted(nonHeapUsage.getCommitted());
            
            // GC
            long totalCollections = 0;
            long totalTime = 0;
            for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
                totalCollections += gc.getCollectionCount();
                totalTime += gc.getCollectionTime();
            }
            
            long deltaCollections = totalCollections - previousTotalGcCollections;
            long deltaTime = totalTime - previousTotalGcTime;
            previousTotalGcCollections = totalCollections;
            previousTotalGcTime = totalTime;
            
            snapshot.setGcCollections(deltaCollections)
                    .setGcPauseTimeMs(deltaTime)
                    .setGcPauseAvgMs(deltaCollections > 0 ? (double) deltaTime / deltaCollections : 0);
            
            // Threads
            ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();
            snapshot.setThreadCount(threadBean.getThreadCount())
                    .setThreadDaemonCount(threadBean.getDaemonThreadCount())
                    .setThreadPeakCount(threadBean.getPeakThreadCount());
            
            // Thread states
            int blocked = 0, waiting = 0, runnable = 0;
            ThreadInfo[] threadInfos = threadBean.getThreadInfo(threadBean.getAllThreadIds());
            for (ThreadInfo info : threadInfos) {
                if (info != null) {
                    switch (info.getThreadState()) {
                        case BLOCKED -> blocked++;
                        case WAITING, TIMED_WAITING -> waiting++;
                        case RUNNABLE -> runnable++;
                    }
                }
            }
            snapshot.setThreadsBlocked(blocked)
                    .setThreadsWaiting(waiting)
                    .setThreadsRunnable(runnable);
            
            long[] deadlocked = threadBean.findDeadlockedThreads();
            snapshot.setDeadlockedThreads(deadlocked != null ? deadlocked.length : 0);
            
            // CPU & System
            OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
            RuntimeMXBean runtimeBean = ManagementFactory.getRuntimeMXBean();
            
            snapshot.setLoadAverage1m(osBean.getSystemLoadAverage())
                    .setUptimeMs(runtimeBean.getUptime());
            
            if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOsBean) {
                double cpuLoad = sunOsBean.getProcessCpuLoad();
                double sysCpuLoad = sunOsBean.getCpuLoad();
                snapshot.setProcessCpuPercent(cpuLoad >= 0 ? cpuLoad * 100 : 0)
                        .setSystemCpuPercent(sysCpuLoad >= 0 ? sysCpuLoad * 100 : 0)
                        .setSystemMemoryTotal(sunOsBean.getTotalMemorySize())
                        .setSystemMemoryFree(sunOsBean.getFreeMemorySize());
            }
            
            if (osBean instanceof com.sun.management.UnixOperatingSystemMXBean unixBean) {
                snapshot.setOpenFileDescriptors(unixBean.getOpenFileDescriptorCount())
                        .setMaxFileDescriptors(unixBean.getMaxFileDescriptorCount());
            }
            
            // Discord
            if (Bot.jda != null && Bot.jda.getStatus() == JDA.Status.CONNECTED) {
                long ping = Bot.jda.getGatewayPing();
                long totalGuilds = Bot.jda.getGuilds().size();
                
                Map<String, Long> shardPings = new HashMap<>();
                shardPings.put("0", ping);
                
                snapshot.setDiscordShards(1)
                        .setDiscordShardsConnected(1)
                        .setDiscordGuilds(totalGuilds)
                        .setDiscordPingAvgMs(ping)
                        .setDiscordPingMinMs(ping)
                        .setDiscordPingMaxMs(ping)
                        .setShardPings(shardPings);
            }
            
        } catch (Exception e) {
            Log.error("Error creating snapshot: " + e.getMessage());
        }
        
        return snapshot;
    }
    
    /**
     * Store a snapshot to MongoDB
     */
    public static void storeSnapshot(SystemMetricsSnapshot snapshot) {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(SNAPSHOTS_COLLECTION);
            Document doc = Document.parse(GsonUtils.getGson().toJson(snapshot));
            collection.insertOne(doc);
        } catch (Exception e) {
            Log.error("Failed to store snapshot: " + e.getMessage());
        }
    }
    
    // ==================== Discord Ping Collection ====================
    
    /**
     * Collect and store Discord ping events for all shards
     */
    public static void collectAndStorePings() {
        try {
            if (Bot.jda == null) return;
            
            // In JDA, getGatewayPing() returns WebSocket ping (the gateway connection uses WebSocket)
            // There's no separate "gateway" ping - it's the same as WebSocket
            // But we track them separately in the data structure for clarity
            long websocketPing = Bot.jda.getGatewayPing();
            long gatewayPing = websocketPing;  // Same value, but tracked separately
            String status = Bot.jda.getStatus().name();
            
            // Get REST API ping - try both methods:
            // 1. From actual REST ping measurement (async, but we'll wait for it)
            // 2. Fallback to DiscordApiLatencyMonitor average if REST ping isn't available yet
            Long restPing = null;
            
            // Try to get REST ping from actual measurement (async)
            try {
                // Use CompletableFuture to wait for async REST ping
                java.util.concurrent.CompletableFuture<Long> restPingFuture = new java.util.concurrent.CompletableFuture<>();
                Bot.jda.getRestPing().queue(
                    (ping) -> restPingFuture.complete(ping),
                    (error) -> {
                        // If REST ping fails, try fallback
                        try {
                            double avgRestPing = dev.coolbot.bot.utils.DiscordApiLatencyMonitor.getAverageLatency();
                            if (avgRestPing > 0) {
                                restPingFuture.complete((long) avgRestPing);
                            } else {
                                restPingFuture.complete(null);
                            }
                        } catch (Exception e) {
                            restPingFuture.complete(null);
                        }
                    }
                );
                
                // Wait up to 2 seconds for REST ping result
                try {
                    restPing = restPingFuture.get(2, java.util.concurrent.TimeUnit.SECONDS);
                } catch (java.util.concurrent.TimeoutException e) {
                    // Timeout - use fallback
                    double avgRestPing = dev.coolbot.bot.utils.DiscordApiLatencyMonitor.getAverageLatency();
                    if (avgRestPing > 0) {
                        restPing = (long) avgRestPing;
                    }
                } catch (Exception e) {
                    // Error getting REST ping - use fallback
                    double avgRestPing = dev.coolbot.bot.utils.DiscordApiLatencyMonitor.getAverageLatency();
                    if (avgRestPing > 0) {
                        restPing = (long) avgRestPing;
                    }
                }
            } catch (Exception e) {
                // Fallback to average from monitor
                try {
                    double avgRestPing = dev.coolbot.bot.utils.DiscordApiLatencyMonitor.getAverageLatency();
                    if (avgRestPing > 0) {
                        restPing = (long) avgRestPing;
                    }
                } catch (Exception e2) {
                    // REST ping not available, that's okay
                }
            }
            
            List<DiscordPingEvent> events = new ArrayList<>();
            DiscordPingEvent event = new DiscordPingEvent(0, gatewayPing, websocketPing, status)
                .setGuildCount(Bot.jda.getGuilds().size())
                .setUsersCached(Bot.jda.getUsers().size())
                .setRestPingMs(restPing);
            
            events.add(event);
            
            // Record to histogram
            recordPingToHistogram(0, gatewayPing);
            
            storePingEvents(events);
            
        } catch (Exception e) {
            Log.error("Failed to collect/store pings: " + e.getMessage());
        }
    }
    
    /**
     * Store ping events to MongoDB
     */
    public static void storePingEvents(List<DiscordPingEvent> events) {
        if (events.isEmpty()) return;
        
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(PING_EVENTS_COLLECTION);
            List<Document> docs = events.stream()
                .map(e -> Document.parse(GsonUtils.getGson().toJson(e)))
                .toList();
            collection.insertMany(docs);
        } catch (Exception e) {
            Log.error("Failed to store ping events: " + e.getMessage());
        }
    }
    
    /**
     * Record a ping value to the histogram for the shard
     */
    private static void recordPingToHistogram(int shardId, long pingMs) {
        String key = "discord.ping.shard." + shardId;
        MetricsHistogram histogram = histograms.computeIfAbsent(key, 
            k -> new MetricsHistogram(k, Map.of("shard", String.valueOf(shardId))));
        histogram.record(pingMs);
        
        // Also record to aggregate histogram
        MetricsHistogram allShards = histograms.computeIfAbsent("discord.ping.all",
            k -> new MetricsHistogram(k, Map.of()));
        allShards.record(pingMs);
    }
    
    // ==================== Histogram Management ====================
    
    /**
     * Record a value to a named histogram
     */
    public static void recordHistogram(String name, double value, Map<String, String> tags) {
        String key = generateHistogramKey(name, tags);
        MetricsHistogram histogram = histograms.computeIfAbsent(key,
            k -> new MetricsHistogram(name, tags));
        histogram.record(value);
    }
    
    /**
     * Get a histogram by name and tags
     */
    public static MetricsHistogram getHistogram(String name, Map<String, String> tags) {
        String key = generateHistogramKey(name, tags);
        return histograms.get(key);
    }
    
    /**
     * Get all histograms
     */
    public static Map<String, MetricsHistogram> getAllHistograms() {
        return new HashMap<>(histograms);
    }
    
    /**
     * Get Discord ping histogram for a specific shard
     */
    public static MetricsHistogram getShardPingHistogram(int shardId) {
        return histograms.get("discord.ping.shard." + shardId);
    }
    
    /**
     * Get aggregate Discord ping histogram
     */
    public static MetricsHistogram getAllShardsPingHistogram() {
        return histograms.get("discord.ping.all");
    }
    
    private static String generateHistogramKey(String name, Map<String, String> tags) {
        if (tags == null || tags.isEmpty()) return name;
        StringBuilder sb = new StringBuilder(name);
        tags.entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .forEach(e -> sb.append(":").append(e.getKey()).append("=").append(e.getValue()));
        return sb.toString();
    }
    
    /**
     * Persist histograms to MongoDB
     */
    public static void persistHistograms() {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(HISTOGRAMS_COLLECTION);
            
            for (MetricsHistogram histogram : histograms.values()) {
                try {
                    Document doc = Document.parse(GsonUtils.getGson().toJson(histogram));
                    collection.replaceOne(
                        Filters.eq("snowflakeID", histogram.snowflakeID),
                        doc,
                        new com.mongodb.client.model.ReplaceOptions().upsert(true)
                    );
                } catch (Exception e) {
                    Log.debug("Failed to persist histogram " + histogram.getMetricName() + ": " + e.getMessage());
                }
            }
        } catch (Exception e) {
            Log.error("Failed to persist histograms: " + e.getMessage());
        }
    }
    
    // ==================== Query Methods ====================
    
    /**
     * Get snapshots for a time range
     */
    public static List<SystemMetricsSnapshot> getSnapshots(long startTime, long endTime, int limit) {
        List<SystemMetricsSnapshot> snapshots = new ArrayList<>();
        
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(SNAPSHOTS_COLLECTION);
            
            FindIterable<Document> docs = collection.find(
                Filters.and(
                    Filters.gte("timestamp", startTime),
                    Filters.lte("timestamp", endTime)
                )
            ).sort(Sorts.descending("timestamp")).limit(limit);
            
            for (Document doc : docs) {
                snapshots.add(GsonUtils.getGson().fromJson(doc.toJson(), SystemMetricsSnapshot.class));
            }
        } catch (Exception e) {
            Log.error("Failed to query snapshots: " + e.getMessage());
        }
        
        return snapshots;
    }
    
    /**
     * Get the latest N snapshots
     */
    public static List<SystemMetricsSnapshot> getLatestSnapshots(int limit) {
        List<SystemMetricsSnapshot> snapshots = new ArrayList<>();
        
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(SNAPSHOTS_COLLECTION);
            
            FindIterable<Document> docs = collection.find()
                .sort(Sorts.descending("timestamp"))
                .limit(limit);
            
            for (Document doc : docs) {
                snapshots.add(GsonUtils.getGson().fromJson(doc.toJson(), SystemMetricsSnapshot.class));
            }
        } catch (Exception e) {
            Log.error("Failed to query latest snapshots: " + e.getMessage());
        }
        
        return snapshots;
    }
    
    /**
     * Get ping events for a time range
     */
    public static List<DiscordPingEvent> getPingEvents(long startTime, long endTime, Integer shardId, int limit) {
        List<DiscordPingEvent> events = new ArrayList<>();
        
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(PING_EVENTS_COLLECTION);
            
            var filter = Filters.and(
                Filters.gte("timestamp", startTime),
                Filters.lte("timestamp", endTime)
            );
            
            if (shardId != null) {
                filter = Filters.and(filter, Filters.eq("shardId", shardId));
            }
            
            FindIterable<Document> docs = collection.find(filter)
                .sort(Sorts.descending("timestamp"))
                .limit(limit);
            
            for (Document doc : docs) {
                events.add(GsonUtils.getGson().fromJson(doc.toJson(), DiscordPingEvent.class));
            }
        } catch (Exception e) {
            Log.error("Failed to query ping events: " + e.getMessage());
        }
        
        return events;
    }
    
    /**
     * Get high latency events (for incident detection)
     */
    public static List<DiscordPingEvent> getHighLatencyEvents(long startTime, long endTime, int limit) {
        List<DiscordPingEvent> events = new ArrayList<>();
        
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(PING_EVENTS_COLLECTION);
            
            FindIterable<Document> docs = collection.find(
                Filters.and(
                    Filters.gte("timestamp", startTime),
                    Filters.lte("timestamp", endTime),
                    Filters.eq("isHighLatency", true)
                )
            ).sort(Sorts.descending("timestamp")).limit(limit);
            
            for (Document doc : docs) {
                events.add(GsonUtils.getGson().fromJson(doc.toJson(), DiscordPingEvent.class));
            }
        } catch (Exception e) {
            Log.error("Failed to query high latency events: " + e.getMessage());
        }
        
        return events;
    }
    
    /**
     * Get ping statistics for a time range
     */
    public static Map<String, Object> getPingStatistics(long startTime, long endTime, Integer shardId) {
        Map<String, Object> stats = new LinkedHashMap<>();
        
        try {
            List<DiscordPingEvent> events = getPingEvents(startTime, endTime, shardId, 10000);
            
            if (events.isEmpty()) {
                stats.put("count", 0);
                return stats;
            }
            
            long sum = 0;
            long min = Long.MAX_VALUE;
            long max = 0;
            int highLatencyCount = 0;
            int veryHighLatencyCount = 0;
            int criticalLatencyCount = 0;
            
            // Category counts
            Map<String, Integer> categoryCounts = new LinkedHashMap<>();
            
            for (DiscordPingEvent event : events) {
                long ping = event.getGatewayPingMs();
                sum += ping;
                if (ping < min) min = ping;
                if (ping > max) max = ping;
                
                if (event.isHighLatency()) highLatencyCount++;
                if (event.isVeryHighLatency()) veryHighLatencyCount++;
                if (event.isCriticalLatency()) criticalLatencyCount++;
                
                String category = event.getLatencyCategory();
                categoryCounts.put(category, categoryCounts.getOrDefault(category, 0) + 1);
            }
            
            stats.put("count", events.size());
            stats.put("avgMs", (double) sum / events.size());
            stats.put("minMs", min);
            stats.put("maxMs", max);
            stats.put("highLatencyCount", highLatencyCount);
            stats.put("veryHighLatencyCount", veryHighLatencyCount);
            stats.put("criticalLatencyCount", criticalLatencyCount);
            stats.put("highLatencyPercent", (double) highLatencyCount / events.size() * 100);
            stats.put("categories", categoryCounts);
            
            // Calculate percentiles from histogram if available
            MetricsHistogram histogram = shardId != null 
                ? getShardPingHistogram(shardId) 
                : getAllShardsPingHistogram();
            
            if (histogram != null) {
                stats.put("percentiles", histogram.getPercentiles());
                stats.put("buckets", histogram.getBucketDistribution());
            }
            
            stats.put("startTime", startTime);
            stats.put("endTime", endTime);
            
        } catch (Exception e) {
            Log.error("Failed to calculate ping statistics: " + e.getMessage());
            stats.put("error", e.getMessage());
        }
        
        return stats;
    }
    
    // ==================== Cleanup ====================
    
    /**
     * Clean up old data based on retention policies
     */
    public static void cleanupOldData() {
        try {
            long now = System.currentTimeMillis();
            
            // Cleanup old snapshots
            long snapshotCutoff = now - (SNAPSHOT_RETENTION_HOURS * 60 * 60 * 1000);
            MongoCollection<Document> snapshots = Bot.database.getCollection(SNAPSHOTS_COLLECTION);
            long snapshotsDeleted = snapshots.deleteMany(Filters.lt("timestamp", snapshotCutoff)).getDeletedCount();
            
            // Cleanup old ping events
            long pingCutoff = now - (PING_RETENTION_HOURS * 60 * 60 * 1000);
            MongoCollection<Document> pings = Bot.database.getCollection(PING_EVENTS_COLLECTION);
            long pingsDeleted = pings.deleteMany(Filters.lt("timestamp", pingCutoff)).getDeletedCount();
            
            if (snapshotsDeleted > 0 || pingsDeleted > 0) {
                Log.info(String.format("MetricsHistoryService cleanup: deleted %d snapshots (>%dh), %d pings (>%dh)",
                    snapshotsDeleted, SNAPSHOT_RETENTION_HOURS, pingsDeleted, PING_RETENTION_HOURS));
            }
            
        } catch (Exception e) {
            Log.error("Failed to cleanup old metrics data: " + e.getMessage());
        }
    }
    
    /**
     * Shutdown the service
     */
    public static void shutdown() {
        try {
            // Persist histograms before shutdown
            persistHistograms();
            
            scheduler.shutdown();
            if (!scheduler.awaitTermination(10, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
            Log.info("MetricsHistoryService shutdown completed");
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
