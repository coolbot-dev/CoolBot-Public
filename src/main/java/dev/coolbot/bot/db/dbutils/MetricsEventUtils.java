package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.FindIterable;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.InsertManyOptions;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.metrics.MetricsEvent;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import java.util.*;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static com.mongodb.client.model.Filters.*;

/**
 * Utilities for storing and querying metrics events
 */
public class MetricsEventUtils {
    
    // Configuration constants
    public static final long EVENT_RETENTION_DAYS = 28; // 28 days retention
    public static final boolean STORE_REQUEST_BODY = false;
    public static final int MAX_REQUEST_BODY_SIZE = 10240; // Default: 10KB max request body size
    public static final double EVENT_SAMPLING_RATE = 1.0; // Default: 100% sampling (1.0 = 100%, 0.5 = 50%, etc.)
    public static final int EVENT_QUEUE_SIZE = 10000; // Default: 10000 events in queue
    public static final int BATCH_SIZE = 100; // Default: 100 events per batch
    public static final long FLUSH_INTERVAL_MS = 5000; // Default: 5 seconds flush interval
    
    // Batch queue for async event storage
    private static final BlockingQueue<MetricsEvent> eventQueue = new LinkedBlockingQueue<>(EVENT_QUEUE_SIZE);
    
    // Thread for processing event queue
    private static Thread eventProcessorThread;
    private static volatile boolean running = false;
    private static volatile boolean initialized = false;
    
    /**
     * Initialize metrics event system (called after database is ready)
     */
    public static void initialize() {
        if (initialized) {
            return;
        }
        
        synchronized (MetricsEventUtils.class) {
            if (initialized) {
                return;
            }
            
            try {
                // Create collection and indexes
                createCollectionAndIndexes();
                
                // Start event processor thread
                startEventProcessor();
                
                initialized = true;
                Log.info("Metrics event system initialized");
            } catch (Exception e) {
                Log.error("Failed to initialize metrics event system: " + e.getMessage());
            }
        }
    }
    
