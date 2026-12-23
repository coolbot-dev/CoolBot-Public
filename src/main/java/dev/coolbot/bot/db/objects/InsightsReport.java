package dev.coolbot.bot.db.objects;

import java.util.HashMap;
import java.util.Map;

/**
 * Insights report stored in collection "insights_reports".
 * Contains generated weekly/monthly reports with insights data.
 */
public class InsightsReport extends DBObject {

    private String guildId;
    private String reportType; // "WEEKLY" or "MONTHLY"
    private String periodStart; // ISO-8601 UTC date
    private String periodEnd; // ISO-8601 UTC date
    private String generatedAt; // ISO-8601 UTC timestamp
    private Map<String, Object> insightsData; // The actual insights data
    private String status; // "GENERATED", "FAILED"

    public InsightsReport() {
        super("temp_" + System.currentTimeMillis());
        this.insightsData = new HashMap<>();
    }

    public InsightsReport(String guildId, String reportType, String periodStart, String periodEnd) {
        super(guildId + "_" + reportType + "_" + periodStart);
        this.guildId = guildId;
        this.reportType = reportType;
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
        this.generatedAt = java.time.Instant.now().toString();
        this.insightsData = new HashMap<>();
        this.status = "GENERATED";
    }

    public String getGuildId() { return guildId; }
    public void setGuildId(String guildId) { this.guildId = guildId; }

    public String getReportType() { return reportType; }
    public void setReportType(String reportType) { this.reportType = reportType; }

    public String getPeriodStart() { return periodStart; }
    public void setPeriodStart(String periodStart) { this.periodStart = periodStart; }

    public String getPeriodEnd() { return periodEnd; }
    public void setPeriodEnd(String periodEnd) { this.periodEnd = periodEnd; }

    public String getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(String generatedAt) { this.generatedAt = generatedAt; }

    public Map<String, Object> getInsightsData() { return insightsData; }
    public void setInsightsData(Map<String, Object> insightsData) { this.insightsData = insightsData; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
