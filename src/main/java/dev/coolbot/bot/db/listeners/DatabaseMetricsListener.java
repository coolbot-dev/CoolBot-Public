package dev.coolbot.bot.db.listeners;

import com.mongodb.event.CommandFailedEvent;
import com.mongodb.event.CommandStartedEvent;
import com.mongodb.event.CommandSucceededEvent;
import com.mongodb.event.CommandListener;
import dev.coolbot.bot.db.objects.metrics.DatabaseOperationEvent;
import dev.coolbot.bot.managers.MetricsManager;
import dev.coolbot.bot.utils.Log;
import org.bson.BsonDocument;
import org.bson.BsonValue;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MongoDB Command Listener that automatically tracks database operations
 */
public class DatabaseMetricsListener implements CommandListener {
    
    // Map to track operation start times by request ID (thread-safe)
    private static final Map<Integer, Long> operationStartTimes = new ConcurrentHashMap<>();
    
    // Map to store command information by request ID for later retrieval
    private static final Map<Integer, CommandInfo> commandInfoMap = new ConcurrentHashMap<>();
    
    // Track operations in progress to prevent recursion
    private static final Set<Integer> operationsInProgress = ConcurrentHashMap.newKeySet();
    
    // Inner class to store command information
    private static class CommandInfo {
        String commandName;
        BsonDocument command;
        String databaseName;
        
        CommandInfo(String commandName, BsonDocument command, String databaseName) {
            this.commandName = commandName;
            this.command = command;
            this.databaseName = databaseName;
        }
    }
    
    // Collections to skip (metrics collections to prevent recursion)
    private static final Set<String> SKIP_COLLECTIONS = Set.of(
        "metrics_events",
        "metrics_counters",
        "metrics_timers",
        "metrics_gauges",
        "user_analytics",
        "guild_analytics",
        "guildactivity"
    );

    @Override
    public void commandStarted(CommandStartedEvent event) {
        try {
            String commandName = event.getCommandName();
            BsonDocument command = event.getCommand();
            String databaseName = event.getDatabaseName();
            
            // Skip if this is a metrics operation (prevent recursion)
            if (isMetricsOperation(commandName, command, databaseName)) {
                return;
            }
            
            // Use requestId to track operations
            int requestId = event.getRequestId();
            long startTime = System.nanoTime();
            
            // Store start time and command info
            operationStartTimes.put(requestId, startTime);
            commandInfoMap.put(requestId, new CommandInfo(commandName, command, databaseName));
            
            // Mark operation as in progress
            operationsInProgress.add(requestId);
            
        } catch (Exception e) {
            // Silently fail to avoid disrupting database operations
            Log.debug("Error in commandStarted: " + e.getMessage());
        }
    }

