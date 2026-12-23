package dev.coolbot.bot.db.objects;

import dev.coolbot.bot.services.rsi.RsiMember;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-guild RSI Compare configuration. Key: guildId.
 * Collection: rsi_compare_config
 */
public class RsiCompareConfig extends DBObject {

    private String guildId;
    private String orgSlug;
    private boolean syncNicknameOnLink = false;
    private int maxPages = 10;
    private int matchingThresholdPercent = 65;
    private String affiliateRoleId;
    private String storedHtml;
    private long storedHtmlAt;
    /** Parsed roster from storedHtml; updated on upload and when set_rank/kick actions are applied. Avoids re-parsing HTML every compare. */
    private List<RsiMember> storedRoster;
    private long storedRosterAt;
    private Map<String, String> roleMappings = new HashMap<>();
    /** RSI rank id -> display name from org admin titles page (for setRank API). Filled by "Refresh rank mappings" via extension. */
    private Map<String, String> rankMappings = new HashMap<>();
    private Map<String, RoleRule> roleRules = new HashMap<>();
    /** When true, RSI roster (admin HTML) is source of truth: role rules (auto promote/demote, main org, engagement) are ignored; wrong_role is fixed by applying the role that matches the member's RSI rank. When false, config is source of truth and role rules apply. Deprecated in favour of sourceOfTruth; kept for backward compatibility. */
    private boolean rsiRosterAsSourceOfTruth = false;
    /** Source of truth for role assignment: "rsi_roster" | "engagement" | "lifecycle". When lifecycle, Compare does not apply role changes; Lifecycle applies them when its gates are met. If null/blank, effective value is derived from rsiRosterAsSourceOfTruth (true -> rsi_roster, false -> engagement). */
    private String sourceOfTruth;
    /** When true and engagement is source of truth: only members who appear in the RSI org roster are considered for role rules (discord_only rows are skipped). Ignored when RSI roster is source of truth. */
    private boolean requireRsiOrgMembership = false;
    private Long lastSuccessfulRunAt;

    public boolean isSyncNicknameOnLink() { return syncNicknameOnLink; }
    public void setSyncNicknameOnLink(boolean syncNicknameOnLink) { this.syncNicknameOnLink = syncNicknameOnLink; }

    public Map<String, RoleRule> getRoleRules() { return roleRules != null ? roleRules : new HashMap<>(); }
    public void setRoleRules(Map<String, RoleRule> roleRules) { this.roleRules = roleRules != null ? roleRules : new HashMap<>(); }

    public static class RoleRule {
        private boolean autoPromote;
        private boolean autoDemote;
        private boolean requireMainOrg;
        private double minEngagementScore;

        public boolean isAutoPromote() { return autoPromote; }
        public void setAutoPromote(boolean autoPromote) { this.autoPromote = autoPromote; }
        public boolean isAutoDemote() { return autoDemote; }
        public void setAutoDemote(boolean autoDemote) { this.autoDemote = autoDemote; }
        public boolean isRequireMainOrg() { return requireMainOrg; }
        public void setRequireMainOrg(boolean requireMainOrg) { this.requireMainOrg = requireMainOrg; }
        public double getMinEngagementScore() { return minEngagementScore; }
        public void setMinEngagementScore(double minEngagementScore) { this.minEngagementScore = minEngagementScore; }
    }

    public RsiCompareConfig(String guildId) {
        super(guildId);
        this.guildId = guildId;
        if (maxPages < 1) maxPages = 10;
        if (maxPages > 50) maxPages = 50;
        if (matchingThresholdPercent < 0) matchingThresholdPercent = 0;
        if (matchingThresholdPercent > 100) matchingThresholdPercent = 100;
    }

    public String getGuildId() { return guildId; }
    public void setGuildId(String guildId) { this.guildId = guildId; }

    public String getOrgSlug() { return orgSlug; }
    public void setOrgSlug(String orgSlug) { this.orgSlug = orgSlug; }

    public int getMaxPages() {
        if (maxPages < 1) return 10;
        if (maxPages > 50) return 50;
        return maxPages;
    }
    public void setMaxPages(int maxPages) {
        this.maxPages = Math.max(1, Math.min(50, maxPages));
    }

