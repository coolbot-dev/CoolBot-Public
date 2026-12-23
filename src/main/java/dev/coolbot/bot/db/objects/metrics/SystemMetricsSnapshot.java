package dev.coolbot.bot.db.objects.metrics;

import dev.coolbot.bot.db.objects.DBObject;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Point-in-time snapshot of system metrics for historical tracking.
 * Stored periodically for dashboard time-series visualization.
 */
public class SystemMetricsSnapshot extends DBObject {
    
    private long timestamp;
    
    // JVM Memory
    private long heapUsed;
    private long heapMax;
    private long heapCommitted;
    private double heapUsagePercent;
    private long nonHeapUsed;
    private long nonHeapCommitted;
    
    // Garbage Collection (deltas since last snapshot)
    private long gcCollections;
    private long gcPauseTimeMs;
    private double gcPauseAvgMs;
    
    // Threads
    private int threadCount;
    private int threadDaemonCount;
    private int threadPeakCount;
    private int threadsBlocked;
    private int threadsWaiting;
    private int threadsRunnable;
    private int deadlockedThreads;
    
    // CPU
    private double processCpuPercent;
    private double systemCpuPercent;
    private double loadAverage1m;
    
    // System
    private long openFileDescriptors;
    private long maxFileDescriptors;
    private long systemMemoryTotal;
    private long systemMemoryFree;
    
    // Discord
    private int discordShards;
    private int discordShardsConnected;
    private long discordGuilds;
    private double discordPingAvgMs;
    private long discordPingMinMs;
    private long discordPingMaxMs;
    
    // Per-shard pings (stored as JSON-serializable map)
    private Map<String, Long> shardPings;
    
    // Uptime
    private long uptimeMs;
    
    public SystemMetricsSnapshot() {
        super(UUID.randomUUID().toString());
        this.timestamp = System.currentTimeMillis();
        this.shardPings = new HashMap<>();
    }
    
    // Builder-style setters for fluent API
    public SystemMetricsSnapshot setTimestamp(long timestamp) {
        this.timestamp = timestamp;
        return this;
    }
    
    public SystemMetricsSnapshot setHeapUsed(long heapUsed) {
        this.heapUsed = heapUsed;
        return this;
    }
    
    public SystemMetricsSnapshot setHeapMax(long heapMax) {
        this.heapMax = heapMax;
        return this;
    }
    
    public SystemMetricsSnapshot setHeapCommitted(long heapCommitted) {
        this.heapCommitted = heapCommitted;
        return this;
    }
    
    public SystemMetricsSnapshot setHeapUsagePercent(double heapUsagePercent) {
        this.heapUsagePercent = heapUsagePercent;
        return this;
    }
    
    public SystemMetricsSnapshot setNonHeapUsed(long nonHeapUsed) {
        this.nonHeapUsed = nonHeapUsed;
        return this;
    }
    
    public SystemMetricsSnapshot setNonHeapCommitted(long nonHeapCommitted) {
        this.nonHeapCommitted = nonHeapCommitted;
        return this;
    }
    
    public SystemMetricsSnapshot setGcCollections(long gcCollections) {
        this.gcCollections = gcCollections;
        return this;
    }
    
    public SystemMetricsSnapshot setGcPauseTimeMs(long gcPauseTimeMs) {
        this.gcPauseTimeMs = gcPauseTimeMs;
        return this;
    }
    
    public SystemMetricsSnapshot setGcPauseAvgMs(double gcPauseAvgMs) {
        this.gcPauseAvgMs = gcPauseAvgMs;
        return this;
    }
    
    public SystemMetricsSnapshot setThreadCount(int threadCount) {
        this.threadCount = threadCount;
        return this;
    }
    
    public SystemMetricsSnapshot setThreadDaemonCount(int threadDaemonCount) {
        this.threadDaemonCount = threadDaemonCount;
        return this;
    }
    
    public SystemMetricsSnapshot setThreadPeakCount(int threadPeakCount) {
        this.threadPeakCount = threadPeakCount;
        return this;
    }
    