    @Override
    public void commandSucceeded(CommandSucceededEvent event) {
        try {
            // Get requestId to correlate with started event
            int requestId = event.getRequestId();
            
            // Get command info and start time
            CommandInfo commandInfo = commandInfoMap.remove(requestId);
            Long startTime = operationStartTimes.remove(requestId);
            
            if (commandInfo == null || startTime == null) {
                // Operation wasn't tracked (might have been skipped)
                return;
            }
            
            String commandName = commandInfo.commandName;
            BsonDocument command = commandInfo.command;
            String databaseName = commandInfo.databaseName;
            
            // Skip if this is a metrics operation
            if (isMetricsOperation(commandName, command, databaseName)) {
                return;
            }
            
            // Calculate execution time
            long executionTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            
            // Remove from in-progress set
            operationsInProgress.remove(requestId);
            
            // Extract operation details
            String collection = extractCollection(commandName, command);
            String operationType = mapCommandToOperationType(commandName);
            
            // Skip if collection is in skip list
            if (collection != null && SKIP_COLLECTIONS.contains(collection)) {
                return;
            }
            
            // Try to extract documents affected, but don't fail if response can't be read
            // Note: For read operations and cursor operations, we skip response parsing entirely
            // as cursor responses contain BSON types that can't be safely accessed
            Long documentsAffected = null;
            String cmdLower = commandName.toLowerCase();
            // Skip response parsing for read operations and cursor operations
            boolean shouldSkipResponse = cmdLower.equals("find") || 
                                        cmdLower.equals("aggregate") || 
                                        cmdLower.equals("count") || 
                                        cmdLower.equals("distinct") ||
                                        cmdLower.equals("getmore") ||
                                        cmdLower.equals("getMore") ||
                                        cmdLower.equals("killcursors") ||
                                        cmdLower.equals("killCursors");
            
            if (!shouldSkipResponse) {
                // Only try to read response for write operations (insert/update/delete)
                try {
                    BsonDocument response = event.getResponse();
                    if (response != null) {
                        documentsAffected = extractDocumentsAffected(commandName, response);
                    }
                } catch (Exception e) {
                    // Response might contain BSON types we can't safely access
                    // This is fine - we'll just skip document count
                    // Suppress known BSON parsing errors that are expected for certain response types
                    String errorMsg = e.getMessage();
                    if (errorMsg != null) {
                        boolean isExpectedError = errorMsg.contains("out of bounds") ||
                                                 errorMsg.contains("not null-terminated") ||
                                                 errorMsg.contains("unknown BSON type") ||
                                                 errorMsg.contains("tBatch");
                        if (!isExpectedError) {
                            Log.debug("Could not read response for document count: " + errorMsg);
                        }
                    }
                }
            }
            
            // Create database operation event
            DatabaseOperationEvent dbEvent = new DatabaseOperationEvent(operationType, collection);
            dbEvent.setExecutionTimeMs(executionTimeMs);
            dbEvent.setSuccess(true);
            dbEvent.setDocumentsAffected(documentsAffected);
            dbEvent.setFilter(sanitizeFilter(command, commandName));
            
            // Add useful metadata
            dbEvent.addMetadata("database", databaseName);
            dbEvent.addMetadata("commandName", commandName);
            if (documentsAffected != null) {
                dbEvent.addMetadata("documentsAffected", documentsAffected);
            }
            
            // Extract and add common search criteria from filter to metadata for easier querying
            Map<String, Object> filter = dbEvent.getFilter();
            if (filter != null) {
                // Extract common search fields
                if (filter.containsKey("snowflakeID")) {
                    dbEvent.addMetadata("searchSnowflakeID", filter.get("snowflakeID"));
                }
                if (filter.containsKey("userID")) {
                    dbEvent.addMetadata("searchUserID", filter.get("userID"));
                }
                if (filter.containsKey("guildID")) {
                    dbEvent.addMetadata("searchGuildID", filter.get("guildID"));
                }
                if (filter.containsKey("gameID")) {
                    dbEvent.addMetadata("searchGameID", filter.get("gameID"));
                }
                if (filter.containsKey("messageID")) {
                    dbEvent.addMetadata("searchMessageID", filter.get("messageID"));
                }
                if (filter.containsKey("rosterId")) {
                    dbEvent.addMetadata("searchRosterId", filter.get("rosterId"));
                }
                if (filter.containsKey("trackrToken")) {
                    dbEvent.addMetadata("searchTrackrToken", "***REDACTED***");
                }
                // Add filter summary (first few keys) for quick reference
                if (!filter.isEmpty()) {
                    String filterSummary = filter.keySet().stream()
                        .limit(5)
                        .reduce((a, b) -> a + ", " + b)
                        .orElse("");
                    if (filter.size() > 5) {
                        filterSummary += " (+" + (filter.size() - 5) + " more)";
                    }
                    dbEvent.addMetadata("filterKeys", filterSummary);
                }
            }
            
            // Store event asynchronously
            MetricsManager.storeDatabaseEvent(dbEvent);
            
        } catch (Exception e) {
            // Silently fail to avoid disrupting database operations
            // Suppress all errors - BSON parsing errors are expected for certain response types
        }
    }

