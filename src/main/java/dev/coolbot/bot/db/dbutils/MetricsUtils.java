package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.FindIterable;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.IndexOptions;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.util.MetricsCounter;
import dev.coolbot.bot.db.objects.util.MetricsTimer;
import dev.coolbot.bot.db.objects.util.MetricsGauge;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import static com.mongodb.client.model.Filters.*;

/**
 * MongoDB utilities for metrics data operations
 */
public class MetricsUtils {

    // In-memory cache for frequently accessed metrics
    private static final Map<String, MetricsCounter> counterCache = new ConcurrentHashMap<>();
    private static final Map<String, MetricsTimer> timerCache = new ConcurrentHashMap<>();
    private static final Map<String, MetricsGauge> gaugeCache = new ConcurrentHashMap<>();

    static {
        // Create collections and indexes on startup
        createCollectionsAndIndexes();
    }

    private static void createCollectionsAndIndexes() {
        try {
            // Create collections if they don't exist
            createCollectionIfNotExists("metrics_counters");
            createCollectionIfNotExists("metrics_timers");
            createCollectionIfNotExists("metrics_gauges");

            // Create indexes for better query performance
            MongoCollection<Document> counters = Bot.database.getCollection("metrics_counters");
            counters.createIndex(Indexes.ascending("metricName"));
            counters.createIndex(Indexes.ascending("lastUpdated"));
            counters.createIndex(Indexes.compoundIndex(
                Indexes.ascending("metricName"),
                Indexes.ascending("lastUpdated")
            ));

            MongoCollection<Document> timers = Bot.database.getCollection("metrics_timers");
            timers.createIndex(Indexes.ascending("metricName"));
            timers.createIndex(Indexes.ascending("lastUpdated"));
            timers.createIndex(Indexes.compoundIndex(
                Indexes.ascending("metricName"),
                Indexes.ascending("lastUpdated")
            ));

            MongoCollection<Document> gauges = Bot.database.getCollection("metrics_gauges");
            gauges.createIndex(Indexes.ascending("metricName"));
            gauges.createIndex(Indexes.ascending("lastUpdated"));
            gauges.createIndex(Indexes.compoundIndex(
                Indexes.ascending("metricName"),
                Indexes.ascending("lastUpdated")
            ));

            Log.info("Metrics collections and indexes created successfully");

        } catch (Exception e) {
            Log.error("Failed to create metrics collections: " + e.getMessage());
        }
    }

    private static void createCollectionIfNotExists(String collectionName) {
        try {
            // Check if collection exists
            for (String name : Bot.database.listCollectionNames()) {
                if (name.equals(collectionName)) {
                    Log.info("Collection " + collectionName + " already exists, skipping creation");
                    return;
                }
            }
            // Collection doesn't exist, create it
            Bot.database.createCollection(collectionName);
            Log.info("Created collection: " + collectionName);
        } catch (Exception e) {
            Log.error("Failed to create collection " + collectionName + ": " + e.getMessage());
        }
    }

    // Counter Operations
    public static MetricsCounter getOrCreateCounter(String metricName, Map<String, String> tags) {
        String key = generateCacheKey(metricName, tags);
        return counterCache.computeIfAbsent(key, k -> {
            MetricsCounter counter = findCounterById(key);
            if (counter == null) {
                counter = new MetricsCounter(metricName, tags);
                counter.updateSelf();
            }
            return counter;
        });
    }

    public static void incrementCounter(String metricName, Map<String, String> tags) {
        incrementCounter(metricName, tags, 1);
    }

    public static void incrementCounter(String metricName, Map<String, String> tags, long amount) {
        MetricsCounter counter = getOrCreateCounter(metricName, tags);
        counter.increment(amount);
        counter.updateSelf();
    }

    public static MetricsCounter findCounterById(String snowflakeId) {
        MongoCollection<Document> collection = Bot.database.getCollection("metrics_counters");
        Document doc = collection.find(eq("snowflakeID", snowflakeId)).first();
        if (doc != null) {
            return GsonUtils.getGson().fromJson(doc.toJson(), MetricsCounter.class);
        }
        return null;
    }

    // Timer Operations
    public static MetricsTimer getOrCreateTimer(String metricName, Map<String, String> tags) {
        String key = generateCacheKey(metricName, tags);
        return timerCache.computeIfAbsent(key, k -> {
            MetricsTimer timer = findTimerById(key);
            if (timer == null) {
                timer = new MetricsTimer(metricName, tags);
                timer.updateSelf();
            }
            return timer;
        });
    }

    public static void recordTimer(String metricName, Map<String, String> tags, long durationMs) {
        MetricsTimer timer = getOrCreateTimer(metricName, tags);
        timer.record(durationMs);
        timer.updateSelf();
    }

    public static MetricsTimer findTimerById(String snowflakeId) {
        MongoCollection<Document> collection = Bot.database.getCollection("metrics_timers");
        Document doc = collection.find(eq("snowflakeID", snowflakeId)).first();
        if (doc != null) {
            return GsonUtils.getGson().fromJson(doc.toJson(), MetricsTimer.class);
        }
        return null;
    }

