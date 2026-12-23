package dev.coolbot.bot.services.rsi;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.RsiCompareConfig;
import dev.coolbot.bot.db.objects.RsiCompareReport;
import dev.coolbot.bot.db.objects.RsiLink;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.exceptions.HierarchyException;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Orchestrates RSI member list and compare logic.
 */
public class RsiCompareService {

    private static final long STORED_HTML_TTL_MS = 7L * 24 * 60 * 60 * 1000; // 7 days

    private final RsiOrgHtmlParser parser = new RsiOrgHtmlParser();
    private final RsiOrgFetcher fetcher = new RsiOrgFetcher();
    private final RsiLinkRepository rsiLinkRepo = new RsiLinkRepository();

    /** Optional listener for when a role change is applied (e.g. to emit lifecycle COMPARE_APPLIED signal). Rescued on failure. */
    private volatile CompareAppliedListener compareAppliedListener;

    public interface CompareAppliedListener {
        void onCompareApplied(Guild guild, Member member, String roleId, String action, String actorUserId);
    }

    public void setCompareAppliedListener(CompareAppliedListener listener) {
        this.compareAppliedListener = listener;
    }

    private static String normalizeSpaces(String s) {
        if (s == null) return "";
        return s.toLowerCase().trim().replaceAll("\\s+", " ");
    }

    private static String normalizeForMatching(String s) {
        if (s == null) return "";
        return s.toLowerCase().replaceAll("[^a-z0-9]", "").replaceAll("(.)\\1+", "$1");
    }

    private static int levenshteinDistance(String a, String b) {
        if (a == null || a.isEmpty()) return b != null ? b.length() : 0;
        if (b == null || b.isEmpty()) return a.length();
        int[][] m = new int[b.length() + 1][a.length() + 1];
        for (int i = 0; i <= b.length(); i++) m[i][0] = i;
        for (int j = 0; j <= a.length(); j++) m[0][j] = j;
        for (int i = 1; i <= b.length(); i++) {
            for (int j = 1; j <= a.length(); j++) {
                int cost = b.charAt(i - 1) == a.charAt(j - 1) ? 0 : 1;
                m[i][j] = Math.min(Math.min(m[i - 1][j] + 1, m[i][j - 1] + 1), m[i - 1][j - 1] + cost);
            }
        }
        return m[b.length()][a.length()];
    }