    public int getMatchingThresholdPercent() {
        if (matchingThresholdPercent < 0) return 0;
        if (matchingThresholdPercent > 100) return 100;
        return matchingThresholdPercent;
    }
    public void setMatchingThresholdPercent(int matchingThresholdPercent) {
        this.matchingThresholdPercent = Math.max(0, Math.min(100, matchingThresholdPercent));
    }

    public String getAffiliateRoleId() { return affiliateRoleId; }
    public void setAffiliateRoleId(String affiliateRoleId) { this.affiliateRoleId = affiliateRoleId; }

    /** Optional. When set, affiliates (members without main org) use this rank for role mapping and rules instead of their actual RSI rank. */
    private String affiliateRankLabel;
    public String getAffiliateRankLabel() { return affiliateRankLabel; }
    public void setAffiliateRankLabel(String affiliateRankLabel) { this.affiliateRankLabel = affiliateRankLabel; }


    public String getStoredHtml() { return storedHtml; }
    public void setStoredHtml(String storedHtml) { this.storedHtml = storedHtml; }

    public long getStoredHtmlAt() { return storedHtmlAt; }
    public void setStoredHtmlAt(long storedHtmlAt) { this.storedHtmlAt = storedHtmlAt; }

    public List<RsiMember> getStoredRoster() { return storedRoster != null ? storedRoster : new ArrayList<>(); }
    public void setStoredRoster(List<RsiMember> storedRoster) { this.storedRoster = storedRoster != null ? storedRoster : new ArrayList<>(); }
    public long getStoredRosterAt() { return storedRosterAt; }
    public void setStoredRosterAt(long storedRosterAt) { this.storedRosterAt = storedRosterAt; }

    public Map<String, String> getRoleMappings() { return roleMappings != null ? roleMappings : new HashMap<>(); }
    public void setRoleMappings(Map<String, String> roleMappings) { this.roleMappings = roleMappings != null ? roleMappings : new HashMap<>(); }

    public Map<String, String> getRankMappings() { return rankMappings != null ? rankMappings : new HashMap<>(); }
    public void setRankMappings(Map<String, String> rankMappings) { this.rankMappings = rankMappings != null ? rankMappings : new HashMap<>(); }

    public boolean isRsiRosterAsSourceOfTruth() { return rsiRosterAsSourceOfTruth; }
    public void setRsiRosterAsSourceOfTruth(boolean rsiRosterAsSourceOfTruth) { this.rsiRosterAsSourceOfTruth = rsiRosterAsSourceOfTruth; }

    /** Returns the effective source of truth: sourceOfTruth if set and non-blank, else "rsi_roster" when rsiRosterAsSourceOfTruth is true, else "engagement". */
    public String getSourceOfTruthEffective() {
        if (sourceOfTruth != null && !sourceOfTruth.isBlank()) {
            String normalized = sourceOfTruth.trim().toLowerCase();
            if ("rsi_roster".equals(normalized) || "engagement".equals(normalized) || "lifecycle".equals(normalized)) {
                return normalized;
            }
        }
        return rsiRosterAsSourceOfTruth ? "rsi_roster" : "engagement";
    }

    public String getSourceOfTruth() { return sourceOfTruth; }
    public void setSourceOfTruth(String sourceOfTruth) { this.sourceOfTruth = sourceOfTruth; }

    public boolean isRequireRsiOrgMembership() { return requireRsiOrgMembership; }
    public void setRequireRsiOrgMembership(boolean requireRsiOrgMembership) { this.requireRsiOrgMembership = requireRsiOrgMembership; }

    public Long getLastSuccessfulRunAt() { return lastSuccessfulRunAt; }
    public void setLastSuccessfulRunAt(Long lastSuccessfulRunAt) { this.lastSuccessfulRunAt = lastSuccessfulRunAt; }

    public boolean isStoredHtmlExpired(int expiryDays) {
        if (storedHtml == null || storedHtml.isBlank()) return true;
        long cutoff = System.currentTimeMillis() - (expiryDays * 24L * 60 * 60 * 1000);
        return storedHtmlAt < cutoff;
    }
}