    private static void createCollectionAndIndexes() {
        try {
            // Create collection if it doesn't exist
            createCollectionIfNotExists("metrics_events");
            
            // Create indexes for efficient queries
            MongoCollection<Document> collection = Bot.database.getCollection("metrics_events");
            
            // Index on eventType for filtering by event type
            collection.createIndex(Indexes.ascending("eventType"));
            
            // Index on timestamp for time-based queries
            collection.createIndex(Indexes.descending("timestamp"));
            
            // Compound index on eventType and timestamp
            collection.createIndex(Indexes.compoundIndex(
                Indexes.ascending("eventType"),
                Indexes.descending("timestamp")
            ));
            
            // Index on endpoint for RequestEvent queries
            collection.createIndex(Indexes.ascending("normalizedEndpoint"));
            
            // Index on collection for DatabaseOperationEvent queries
            collection.createIndex(Indexes.ascending("collection"));
            
            // Index on commandName for CommandEvent queries
            collection.createIndex(Indexes.ascending("commandName"));
            
            // Index on userId for user-based queries
            collection.createIndex(Indexes.ascending("userId"));
            
            // Index on guildId for guild-based queries
            collection.createIndex(Indexes.ascending("guildId"));
            
            // Index on snowflakeID for fast lookups by ID (critical for findEventById)
            collection.createIndex(Indexes.ascending("snowflakeID"));
            
            // Index on eventId for fast lookups by eventId (fallback in findEventById)
            collection.createIndex(Indexes.ascending("eventId"));
            
            // TTL index for automatic cleanup (configurable retention)
            // Check if TTL index exists and update it if the retention period changed
            ensureTTLIndex(collection);
            
            Log.info("Metrics events collection and indexes created successfully");
            
        } catch (Exception e) {
            Log.error("Failed to create metrics events collection: " + e.getMessage());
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
    
    /**
     * Ensure TTL index exists with the correct retention period.
     * If an existing TTL index has a different expireAfterSeconds, it will be dropped and recreated.
     */
    private static void ensureTTLIndex(MongoCollection<Document> collection) {
        try {
            long expectedExpireAfterSeconds = EVENT_RETENTION_DAYS * 24 * 60 * 60;
            
            // Check existing indexes for TTL index on timestamp
            boolean ttlIndexExists = false;
            String ttlIndexName = null;
            long currentExpireAfterSeconds = -1;
            
            for (Document index : collection.listIndexes()) {
                Document key = index.get("key", Document.class);
                if (key != null && key.containsKey("timestamp")) {
                    // This is an index on timestamp
                    Object expireAfterSeconds = index.get("expireAfterSeconds");
                    if (expireAfterSeconds != null) {
                        // This is a TTL index
                        ttlIndexExists = true;
                        ttlIndexName = index.getString("name");
                        currentExpireAfterSeconds = ((Number) expireAfterSeconds).longValue();
                        break;
                    }
                }
            }
            
            if (ttlIndexExists) {
                if (currentExpireAfterSeconds == expectedExpireAfterSeconds) {
                    Log.info("TTL index already exists with correct retention period (" + EVENT_RETENTION_DAYS + " days)");
                    return;
                } else {
                    // TTL index exists but with wrong retention period - drop and recreate
                    Log.info("TTL index exists with " + (currentExpireAfterSeconds / (24 * 60 * 60)) + 
                            " days retention, updating to " + EVENT_RETENTION_DAYS + " days");
                    try {
                        collection.dropIndex(ttlIndexName);
                        Log.info("Dropped old TTL index: " + ttlIndexName);
                    } catch (Exception e) {
                        Log.warn("Failed to drop old TTL index (may not exist): " + e.getMessage());
                    }
                }
            }
            
            // Create or recreate TTL index with correct retention period
            IndexOptions ttlOptions = new IndexOptions()
                .expireAfter(expectedExpireAfterSeconds, TimeUnit.SECONDS)
                .name("timestamp_ttl_" + EVENT_RETENTION_DAYS + "d");
            collection.createIndex(Indexes.ascending("timestamp"), ttlOptions);
            Log.info("Created TTL index with " + EVENT_RETENTION_DAYS + " days retention (" + 
                    expectedExpireAfterSeconds + " seconds)");
            
        } catch (Exception e) {
            Log.error("Failed to ensure TTL index: " + e.getMessage());
        }
    }
    
    /**
     * Store an event asynchronously (non-blocking)
     */
    public static void storeEvent(MetricsEvent event) {
        if (event == null) {
            return;
        }
        if (isDatabaseOperationEvent(event)) {
            return;
        }
        
        // Apply sampling rate (skip events based on sampling rate)
        // Only apply sampling if rate is less than 1.0 (100%)
        // Note: When EVENT_SAMPLING_RATE is 1.0 (default), this code path is not executed (expected behavior)
        // This is intentional - sampling can be enabled by changing EVENT_SAMPLING_RATE constant
        @SuppressWarnings("unused")
        boolean samplingEnabled = EVENT_SAMPLING_RATE < 1.0; // Check if sampling is enabled
        if (samplingEnabled) {
            if (Math.random() > EVENT_SAMPLING_RATE) {
                return; // Skip this event based on sampling rate
            }
        }
        
        try {
            // Add to queue (non-blocking if queue is full, event will be dropped)
            if (!eventQueue.offer(event)) {
                Log.debug("Event queue is full, dropping event: " + event.getEventType());
            }
        } catch (Exception e) {
            Log.error("Failed to queue event: " + e.getMessage());
        }
    }
    
    /**
     * Store events synchronously (blocking, for critical events)
     */
    public static void storeEventSync(MetricsEvent event) {
        if (event == null) {
            return;
        }
        if (isDatabaseOperationEvent(event)) {
            return;
        }
        
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("metrics_events");
            Document doc = Document.parse(GsonUtils.getGson().toJson(event));
            collection.insertOne(doc);
            
        } catch (Exception e) {
            Log.error("Failed to store event synchronously: " + e.getMessage());
        }
    }
    
    /**
     * Start the event processor thread
     */
    private static void startEventProcessor() {
        if (running) {
            return;
        }
        
        running = true;
        eventProcessorThread = new Thread(() -> {
            List<MetricsEvent> batch = new ArrayList<>();
            long lastFlush = System.currentTimeMillis();
            
            while (running) {
                try {
                    // Drain queue with timeout
                    MetricsEvent event = eventQueue.poll(FLUSH_INTERVAL_MS, TimeUnit.MILLISECONDS);
                    
                    if (event != null) {
                        batch.add(event);
                    }
                    
                    long now = System.currentTimeMillis();
                    boolean shouldFlush = batch.size() >= BATCH_SIZE || 
                                         (event == null && !batch.isEmpty() && (now - lastFlush) >= FLUSH_INTERVAL_MS);
                    
                    if (shouldFlush && !batch.isEmpty()) {
                        flushBatch(batch);
                        batch.clear();
                        lastFlush = now;
                    }
                    
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    Log.error("Error in event processor: " + e.getMessage());
                }
            }
            
            // Flush remaining events on shutdown
            if (!batch.isEmpty()) {
                flushBatch(batch);
            }
        }, "MetricsEventProcessor");
        
        eventProcessorThread.setDaemon(true);
        eventProcessorThread.start();
        Log.info("Metrics event processor thread started");
    }
    
    /**
     * Flush a batch of events to the database
     */
    private static void flushBatch(List<MetricsEvent> batch) {
        if (batch.isEmpty()) {
            return;
        }
        
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("metrics_events");
            List<Document> documents = new ArrayList<>();
            
            for (MetricsEvent event : batch) {
                try {
                    Document doc = Document.parse(GsonUtils.getGson().toJson(event));
                    documents.add(doc);
                } catch (Exception e) {
                    Log.error("Failed to serialize event: " + e.getMessage());
                }
            }
            
            if (!documents.isEmpty()) {
                collection.insertMany(documents, new InsertManyOptions().ordered(false));
            }
            
        } catch (Exception e) {
            Log.error("Failed to flush event batch: " + e.getMessage());
        }
    }
    