    public SystemMetricsSnapshot setThreadsBlocked(int threadsBlocked) {
        this.threadsBlocked = threadsBlocked;
        return this;
    }
    
    public SystemMetricsSnapshot setThreadsWaiting(int threadsWaiting) {
        this.threadsWaiting = threadsWaiting;
        return this;
    }
    
    public SystemMetricsSnapshot setThreadsRunnable(int threadsRunnable) {
        this.threadsRunnable = threadsRunnable;
        return this;
    }
    
    public SystemMetricsSnapshot setDeadlockedThreads(int deadlockedThreads) {
        this.deadlockedThreads = deadlockedThreads;
        return this;
    }
    
    public SystemMetricsSnapshot setProcessCpuPercent(double processCpuPercent) {
        this.processCpuPercent = processCpuPercent;
        return this;
    }
    
    public SystemMetricsSnapshot setSystemCpuPercent(double systemCpuPercent) {
        this.systemCpuPercent = systemCpuPercent;
        return this;
    }
    
    public SystemMetricsSnapshot setLoadAverage1m(double loadAverage1m) {
        this.loadAverage1m = loadAverage1m;
        return this;
    }
    
    public SystemMetricsSnapshot setOpenFileDescriptors(long openFileDescriptors) {
        this.openFileDescriptors = openFileDescriptors;
        return this;
    }
    
    public SystemMetricsSnapshot setMaxFileDescriptors(long maxFileDescriptors) {
        this.maxFileDescriptors = maxFileDescriptors;
        return this;
    }
    
    public SystemMetricsSnapshot setSystemMemoryTotal(long systemMemoryTotal) {
        this.systemMemoryTotal = systemMemoryTotal;
        return this;
    }
    
    public SystemMetricsSnapshot setSystemMemoryFree(long systemMemoryFree) {
        this.systemMemoryFree = systemMemoryFree;
        return this;
    }
    
    public SystemMetricsSnapshot setDiscordShards(int discordShards) {
        this.discordShards = discordShards;
        return this;
    }
    
    public SystemMetricsSnapshot setDiscordShardsConnected(int discordShardsConnected) {
        this.discordShardsConnected = discordShardsConnected;
        return this;
    }
    
    public SystemMetricsSnapshot setDiscordGuilds(long discordGuilds) {
        this.discordGuilds = discordGuilds;
        return this;
    }
    
    public SystemMetricsSnapshot setDiscordPingAvgMs(double discordPingAvgMs) {
        this.discordPingAvgMs = discordPingAvgMs;
        return this;
    }
    
    public SystemMetricsSnapshot setDiscordPingMinMs(long discordPingMinMs) {
        this.discordPingMinMs = discordPingMinMs;
        return this;
    }
    
    public SystemMetricsSnapshot setDiscordPingMaxMs(long discordPingMaxMs) {
        this.discordPingMaxMs = discordPingMaxMs;
        return this;
    }
    
    public SystemMetricsSnapshot setShardPings(Map<String, Long> shardPings) {
        this.shardPings = shardPings != null ? new HashMap<>(shardPings) : new HashMap<>();
        return this;
    }
    
    public SystemMetricsSnapshot addShardPing(int shardId, long pingMs) {
        this.shardPings.put(String.valueOf(shardId), pingMs);
        return this;
    }
    
    public SystemMetricsSnapshot setUptimeMs(long uptimeMs) {
        this.uptimeMs = uptimeMs;
        return this;
    }
    
