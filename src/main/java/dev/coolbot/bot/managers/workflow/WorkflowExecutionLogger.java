package dev.coolbot.bot.managers.workflow;

import com.google.gson.Gson;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.WorkflowExecutionLog;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

/**
 * Service for logging workflow executions to the database.
 */
public class WorkflowExecutionLogger {
    
    private static final String LOGS_COLLECTION = "workflow_execution_logs";
    private static final Gson gson = GsonUtils.getGson();
    
    /**
     * Creates a new execution log entry.
     */
    public static WorkflowExecutionLog createLog(String snowflakeID, String guildId, String triggerUserId, String triggerType, int version) {
        WorkflowExecutionLog log = new WorkflowExecutionLog(snowflakeID, guildId, triggerUserId);
        // Note: triggerType and version are not stored in WorkflowExecutionLog currently
        // They can be added as fields if needed
        return log;
    }
    
    /**
     * Saves an execution log to the database.
     */
    public static void saveLog(WorkflowExecutionLog log) {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(LOGS_COLLECTION);
            Document doc = Document.parse(gson.toJson(log));
            collection.insertOne(doc);
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.error("Failed to save workflow execution log", e);
        }
    }
    
    /**
     * Updates an existing execution log in the database.
     * Uses upsert to create the document if it doesn't exist.
     */
    public static void updateLog(WorkflowExecutionLog log) {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(LOGS_COLLECTION);
            Document doc = Document.parse(gson.toJson(log));
            collection.replaceOne(
                new Document("executionId", log.getExecutionId()),
                doc,
                new com.mongodb.client.model.ReplaceOptions().upsert(true)
            );
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.error("Failed to update workflow execution log", e);
        }
    }
    
    /**
     * Finalizes and saves an execution log with end time and status.
     */
    public static void finalizeLog(WorkflowExecutionLog log, String status, String errorMessage) {
        long endTime = System.currentTimeMillis();
        long startTime = log.getTriggeredAt();
        long durationMs = endTime - startTime;
        log.setExecutionTimeMs(durationMs);
        
        // Set status enum
        WorkflowExecutionLog.ExecutionStatus statusEnum = WorkflowExecutionLog.ExecutionStatus.SUCCESS;
        if ("error".equals(status)) {
            statusEnum = WorkflowExecutionLog.ExecutionStatus.ERROR;
        } else if ("timeout".equals(status)) {
            statusEnum = WorkflowExecutionLog.ExecutionStatus.TIMEOUT;
        }
        log.setStatus(statusEnum);
        
        if (errorMessage != null) {
            // Store error message in error details
            WorkflowExecutionLog.ErrorDetails error = new WorkflowExecutionLog.ErrorDetails();
            error.setMessage(errorMessage);
            log.setError(error);
        }
        updateLog(log);
    }
}