    /**
     * Stop the event processor thread
     */
    public static void stopEventProcessor() {
        running = false;
        if (eventProcessorThread != null) {
            eventProcessorThread.interrupt();
        }
    }
    
    /**
     * Query events with filters
     */
    public static List<MetricsEvent> queryEvents(String eventType, Long startTime, Long endTime, 
                                                   String endpoint, String collection, String commandName,
                                                   String userId, String guildId, int limit) {
        try {
            MongoCollection<Document> eventsCollection = Bot.database.getCollection("metrics_events");
            List<org.bson.conversions.Bson> filters = new ArrayList<>();
            
            if (eventType != null) {
                filters.add(eq("eventType", eventType));
            }
            
            if (startTime != null) {
                filters.add(gte("timestamp", startTime));
            }
            
            if (endTime != null) {
                filters.add(lte("timestamp", endTime));
            }
            
            if (endpoint != null) {
                filters.add(eq("normalizedEndpoint", endpoint));
            }
            
            if (collection != null) {
                filters.add(eq("collection", collection));
            }
            
            if (commandName != null) {
                filters.add(eq("commandName", commandName));
            }
            
            if (userId != null) {
                filters.add(eq("userId", userId));
            }
            
            if (guildId != null) {
                filters.add(eq("guildId", guildId));
            }
            
            org.bson.conversions.Bson filter = filters.isEmpty() ? new Document() : Filters.and(filters);
            
            FindIterable<Document> docs = eventsCollection.find(filter)
                .sort(com.mongodb.client.model.Sorts.descending("timestamp"))
                .limit(limit);
            
            List<MetricsEvent> events = new ArrayList<>();
            for (Document doc : docs) {
                try {
                    // Parse based on event type
                    String type = doc.getString("eventType");
                    MetricsEvent event = parseEvent(doc, type);
                    if (event != null) {
                        events.add(event);
                    }
                } catch (Exception e) {
                    Log.error("Failed to parse event: " + e.getMessage());
                }
            }
            
            return events;
            
        } catch (Exception e) {
            Log.error("Failed to query events: " + e.getMessage());
            return new ArrayList<>();
        }
    }
    
    /**
     * Parse event from document based on event type
     */
    private static MetricsEvent parseEvent(Document doc, String eventType) {
        try {
            String json = doc.toJson();
            com.google.gson.Gson gson = GsonUtils.getGson();
            
            switch (eventType) {
                case "REQUEST":
                    return gson.fromJson(json, dev.coolbot.bot.db.objects.metrics.RequestEvent.class);
                case "DATABASE_OPERATION":
                    return gson.fromJson(json, dev.coolbot.bot.db.objects.metrics.DatabaseOperationEvent.class);
                case "COMMAND":
                    return gson.fromJson(json, dev.coolbot.bot.db.objects.metrics.CommandEvent.class);
                default:
                    return gson.fromJson(json, MetricsEvent.class);
            }
        } catch (Exception e) {
            Log.error("Failed to parse event of type " + eventType + ": " + e.getMessage());
            return null;
        }
    }
    