    private static boolean areSimilar(String a, String b, double threshold) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return false;
        int dist = levenshteinDistance(a, b);
        int maxLen = Math.max(a.length(), b.length());
        return (1.0 - (double) dist / maxLen) >= threshold;
    }

    /** Returns true if Activity Monitor is enabled and member has the inactive role (skip adding roles to them). */
    public static boolean hasInactiveRole(Guild guild, Member member) {
        return memberHasInactiveRole(guild, member);
    }

    private static boolean memberHasInactiveRole(Guild guild, Member member) {
        if (guild == null || member == null) return false;
        GuildConfig cfg = GuildsUtils.findGuildByID(guild.getId());
        if (cfg == null) return false;
        GuildFeature activityMonitor = cfg.getFeature(GuildFeatureType.ACTIVITYMONITOR);
        if (!activityMonitor.isEnabled()) return false;
        String inactiveRoleId = activityMonitor.getOption("inactive_role").getValue();
        if (inactiveRoleId == null || inactiveRoleId.isBlank() || "DEFAULT_VALUE".equals(inactiveRoleId) || "unknown".equals(inactiveRoleId))
            return false;
        return member.getRoles().stream().anyMatch(r -> r.getId().equals(inactiveRoleId));
    }

    private double getEngagementScore(String guildId, String userId, GuildManager gm) {
        if (gm == null || gm.userAnalyticsCache == null) return 0.0;
        UserAnalytics ua = gm.userAnalyticsCache.get(userId + ":" + guildId);
        return ua != null ? ua.getEngagementScore() : 0.0;
    }

    /**
     * Returns true if the member's highest role (by Discord position) that maps to any RSI rank
     * matches the given RSI rank. Aligns with frontend getHighestMatchingRole + hasMatchingRankRole.
     */
    private boolean hasMatchingRankRole(Member member, String rsiRank, RsiCompareConfig config, List<Role> guildRoles) {
        String normalizedRank = normalizeSpaces(rsiRank);
        Map<String, String> mappings = config.getRoleMappings();
        if (mappings == null || mappings.isEmpty()) return false;

        // Build roleId -> rank name so we can find which rank each of the member's roles represents
        Map<String, String> roleIdToRank = new HashMap<>();
        for (Map.Entry<String, String> e : mappings.entrySet()) {
            String rank = e.getKey();
            String roleId = e.getValue();
            if (roleId != null && !roleId.isBlank()) {
                roleIdToRank.put(roleId, normalizeSpaces(rank));
            }
        }

        // Get member's roles that are in the rank mapping, sorted by position descending (highest first)
        Optional<Role> highestRankRole = member.getRoles().stream()
                .filter(r -> roleIdToRank.containsKey(r.getId()))
                .max(Comparator.comparingInt(Role::getPosition));

        if (highestRankRole.isEmpty()) return false;
        String memberHighestRank = roleIdToRank.get(highestRankRole.get().getId());
        return normalizedRank.equals(memberHighestRank);
    }

    private boolean matchesAffiliateOverride(Member member, RsiMember rsi, String affiliateRoleId) {
        if (affiliateRoleId == null || affiliateRoleId.isEmpty()) return false;
        if (!"affiliate".equals(rsi.getOrgStatus())) return false;
        return member.getRoles().stream().anyMatch(r -> r.getId().equals(affiliateRoleId));
    }

    private List<String> configuredRoleNamesByPosition(Member member, Set<String> configuredRoleIds) {
        return member.getRoles().stream()
                .filter(r -> configuredRoleIds.contains(r.getId()))
                .sorted(Comparator.comparingInt(Role::getPosition).reversed())
                .map(Role::getName)
                .collect(Collectors.toList());
    }

    private List<String> configuredRoleNamesByPositionFromSnapshot(MemberSnapshot snapshot, Set<String> configuredRoleIds) {
        return snapshot.roles.stream()
                .filter(r -> configuredRoleIds.contains(r.id))
                .sorted(Comparator.comparingInt((MemberSnapshot.RoleInfo r) -> r.position).reversed())
                .map(r -> r.name)
                .collect(Collectors.toList());
    }

    /** Snapshot of member data so we can recompute the row without calling JDA from another thread (avoids slow getMemberById). */
    public static class MemberSnapshot {
        public final String id;
        public final String effectiveName;
        public final String globalName;
        public final String avatarUrl;
        public final List<RoleInfo> roles; // id, name, position
        public final boolean hasInactiveRole;

        public MemberSnapshot(String id, String effectiveName, String globalName, String avatarUrl,
                List<RoleInfo> roles, boolean hasInactiveRole) {
            this.id = id;
            this.effectiveName = effectiveName != null ? effectiveName : "";
            this.globalName = globalName;
            this.avatarUrl = avatarUrl;
            this.roles = roles != null ? roles : List.of();
            this.hasInactiveRole = hasInactiveRole;
        }

        public static class RoleInfo {
            public final String id;
            public final String name;
            public final int position;

            public RoleInfo(String id, String name, int position) {
                this.id = id;
                this.name = name;
                this.position = position;
            }
        }
    }

    private boolean hasMatchingRankRoleFromSnapshot(MemberSnapshot snapshot, String rsiRank, RsiCompareConfig config, List<MemberSnapshot.RoleInfo> guildRoles) {
        String normalizedRank = normalizeSpaces(rsiRank);
        Map<String, String> mappings = config.getRoleMappings();
        if (mappings == null || mappings.isEmpty()) return false;
        Map<String, String> roleIdToRank = new HashMap<>();
        for (Map.Entry<String, String> e : mappings.entrySet()) {
            String rank = e.getKey();
            String roleId = e.getValue();
            if (roleId != null && !roleId.isBlank()) roleIdToRank.put(roleId, normalizeSpaces(rank));
        }
        Optional<MemberSnapshot.RoleInfo> highest = snapshot.roles.stream()
                .filter(r -> roleIdToRank.containsKey(r.id))
                .max(Comparator.comparingInt(r -> r.position));
        if (highest.isEmpty()) return false;
        String memberHighestRank = roleIdToRank.get(highest.get().id);
        return normalizedRank.equals(memberHighestRank);
    }

    private boolean matchesAffiliateOverrideFromSnapshot(MemberSnapshot snapshot, RsiMember rsi, String affiliateRoleId) {
        if (affiliateRoleId == null || affiliateRoleId.isEmpty()) return false;
        if (!"affiliate".equals(rsi.getOrgStatus())) return false;
        return snapshot.roles.stream().anyMatch(r -> r.id.equals(affiliateRoleId));
    }

    /**
     * Returns combined RSI member list for the guild.
     * Uses stored HTML if valid (within 7 days), then merges with fetch from orgSlug if set.
     */
    public List<RsiMember> getCombinedRsiMembers(RsiCompareConfig config) {
        Map<String, RsiMember> byHandle = new LinkedHashMap<>();

        long now = System.currentTimeMillis();

        // 1. Use stored computed roster if present and not expired (avoids re-parsing HTML every time)
        List<RsiMember> storedRoster = config.getStoredRoster();
        if (storedRoster != null && !storedRoster.isEmpty()) {
            long rosterAge = now - config.getStoredRosterAt();
            if (rosterAge < STORED_HTML_TTL_MS) {
                for (RsiMember m : storedRoster) {
                    if (m.getHandle() != null) byHandle.put(m.getHandle().toLowerCase(), m);
                }
            }
        }
        // 2. Else parse stored HTML if present and not expired
        if (byHandle.isEmpty() && config.getStoredHtml() != null && !config.getStoredHtml().isBlank()) {
            long age = now - config.getStoredHtmlAt();
            if (age < STORED_HTML_TTL_MS) {
                List<RsiMember> stored = parser.parse(config.getStoredHtml());
                for (RsiMember m : stored) {
                    byHandle.put(m.getHandle().toLowerCase(), m);
                }
            }
        }

        // 2. Fetch from org slug if configured (merge into byHandle, prefer stored if both present)
        if (config.getOrgSlug() != null && !config.getOrgSlug().isBlank()) {
            try {
                List<RsiMember> fetched = fetcher.fetch(config.getOrgSlug(), config.getMaxPages());
                for (RsiMember m : fetched) {
                    String key = m.getHandle().toLowerCase();
                    if (!byHandle.containsKey(key)) {
                        byHandle.put(key, m);
                    }
                    // If stored has it, keep stored (prefer stored when both present)
                }
            } catch (Exception e) {
                Log.error("RSI fetch failed for org " + config.getOrgSlug() + ": " + e.getMessage(), e);
            }
        }

        return new ArrayList<>(byHandle.values());
    }

    /**
     * Parses RSI org admin HTML into a roster list. Used when uploading HTML to populate storedRoster.
     */
    public List<RsiMember> parseHtmlToRoster(String html) {
        return parser.parse(html != null ? html : "");
    }

    /**
     * Computes status and builds a single report row for a (member, rsiMember) pair.
     * Used after set_rank / set_discord_role / nickname to return updated row to client and WS.
     */
    public RsiCompareReport.ReportRow computeRowForMember(
            String guildId,
            Member member,
            RsiMember rsiMember,
            RsiCompareConfig config,
            Map<String, String> verifiedHandles,
            GuildManager guildManager
    ) {
        if (member == null || rsiMember == null || config == null) return null;
        List<Role> guildRoles = member.getGuild().getRoles();
        Set<String> configuredRoleIds = new HashSet<>(config.getRoleMappings().values());
        String affiliateRoleId = config.getAffiliateRoleId();

        String verifiedHandle = verifiedHandles != null ? verifiedHandles.get(member.getId()) : null;
        String displayLower = (member.getEffectiveName() != null ? member.getEffectiveName() : "").toLowerCase();
        String rsiLower = rsiMember.getHandle().toLowerCase();
        boolean exact = (verifiedHandle != null && verifiedHandle.toLowerCase().equals(rsiLower))
                || displayLower.equals(rsiLower);

        boolean isAffiliate = "affiliate".equalsIgnoreCase(rsiMember.getOrgStatus());
        String rankForRoleLookup = (isAffiliate && config.getAffiliateRankLabel() != null && !config.getAffiliateRankLabel().isBlank())
                ? config.getAffiliateRankLabel()
                : rsiMember.getRank();
        boolean hasRankRole = hasMatchingRankRole(member, rankForRoleLookup, config, guildRoles);
        boolean affiliateOverride = matchesAffiliateOverride(member, rsiMember, affiliateRoleId);
        double score = getEngagementScore(guildId, member.getId(), guildManager);
        boolean verified = verifiedHandle != null;

        String status;
        if (exact && (hasRankRole || affiliateOverride)) {
            status = "perfect";
        } else if (exact && !hasRankRole && !affiliateOverride) {
            status = "wrong_role";
        } else {
            status = "name_mismatch";
        }

        RsiCompareReport.ReportRow row = new RsiCompareReport.ReportRow();
        row.setStatus(status);
        row.setDiscordId(member.getId());
        row.setDiscordName(member.getEffectiveName());
        row.setDiscordGlobalName(member.getUser().getGlobalName());
        row.setDiscordAvatarUrl(member.getUser().getEffectiveAvatarUrl());
        row.setRsiHandle(rsiMember.getHandle());
        row.setRsiRank(rsiMember.getRank());
        row.setRsiMemberId(rsiMember.getMemberId());
        row.setOrgStatus(rsiMember.getOrgStatus());
        row.setVisibility(rsiMember.getVisibility());
        row.setEngagementScore(score);
        row.setVerified(verified);
        row.setDiscordConfiguredRoleNames(configuredRoleNamesByPosition(member, configuredRoleIds));
        row.setHasInactiveRole(memberHasInactiveRole(member.getGuild(), member));
        return row;
    }

    /**
     * Same as computeRowForMember but takes a snapshot so it can run off the request thread without calling JDA (avoids slow getMemberById).
     */
    public RsiCompareReport.ReportRow computeRowForMemberFromSnapshot(
            String guildId,
            MemberSnapshot snapshot,
            RsiMember rsiMember,
            RsiCompareConfig config,
            Map<String, String> verifiedHandles,
            GuildManager guildManager,
            List<MemberSnapshot.RoleInfo> guildRoles
    ) {
        if (snapshot == null || rsiMember == null || config == null) return null;
        Set<String> configuredRoleIds = new HashSet<>(config.getRoleMappings().values());
        String affiliateRoleId = config.getAffiliateRoleId();

        String verifiedHandle = verifiedHandles != null ? verifiedHandles.get(snapshot.id) : null;
        String displayLower = (snapshot.effectiveName != null ? snapshot.effectiveName : "").toLowerCase();
        String rsiLower = rsiMember.getHandle().toLowerCase();
        boolean exact = (verifiedHandle != null && verifiedHandle.toLowerCase().equals(rsiLower))
                || displayLower.equals(rsiLower);

        boolean isAffiliate = "affiliate".equalsIgnoreCase(rsiMember.getOrgStatus());
        String rankForRoleLookup = (isAffiliate && config.getAffiliateRankLabel() != null && !config.getAffiliateRankLabel().isBlank())
                ? config.getAffiliateRankLabel()
                : rsiMember.getRank();
        boolean hasRankRole = hasMatchingRankRoleFromSnapshot(snapshot, rankForRoleLookup, config, guildRoles);
        boolean affiliateOverride = matchesAffiliateOverrideFromSnapshot(snapshot, rsiMember, affiliateRoleId);
        double score = getEngagementScore(guildId, snapshot.id, guildManager);
        boolean verified = verifiedHandle != null;

        String status;
        if (exact && (hasRankRole || affiliateOverride)) {
            status = "perfect";
        } else if (exact && !hasRankRole && !affiliateOverride) {
            status = "wrong_role";
        } else {
            status = "name_mismatch";
        }

        RsiCompareReport.ReportRow row = new RsiCompareReport.ReportRow();
        row.setStatus(status);
        row.setDiscordId(snapshot.id);
        row.setDiscordName(snapshot.effectiveName);
        row.setDiscordGlobalName(snapshot.globalName);
        row.setDiscordAvatarUrl(snapshot.avatarUrl);
        row.setRsiHandle(rsiMember.getHandle());
        row.setRsiRank(rsiMember.getRank());
        row.setRsiMemberId(rsiMember.getMemberId());
        row.setOrgStatus(rsiMember.getOrgStatus());
        row.setVisibility(rsiMember.getVisibility());
        row.setEngagementScore(score);
        row.setVerified(verified);
        row.setDiscordConfiguredRoleNames(configuredRoleNamesByPositionFromSnapshot(snapshot, configuredRoleIds));
        row.setHasInactiveRole(snapshot.hasInactiveRole);
        return row;
    }

    /**
     * Returns true if stored HTML is expired (older than 7 days).
     */
    public boolean isStoredHtmlExpired(RsiCompareConfig config) {
        if (config.getStoredHtml() == null || config.getStoredHtml().isBlank()) return true;
        long age = System.currentTimeMillis() - config.getStoredHtmlAt();
        return age >= STORED_HTML_TTL_MS;
    }

    /**
     * Runs compare logic: matches Discord members with RSI members, builds report.
     */
    public RsiCompareReport runCompare(
            String guildId,
            List<Member> discordMembers,
            List<RsiMember> rsiMembers,
            RsiCompareConfig config,
            Map<String, String> verifiedHandles, // discordUserId -> rsiHandle (lowercase)
            GuildManager guildManager
    ) {
        String reportId = UUID.randomUUID().toString();
        RsiCompareReport report = new RsiCompareReport(reportId);
        report.setGuildId(guildId);
        report.setRunAt(System.currentTimeMillis());
        report.setSuccess(true);
        report.setLastSuccessfulRunAt(config.getLastSuccessfulRunAt());

        RsiCompareReport.ReportSummary summary = new RsiCompareReport.ReportSummary();
        List<RsiCompareReport.ReportRow> rows = new ArrayList<>();

        int threshold = config.getMatchingThresholdPercent();
        double thresholdDec = threshold / 100.0;
        String affiliateRoleId = config.getAffiliateRoleId();
        List<Role> guildRoles = discordMembers.isEmpty() ? List.of() :
                discordMembers.get(0).getGuild().getRoles();
        Set<String> configuredRoleIds = new HashSet<>(config.getRoleMappings().values());

        Set<String> matchedRsiHandles = new HashSet<>();
        Set<String> matchedMemberIds = new HashSet<>();
        List<Member> notInRSI = new ArrayList<>();
        List<RsiMember> matchableRsiMembers = rsiMembers.stream()
                .filter(r -> !r.isSyntheticHandle())
                .collect(Collectors.toList());

        // Helper: add a matched row and claim the RSI handle
        java.util.function.BiConsumer<Member, RsiMember> addRow = (member, matchedRsi) -> {
            boolean exact = false;
            String verifiedHandle = verifiedHandles != null ? verifiedHandles.get(member.getId()) : null;
            String displayLower = (member.getEffectiveName() != null ? member.getEffectiveName() : "").toLowerCase();
            String rsiLower = matchedRsi.getHandle().toLowerCase();
            if (verifiedHandle != null && verifiedHandle.toLowerCase().equals(rsiLower)) exact = true;
            else if (displayLower.equals(rsiLower)) exact = true;

            matchedRsiHandles.add(rsiLower);
            matchedMemberIds.add(member.getId());

            boolean isAffiliate = "affiliate".equalsIgnoreCase(matchedRsi.getOrgStatus());
            String rankForRoleLookup = (isAffiliate && config.getAffiliateRankLabel() != null && !config.getAffiliateRankLabel().isBlank())
                    ? config.getAffiliateRankLabel()
                    : matchedRsi.getRank();
            boolean hasRankRole = hasMatchingRankRole(member, rankForRoleLookup, config, guildRoles);
            boolean affiliateOverride = matchesAffiliateOverride(member, matchedRsi, affiliateRoleId);
            double score = getEngagementScore(guildId, member.getId(), guildManager);
            boolean verified = verifiedHandle != null;

            String status;
            if (exact && (hasRankRole || affiliateOverride)) {
                status = "perfect";
                summary.setPerfect(summary.getPerfect() + 1);
            } else if (exact && !hasRankRole && !affiliateOverride) {
                status = "wrong_role";
                summary.setWrongRole(summary.getWrongRole() + 1);
            } else {
                status = "name_mismatch";
                summary.setNameMismatch(summary.getNameMismatch() + 1);
            }

            RsiCompareReport.ReportRow row = new RsiCompareReport.ReportRow();
            row.setStatus(status);
            row.setDiscordId(member.getId());
            row.setDiscordName(member.getEffectiveName());
            row.setDiscordGlobalName(member.getUser().getGlobalName());
            row.setDiscordAvatarUrl(member.getUser().getEffectiveAvatarUrl());
            row.setRsiHandle(matchedRsi.getHandle());
            row.setRsiRank(matchedRsi.getRank());
            row.setRsiMemberId(matchedRsi.getMemberId());
            row.setOrgStatus(matchedRsi.getOrgStatus());
            row.setVisibility(matchedRsi.getVisibility());
            row.setEngagementScore(score);
            row.setVerified(verified);
                row.setDiscordConfiguredRoleNames(configuredRoleNamesByPosition(member, configuredRoleIds));
            row.setHasInactiveRole(memberHasInactiveRole(member.getGuild(), member));
            rows.add(row);
        };

        // Pass 1: exact matches only (verified handle or display name === RSI handle). These claim the RSI handle so fuzzy cannot steal it.
        for (Member member : discordMembers) {
            if (member.getUser().isBot()) continue;
            String displayLower = (member.getEffectiveName() != null ? member.getEffectiveName() : "").toLowerCase();
            String verifiedHandle = verifiedHandles != null ? verifiedHandles.get(member.getId()) : null;

            RsiMember exactRsi = null;
            if (verifiedHandle != null) {
                for (RsiMember r : matchableRsiMembers) {
                    if (r.getHandle().toLowerCase().equals(verifiedHandle.toLowerCase()) && !matchedRsiHandles.contains(r.getHandle().toLowerCase())) {
                        exactRsi = r;
                        break;
                    }
                }
            }
            if (exactRsi == null) {
                for (RsiMember r : matchableRsiMembers) {
                    String rsiLower = r.getHandle().toLowerCase();
                    if (displayLower.equals(rsiLower) && !matchedRsiHandles.contains(rsiLower)) {
                        exactRsi = r;
                        break;
                    }
                }
            }
            if (exactRsi != null) {
                addRow.accept(member, exactRsi);
            }
        }

        // Pass 2: fuzzy/similar matching only for members not yet matched; skip RSI handles already claimed by exact match.
        for (Member member : discordMembers) {
            if (member.getUser().isBot()) continue;
            if (matchedMemberIds.contains(member.getId())) continue;

            String displayName = member.getEffectiveName();
            String globalName = member.getUser().getGlobalName();
            String displayLower = displayName != null ? displayName.toLowerCase() : "";
            String globalLower = globalName != null ? globalName.toLowerCase() : "";
            String normDisplay = normalizeForMatching(displayLower);
            String normGlobal = normalizeForMatching(globalLower);

            RsiMember fuzzyRsi = null;
            for (RsiMember r : matchableRsiMembers) {
                String rsiLower = r.getHandle().toLowerCase();
                if (matchedRsiHandles.contains(rsiLower)) continue;

                String normRsi = normalizeForMatching(rsiLower);
                if (normDisplay.equals(normRsi) || normGlobal.equals(normRsi)) {
                    fuzzyRsi = r;
                    break;
                }
                if (displayLower.contains(rsiLower) || rsiLower.contains(displayLower)
                        || globalLower.contains(rsiLower) || rsiLower.contains(globalLower)) {
                    fuzzyRsi = r;
                    break;
                }
                if (areSimilar(normDisplay, normRsi, thresholdDec) || areSimilar(normGlobal, normRsi, thresholdDec)) {
                    fuzzyRsi = r;
                    break;
                }
            }
            if (fuzzyRsi != null) {
                addRow.accept(member, fuzzyRsi);
            } else {
                notInRSI.add(member);
            }
        }

        for (Member m : notInRSI) {
            if (m.getUser().isBot()) continue;
            double score = getEngagementScore(guildId, m.getId(), guildManager);
            RsiCompareReport.ReportRow row = new RsiCompareReport.ReportRow();
            row.setStatus("discord_only");
            row.setDiscordId(m.getId());
            row.setDiscordName(m.getEffectiveName());
            row.setDiscordGlobalName(m.getUser().getGlobalName());
            row.setDiscordAvatarUrl(m.getUser().getEffectiveAvatarUrl());
            row.setEngagementScore(score);
            row.setVerified(false);
                row.setDiscordConfiguredRoleNames(configuredRoleNamesByPosition(m, configuredRoleIds));
            row.setHasInactiveRole(memberHasInactiveRole(m.getGuild(), m));
            rows.add(row);
            summary.setDiscordOnly(summary.getDiscordOnly() + 1);
        }

        for (RsiMember r : rsiMembers) {
            if (r.isSyntheticHandle()) {
                // Never show parser placeholders in report rows.
                continue;
            }
            if (!matchedRsiHandles.contains(r.getHandle().toLowerCase())) {
                RsiCompareReport.ReportRow row = new RsiCompareReport.ReportRow();
                row.setStatus("rsi_only");
                row.setRsiHandle(r.getHandle());
                row.setRsiRank(r.getRank());
                row.setRsiMemberId(r.getMemberId());
                row.setOrgStatus(r.getOrgStatus());
                row.setVisibility(r.getVisibility());
                row.setEngagementScore(0.0);
                row.setVerified(false);
                rows.add(row);
                summary.setRsiOnly(summary.getRsiOnly() + 1);
            }
        }

        report.setSummary(summary);
        report.setRows(rows);
        return report;
    }

    /**
     * Computes pending role changes from the report.
     * When RSI roster is source of truth: only wrong_role rows get an "add" for the role that matches their RSI rank (no rule checks).
     * When config is source of truth: uses roleRules (auto promote/demote, require main org, min engagement).
     * Does NOT apply roles; use applyPendingRoleChanges after approval.
     */
    public void computeRoleRules(Guild guild, RsiCompareReport report, RsiCompareConfig config, GuildManager guildManager) {
        if (guild == null || report == null || config == null) return;

        if ("lifecycle".equals(config.getSourceOfTruthEffective())) {
            report.setPendingRoleChanges(new ArrayList<>());
            return;
        }

        List<RsiCompareReport.PendingRoleChange> pending = new ArrayList<>();

        if (config.isRsiRosterAsSourceOfTruth()) {
            // RSI admin roster is source of truth: sync wrong_role to the role that matches their RSI rank (no auto promote/demote/engagement rules)
            for (RsiCompareReport.ReportRow row : report.getRows()) {
                if (!"wrong_role".equals(row.getStatus())) continue;
                if (row.getDiscordId() == null || row.getDiscordId().isBlank()) continue;
                Member member = guild.getMemberById(row.getDiscordId());
                if (member == null || member.getUser().isBot()) continue;
                boolean isAffiliate = !"main".equalsIgnoreCase(row.getOrgStatus());
                String affiliateLabel = config.getAffiliateRankLabel();
                String rsiRank = (isAffiliate && affiliateLabel != null && !affiliateLabel.isBlank())
                        ? affiliateLabel
                        : row.getRsiRank();
                if (rsiRank == null || rsiRank.isBlank()) continue;
                String normalizedRank = normalizeSpaces(rsiRank);
                String discordRoleId = getMappedRoleId(config, normalizedRank);
                if (discordRoleId == null) continue;
                Role targetRole = guild.getRoleById(discordRoleId);
                if (targetRole == null) continue;
                boolean hasRole = member.getRoles().stream().anyMatch(r -> r.getId().equals(discordRoleId));
                if (!hasRole) {
                    if (memberHasInactiveRole(guild, member)) continue;
                    RsiCompareReport.PendingRoleChange pc = new RsiCompareReport.PendingRoleChange();
                    pc.setDiscordUserId(member.getId());
                    pc.setDiscordUserName(member.getEffectiveName());
                    pc.setDiscordRoleId(discordRoleId);
                    pc.setRoleName(targetRole.getName());
                    pc.setAction("add");
                    pc.setRsiRank(rsiRank);
                    pc.setReason("RSI rank (sync to admin roster)");
                    pending.add(pc);
                }
            }
            report.setPendingRoleChanges(pending);
            if (!pending.isEmpty()) {
                Log.info("RSI Compare: staged " + pending.size() + " role changes (RSI source of truth) for guild " + guild.getId());
            }
            return;
        }

        // Config is source of truth: use role rules (auto promote, auto demote, require main org, min engagement)
        // Allow discord_only role stripping even when no role rules are configured
        if (config.getRoleRules().isEmpty() && !config.isRequireRsiOrgMembership()) return;

        for (RsiCompareReport.ReportRow row : report.getRows()) {
            if (row.getDiscordId() == null || row.getDiscordId().isBlank()) continue;
            if ("rsi_only".equals(row.getStatus())) continue;
            // When requireRsiOrgMembership is true, discord_only members are handled below (remove rank roles), not here
            if ("discord_only".equals(row.getStatus())) continue;

            Member member = guild.getMemberById(row.getDiscordId());
            if (member == null || member.getUser().isBot()) continue;

            boolean isAffiliate = !"main".equalsIgnoreCase(row.getOrgStatus());
            String affiliateLabel = config.getAffiliateRankLabel();
            String rsiRank = (isAffiliate && affiliateLabel != null && !affiliateLabel.isBlank())
                    ? affiliateLabel
                    : row.getRsiRank();
            if (rsiRank == null || rsiRank.isBlank()) continue;

            String normalizedRank = normalizeSpaces(rsiRank);
            RsiCompareConfig.RoleRule rule = config.getRoleRules().get(normalizedRank);
            if (rule == null) {
                for (Map.Entry<String, RsiCompareConfig.RoleRule> e : config.getRoleRules().entrySet()) {
                    if (normalizeSpaces(e.getKey()).equals(normalizedRank)) {
                        rule = e.getValue();
                        break;
                    }
                }
            }
            if (rule == null) continue;

            String discordRoleId = getMappedRoleId(config, normalizedRank);
            if (discordRoleId == null) continue;

            Role targetRole = guild.getRoleById(discordRoleId);
            if (targetRole == null) continue;

            final String roleIdForLambda = discordRoleId;
            boolean mainOrg = "main".equalsIgnoreCase(row.getOrgStatus());
            double engagement = row.getEngagementScore();
            boolean meetsCriteria = (!rule.isRequireMainOrg() || mainOrg) && engagement >= rule.getMinEngagementScore();
            boolean hasRole = member.getRoles().stream().anyMatch(r -> r.getId().equals(roleIdForLambda));

            if (rule.isAutoPromote() && meetsCriteria && !hasRole) {
                if (memberHasInactiveRole(guild, member)) continue; // Do not stage add for inactive members
                RsiCompareReport.PendingRoleChange pc = new RsiCompareReport.PendingRoleChange();
                pc.setDiscordUserId(member.getId());
                pc.setDiscordUserName(member.getEffectiveName());
                pc.setDiscordRoleId(discordRoleId);
                pc.setRoleName(targetRole.getName());
                pc.setAction("add");
                pc.setRsiRank(rsiRank);
                pc.setReason("meets criteria" + (rule.getMinEngagementScore() > 0 ? " (engagement " + String.format("%.1f", engagement) + " >= " + rule.getMinEngagementScore() + ")" : ""));
                pending.add(pc);
            } else if (rule.isAutoDemote() && !meetsCriteria && hasRole) {
                RsiCompareReport.PendingRoleChange pc = new RsiCompareReport.PendingRoleChange();
                pc.setDiscordUserId(member.getId());
                pc.setDiscordUserName(member.getEffectiveName());
                pc.setDiscordRoleId(discordRoleId);
                pc.setRoleName(targetRole.getName());
                pc.setAction("remove");
                pc.setRsiRank(rsiRank);
                String reason;
                if (rule.isRequireMainOrg() && !mainOrg) {
                    reason = "not main org (affiliate)";
                } else if (engagement < rule.getMinEngagementScore()) {
                    reason = "engagement " + String.format("%.1f", engagement) + " < " + rule.getMinEngagementScore() + " (min required)";
                } else {
                    reason = "does not meet criteria";
                }
                pc.setReason(reason);
                pending.add(pc);
            }
        }

        // When requireRsiOrgMembership is true: remove any mapped rank roles from discord_only members and flag them in the report
        if (config.isRequireRsiOrgMembership()) {
            String publicRoleId = guild.getPublicRole().getId();
            java.util.Set<String> mappedRoleIds = config.getRoleMappings().values().stream()
                    .filter(id -> id != null && !id.isBlank() && !id.equals(publicRoleId))
                    .collect(Collectors.toSet());
            for (RsiCompareReport.ReportRow row : report.getRows()) {
                if (!"discord_only".equals(row.getStatus())) continue;
                if (row.getDiscordId() == null || row.getDiscordId().isBlank()) continue;
                Member member = guild.getMemberById(row.getDiscordId());
                if (member == null || member.getUser().isBot()) continue;
                boolean flagged = false;
                for (Role role : member.getRoles()) {
                    if (!mappedRoleIds.contains(role.getId())) continue;
                    RsiCompareReport.PendingRoleChange pc = new RsiCompareReport.PendingRoleChange();
                    pc.setDiscordUserId(member.getId());
                    pc.setDiscordUserName(member.getEffectiveName());
                    pc.setDiscordRoleId(role.getId());
                    pc.setRoleName(role.getName());
                    pc.setAction("remove");
                    pc.setRsiRank(null);
                    pc.setReason("not in RSI org");
                    pending.add(pc);
                    flagged = true;
                }
                if (flagged) {
                    row.setReportFlag("Not in RSI org");
                }
            }
        }

        report.setPendingRoleChanges(pending);
        if (!pending.isEmpty()) {
            Log.info("RSI Compare: staged " + pending.size() + " role changes for guild " + guild.getId() + " (awaiting approval)");
        }
    }

    private static String getMappedRoleId(RsiCompareConfig config, String normalizedRank) {
        String discordRoleId = config.getRoleMappings().get(normalizedRank);
        if (discordRoleId == null) {
            for (Map.Entry<String, String> e : config.getRoleMappings().entrySet()) {
                if (normalizeSpaces(e.getKey()).equals(normalizedRank)) {
                    return e.getValue();
                }
            }
        }
        return discordRoleId;
    }

    /** @deprecated Use computeRoleRules instead. Kept for backwards compatibility. */
    @Deprecated
    public void applyRoleRules(Guild guild, RsiCompareReport report, RsiCompareConfig config, GuildManager guildManager) {
        computeRoleRules(guild, report, config, guildManager);
    }

    /**
     * Applies the pending role changes on a report (add/remove roles).
     * Clears pending changes after applying. Caller should save the report.
     * @param actorUserId optional user id of the actor (for lifecycle signal); may be null.
     */
    public void applyPendingRoleChanges(Guild guild, RsiCompareReport report, String actorUserId) {
        if (guild == null || report == null) return;
        List<RsiCompareReport.PendingRoleChange> pending = report.getPendingRoleChanges();
        if (pending.isEmpty()) return;

        int applied = 0, failed = 0;
        String publicRoleId = guild.getPublicRole().getId();
        CompareAppliedListener listener = compareAppliedListener;
        for (RsiCompareReport.PendingRoleChange pc : pending) {
            if (pc.getDiscordUserId() == null || pc.getDiscordUserId().isBlank()
                    || pc.getDiscordRoleId() == null || pc.getDiscordRoleId().isBlank()) {
                failed++;
                continue;
            }
            if (publicRoleId.equals(pc.getDiscordRoleId())) {
                Log.debug("RSI Compare: skipping apply for @everyone role");
                continue;
            }
            Member member = guild.getMemberById(pc.getDiscordUserId());
            Role role = guild.getRoleById(pc.getDiscordRoleId());
            if (member == null || role == null) { failed++; continue; }

            try {
                if ("add".equals(pc.getAction())) {
                    if (memberHasInactiveRole(guild, member)) {
                        Log.debug("RSI Compare: skipping add for " + member.getId() + " - has inactive role");
                        continue;
                    }
                    if (!member.getRoles().contains(role)) {
                        guild.addRoleToMember(member, role).queue(success -> {}, failure ->
                                Log.warn("RSI Compare: async role add failed | " + Log.memberContext(member)
                                        + " roleId=" + role.getId()
                                        + " reportId=" + report.getSnowflakeID()
                                        + " actorUserId=" + actorUserId
                                        + " error=" + failure.getMessage()));
                        applied++;
                        if (listener != null) {
                            try {
                                listener.onCompareApplied(guild, member, pc.getDiscordRoleId(), "add", actorUserId);
                            } catch (Exception e) {
                                Log.warn("RSI Compare: compare applied listener failed: " + e.getMessage());
                            }
                        }
                    }
                } else if ("remove".equals(pc.getAction())) {
                    if (member.getRoles().contains(role)) {
                        guild.removeRoleFromMember(member, role).queue(success -> {}, failure ->
                                Log.warn("RSI Compare: async role remove failed | " + Log.memberContext(member)
                                        + " roleId=" + role.getId()
                                        + " reportId=" + report.getSnowflakeID()
                                        + " actorUserId=" + actorUserId
                                        + " error=" + failure.getMessage()));
                        applied++;
                        if (listener != null) {
                            try {
                                listener.onCompareApplied(guild, member, pc.getDiscordRoleId(), "remove", actorUserId);
                            } catch (Exception e) {
                                Log.warn("RSI Compare: compare applied listener failed: " + e.getMessage());
                            }
                        }
                    }
                }
            } catch (HierarchyException | InsufficientPermissionException e) {
                Log.warn("RSI Compare: cannot apply role change for " + member.getId() + ": " + e.getMessage());
                failed++;
            }
        }
        report.setPendingRoleChanges(new ArrayList<>());
        Log.info("RSI Compare: applied " + applied + " role changes for report " + report.getSnowflakeID() + (failed > 0 ? ", " + failed + " failed" : ""));
    }

    /**
     * Applies a single pending role change by index. Removes it from the report after applying.
     *
     * @param actorUserId optional user id of the actor (for lifecycle signal); may be null.
     * @return true if the change was applied, false if index invalid or apply failed
     */
    public boolean applySinglePendingChange(Guild guild, RsiCompareReport report, int changeIndex, String actorUserId) {
        if (guild == null || report == null) return false;
        List<RsiCompareReport.PendingRoleChange> pending = report.getPendingRoleChanges();
        if (changeIndex < 0 || changeIndex >= pending.size()) return false;

        RsiCompareReport.PendingRoleChange pc = pending.get(changeIndex);
        if (pc.getDiscordRoleId() != null && pc.getDiscordRoleId().equals(guild.getPublicRole().getId())) {
            Log.debug("RSI Compare: skipping single apply for @everyone role");
            pending.remove(changeIndex);
            report.setPendingRoleChanges(pending);
            return true; // Removed from list so it doesn't block UI
        }
        Member member = guild.getMemberById(pc.getDiscordUserId());
        Role role = guild.getRoleById(pc.getDiscordRoleId());
        if (member == null || role == null) return false;

        try {
            if ("add".equals(pc.getAction())) {
                if (memberHasInactiveRole(guild, member)) {
                    Log.info("RSI Compare: skipping add role for " + member.getId() + " - member has inactive role (Activity Monitor)");
                    pending.remove(changeIndex);
                    report.setPendingRoleChanges(pending);
                    return true; // Handled (skipped) - remove from list so UI updates
                }
                if (!member.getRoles().contains(role)) {
                    guild.addRoleToMember(member, role).queue(success -> {}, failure ->
                            Log.warn("RSI Compare: async single role add failed | " + Log.memberContext(member)
                                    + " roleId=" + role.getId()
                                    + " reportId=" + report.getSnowflakeID()
                                    + " actorUserId=" + actorUserId
                                    + " error=" + failure.getMessage()));
                }
            } else if ("remove".equals(pc.getAction()) && member.getRoles().contains(role)) {
                guild.removeRoleFromMember(member, role).queue(success -> {}, failure ->
                        Log.warn("RSI Compare: async single role remove failed | " + Log.memberContext(member)
                                + " roleId=" + role.getId()
                                + " reportId=" + report.getSnowflakeID()
                                + " actorUserId=" + actorUserId
                                + " error=" + failure.getMessage()));
            }
        } catch (HierarchyException | InsufficientPermissionException e) {
            Log.warn("RSI Compare: cannot apply single role change for " + member.getId() + ": " + e.getMessage());
            return false;
        }

        CompareAppliedListener listener = compareAppliedListener;
        if (listener != null) {
            try {
                listener.onCompareApplied(guild, member, pc.getDiscordRoleId(), pc.getAction(), actorUserId);
            } catch (Exception e) {
                Log.warn("RSI Compare: compare applied listener failed: " + e.getMessage());
            }
        }

        pending.remove(changeIndex);
        report.setPendingRoleChanges(pending);
        Log.info("RSI Compare: applied single role change for report " + report.getSnowflakeID() + " (index " + changeIndex + ")");
        return true;
    }

    /**
     * Applies a single pending role change by userId+roleId+action. Removes it from the report after applying.
     * More stable than index when list changes between requests.
     *
     * @param actorUserId optional user id of the actor (for lifecycle signal); may be null.
     * @return true if the change was applied, false if no match or apply failed
     */
    public boolean applySinglePendingChangeById(Guild guild, RsiCompareReport report, String discordUserId, String discordRoleId, String action, String actorUserId) {
        if (guild == null || report == null || discordUserId == null || discordRoleId == null || action == null) return false;
        List<RsiCompareReport.PendingRoleChange> pending = report.getPendingRoleChanges();
        int idx = -1;
        for (int i = 0; i < pending.size(); i++) {
            var pc = pending.get(i);
            if (discordUserId.equals(pc.getDiscordUserId()) && discordRoleId.equals(pc.getDiscordRoleId()) && action.equals(pc.getAction())) {
                idx = i;
                break;
            }
        }
        if (idx < 0) return false;
        return applySinglePendingChange(guild, report, idx, actorUserId);
    }

    /**
     * During report run: sync nicknames and ensure verified_role for all verified users.
     * Runs regardless of pending role changes - maintenance for verified users.
     */
    public void syncVerifiedUsers(Guild guild, RsiCompareConfig config, String verifiedRoleId, List<RsiLink> verifiedLinks) {
        if (guild == null || verifiedLinks == null || verifiedLinks.isEmpty()) return;

        boolean syncNickname = config != null && config.isSyncNicknameOnLink();
        boolean hasVerifiedRole = verifiedRoleId != null && !verifiedRoleId.isBlank()
                && !"DEFAULT_VALUE".equals(verifiedRoleId) && !"unknown".equals(verifiedRoleId);

        if (!syncNickname && !hasVerifiedRole) return;

        Role verifiedRole = hasVerifiedRole ? guild.getRoleById(verifiedRoleId) : null;
        Member self = guild.getSelfMember();
        if (self == null) return;

        // Prefer RSI-sourced roster casing when the verified handle appears in the org list
        Map<String, String> rosterHandleByLower = new HashMap<>();
        if (config != null) {
            for (RsiMember rsiMember : getCombinedRsiMembers(config)) {
                if (rsiMember == null || rsiMember.isSyntheticHandle() || rsiMember.getHandle() == null) continue;
                String sanitized = RsiProfileScraper.sanitizeHandle(rsiMember.getHandle());
                if (sanitized != null) {
                    rosterHandleByLower.putIfAbsent(sanitized.toLowerCase(Locale.ROOT), sanitized);
                }
            }
        }

        int nickSynced = 0, roleAdded = 0;
        for (RsiLink link : verifiedLinks) {
            if (!link.isVerified() || link.getRsiHandle() == null || link.getRsiHandle().isBlank()) continue;

            Member member = guild.getMemberById(link.getDiscordUserId());
            if (member == null || member.getUser().isBot()) continue;

            try {
                if (syncNickname) {
                    int memberHighest = member.getRoles().stream().mapToInt(r -> r.getPosition()).max().orElse(0);
                    int selfHighest = self.getRoles().stream().mapToInt(r -> r.getPosition()).max().orElse(0);
                    if (memberHighest < selfHighest) {
                        String handle = RsiProfileScraper.sanitizeHandle(link.getRsiHandle());
                        if (handle != null) {
                            String fromRoster = rosterHandleByLower.get(handle.toLowerCase(Locale.ROOT));
                            if (fromRoster != null) {
                                handle = fromRoster;
                            }
                            // Persist cleaned / RSI-canonical handle if the stored value differed
                            if (!handle.equals(link.getRsiHandle())) {
                                link.setRsiHandle(handle);
                                rsiLinkRepo.save(link);
                            }
                            if (!handle.equals(member.getNickname())) {
                                guild.modifyNickname(member, handle).queue(null, err -> {});
                                nickSynced++;
                            }
                        }
                    }
                }
                if (hasVerifiedRole && verifiedRole != null && !member.getRoles().contains(verifiedRole) && self.canInteract(verifiedRole)) {
                    guild.addRoleToMember(member, verifiedRole).queue(null, err -> {});
                    roleAdded++;
                }
            } catch (HierarchyException | InsufficientPermissionException e) {
                Log.warn("RSI Compare: sync verified user " + member.getId() + ": " + e.getMessage());
            }
        }
        if (nickSynced > 0 || roleAdded > 0) {
            Log.info("RSI Compare: synced verified users for guild " + guild.getId() + " - nicknames: " + nickSynced + ", verified_role re-added: " + roleAdded);
        }
    }
}
