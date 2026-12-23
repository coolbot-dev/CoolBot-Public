package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.List;

/**
 * RSI Compare report. Keyed by reportId (snowflakeID).
 * Collection: rsi_compare_reports
 */
public class RsiCompareReport extends DBObject {

    private String guildId;
    private long runAt;
    private boolean success;
    private Long lastSuccessfulRunAt; // copied from config at run time
    private ReportSummary summary;
    private List<ReportRow> rows = new ArrayList<>();
    private List<PendingRoleChange> pendingRoleChanges = new ArrayList<>();

    public RsiCompareReport(String reportId) {
        super(reportId);
    }

    public String getGuildId() { return guildId; }
    public void setGuildId(String guildId) { this.guildId = guildId; }

    public long getRunAt() { return runAt; }
    public void setRunAt(long runAt) { this.runAt = runAt; }

    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }

    public Long getLastSuccessfulRunAt() { return lastSuccessfulRunAt; }
    public void setLastSuccessfulRunAt(Long lastSuccessfulRunAt) { this.lastSuccessfulRunAt = lastSuccessfulRunAt; }

    public ReportSummary getSummary() { return summary; }
    public void setSummary(ReportSummary summary) { this.summary = summary; }

    public List<ReportRow> getRows() { return rows != null ? rows : new ArrayList<>(); }
    public void setRows(List<ReportRow> rows) { this.rows = rows != null ? rows : new ArrayList<>(); }

    public List<PendingRoleChange> getPendingRoleChanges() { return pendingRoleChanges != null ? pendingRoleChanges : new ArrayList<>(); }
    public void setPendingRoleChanges(List<PendingRoleChange> pendingRoleChanges) { this.pendingRoleChanges = pendingRoleChanges != null ? pendingRoleChanges : new ArrayList<>(); }

    /** A staged role change (add or remove) awaiting approval. */
    public static class PendingRoleChange {
        private String discordUserId;
        private String discordUserName;
        private String discordRoleId;
        private String roleName;
        private String action; // "add" | "remove"
        private String rsiRank;
        private String reason; // e.g. "engagement 1.2 < 10 (min required)", "not main org", "meets criteria"

        public String getDiscordUserId() { return discordUserId; }
        public void setDiscordUserId(String discordUserId) { this.discordUserId = discordUserId; }
        public String getDiscordUserName() { return discordUserName; }
        public void setDiscordUserName(String discordUserName) { this.discordUserName = discordUserName; }
        public String getDiscordRoleId() { return discordRoleId; }
        public void setDiscordRoleId(String discordRoleId) { this.discordRoleId = discordRoleId; }
        public String getRoleName() { return roleName; }
        public void setRoleName(String roleName) { this.roleName = roleName; }
        public String getAction() { return action; }
        public void setAction(String action) { this.action = action; }
        public String getRsiRank() { return rsiRank; }
        public void setRsiRank(String rsiRank) { this.rsiRank = rsiRank; }
        public String getReason() { return reason; }
        public void setReason(String reason) { this.reason = reason; }
    }

    public static class ReportSummary {
        private int perfect;
        private int wrongRole;
        private int nameMismatch;
        private int rsiOnly;
        private int discordOnly;

        public int getPerfect() { return perfect; }
        public void setPerfect(int perfect) { this.perfect = perfect; }

        public int getWrongRole() { return wrongRole; }
        public void setWrongRole(int wrongRole) { this.wrongRole = wrongRole; }

        public int getNameMismatch() { return nameMismatch; }
        public void setNameMismatch(int nameMismatch) { this.nameMismatch = nameMismatch; }

        public int getRsiOnly() { return rsiOnly; }
        public void setRsiOnly(int rsiOnly) { this.rsiOnly = rsiOnly; }

        public int getDiscordOnly() { return discordOnly; }
        public void setDiscordOnly(int discordOnly) { this.discordOnly = discordOnly; }
    }

    public static class ReportRow {
        private String status; // perfect, wrong_role, name_mismatch, rsi_only, discord_only
        private String discordId;
        private String discordName;
        private String discordGlobalName;
        private String discordAvatarUrl;
        private String rsiHandle;
        private String rsiRank;
        /** RSI member/citizen id from data-member-id (for extension setRank API). */
        private String rsiMemberId;
        private String orgStatus; // main, affiliate
        private String visibility; // visible, hidden, redacted
        private double engagementScore;
        private boolean verified;
        /** Discord role names that are in the configured rank mappings and that this member has. Empty for rsi_only rows. */
        private List<String> discordConfiguredRoleNames;
        /** When set (e.g. "Not in RSI org"), indicates this row is flagged in the report (e.g. rank roles will be/were removed). */
        private String reportFlag;
        /** True when this Discord member has the Activity Monitor inactive role (so "Ignore inactive" can filter). */
        private boolean hasInactiveRole;
        /** Rank name this member should have by engagement (highest rule whose minEngagementScore they meet). Set by display run. */
        private String suggestedRank;

        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }

        public String getDiscordId() { return discordId; }
        public void setDiscordId(String discordId) { this.discordId = discordId; }

        public String getDiscordName() { return discordName; }
        public void setDiscordName(String discordName) { this.discordName = discordName; }

        public String getDiscordGlobalName() { return discordGlobalName; }
        public void setDiscordGlobalName(String discordGlobalName) { this.discordGlobalName = discordGlobalName; }

        public String getDiscordAvatarUrl() { return discordAvatarUrl; }
        public void setDiscordAvatarUrl(String discordAvatarUrl) { this.discordAvatarUrl = discordAvatarUrl; }

        public String getRsiHandle() { return rsiHandle; }
        public void setRsiHandle(String rsiHandle) { this.rsiHandle = rsiHandle; }

        public String getRsiRank() { return rsiRank; }
        public void setRsiRank(String rsiRank) { this.rsiRank = rsiRank; }

        public String getRsiMemberId() { return rsiMemberId; }
        public void setRsiMemberId(String rsiMemberId) { this.rsiMemberId = rsiMemberId; }

        public String getOrgStatus() { return orgStatus; }
        public void setOrgStatus(String orgStatus) { this.orgStatus = orgStatus; }

        public String getVisibility() { return visibility; }
        public void setVisibility(String visibility) { this.visibility = visibility; }

        public double getEngagementScore() { return engagementScore; }
        public void setEngagementScore(double engagementScore) { this.engagementScore = engagementScore; }

        public boolean isVerified() { return verified; }
        public void setVerified(boolean verified) { this.verified = verified; }

        public List<String> getDiscordConfiguredRoleNames() { return discordConfiguredRoleNames != null ? discordConfiguredRoleNames : new ArrayList<>(); }
        public void setDiscordConfiguredRoleNames(List<String> discordConfiguredRoleNames) { this.discordConfiguredRoleNames = discordConfiguredRoleNames != null ? discordConfiguredRoleNames : new ArrayList<>(); }

        public String getReportFlag() { return reportFlag; }
        public void setReportFlag(String reportFlag) { this.reportFlag = reportFlag; }

        public boolean isHasInactiveRole() { return hasInactiveRole; }
        public void setHasInactiveRole(boolean hasInactiveRole) { this.hasInactiveRole = hasInactiveRole; }

        public String getSuggestedRank() { return suggestedRank; }
        public void setSuggestedRank(String suggestedRank) { this.suggestedRank = suggestedRank; }
    }
}
