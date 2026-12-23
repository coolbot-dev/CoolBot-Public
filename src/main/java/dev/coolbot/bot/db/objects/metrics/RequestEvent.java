package dev.coolbot.bot.db.objects.metrics;

import java.util.Map;

/**
 * Event representing an API request
 */
public class RequestEvent extends MetricsEvent {
    private String method;
    private String endpoint;
    private String normalizedEndpoint;
    private Map<String, String> queryParams;
    private String requestBody;
    private Integer responseCode;
    private String responseStatus;
    private String errorCode;
    private String errorMessage;
    private String errorField;
    private String userId;
    private String ip;
    private String userAgent;
    private long executionTimeMs;
    private boolean success;

    public RequestEvent() {
        super("REQUEST");
    }

    public RequestEvent(String method, String endpoint, String normalizedEndpoint) {
        super("REQUEST");
        this.method = method;
        this.endpoint = endpoint;
        this.normalizedEndpoint = normalizedEndpoint;
        this.success = false; // Default to false until response is received
    }

    // Getters
    public String getMethod() {
        return method;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public String getNormalizedEndpoint() {
        return normalizedEndpoint;
    }

    public Map<String, String> getQueryParams() {
        return queryParams;
    }

    public String getRequestBody() {
        return requestBody;
    }

    public Integer getResponseCode() {
        return responseCode;
    }

    public String getResponseStatus() {
        return responseStatus;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public String getErrorField() {
        return errorField;
    }

    public String getUserId() {
        return userId;
    }

    public String getIp() {
        return ip;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public long getExecutionTimeMs() {
        return executionTimeMs;
    }

    public boolean isSuccess() {
        return success;
    }

    // Setters
    public void setMethod(String method) {
        this.method = method;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public void setNormalizedEndpoint(String normalizedEndpoint) {
        this.normalizedEndpoint = normalizedEndpoint;
    }

    public void setQueryParams(Map<String, String> queryParams) {
        this.queryParams = queryParams;
    }

    public void setRequestBody(String requestBody) {
        this.requestBody = requestBody;
    }

    public void setResponseCode(Integer responseCode) {
        this.responseCode = responseCode;
    }

    public void setResponseStatus(String responseStatus) {
        this.responseStatus = responseStatus;
    }

    public void setErrorCode(String errorCode) {
        this.errorCode = errorCode;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public void setErrorField(String errorField) {
        this.errorField = errorField;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public void setIp(String ip) {
        this.ip = ip;
    }

    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public void setExecutionTimeMs(long executionTimeMs) {
        this.executionTimeMs = executionTimeMs;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }
}

