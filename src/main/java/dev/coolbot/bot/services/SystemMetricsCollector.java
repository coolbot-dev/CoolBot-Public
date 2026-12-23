package dev.coolbot.bot.services;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.managers.MetricsManager;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.JDA;

import java.lang.management.*;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Collects and exposes JVM, system, and Discord metrics.
 * Metrics are collected periodically and stored as gauges for dashboard consumption.
 */
public class SystemMetricsCollector {

    private static final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "SystemMetricsCollector");
        t.setDaemon(true);
        return t;
    });

    // MXBeans for metrics collection
    private static final MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();
    private static final ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();
    private static final RuntimeMXBean runtimeBean = ManagementFactory.getRuntimeMXBean();
    private static final OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
    private static final List<GarbageCollectorMXBean> gcBeans = ManagementFactory.getGarbageCollectorMXBeans();
    private static final List<MemoryPoolMXBean> memoryPoolBeans = ManagementFactory.getMemoryPoolMXBeans();

    // Track previous GC values for calculating deltas
    private static final Map<String, Long> previousGcCounts = new HashMap<>();
    private static final Map<String, Long> previousGcTimes = new HashMap<>();

    private static volatile boolean isRunning = false;
    private static long lastCollectionTime = 0;

    // Collection interval in seconds (default: 30 seconds)
    private static final int DEFAULT_COLLECTION_INTERVAL = 30;

    static {
        int interval = Integer.parseInt(System.getProperty("metrics.system.interval", String.valueOf(DEFAULT_COLLECTION_INTERVAL)));
        scheduler.scheduleAtFixedRate(SystemMetricsCollector::collectAll, 5, interval, TimeUnit.SECONDS);
        Log.info("SystemMetricsCollector scheduled to run every " + interval + " seconds");
    }

    /**
     * Collect all system metrics
     */
    public static void collectAll() {
        if (isRunning) {
            return;
        }

        isRunning = true;
        try {
            collectMemoryMetrics();
            collectGCMetrics();
            collectThreadMetrics();
            collectSystemMetrics();
            collectDiscordMetrics();
            lastCollectionTime = System.currentTimeMillis();
        } catch (Exception e) {
            Log.error("Error collecting system metrics: " + e.getMessage());
        } finally {
            isRunning = false;
        }
    }

    /**
     * Collect memory-related metrics
     */
    private static void collectMemoryMetrics() {
        try {
            // Heap memory
            MemoryUsage heapUsage = memoryBean.getHeapMemoryUsage();
            MetricsManager.setGauge("jvm.memory.heap.used", heapUsage.getUsed());
            MetricsManager.setGauge("jvm.memory.heap.committed", heapUsage.getCommitted());
            MetricsManager.setGauge("jvm.memory.heap.max", heapUsage.getMax());
            if (heapUsage.getMax() > 0) {
                MetricsManager.setGauge("jvm.memory.heap.usage_percent", 
                    (double) heapUsage.getUsed() / heapUsage.getMax() * 100);
            }

            // Non-heap memory (Metaspace, Code Cache, etc.)
            MemoryUsage nonHeapUsage = memoryBean.getNonHeapMemoryUsage();
            MetricsManager.setGauge("jvm.memory.nonheap.used", nonHeapUsage.getUsed());
            MetricsManager.setGauge("jvm.memory.nonheap.committed", nonHeapUsage.getCommitted());

            // Memory pool details
            for (MemoryPoolMXBean pool : memoryPoolBeans) {
                String poolName = sanitizeMetricName(pool.getName());
                MemoryUsage usage = pool.getUsage();
                if (usage != null) {
                    MetricsManager.setGauge("jvm.memory.pool." + poolName + ".used", 
                        Map.of("pool", pool.getName()), usage.getUsed());
                    if (usage.getMax() > 0) {
                        MetricsManager.setGauge("jvm.memory.pool." + poolName + ".usage_percent",
                            Map.of("pool", pool.getName()), 
                            (double) usage.getUsed() / usage.getMax() * 100);
                    }
                }
            }
        } catch (Exception e) {
            Log.debug("Error collecting memory metrics: " + e.getMessage());
        }
    }

    /**
     * Collect garbage collection metrics
     */
    private static void collectGCMetrics() {
        try {
            long totalCollections = 0;
            long totalCollectionTimeMs = 0;

            for (GarbageCollectorMXBean gc : gcBeans) {
                String gcName = sanitizeMetricName(gc.getName());
                long count = gc.getCollectionCount();
                long timeMs = gc.getCollectionTime();

                // Record absolute values
                MetricsManager.setGauge("jvm.gc.collections.total", Map.of("collector", gc.getName()), count);
                MetricsManager.setGauge("jvm.gc.pause.total_ms", Map.of("collector", gc.getName()), timeMs);

                // Calculate deltas since last collection
                Long prevCount = previousGcCounts.get(gcName);
                Long prevTime = previousGcTimes.get(gcName);

                if (prevCount != null && count > prevCount) {
                    long deltaCollections = count - prevCount;
                    long deltaTime = timeMs - (prevTime != null ? prevTime : 0);
                    
                    MetricsManager.setGauge("jvm.gc.collections.delta", Map.of("collector", gc.getName()), deltaCollections);
                    MetricsManager.setGauge("jvm.gc.pause.delta_ms", Map.of("collector", gc.getName()), deltaTime);
                    
                    // Average pause time for this interval
                    if (deltaCollections > 0) {
                        MetricsManager.setGauge("jvm.gc.pause.avg_ms", Map.of("collector", gc.getName()), 
                            (double) deltaTime / deltaCollections);
                    }
                }

                previousGcCounts.put(gcName, count);
                previousGcTimes.put(gcName, timeMs);

                totalCollections += count;
                totalCollectionTimeMs += timeMs;
            }

            MetricsManager.setGauge("jvm.gc.collections.total.all", totalCollections);
            MetricsManager.setGauge("jvm.gc.pause.total_ms.all", totalCollectionTimeMs);
        } catch (Exception e) {
            Log.debug("Error collecting GC metrics: " + e.getMessage());
        }
    }

    /**
     * Collect thread-related metrics
     */
    private static void collectThreadMetrics() {
        try {
            MetricsManager.setGauge("jvm.threads.live", threadBean.getThreadCount());
            MetricsManager.setGauge("jvm.threads.daemon", threadBean.getDaemonThreadCount());
            MetricsManager.setGauge("jvm.threads.peak", threadBean.getPeakThreadCount());
            MetricsManager.setGauge("jvm.threads.started.total", threadBean.getTotalStartedThreadCount());

            // Thread states breakdown
            Map<Thread.State, Integer> stateCounts = new EnumMap<>(Thread.State.class);
            for (Thread.State state : Thread.State.values()) {
                stateCounts.put(state, 0);
            }

            long[] threadIds = threadBean.getAllThreadIds();
            ThreadInfo[] threadInfos = threadBean.getThreadInfo(threadIds);
            for (ThreadInfo info : threadInfos) {
                if (info != null) {
                    Thread.State state = info.getThreadState();
                    stateCounts.put(state, stateCounts.get(state) + 1);
                }
            }

            for (Map.Entry<Thread.State, Integer> entry : stateCounts.entrySet()) {
                MetricsManager.setGauge("jvm.threads.state", 
                    Map.of("state", entry.getKey().name()), entry.getValue());
            }

            // Deadlock detection
            long[] deadlockedThreads = threadBean.findDeadlockedThreads();
            MetricsManager.setGauge("jvm.threads.deadlocked", 
                deadlockedThreads != null ? deadlockedThreads.length : 0);
        } catch (Exception e) {
            Log.debug("Error collecting thread metrics: " + e.getMessage());
        }
    }

    /**
     * Collect system/OS-level metrics
     */
    private static void collectSystemMetrics() {
        try {
            // Uptime
            MetricsManager.setGauge("jvm.uptime.seconds", runtimeBean.getUptime() / 1000.0);

            // Available processors
            MetricsManager.setGauge("system.cpu.count", osBean.getAvailableProcessors());

            // System load average (Unix only, returns -1 on Windows)
            double loadAverage = osBean.getSystemLoadAverage();
            if (loadAverage >= 0) {
                MetricsManager.setGauge("system.load.average.1m", loadAverage);
                // Load per CPU
                MetricsManager.setGauge("system.load.average.per_cpu", 
                    loadAverage / osBean.getAvailableProcessors());
            }

            // Try to get more detailed CPU metrics if available (com.sun.management)
            if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOsBean) {
                double processCpuLoad = sunOsBean.getProcessCpuLoad();
                double systemCpuLoad = sunOsBean.getCpuLoad();
                
                if (processCpuLoad >= 0) {
                    MetricsManager.setGauge("jvm.cpu.usage_percent", processCpuLoad * 100);
                }
                if (systemCpuLoad >= 0) {
                    MetricsManager.setGauge("system.cpu.usage_percent", systemCpuLoad * 100);
                }

                // Physical/virtual memory
                MetricsManager.setGauge("system.memory.total", sunOsBean.getTotalMemorySize());
                MetricsManager.setGauge("system.memory.free", sunOsBean.getFreeMemorySize());
                
                long totalMem = sunOsBean.getTotalMemorySize();
                long freeMem = sunOsBean.getFreeMemorySize();
                if (totalMem > 0) {
                    MetricsManager.setGauge("system.memory.usage_percent", 
                        (double) (totalMem - freeMem) / totalMem * 100);
                }
            }

            // File descriptors (Unix only)
            if (osBean instanceof com.sun.management.UnixOperatingSystemMXBean unixBean) {
                MetricsManager.setGauge("system.files.open", unixBean.getOpenFileDescriptorCount());
                MetricsManager.setGauge("system.files.max", unixBean.getMaxFileDescriptorCount());
                
                long max = unixBean.getMaxFileDescriptorCount();
                if (max > 0) {
                    MetricsManager.setGauge("system.files.usage_percent",
                        (double) unixBean.getOpenFileDescriptorCount() / max * 100);
                }
            }
        } catch (Exception e) {
            Log.debug("Error collecting system metrics: " + e.getMessage());
        }
    }

    /**
     * Collect Discord/JDA-specific metrics
     */
    private static void collectDiscordMetrics() {
        try {
            if (Bot.jda == null) {
                return;
            }

            // Single JDA instance (no sharding)
            int totalShards = 1;
            MetricsManager.setGauge("discord.shards.total", totalShards);

            JDA.Status status = Bot.jda.getStatus();
            String shardId = "0";

            // Shard status
            MetricsManager.setGauge("discord.shard.status", 
                Map.of("shard", shardId, "status", status.name()), 
                status == JDA.Status.CONNECTED ? 1 : 0);

            int connectedShards = 0;
            long totalGuilds = 0;
            long totalUsers = 0;
            long totalGatewayPing = 0;
            int shardsWithPing = 0;

            if (status == JDA.Status.CONNECTED) {
                connectedShards = 1;

                // Gateway ping
                long ping = Bot.jda.getGatewayPing();
                MetricsManager.setGauge("discord.shard.gateway_ping_ms", 
                    Map.of("shard", shardId), ping);
                totalGatewayPing = ping;
                shardsWithPing = 1;

                // Guild and user counts
                int guildCount = Bot.jda.getGuilds().size();
                MetricsManager.setGauge("discord.shard.guilds", Map.of("shard", shardId), guildCount);
                totalGuilds = guildCount;

                // Cached users (not accurate for large bots with lazy loading)
                int userCount = Bot.jda.getUsers().size();
                MetricsManager.setGauge("discord.shard.users_cached", Map.of("shard", shardId), userCount);
                totalUsers = userCount;
            }

            MetricsManager.setGauge("discord.shards.connected", connectedShards);
            MetricsManager.setGauge("discord.guilds.total", totalGuilds);
            MetricsManager.setGauge("discord.users.cached_total", totalUsers);

            if (shardsWithPing > 0) {
                MetricsManager.setGauge("discord.gateway_ping.average_ms", 
                    (double) totalGatewayPing / shardsWithPing);
            }

            // Response total (if available from REST)
            // Note: JDA doesn't expose REST rate limit metrics directly,
            // but you could track this via a custom OkHttp interceptor
        } catch (Exception e) {
            Log.debug("Error collecting Discord metrics: " + e.getMessage());
        }
    }

    /**
     * Get a snapshot of current system metrics (for API consumption)
     */
    public static Map<String, Object> getSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        
        try {
            // JVM Info
            Map<String, Object> jvmInfo = new LinkedHashMap<>();
            jvmInfo.put("version", System.getProperty("java.version"));
            jvmInfo.put("vendor", System.getProperty("java.vendor"));
            jvmInfo.put("vmName", runtimeBean.getVmName());
            jvmInfo.put("vmVersion", runtimeBean.getVmVersion());
            jvmInfo.put("uptimeMs", runtimeBean.getUptime());
            jvmInfo.put("startTime", runtimeBean.getStartTime());
            snapshot.put("jvm", jvmInfo);

            // Memory
            Map<String, Object> memory = new LinkedHashMap<>();
            MemoryUsage heapUsage = memoryBean.getHeapMemoryUsage();
            memory.put("heapUsed", heapUsage.getUsed());
            memory.put("heapCommitted", heapUsage.getCommitted());
            memory.put("heapMax", heapUsage.getMax());
            memory.put("heapUsagePercent", heapUsage.getMax() > 0 
                ? (double) heapUsage.getUsed() / heapUsage.getMax() * 100 : 0);
            
            MemoryUsage nonHeapUsage = memoryBean.getNonHeapMemoryUsage();
            memory.put("nonHeapUsed", nonHeapUsage.getUsed());
            memory.put("nonHeapCommitted", nonHeapUsage.getCommitted());
            snapshot.put("memory", memory);

            // Garbage Collection
            List<Map<String, Object>> gcList = new ArrayList<>();
            for (GarbageCollectorMXBean gc : gcBeans) {
                Map<String, Object> gcInfo = new LinkedHashMap<>();
                gcInfo.put("name", gc.getName());
                gcInfo.put("collectionCount", gc.getCollectionCount());
                gcInfo.put("collectionTimeMs", gc.getCollectionTime());
                gcList.add(gcInfo);
            }
            snapshot.put("garbageCollectors", gcList);

            // Threads
            Map<String, Object> threads = new LinkedHashMap<>();
            threads.put("live", threadBean.getThreadCount());
            threads.put("daemon", threadBean.getDaemonThreadCount());
            threads.put("peak", threadBean.getPeakThreadCount());
            threads.put("totalStarted", threadBean.getTotalStartedThreadCount());
            
            long[] deadlocked = threadBean.findDeadlockedThreads();
            threads.put("deadlocked", deadlocked != null ? deadlocked.length : 0);
            
            // Thread state counts
            Map<String, Integer> states = new LinkedHashMap<>();
            ThreadInfo[] threadInfos = threadBean.getThreadInfo(threadBean.getAllThreadIds());
            for (ThreadInfo info : threadInfos) {
                if (info != null) {
                    String state = info.getThreadState().name();
                    states.put(state, states.getOrDefault(state, 0) + 1);
                }
            }
            threads.put("states", states);
            snapshot.put("threads", threads);

            // System
            Map<String, Object> system = new LinkedHashMap<>();
            system.put("availableProcessors", osBean.getAvailableProcessors());
            system.put("arch", osBean.getArch());
            system.put("osName", osBean.getName());
            system.put("osVersion", osBean.getVersion());
            
            double loadAvg = osBean.getSystemLoadAverage();
            if (loadAvg >= 0) {
                system.put("loadAverage1m", loadAvg);
            }
            
            if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOsBean) {
                double cpuLoad = sunOsBean.getProcessCpuLoad();
                if (cpuLoad >= 0) {
                    system.put("processCpuPercent", cpuLoad * 100);
                }
                double sysCpuLoad = sunOsBean.getCpuLoad();
                if (sysCpuLoad >= 0) {
                    system.put("systemCpuPercent", sysCpuLoad * 100);
                }
                system.put("totalPhysicalMemory", sunOsBean.getTotalMemorySize());
                system.put("freePhysicalMemory", sunOsBean.getFreeMemorySize());
            }
            
            if (osBean instanceof com.sun.management.UnixOperatingSystemMXBean unixBean) {
                system.put("openFileDescriptors", unixBean.getOpenFileDescriptorCount());
                system.put("maxFileDescriptors", unixBean.getMaxFileDescriptorCount());
            }
            snapshot.put("system", system);

            // Discord
            if (Bot.jda != null && Bot.jda.getStatus() == JDA.Status.CONNECTED) {
                Map<String, Object> discord = new LinkedHashMap<>();
                discord.put("totalShards", 1);
                
                long ping = Bot.jda.getGatewayPing();
                int guildCount = Bot.jda.getGuilds().size();
                int userCount = Bot.jda.getUsers().size();
                
                List<Map<String, Object>> shards = new ArrayList<>();
                Map<String, Object> shardInfo = new LinkedHashMap<>();
                shardInfo.put("id", 0);
                shardInfo.put("status", Bot.jda.getStatus().name());
                shardInfo.put("gatewayPingMs", ping);
                shardInfo.put("guilds", guildCount);
                shardInfo.put("usersCached", userCount);
                shards.add(shardInfo);
                
                discord.put("connectedShards", 1);
                discord.put("totalGuilds", guildCount);
                discord.put("averageGatewayPingMs", ping);
                discord.put("shards", shards);
                snapshot.put("discord", discord);
            }

            snapshot.put("timestamp", System.currentTimeMillis());
            snapshot.put("lastCollectionTime", lastCollectionTime);

        } catch (Exception e) {
            Log.error("Error creating system metrics snapshot: " + e.getMessage());
            snapshot.put("error", e.getMessage());
        }

        return snapshot;
    }

    /**
     * Get memory pools information
     */
    public static List<Map<String, Object>> getMemoryPools() {
        List<Map<String, Object>> pools = new ArrayList<>();
        
        for (MemoryPoolMXBean pool : memoryPoolBeans) {
            Map<String, Object> poolInfo = new LinkedHashMap<>();
            poolInfo.put("name", pool.getName());
            poolInfo.put("type", pool.getType().name());
            
            MemoryUsage usage = pool.getUsage();
            if (usage != null) {
                poolInfo.put("used", usage.getUsed());
                poolInfo.put("committed", usage.getCommitted());
                poolInfo.put("max", usage.getMax());
                if (usage.getMax() > 0) {
                    poolInfo.put("usagePercent", (double) usage.getUsed() / usage.getMax() * 100);
                }
            }
            
            MemoryUsage peakUsage = pool.getPeakUsage();
            if (peakUsage != null) {
                poolInfo.put("peakUsed", peakUsage.getUsed());
            }
            
            pools.add(poolInfo);
        }
        
        return pools;
    }

    /**
     * Get detailed thread information
     */
    public static List<Map<String, Object>> getThreadDetails() {
        List<Map<String, Object>> threadList = new ArrayList<>();
        
        ThreadInfo[] threadInfos = threadBean.dumpAllThreads(true, true);
        for (ThreadInfo info : threadInfos) {
            if (info == null) continue;
            
            Map<String, Object> threadInfo = new LinkedHashMap<>();
            threadInfo.put("id", info.getThreadId());
            threadInfo.put("name", info.getThreadName());
            threadInfo.put("state", info.getThreadState().name());
            threadInfo.put("blockedCount", info.getBlockedCount());
            threadInfo.put("blockedTimeMs", info.getBlockedTime());
            threadInfo.put("waitedCount", info.getWaitedCount());
            threadInfo.put("waitedTimeMs", info.getWaitedTime());
            
            if (info.getLockName() != null) {
                threadInfo.put("lockName", info.getLockName());
                threadInfo.put("lockOwnerId", info.getLockOwnerId());
                threadInfo.put("lockOwnerName", info.getLockOwnerName());
            }
            
            // CPU time if available
            if (threadBean.isThreadCpuTimeSupported()) {
                long cpuTime = threadBean.getThreadCpuTime(info.getThreadId());
                if (cpuTime >= 0) {
                    threadInfo.put("cpuTimeMs", cpuTime / 1_000_000);
                }
            }
            
            // Stack trace (top 5 frames)
            StackTraceElement[] stackTrace = info.getStackTrace();
            if (stackTrace.length > 0) {
                List<String> frames = new ArrayList<>();
                for (int i = 0; i < Math.min(5, stackTrace.length); i++) {
                    frames.add(stackTrace[i].toString());
                }
                threadInfo.put("stackTrace", frames);
            }
            
            threadList.add(threadInfo);
        }
        
        // Sort by CPU time descending
        threadList.sort((a, b) -> {
            Long cpuA = (Long) a.getOrDefault("cpuTimeMs", 0L);
            Long cpuB = (Long) b.getOrDefault("cpuTimeMs", 0L);
            return cpuB.compareTo(cpuA);
        });
        
        return threadList;
    }

    /**
     * Trigger garbage collection (use sparingly!)
     */
    public static void triggerGC() {
        Log.info("Triggering garbage collection...");
        System.gc();
    }

    /**
     * Sanitize metric name for use as a key
     */
    private static String sanitizeMetricName(String name) {
        return name.toLowerCase()
            .replaceAll("[^a-z0-9]", "_")
            .replaceAll("_+", "_")
            .replaceAll("^_|_$", "");
    }

    /**
     * Shutdown the collector
     */
    public static void shutdown() {
        try {
            scheduler.shutdown();
            if (!scheduler.awaitTermination(10, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
            Log.info("SystemMetricsCollector shutdown completed");
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