    /**
     * Get queue size (for monitoring)
     */
    public static int getQueueSize() {
        return eventQueue.size();
    }
    
    private static boolean isDatabaseOperationEvent(MetricsEvent event) {
        return "DATABASE_OPERATION".equals(event.getEventType());
    }
    
    /**
     * Find a single event by eventId (snowflakeID)
     */
    public static MetricsEvent findEventById(String eventId) {
        if (eventId == null || eventId.isEmpty()) {
            return null;
        }
        
        try {
            MongoCollection<Document> eventsCollection = Bot.database.getCollection("metrics_events");
            Document doc = eventsCollection.find(eq("snowflakeID", eventId)).first();
            
            if (doc == null) {
                // Also try eventId field
                doc = eventsCollection.find(eq("eventId", eventId)).first();
            }
            
            if (doc == null) {
                return null;
            }
            
            String type = doc.getString("eventType");
            return parseEvent(doc, type);
            
        } catch (Exception e) {
            Log.error("Failed to find event by ID: " + e.getMessage());
            return null;
        }
    }
    
    /**
     * Clean up old events based on retention period.
     * Deletes events older than the configured retention period.
     * Also deletes events that don't have a timestamp field (orphaned/invalid documents).
     * 
     * @param maxAgeMs Maximum age in milliseconds (events older than this will be deleted)
     * @return Number of events deleted
     */
    public static long cleanupOldEvents(long maxAgeMs) {
        try {
            long cutoffTime = System.currentTimeMillis() - maxAgeMs;
            MongoCollection<Document> collection = Bot.database.getCollection("metrics_events");
            
            long totalDeleted = 0;
            int batchSize = 10000;
            
            // First, delete events without timestamp field (orphaned/invalid documents)
            long noTimestampDeleted = 0;
            boolean hasMoreNoTimestamp = true;
            while (hasMoreNoTimestamp) {
                List<Object> idsToDelete = new ArrayList<>();
                for (Document doc : collection.find(
                    Filters.or(
                        Filters.exists("timestamp", false),
                        Filters.eq("timestamp", null)
                    )
                ).limit(batchSize)) {
                    idsToDelete.add(doc.get("_id"));
                }
                
                if (idsToDelete.isEmpty()) {
                    hasMoreNoTimestamp = false;
                } else {
                    long deleted = collection.deleteMany(in("_id", idsToDelete)).getDeletedCount();
                    noTimestampDeleted += deleted;
                    totalDeleted += deleted;
                    Log.debug("Deleted batch of " + deleted + " events without timestamp (total: " + noTimestampDeleted + ")");
                    
                    if (idsToDelete.size() < batchSize) {
                        hasMoreNoTimestamp = false;
                    }
                    
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            
            if (noTimestampDeleted > 0) {
                Log.info("Deleted " + noTimestampDeleted + " events without timestamp field");
            }
            
            // Then, delete events older than cutoff time
            boolean hasMore = true;
            while (hasMore) {
                // Get a batch of IDs to delete
                List<Object> idsToDelete = new ArrayList<>();
                for (Document doc : collection.find(lt("timestamp", cutoffTime)).limit(batchSize)) {
                    idsToDelete.add(doc.get("_id"));
                }
                
                if (idsToDelete.isEmpty()) {
                    hasMore = false;
                    break;
                }
                
                // Delete the batch
                long deleted = collection.deleteMany(in("_id", idsToDelete)).getDeletedCount();
                totalDeleted += deleted;
                
                Log.debug("Deleted batch of " + deleted + " old events (total: " + totalDeleted + ")");
                
                // If we got fewer than batchSize, we're done
                if (idsToDelete.size() < batchSize) {
                    hasMore = false;
                }
                
                // Small delay to avoid overwhelming the database
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            
            if (totalDeleted > 0) {
                Log.info("Cleaned up " + totalDeleted + " metrics events (older than " + 
                        (maxAgeMs / (24 * 60 * 60 * 1000)) + " days" +
                        (noTimestampDeleted > 0 ? ", including " + noTimestampDeleted + " without timestamp" : "") + ")");
            }
            
            return totalDeleted;
            
        } catch (Exception e) {
            Log.error("Failed to cleanup old events: " + e.getMessage());
            return 0;
        }
    }
}