    @Override
    public void commandFailed(CommandFailedEvent event) {
        try {
            // Get requestId to correlate with started event
            int requestId = event.getRequestId();
            
            // Get command info and start time
            CommandInfo commandInfo = commandInfoMap.remove(requestId);
            Long startTime = operationStartTimes.remove(requestId);
            
            if (commandInfo == null || startTime == null) {
                // Operation wasn't tracked (might have been skipped)
                return;
            }
            
            String commandName = commandInfo.commandName;
            BsonDocument command = commandInfo.command;
            String databaseName = commandInfo.databaseName;
            
            // Skip if this is a metrics operation
            if (isMetricsOperation(commandName, command, databaseName)) {
                return;
            }
            
            // Calculate execution time
            long executionTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            
            // Remove from in-progress set
            operationsInProgress.remove(requestId);
            
            // Extract operation details
            String collection = extractCollection(commandName, command);
            String operationType = mapCommandToOperationType(commandName);
            
            // Skip if collection is in skip list
            if (collection != null && SKIP_COLLECTIONS.contains(collection)) {
                return;
            }
            
            // Create database operation event
            DatabaseOperationEvent dbEvent = new DatabaseOperationEvent(operationType, collection);
            dbEvent.setExecutionTimeMs(executionTimeMs);
            dbEvent.setSuccess(false);
            String errorMessage = event.getThrowable() != null ? event.getThrowable().getMessage() : "Unknown error";
            dbEvent.setErrorMessage(errorMessage);
            String errorType = event.getThrowable() != null ? event.getThrowable().getClass().getSimpleName() : "Unknown";
            dbEvent.setErrorType(errorType);
            dbEvent.setFilter(sanitizeFilter(command, commandName));
            
            // Add useful metadata
            dbEvent.addMetadata("database", databaseName);
            dbEvent.addMetadata("commandName", commandName);
            if (event.getThrowable() != null) {
                dbEvent.addMetadata("errorClass", event.getThrowable().getClass().getName());
            }
            
            // Extract and add common search criteria from filter to metadata for easier querying
            Map<String, Object> filter = dbEvent.getFilter();
            if (filter != null) {
                // Extract common search fields
                if (filter.containsKey("snowflakeID")) {
                    dbEvent.addMetadata("searchSnowflakeID", filter.get("snowflakeID"));
                }
                if (filter.containsKey("userID")) {
                    dbEvent.addMetadata("searchUserID", filter.get("userID"));
                }
                if (filter.containsKey("guildID")) {
                    dbEvent.addMetadata("searchGuildID", filter.get("guildID"));
                }
                if (filter.containsKey("gameID")) {
                    dbEvent.addMetadata("searchGameID", filter.get("gameID"));
                }
                if (filter.containsKey("messageID")) {
                    dbEvent.addMetadata("searchMessageID", filter.get("messageID"));
                }
                if (filter.containsKey("rosterId")) {
                    dbEvent.addMetadata("searchRosterId", filter.get("rosterId"));
                }
                if (filter.containsKey("trackrToken")) {
                    dbEvent.addMetadata("searchTrackrToken", "***REDACTED***");
                }
                // Add filter summary (first few keys) for quick reference
                if (!filter.isEmpty()) {
                    String filterSummary = filter.keySet().stream()
                        .limit(5)
                        .reduce((a, b) -> a + ", " + b)
                        .orElse("");
                    if (filter.size() > 5) {
                        filterSummary += " (+" + (filter.size() - 5) + " more)";
                    }
                    dbEvent.addMetadata("filterKeys", filterSummary);
                }
            }
            
            // Store event asynchronously
            MetricsManager.storeDatabaseEvent(dbEvent);
            
        } catch (Exception e) {
            // Silently fail to avoid disrupting database operations
            Log.debug("Error in commandFailed: " + e.getMessage());
        }
    }
    
