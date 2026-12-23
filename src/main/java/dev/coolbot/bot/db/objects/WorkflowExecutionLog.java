package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Represents a log entry for a workflow execution.
 * Stores execution details, block-by-block logs, and any errors.
 */
public class WorkflowExecutionLog extends DBObject {
    
    public enum ExecutionStatus {
        SUCCESS,
        ERROR,
        TIMEOUT
    }
    
    private String executionId;
    private String guildId;
    private String triggeredBy; // User ID
    private long triggeredAt;
    private ExecutionStatus status;
    private long executionTimeMs;
    private List<BlockExecutionLog> blockLogs;
    private ErrorDetails error;
    
    public WorkflowExecutionLog() {
        super(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.executionId = UUID.randomUUID().toString();
        this.blockLogs = new ArrayList<>();
        this.triggeredAt = System.currentTimeMillis();
        this.status = ExecutionStatus.SUCCESS;
    }
    
    public WorkflowExecutionLog(String snowflakeID, String guildId, String triggeredBy) {
        super(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.executionId = UUID.randomUUID().toString();
        this.snowflakeID = snowflakeID;
        this.guildId = guildId;
        this.triggeredBy = triggeredBy;
        this.blockLogs = new ArrayList<>();
        this.triggeredAt = System.currentTimeMillis();
        this.status = ExecutionStatus.SUCCESS;
    }
    
    // Getters and Setters
    public String getExecutionId() { return executionId; }
    public void setExecutionId(String executionId) { this.executionId = executionId; }
    
    public String getSnowflakeID() { return snowflakeID; }
    public WorkflowExecutionLog setSnowflakeID(String snowflakeID) { this.snowflakeID = snowflakeID; return this;}
    
    public String getGuildId() { return guildId; }
    public void setGuildId(String guildId) { this.guildId = guildId; }
    
    public String getTriggeredBy() { return triggeredBy; }
    public void setTriggeredBy(String triggeredBy) { this.triggeredBy = triggeredBy; }
    
    public long getTriggeredAt() { return triggeredAt; }
    public void setTriggeredAt(long triggeredAt) { this.triggeredAt = triggeredAt; }
    
    public ExecutionStatus getStatus() { return status; }
    public void setStatus(ExecutionStatus status) { this.status = status; }
    
    public long getExecutionTimeMs() { return executionTimeMs; }
    public void setExecutionTimeMs(long executionTimeMs) { this.executionTimeMs = executionTimeMs; }
    
    public List<BlockExecutionLog> getBlockLogs() { return blockLogs; }
    public void setBlockLogs(List<BlockExecutionLog> blockLogs) { this.blockLogs = blockLogs != null ? blockLogs : new ArrayList<>(); }
    
    public ErrorDetails getError() { return error; }
    public void setError(ErrorDetails error) { this.error = error; }
    
    /**
     * Adds a block execution log entry.
     */
    public void addBlockLog(BlockExecutionLog blockLog) {
        if (this.blockLogs == null) {
            this.blockLogs = new ArrayList<>();
        }
        this.blockLogs.add(blockLog);
    }
    
    /**
     * Nested class representing a single block execution log.
     */
    public static class BlockExecutionLog {
        private String blockId;
        private String blockType;
        private Map<String, Object> inputs; // Raw input values (before template rendering)
        private Map<String, Object> outputs;
        private Map<String, TemplateRendering> templateRenderings; // Template rendering details
        private ExecutionContext executionContext; // Available context at execution time
        private long executionTimeMs;
        private String error; // Error message if block failed
        
        public BlockExecutionLog() {
            this.inputs = new HashMap<>();
            this.outputs = new HashMap<>();
            this.templateRenderings = new HashMap<>();
        }
        
        public BlockExecutionLog(String blockId, String blockType) {
            this.blockId = blockId;
            this.blockType = blockType;
            this.inputs = new HashMap<>();
            this.outputs = new HashMap<>();
            this.templateRenderings = new HashMap<>();
        }
        
        public String getBlockId() { return blockId; }
        public void setBlockId(String blockId) { this.blockId = blockId; }
        
        public String getBlockType() { return blockType; }
        public void setBlockType(String blockType) { this.blockType = blockType; }
        
        public Map<String, Object> getInputs() { return inputs; }
        public void setInputs(Map<String, Object> inputs) { this.inputs = inputs != null ? inputs : new HashMap<>(); }
        
        public Map<String, Object> getOutputs() { return outputs; }
        public void setOutputs(Map<String, Object> outputs) { this.outputs = outputs != null ? outputs : new HashMap<>(); }
        
        public Map<String, TemplateRendering> getTemplateRenderings() { return templateRenderings; }
        public void setTemplateRenderings(Map<String, TemplateRendering> templateRenderings) { 
            this.templateRenderings = templateRenderings != null ? templateRenderings : new HashMap<>(); 
        }
        
        public ExecutionContext getExecutionContext() { return executionContext; }
        public void setExecutionContext(ExecutionContext executionContext) { this.executionContext = executionContext; }
        
        public long getExecutionTimeMs() { return executionTimeMs; }
        public void setExecutionTimeMs(long executionTimeMs) { this.executionTimeMs = executionTimeMs; }
        
        public String getError() { return error; }
        public void setError(String error) { this.error = error; }
        
        /**
         * Adds a template rendering entry for a field.
         */
        public void addTemplateRendering(String fieldName, String rawTemplate, String renderedValue) {
            if (this.templateRenderings == null) {
                this.templateRenderings = new HashMap<>();
            }
            this.templateRenderings.put(fieldName, new TemplateRendering(rawTemplate, renderedValue));
        }
    }
    
    /**
     * Represents the execution context available to a block at execution time.
     * This includes variables, user/guild/channel info, and node outputs from previous blocks.
     */
    public static class ExecutionContext {
        private Map<String, Object> user; // User context (id, name, mention)
        private Map<String, Object> guild; // Guild context (id, name)
        private Map<String, Object> channel; // Channel context (id, name, mention) - may be null
        private Map<String, Object> workflowVariables; // Workflow-scoped variables
        private Map<String, Object> globalVariables; // Global variables
        private Map<String, Object> nodeOutputs; // Outputs from previous nodes (nodeId -> outputs map)
        private Map<String, Object> loopState; // Current loop state (if in a loop) - may be null
        
        public ExecutionContext() {
            this.user = new HashMap<>();
            this.guild = new HashMap<>();
            this.channel = new HashMap<>();
            this.workflowVariables = new HashMap<>();
            this.globalVariables = new HashMap<>();
            this.nodeOutputs = new HashMap<>();
        }
        
        public Map<String, Object> getUser() { return user; }
        public void setUser(Map<String, Object> user) { this.user = user != null ? user : new HashMap<>(); }
        
        public Map<String, Object> getGuild() { return guild; }
        public void setGuild(Map<String, Object> guild) { this.guild = guild != null ? guild : new HashMap<>(); }
        
        public Map<String, Object> getChannel() { return channel; }
        public void setChannel(Map<String, Object> channel) { this.channel = channel != null ? channel : new HashMap<>(); }
        
        public Map<String, Object> getWorkflowVariables() { return workflowVariables; }
        public void setWorkflowVariables(Map<String, Object> workflowVariables) { 
            this.workflowVariables = workflowVariables != null ? workflowVariables : new HashMap<>(); 
        }
        
        public Map<String, Object> getGlobalVariables() { return globalVariables; }
        public void setGlobalVariables(Map<String, Object> globalVariables) { 
            this.globalVariables = globalVariables != null ? globalVariables : new HashMap<>(); 
        }
        
        public Map<String, Object> getNodeOutputs() { return nodeOutputs; }
        public void setNodeOutputs(Map<String, Object> nodeOutputs) { 
            this.nodeOutputs = nodeOutputs != null ? nodeOutputs : new HashMap<>(); 
        }
        
        public Map<String, Object> getLoopState() { return loopState; }
        public void setLoopState(Map<String, Object> loopState) { 
            this.loopState = loopState; // Can be null if not in a loop
        }
    }
    
    /**
     * Represents template rendering details for a single field.
     */
    public static class TemplateRendering {
        private String raw;
        private String rendered;
        
        public TemplateRendering() {}
        
        public TemplateRendering(String raw, String rendered) {
            this.raw = raw;
            this.rendered = rendered;
        }
        
        public String getRaw() { return raw; }
        public void setRaw(String raw) { this.raw = raw; }
        
        public String getRendered() { return rendered; }
        public void setRendered(String rendered) { this.rendered = rendered; }
    }
    
    /**
     * Nested class representing error details.
     */
    public static class ErrorDetails {
        private String message;
        private String stackTrace;
        private String blockId; // Block where error occurred (if applicable)
        private String blockType;
        
        public ErrorDetails() {}
        
        public ErrorDetails(String message, String stackTrace) {
            this.message = message;
            this.stackTrace = stackTrace;
        }
        
        public ErrorDetails(String message, String stackTrace, String blockId, String blockType) {
            this.message = message;
            this.stackTrace = stackTrace;
            this.blockId = blockId;
            this.blockType = blockType;
        }
        
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
        
        public String getStackTrace() { return stackTrace; }
        public void setStackTrace(String stackTrace) { this.stackTrace = stackTrace; }
        
        public String getBlockId() { return blockId; }
        public void setBlockId(String blockId) { this.blockId = blockId; }
        
        public String getBlockType() { return blockType; }
        public void setBlockType(String blockType) { this.blockType = blockType; }
    }
}

