package dev.coolbot.bot.api.v1.dto;

public class RateLimitUpdateRequest {
    private String guildId;
    private int requestsPerMinute;
    private int requestsPerHour;
    private int requestsPerDay;
    private boolean enabled;
    
    public String getGuildId() {
        return guildId;
    }
    
    public void setGuildId(String guildId) {
        this.guildId = guildId;
    }
    
    public int getRequestsPerMinute() {
        return requestsPerMinute;
    }
    
    public void setRequestsPerMinute(int requestsPerMinute) {
        this.requestsPerMinute = requestsPerMinute;
    }
    
    public int getRequestsPerHour() {
        return requestsPerHour;
    }
    
    public void setRequestsPerHour(int requestsPerHour) {
        this.requestsPerHour = requestsPerHour;
    }
    
    public int getRequestsPerDay() {
        return requestsPerDay;
    }
    
    public void setRequestsPerDay(int requestsPerDay) {
        this.requestsPerDay = requestsPerDay;
    }
    
    public boolean isEnabled() {
        return enabled;
    }
    
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