    private boolean isMetricsOperation(String commandName, BsonDocument command, String databaseName) {
        // Check if operation is on a metrics collection
        String collection = extractCollection(commandName, command);
        return collection != null && SKIP_COLLECTIONS.contains(collection);
    }
    
    private String extractCollection(String commandName, BsonDocument command) {
        // Most MongoDB commands have the collection name as a direct field
        BsonValue collection = command.get(commandName);
        if (collection != null && collection.isString()) {
            return collection.asString().getValue();
        }
        
        // For aggregate, the collection is in the pipeline or as the command name
        if ("aggregate".equals(commandName)) {
            collection = command.get("aggregate");
            if (collection != null && collection.isString()) {
                return collection.asString().getValue();
            }
        }
        
        // For findAndModify, the collection is in the command
        if ("findAndModify".equals(commandName) || "findandmodify".equals(commandName)) {
            collection = command.get("findAndModify");
            if (collection == null) {
                collection = command.get("findandmodify");
            }
            if (collection != null && collection.isString()) {
                return collection.asString().getValue();
            }
        }
        
        return null;
    }
    
    private String mapCommandToOperationType(String commandName) {
        switch (commandName.toLowerCase()) {
            case "find":
            case "aggregate":
            case "count":
            case "distinct":
                return "find";
            case "insert":
            case "insertone":
            case "insertmany":
                return "insert";
            case "update":
            case "updateone":
            case "updatemany":
            case "replaceone":
            case "findandmodify":
            case "findandupdate":
            case "findandreplace":
                return "update";
            case "delete":
            case "deleteone":
            case "deletemany":
            case "findoneanddelete":
                return "delete";
            default:
                return commandName.toLowerCase();
        }
    }
    
    private Long extractDocumentsAffected(String commandName, BsonDocument response) {
        if (response == null) {
            return null;
        }
        
        // Never try to parse find/aggregate responses - they contain cursor structures
        // with BSON types that can't be safely accessed
        String cmdLower = commandName.toLowerCase();
        if ("find".equals(cmdLower) || "aggregate".equals(cmdLower) || 
            "count".equals(cmdLower) || "distinct".equals(cmdLower)) {
            return null;
        }
        
        try {
            // Only try to access the "n" field for write operations
            // Use containsKey to check existence before accessing
            if (!response.containsKey("n")) {
                return null;
            }
            
            BsonValue n = response.get("n");
            if (n == null) {
                return null;
            }
            
            // Safely extract integer value
            if (n.isInt32()) {
                return (long) n.asInt32().getValue();
            }
            if (n.isInt64()) {
                return n.asInt64().getValue();
            }
            if (n.isNumber()) {
                // Fallback for other numeric types
                try {
                    return n.asNumber().longValue();
                } catch (Exception e) {
                    return null;
                }
            }
        } catch (Exception e) {
            // If we encounter any errors parsing the response, just return null
            // It's better to skip document count than to crash
            Log.debug("Error extracting documents affected from response: " + e.getMessage());
        }
        
        return null;
    }
    