    // Getters
    public long getTimestamp() { return timestamp; }
    public long getHeapUsed() { return heapUsed; }
    public long getHeapMax() { return heapMax; }
    public long getHeapCommitted() { return heapCommitted; }
    public double getHeapUsagePercent() { return heapUsagePercent; }
    public long getNonHeapUsed() { return nonHeapUsed; }
    public long getNonHeapCommitted() { return nonHeapCommitted; }
    public long getGcCollections() { return gcCollections; }
    public long getGcPauseTimeMs() { return gcPauseTimeMs; }
    public double getGcPauseAvgMs() { return gcPauseAvgMs; }
    public int getThreadCount() { return threadCount; }
    public int getThreadDaemonCount() { return threadDaemonCount; }
    public int getThreadPeakCount() { return threadPeakCount; }
    public int getThreadsBlocked() { return threadsBlocked; }
    public int getThreadsWaiting() { return threadsWaiting; }
    public int getThreadsRunnable() { return threadsRunnable; }
    public int getDeadlockedThreads() { return deadlockedThreads; }
    public double getProcessCpuPercent() { return processCpuPercent; }
    public double getSystemCpuPercent() { return systemCpuPercent; }
    public double getLoadAverage1m() { return loadAverage1m; }
    public long getOpenFileDescriptors() { return openFileDescriptors; }
    public long getMaxFileDescriptors() { return maxFileDescriptors; }
    public long getSystemMemoryTotal() { return systemMemoryTotal; }
    public long getSystemMemoryFree() { return systemMemoryFree; }
    public int getDiscordShards() { return discordShards; }
    public int getDiscordShardsConnected() { return discordShardsConnected; }
    public long getDiscordGuilds() { return discordGuilds; }
    public double getDiscordPingAvgMs() { return discordPingAvgMs; }
    public long getDiscordPingMinMs() { return discordPingMinMs; }
    public long getDiscordPingMaxMs() { return discordPingMaxMs; }
    public Map<String, Long> getShardPings() { return shardPings; }
    public long getUptimeMs() { return uptimeMs; }
    
    /**
     * Convert to map for API response
     */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new HashMap<>();
        map.put("timestamp", timestamp);
        
        // Memory
        Map<String, Object> memory = new HashMap<>();
        memory.put("heapUsed", heapUsed);
        memory.put("heapMax", heapMax);
        memory.put("heapCommitted", heapCommitted);
        memory.put("heapUsagePercent", heapUsagePercent);
        memory.put("nonHeapUsed", nonHeapUsed);
        memory.put("nonHeapCommitted", nonHeapCommitted);
        map.put("memory", memory);
        
        // GC
        Map<String, Object> gc = new HashMap<>();
        gc.put("collections", gcCollections);
        gc.put("pauseTimeMs", gcPauseTimeMs);
        gc.put("pauseAvgMs", gcPauseAvgMs);
        map.put("gc", gc);
        
        // Threads
        Map<String, Object> threads = new HashMap<>();
        threads.put("count", threadCount);
        threads.put("daemon", threadDaemonCount);
        threads.put("peak", threadPeakCount);
        threads.put("blocked", threadsBlocked);
        threads.put("waiting", threadsWaiting);
        threads.put("runnable", threadsRunnable);
        threads.put("deadlocked", deadlockedThreads);
        map.put("threads", threads);
        
        // CPU
        Map<String, Object> cpu = new HashMap<>();
        cpu.put("processPercent", processCpuPercent);
        cpu.put("systemPercent", systemCpuPercent);
        cpu.put("loadAverage1m", loadAverage1m);
        map.put("cpu", cpu);
        
        // System
        Map<String, Object> system = new HashMap<>();
        system.put("openFileDescriptors", openFileDescriptors);
        system.put("maxFileDescriptors", maxFileDescriptors);
        system.put("memoryTotal", systemMemoryTotal);
        system.put("memoryFree", systemMemoryFree);
        map.put("system", system);
        
        // Discord
        Map<String, Object> discord = new HashMap<>();
        discord.put("shards", discordShards);
        discord.put("shardsConnected", discordShardsConnected);
        discord.put("guilds", discordGuilds);
        discord.put("pingAvgMs", discordPingAvgMs);
        discord.put("pingMinMs", discordPingMinMs);
        discord.put("pingMaxMs", discordPingMaxMs);
        discord.put("shardPings", shardPings);
        map.put("discord", discord);
        
        map.put("uptimeMs", uptimeMs);
        
        return map;
    }
}
