package dev.coolbot.bot.api.v2.dto;

import dev.coolbot.bot.api.v1.dataobject.SimpleTrackr;
import dev.coolbot.bot.db.objects.TrackrKill;

import java.util.List;

/**
 * Lightweight DTO for trackr killer statistics in V2 API
 */
public class TrackrSummaryDTO {
    private String userId;
    private String username;
    private String avatarUrl;
    private int totalKillsPU;
    private int totalKillsMonthPU;
    private int totalKillsAC;
    private int totalKillsMonthAC;
    private String mostKilledName;
    private Integer mostKilledCount;
    private String mostKilledOrgName;
    private Integer mostKilledOrgCount;
    
    public TrackrSummaryDTO(String userId, String username, String avatarUrl, List<TrackrKill> kills) {
        this.userId = userId;
        this.username = username;
        this.avatarUrl = avatarUrl;
        
        // Calculate stats using SimpleTrackr
        SimpleTrackr trackr = new SimpleTrackr(kills);
        this.totalKillsPU = trackr.getTotalKillsPU();
        this.totalKillsMonthPU = trackr.getTotalKillsMonthPU();
        this.totalKillsAC = trackr.getTotalKillsAC();
        this.totalKillsMonthAC = trackr.getTotalKillsMonthAC();
        this.mostKilledName = trackr.getMostKilledName();
        this.mostKilledCount = trackr.getMostKilledCount();
        this.mostKilledOrgName = trackr.getMostKilledOrgName();
        this.mostKilledOrgCount = trackr.getMostKilledOrgCount();
    }
    
    // Getters
    public String getUserId() { return userId; }
    public String getUsername() { return username; }
    public String getAvatarUrl() { return avatarUrl; }
    public int getTotalKillsPU() { return totalKillsPU; }
    public int getTotalKillsMonthPU() { return totalKillsMonthPU; }
    public int getTotalKillsAC() { return totalKillsAC; }
    public int getTotalKillsMonthAC() { return totalKillsMonthAC; }
    public String getMostKilledName() { return mostKilledName; }
    public Integer getMostKilledCount() { return mostKilledCount; }
    public String getMostKilledOrgName() { return mostKilledOrgName; }
    public Integer getMostKilledOrgCount() { return mostKilledOrgCount; }
}