    private Map<String, Object> sanitizeFilter(BsonDocument command, String commandName) {
        Map<String, Object> filter = new HashMap<>();
        
        try {
            // Extract filter/query from command
            // For find operations: "filter" field
            // For findOneAndReplace/findAndModify: "query" field
            // For update operations: "filter" or "q" field
            BsonValue filterValue = command.get("filter");
            if (filterValue == null) {
                filterValue = command.get("query");
            }
            if (filterValue == null) {
                filterValue = command.get("q");
            }
            
            if (filterValue != null && filterValue.isDocument()) {
                BsonDocument filterDoc = filterValue.asDocument();
                
                // Sanitize sensitive fields
                for (Map.Entry<String, BsonValue> entry : filterDoc.entrySet()) {
                    String key = entry.getKey();
                    BsonValue value = entry.getValue();
                    
                    // Skip sensitive fields
                    if (isSensitiveField(key)) {
                        filter.put(key, "***REDACTED***");
                    } else {
                        // Convert value to Java object (simplified)
                        filter.put(key, valueToString(value));
                    }
                }
            }
            
            // For findOneAndReplace/findAndModify operations, also check the replacement document
            // which contains the full document being replaced, including snowflakeID
            if (commandName != null && (commandName.equals("findAndModify") || commandName.equals("findandmodify"))) {
                // Try to extract snowflakeID from replacement document
                BsonValue updateValue = command.get("update");
                if (updateValue == null) {
                    updateValue = command.get("replacement");
                }
                if (updateValue != null && updateValue.isDocument()) {
                    BsonDocument updateDoc = updateValue.asDocument();
                    
                    // Extract common identifier fields from replacement document
                    BsonValue snowflakeID = updateDoc.get("snowflakeID");
                    if (snowflakeID != null && snowflakeID.isString()) {
                        // Add to filter if not already present (this is what we're updating)
                        if (!filter.containsKey("snowflakeID")) {
                            filter.put("snowflakeID", snowflakeID.asString().getValue());
                        }
                    }
                    // Also check for gameID
                    BsonValue gameID = updateDoc.get("gameID");
                    if (gameID != null && gameID.isString()) {
                        if (!filter.containsKey("gameID")) {
                            filter.put("gameID", gameID.asString().getValue());
                        }
                    }
                    // Check for userID in replacement document
                    BsonValue userID = updateDoc.get("userID");
                    if (userID != null && userID.isString()) {
                        if (!filter.containsKey("userID")) {
                            filter.put("userID", userID.asString().getValue());
                        }
                    }
                }
            }
        } catch (Exception e) {
            // If we can't parse the filter, just store a placeholder
            filter.put("_parseError", "Unable to parse filter: " + e.getMessage());
        }
        
        return filter;
    }
    
    private boolean isSensitiveField(String fieldName) {
        String lower = fieldName.toLowerCase();
        // Use same patterns as MetricsEventUtils for consistency
        String[] sensitivePatterns = {
            "password", "token", "secret", "apikey", "api_key", "auth", "credential",
            "bearer", "authorization", "session", "cookie"
        };
        for (String pattern : sensitivePatterns) {
            if (lower.contains(pattern)) {
                return true;
            }
        }
        return false;
    }
    
    private String valueToString(BsonValue value) {
        if (value == null) {
            return null;
        }
        
        try {
            switch (value.getBsonType()) {
                case STRING:
                    return value.asString().getValue();
                case INT32:
                    return String.valueOf(value.asInt32().getValue());
                case INT64:
                    return String.valueOf(value.asInt64().getValue());
                case DOUBLE:
                    return String.valueOf(value.asDouble().getValue());
                case BOOLEAN:
                    return String.valueOf(value.asBoolean().getValue());
                case NULL:
                    return null;
                case OBJECT_ID:
                    return value.asObjectId().getValue().toString();
                case DATE_TIME:
                    return String.valueOf(value.asDateTime().getValue());
                case ARRAY:
                    // For arrays, return a summary (first few items)
                    org.bson.BsonArray array = value.asArray();
                    if (array.size() == 0) {
                        return "[]";
                    }
                    StringBuilder sb = new StringBuilder("[");
                    int limit = Math.min(3, array.size());
                    for (int i = 0; i < limit; i++) {
                        if (i > 0) sb.append(", ");
                        String item = valueToString(array.get(i));
                        if (item != null && item.length() > 50) {
                            item = item.substring(0, 50) + "...";
                        }
                        sb.append(item);
                    }
                    if (array.size() > limit) {
                        sb.append(" (+").append(array.size() - limit).append(" more)");
                    }
                    sb.append("]");
                    return sb.toString();
                default:
                    // For other types, try to get string representation
                    String str = value.toString();
                    // Limit length to prevent huge values
                    if (str.length() > 200) {
                        return str.substring(0, 200) + "... (truncated)";
                    }
                    return str;
            }
        } catch (Exception e) {
            // If we can't convert, return a safe placeholder
            return "[unable to parse value]";
        }
    }
}

