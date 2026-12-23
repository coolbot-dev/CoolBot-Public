package dev.coolbot.bot.api.v2.dto;

import dev.coolbot.bot.db.objects.WorkflowExecutionLog;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Dry-run trace returned by the workflow execute endpoint.
 */
public class WorkflowExecutionTraceDTO {
    private boolean dryRun;
    private boolean valid;
    private List<String> validationErrors = new ArrayList<>();
    private List<String> validationWarnings = new ArrayList<>();
    private List<String> blockingIssues = new ArrayList<>();
    private List<String> executedNodeIds = new ArrayList<>();
    private Map<String, Object> workflowVariables;
    private Map<String, Object> globalVariables;
    private Map<String, Object> nodeOutputs;
    private List<Map<String, Object>> sideEffectPreviews = new ArrayList<>();
    private List<Map<String, Object>> simulatedSideEffects = new ArrayList<>();
    private List<Map<String, Object>> liveReads = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();
    private boolean stopped;
    private String stopMessage;
    private WorkflowExecutionLog executionLog;
    private WorkflowExecutionLog.ErrorDetails error;

    public boolean isDryRun() { return dryRun; }
    public void setDryRun(boolean dryRun) { this.dryRun = dryRun; }

    public boolean isValid() { return valid; }
    public void setValid(boolean valid) { this.valid = valid; }

    public List<String> getValidationErrors() { return validationErrors; }
    public void setValidationErrors(List<String> validationErrors) { this.validationErrors = validationErrors != null ? validationErrors : new ArrayList<>(); }

    public List<String> getValidationWarnings() { return validationWarnings; }
    public void setValidationWarnings(List<String> validationWarnings) { this.validationWarnings = validationWarnings != null ? validationWarnings : new ArrayList<>(); }

    public List<String> getBlockingIssues() { return blockingIssues; }
    public void setBlockingIssues(List<String> blockingIssues) { this.blockingIssues = blockingIssues != null ? blockingIssues : new ArrayList<>(); }

    public List<String> getExecutedNodeIds() { return executedNodeIds; }
    public void setExecutedNodeIds(List<String> executedNodeIds) { this.executedNodeIds = executedNodeIds != null ? executedNodeIds : new ArrayList<>(); }

    public Map<String, Object> getWorkflowVariables() { return workflowVariables; }
    public void setWorkflowVariables(Map<String, Object> workflowVariables) { this.workflowVariables = workflowVariables; }

    public Map<String, Object> getGlobalVariables() { return globalVariables; }
    public void setGlobalVariables(Map<String, Object> globalVariables) { this.globalVariables = globalVariables; }

    public Map<String, Object> getNodeOutputs() { return nodeOutputs; }
    public void setNodeOutputs(Map<String, Object> nodeOutputs) { this.nodeOutputs = nodeOutputs; }

    public List<Map<String, Object>> getSideEffectPreviews() { return sideEffectPreviews; }
    public void setSideEffectPreviews(List<Map<String, Object>> sideEffectPreviews) {
        this.sideEffectPreviews = sideEffectPreviews != null ? sideEffectPreviews : new ArrayList<>();
        this.simulatedSideEffects = this.sideEffectPreviews;
    }

    public List<Map<String, Object>> getSimulatedSideEffects() { return simulatedSideEffects; }
    public void setSimulatedSideEffects(List<Map<String, Object>> simulatedSideEffects) {
        this.simulatedSideEffects = simulatedSideEffects != null ? simulatedSideEffects : new ArrayList<>();
        this.sideEffectPreviews = this.simulatedSideEffects;
    }

    public List<Map<String, Object>> getLiveReads() { return liveReads; }
    public void setLiveReads(List<Map<String, Object>> liveReads) { this.liveReads = liveReads != null ? liveReads : new ArrayList<>(); }

    public List<String> getWarnings() { return warnings; }
    public void setWarnings(List<String> warnings) { this.warnings = warnings != null ? warnings : new ArrayList<>(); }

    public boolean isStopped() { return stopped; }
    public void setStopped(boolean stopped) { this.stopped = stopped; }

    public String getStopMessage() { return stopMessage; }
    public void setStopMessage(String stopMessage) { this.stopMessage = stopMessage; }

    public WorkflowExecutionLog getExecutionLog() { return executionLog; }
    public void setExecutionLog(WorkflowExecutionLog executionLog) { this.executionLog = executionLog; }

    public WorkflowExecutionLog.ErrorDetails getError() { return error; }
    public void setError(WorkflowExecutionLog.ErrorDetails error) { this.error = error; }
}
