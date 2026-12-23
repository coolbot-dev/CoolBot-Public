package dev.coolbot.bot.db.objects.metrics;

import java.util.Map;

/**
 * Event representing a database operation
 */
public class DatabaseOperationEvent extends MetricsEvent {
    private String operationType; // find, insert, update, delete, aggregate, etc.
    private String collection;
    private Map<String, Object> filter; // Sanitized filter criteria
    private Long documentsAffected;
    private long executionTimeMs;
    private boolean success;
    private String errorMessage;
    private String errorType;

    public DatabaseOperationEvent() {
        super("DATABASE_OPERATION");
    }

    public DatabaseOperationEvent(String operationType, String collection) {
        super("DATABASE_OPERATION");
        this.operationType = operationType;
        this.collection = collection;
        this.success = false; // Default to false until operation completes
    }

    // Getters
    public String getOperationType() {
        return operationType;
    }

    public String getCollection() {
        return collection;
    }

    public Map<String, Object> getFilter() {
        return filter;
    }

    public Long getDocumentsAffected() {
        return documentsAffected;
    }

    public long getExecutionTimeMs() {
        return executionTimeMs;
    }

    public boolean isSuccess() {
        return success;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public String getErrorType() {
        return errorType;
    }

    // Setters
    public void setOperationType(String operationType) {
        this.operationType = operationType;
    }

    public void setCollection(String collection) {
        this.collection = collection;
    }

    public void setFilter(Map<String, Object> filter) {
        this.filter = filter;
    }

    public void setDocumentsAffected(Long documentsAffected) {
        this.documentsAffected = documentsAffected;
    }

    public void setExecutionTimeMs(long executionTimeMs) {
        this.executionTimeMs = executionTimeMs;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public void setErrorType(String errorType) {
        this.errorType = errorType;
    }
}