    // Gauge Operations
    public static MetricsGauge getOrCreateGauge(String metricName, Map<String, String> tags) {
        String key = generateCacheKey(metricName, tags);
        return gaugeCache.computeIfAbsent(key, k -> {
            MetricsGauge gauge = findGaugeById(key);
            if (gauge == null) {
                gauge = new MetricsGauge(metricName, tags);
                gauge.updateSelf();
            }
            return gauge;
        });
    }

    public static void setGaugeValue(String metricName, Map<String, String> tags, double value) {
        MetricsGauge gauge = getOrCreateGauge(metricName, tags);
        gauge.setValue(value);
        gauge.updateSelf();
    }

    public static MetricsGauge findGaugeById(String snowflakeId) {
        MongoCollection<Document> collection = Bot.database.getCollection("metrics_gauges");
        Document doc = collection.find(eq("snowflakeID", snowflakeId)).first();
        if (doc != null) {
            return GsonUtils.getGson().fromJson(doc.toJson(), MetricsGauge.class);
        }
        return null;
    }

    // Query Operations
    public static List<MetricsCounter> getAllCounters() {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("metrics_counters");
            FindIterable<Document> docs = collection.find();
            List<MetricsCounter> counters = new ArrayList<>();
            for (Document doc : docs) {
                counters.add(GsonUtils.getGson().fromJson(doc.toJson(), MetricsCounter.class));
            }
            return counters;
        } catch (Exception e) {
            Log.error("Failed to get all counters: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    public static List<MetricsTimer> getAllTimers() {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("metrics_timers");
            FindIterable<Document> docs = collection.find();
            List<MetricsTimer> timers = new ArrayList<>();
            for (Document doc : docs) {
                timers.add(GsonUtils.getGson().fromJson(doc.toJson(), MetricsTimer.class));
            }
            return timers;
        } catch (Exception e) {
            Log.error("Failed to get all timers: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    public static List<MetricsGauge> getAllGauges() {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("metrics_gauges");
            FindIterable<Document> docs = collection.find();
            List<MetricsGauge> gauges = new ArrayList<>();
            for (Document doc : docs) {
                gauges.add(GsonUtils.getGson().fromJson(doc.toJson(), MetricsGauge.class));
            }
            return gauges;
        } catch (Exception e) {
            Log.error("Failed to get all gauges: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    public static List<MetricsCounter> getCountersByName(String metricName) {
        MongoCollection<Document> collection = Bot.database.getCollection("metrics_counters");
        FindIterable<Document> docs = collection.find(eq("metricName", metricName));
        List<MetricsCounter> counters = new ArrayList<>();
        for (Document doc : docs) {
            counters.add(GsonUtils.getGson().fromJson(doc.toJson(), MetricsCounter.class));
        }
        return counters;
    }

    public static List<MetricsTimer> getTimersByName(String metricName) {
        MongoCollection<Document> collection = Bot.database.getCollection("metrics_timers");
        FindIterable<Document> docs = collection.find(eq("metricName", metricName));
        List<MetricsTimer> timers = new ArrayList<>();
        for (Document doc : docs) {
            timers.add(GsonUtils.getGson().fromJson(doc.toJson(), MetricsTimer.class));
        }
        return timers;
    }

    // Data Cleanup
    public static void cleanupOldMetrics(long maxAgeMs) {
        long cutoffTime = System.currentTimeMillis() - maxAgeMs;

        // Clean up old counters
        MongoCollection<Document> counters = Bot.database.getCollection("metrics_counters");
        counters.deleteMany(lt("lastUpdated", cutoffTime));

        // Clean up old timers
        MongoCollection<Document> timers = Bot.database.getCollection("metrics_timers");
        timers.deleteMany(lt("lastUpdated", cutoffTime));

        // Clean up old gauges
        MongoCollection<Document> gauges = Bot.database.getCollection("metrics_gauges");
        gauges.deleteMany(lt("lastUpdated", cutoffTime));

        // Clear caches
        counterCache.clear();
        timerCache.clear();
        gaugeCache.clear();

        Log.info("Cleaned up metrics older than " + maxAgeMs + "ms");
    }

    private static String generateCacheKey(String metricName, Map<String, String> tags) {
        StringBuilder key = new StringBuilder(metricName);
        if (tags != null && !tags.isEmpty()) {
            tags.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> key.append(":").append(entry.getKey()).append("=").append(entry.getValue()));
        }
        return key.toString();
    }

    // Cache management
    public static void clearCache() {
        counterCache.clear();
        timerCache.clear();
        gaugeCache.clear();
        Log.info("Metrics cache cleared");
    }

    public static Map<String, Object> getCacheStats() {
        return Map.of(
            "cachedCounters", counterCache.size(),
            "cachedTimers", timerCache.size(),
            "cachedGauges", gaugeCache.size(),
            "totalCached", counterCache.size() + timerCache.size() + gaugeCache.size()
        );
    }
}

