package dev.coolbot.bot.db.objects.metrics;

import java.util.List;
import java.util.Map;

/**
 * Event representing a command execution
 */
public class CommandEvent extends MetricsEvent {
    private String commandName;
    private String fullCommandName;
    private String category;
    private String guildId;
    private String userId;
    private String channelId;
    private List<Map<String, Object>> options; // List of {name, type, value} maps
    private long executionTimeMs;
    private boolean success;
    private String errorType;
    private String errorMessage;
    private String stackTrace; // Truncated stack trace

    public CommandEvent() {
        super("COMMAND");
    }

    public CommandEvent(String commandName, String fullCommandName, String category) {
        super("COMMAND");
        this.commandName = commandName;
        this.fullCommandName = fullCommandName;
        this.category = category;
        this.success = false; // Default to false until command completes
    }

    // Getters
    public String getCommandName() {
        return commandName;
    }

    public String getFullCommandName() {
        return fullCommandName;
    }

    public String getCategory() {
        return category;
    }

    public String getGuildId() {
        return guildId;
    }

    public String getUserId() {
        return userId;
    }

    public String getChannelId() {
        return channelId;
    }

    public List<Map<String, Object>> getOptions() {
        return options;
    }

    public long getExecutionTimeMs() {
        return executionTimeMs;
    }

    public boolean isSuccess() {
        return success;
    }

    public String getErrorType() {
        return errorType;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public String getStackTrace() {
        return stackTrace;
    }

    // Setters
    public void setCommandName(String commandName) {
        this.commandName = commandName;
    }

    public void setFullCommandName(String fullCommandName) {
        this.fullCommandName = fullCommandName;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public void setGuildId(String guildId) {
        this.guildId = guildId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public void setChannelId(String channelId) {
        this.channelId = channelId;
    }

    public void setOptions(List<Map<String, Object>> options) {
        this.options = options;
    }

    public void setExecutionTimeMs(long executionTimeMs) {
        this.executionTimeMs = executionTimeMs;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public void setErrorType(String errorType) {
        this.errorType = errorType;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public void setStackTrace(String stackTrace) {
        this.stackTrace = stackTrace;
    }
}

