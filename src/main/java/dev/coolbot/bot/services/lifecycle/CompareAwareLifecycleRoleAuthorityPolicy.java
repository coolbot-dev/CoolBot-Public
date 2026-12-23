package dev.coolbot.bot.services.lifecycle;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.RsiCompareConfig;
import dev.coolbot.bot.db.objects.RsiLink;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.rsi.RsiCompareConfigService;
import dev.coolbot.bot.services.rsi.RsiCompareService;
import dev.coolbot.bot.services.rsi.RsiLinkRepository;
import dev.coolbot.bot.services.rsi.RsiMember;
import dev.coolbot.bot.services.rsi.RsiProfileScraper;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class CompareAwareLifecycleRoleAuthorityPolicy implements LifecycleRoleAuthorityPolicy {

    private final RsiCompareConfigService compareConfigService = new RsiCompareConfigService();
    private final RsiLinkRepository linkRepository = new RsiLinkRepository();
    private final RsiCompareService compareService = new RsiCompareService();

    private boolean planBlocksCompareRoleMapping(String guildId) {
        return false;
    }

    @Override
    public boolean isCompareAuthorityEnabled(Guild guild) {
        if (guild == null) {
            return false;
        }
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        return guildConfig != null && guildConfig.getFeature(GuildFeatureType.RSICOMPARE).isEnabled();
    }

    @Override
    public List<Role> filterRolesForRestore(Guild guild, Member member, Collection<Role> candidates) {
        if (guild == null || member == null || candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        if (!isCompareAuthorityEnabled(guild)) {
            return materializeRoles(candidates);
        }
        if (planBlocksCompareRoleMapping(guild.getId())) {
            return materializeRoles(candidates);
        }
        RsiCompareConfig config = compareConfigService.get(guild.getId());
        if (config != null && "lifecycle".equals(config.getSourceOfTruthEffective())) {
            return materializeRoles(candidates);
        }

        Set<String> compareManagedRoleIds = getCompareManagedRoleIds(guild);
        if (compareManagedRoleIds.isEmpty()) {
            return materializeRoles(candidates);
        }

        Set<String> eligibleCompareRoleIds = computeEligibleCompareRoleIds(guild, member);
        List<Role> restored = new ArrayList<>();
        for (Role role : candidates) {
            if (role == null) {
                continue;
            }
            if (!compareManagedRoleIds.contains(role.getId())) {
                restored.add(role);
                continue;
            }
            if (eligibleCompareRoleIds.contains(role.getId())) {
                restored.add(role);
            }
        }
        return restored;
    }

    @Override
    public List<Role> filterRolesForStageAdds(Guild guild, Member member, Collection<Role> candidates) {
        return filterStageMutationRoles(guild, candidates);
    }

    @Override
    public List<Role> filterRolesForStageRemovals(Guild guild, Member member, Collection<Role> candidates) {
        return filterStageMutationRoles(guild, candidates);
    }

    private List<Role> filterStageMutationRoles(Guild guild, Collection<Role> candidates) {
        if (guild == null || candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        if (!isCompareAuthorityEnabled(guild)) {
            return materializeRoles(candidates);
        }
        if (planBlocksCompareRoleMapping(guild.getId())) {
            return materializeRoles(candidates);
        }
        RsiCompareConfig config = compareConfigService.get(guild.getId());
        if (config != null && "lifecycle".equals(config.getSourceOfTruthEffective())) {
            return materializeRoles(candidates);
        }
        Set<String> compareManagedRoleIds = getCompareManagedRoleIds(guild);
        if (compareManagedRoleIds.isEmpty()) {
            return materializeRoles(candidates);
        }
        List<Role> filtered = new ArrayList<>();
        for (Role role : candidates) {
            if (role == null) {
                continue;
            }
            if (!compareManagedRoleIds.contains(role.getId())) {
                filtered.add(role);
            }
        }
        return filtered;
    }

    private Set<String> computeEligibleCompareRoleIds(Guild guild, Member member) {
        if (guild == null || member == null) {
            return Collections.emptySet();
        }

        Optional<RsiLink> linkOpt = linkRepository.getByGuildAndUser(guild.getId(), member.getId());
        if (linkOpt.isEmpty() || !linkOpt.get().isVerified() || linkOpt.get().getRsiHandle() == null || linkOpt.get().getRsiHandle().isBlank()) {
            return Collections.emptySet();
        }

        RsiCompareConfig config = compareConfigService.get(guild.getId());
        if (config == null || config.getRoleMappings().isEmpty()) {
            return Collections.emptySet();
        }

        String linkedHandle = RsiProfileScraper.sanitizeHandle(linkOpt.get().getRsiHandle());
        if (linkedHandle == null) {
            return Collections.emptySet();
        }
        List<RsiMember> combinedMembers = compareService.getCombinedRsiMembers(config);
        RsiMember matched = null;
        for (RsiMember rsiMember : combinedMembers) {
            if (rsiMember == null || rsiMember.getHandle() == null) {
                continue;
            }
            if (linkedHandle.equalsIgnoreCase(rsiMember.getHandle())) {
                matched = rsiMember;
                break;
            }
        }

        if (matched == null) {
            return Collections.emptySet();
        }

        String normalizedRank = normalizeRank(resolveRankLabel(config, matched));
        String mappedRoleId = getMappedRoleId(config.getRoleMappings(), normalizedRank);
        if (mappedRoleId == null || mappedRoleId.isBlank()) {
            return Collections.emptySet();
        }

        if (config.isRsiRosterAsSourceOfTruth()) {
            return Set.of(mappedRoleId);
        }

        RsiCompareConfig.RoleRule roleRule = getRoleRule(config, normalizedRank);
        if (roleRule == null || !roleRule.isAutoPromote()) {
            return Collections.emptySet();
        }

        boolean mainOrg = "main".equalsIgnoreCase(matched.getOrgStatus());
        double engagement = getEngagementScore(guild, member);
        boolean meetsCriteria = (!roleRule.isRequireMainOrg() || mainOrg) && engagement >= roleRule.getMinEngagementScore();
        return meetsCriteria ? Set.of(mappedRoleId) : Collections.emptySet();
    }

    private double getEngagementScore(Guild guild, Member member) {
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null || guildManager.userAnalyticsCache == null) {
            return 0.0;
        }
        var analytics = guildManager.userAnalyticsCache.get(member.getId() + ":" + guild.getId());
        return analytics != null ? analytics.getEngagementScore() : 0.0;
    }

    private Set<String> getCompareManagedRoleIds(Guild guild) {
        RsiCompareConfig config = compareConfigService.get(guild.getId());
        if (config == null || config.getRoleMappings().isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> roleIds = new LinkedHashSet<>();
        for (String roleId : config.getRoleMappings().values()) {
            if (roleId != null && !roleId.isBlank() && !guild.getPublicRole().getId().equals(roleId)) {
                roleIds.add(roleId);
            }
        }
        return roleIds;
    }

    private String resolveRankLabel(RsiCompareConfig config, RsiMember member) {
        boolean isAffiliate = member.getOrgStatus() != null && !"main".equalsIgnoreCase(member.getOrgStatus());
        if (isAffiliate && config.getAffiliateRankLabel() != null && !config.getAffiliateRankLabel().isBlank()) {
            return config.getAffiliateRankLabel();
        }
        return member.getRank();
    }

    private static String normalizeRank(String value) {
        return value != null ? value.toLowerCase().trim().replaceAll("\\s+", " ") : "";
    }

    private static String getMappedRoleId(Map<String, String> mappings, String normalizedRank) {
        if (normalizedRank == null || normalizedRank.isBlank() || mappings == null || mappings.isEmpty()) {
            return null;
        }
        String direct = mappings.get(normalizedRank);
        if (direct != null && !direct.isBlank()) {
            return direct;
        }
        for (Map.Entry<String, String> entry : mappings.entrySet()) {
            if (normalizeRank(entry.getKey()).equals(normalizedRank) && entry.getValue() != null && !entry.getValue().isBlank()) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static RsiCompareConfig.RoleRule getRoleRule(RsiCompareConfig config, String normalizedRank) {
        if (config == null || normalizedRank == null || normalizedRank.isBlank()) {
            return null;
        }
        RsiCompareConfig.RoleRule direct = config.getRoleRules().get(normalizedRank);
        if (direct != null) {
            return direct;
        }
        for (Map.Entry<String, RsiCompareConfig.RoleRule> entry : config.getRoleRules().entrySet()) {
            if (normalizeRank(entry.getKey()).equals(normalizedRank)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static List<Role> materializeRoles(Collection<Role> candidates) {
        List<Role> roles = new ArrayList<>();
        for (Role role : candidates) {
            if (role != null) {
                roles.add(role);
            }
        }
        return roles;
    }
}
