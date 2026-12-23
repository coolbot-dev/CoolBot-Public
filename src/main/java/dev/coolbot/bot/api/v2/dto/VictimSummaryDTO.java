package dev.coolbot.bot.api.v2.dto;

import dev.coolbot.bot.api.v1.dataobject.SimpleVictim;
import dev.coolbot.bot.db.objects.TrackrKill;

import java.util.List;

/**
 * Lightweight DTO for trackr victim statistics in V2 API
 */
public class VictimSummaryDTO {
    private String victimName;
    private int totalDeathsPU;
    private int totalDeathsMonthPU;
    private int totalDeathsAC;
    private int totalDeathsMonthAC;
    private String mostKilledByName;
    private Integer mostKilledByCount;
    
    // Victim profile information
    private String pfpUrl;
    private String orgName;
    private String orgSlug;
    
    public VictimSummaryDTO(String victimName, List<TrackrKill> deaths) {
        this.victimName = victimName;
        
        // Calculate stats using SimpleVictim
        SimpleVictim victim = new SimpleVictim();
        for (TrackrKill kill : deaths) {
            victim.add(kill);
        }
        
        this.totalDeathsPU = victim.getTotalDeathsPU();
        this.totalDeathsMonthPU = victim.getTotalDeathMonthPU();
        this.totalDeathsAC = victim.getTotalDeathsAC();
        this.totalDeathsMonthAC = victim.getTotalDeathsMonthAc();
        this.mostKilledByName = victim.getMostKilledName();
        this.mostKilledByCount = victim.getMostKilledCount();
        
        // Extract victim profile information from the most recent kill
        if (!deaths.isEmpty()) {
            TrackrKill recentKill = deaths.get(0); // Assuming deaths are sorted by time desc
            this.pfpUrl = recentKill.getPfp_url();
            this.orgName = recentKill.getOrg_name();
            this.orgSlug = recentKill.getOrg_slug();
        }
    }
    
    // Getters
    public String getVictimName() { return victimName; }
    public int getTotalDeathsPU() { return totalDeathsPU; }
    public int getTotalDeathsMonthPU() { return totalDeathsMonthPU; }
    public int getTotalDeathsAC() { return totalDeathsAC; }
    public int getTotalDeathsMonthAC() { return totalDeathsMonthAC; }
    public String getMostKilledByName() { return mostKilledByName; }
    public Integer getMostKilledByCount() { return mostKilledByCount; }
    public String getPfpUrl() { return pfpUrl; }
    public String getOrgName() { return orgName; }
    public String getOrgSlug() { return orgSlug; }
}

