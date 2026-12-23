package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.RsiCompareConfig;
import dev.coolbot.bot.db.objects.RsiCompareReport;
import dev.coolbot.bot.db.objects.RsiLink;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.rsi.RsiCompareConfigService;
import dev.coolbot.bot.services.rsi.RsiCompareReportRepository;
import dev.coolbot.bot.services.rsi.RsiCompareService;
import dev.coolbot.bot.services.rsi.RsiLinkRepository;
import dev.coolbot.bot.services.rsi.RsiMember;
import dev.coolbot.bot.services.rsi.RsiProfileScraper;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.filedisplay.FileDisplay;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.utils.FileUpload;
import net.dv8tion.jda.api.utils.messages.MessageCreateBuilder;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Daily runnable for RSI Compare: runs compare for guilds with RSICOMPARE enabled
 * and report channel configured, posts embed + CSV to report channel.
 */
public class RsiCompareDailyRunnable implements Runnable {

    private final RsiCompareConfigService configService = new RsiCompareConfigService();
    private final RsiCompareReportRepository reportRepo = new RsiCompareReportRepository();
    private final RsiCompareService compareService = new RsiCompareService();
    private final RsiLinkRepository linkRepo = new RsiLinkRepository();

    @Override
    public void run() {
        if (Bot.jda == null) return;

        for (Guild guild : Bot.jda.getGuilds()) {
            try {
                GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
                GuildFeature feature = guildConfig.getFeature(GuildFeatureType.RSICOMPARE);
                if (!feature.isEnabled()) continue;

                String reportChannelId = feature.getOption("report_channel").getValue();
                if (reportChannelId == null || reportChannelId.isBlank() || reportChannelId.equals("DEFAULT_VALUE") || reportChannelId.equals("unknown")) continue;

                runForGuild(guild, reportChannelId);
            } catch (Exception e) {
                Log.error("RSI Compare daily run failed for guild " + guild.getId() + ": " + e.getMessage(), e);
            }
        }

        reportRepo.deleteReportsOlderThan30Days();
    }

    private void runForGuild(Guild guild, String reportChannelId) {
        String guildId = guild.getId();
        RsiCompareConfig config = configService.get(guildId);

        try {
            doRunForGuild(guild, reportChannelId, config);
        } catch (Exception e) {
            Log.error("RSI Compare run failed for guild " + guildId + ": " + e.getMessage(), e);
            postError(guild, reportChannelId, e.getMessage());
        }
    }

    /**
     * Run compare for display only (dashboard main Compare page). Does not save report or post to Discord.
     *
     * @param guildId guild snowflake ID
     * @return the report with rows and summary, or null if skipped (no data, etc.)
     */
    public RsiCompareReport runCompareForDisplay(String guildId) {
        if (Bot.jda == null) return null;
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return null;
        RsiCompareConfig config = configService.get(guildId);
        if (config == null) return null;
        if (config.getOrgSlug() == null || config.getOrgSlug().isBlank()) {
            if (config.getStoredHtml() == null || config.getStoredHtml().isBlank()) return null;
        }
        List<RsiMember> rsiMembers = compareService.getCombinedRsiMembers(config);
        if (rsiMembers.isEmpty()) return null;

        List<Member> discordMembers = guild.getMembers().stream()
                .filter(m -> !m.getUser().isBot())
                .collect(Collectors.toList());

        List<RsiLink> verifiedLinks = new ArrayList<>();
        Map<String, String> verifiedHandles = new HashMap<>();
        for (RsiLink link : linkRepo.getByGuild(guildId)) {
            if (link.isVerified() && link.getRsiHandle() != null) {
                String sanitized = RsiProfileScraper.sanitizeHandle(link.getRsiHandle());
                if (sanitized != null) {
                    verifiedHandles.put(link.getDiscordUserId(), sanitized.toLowerCase());
                }
                verifiedLinks.add(link);
            }
        }

        dev.coolbot.bot.managers.GuildManager gm = Bot.guildManagers != null ? Bot.guildManagers.get(guildId) : null;

        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
        String verifiedRoleId = null;
        if (guildConfig != null && guildConfig.getFeature(GuildFeatureType.RSICOMPARE).isEnabled()) {
            verifiedRoleId = guildConfig.getFeature(GuildFeatureType.RSICOMPARE).getOption("verified_role").getValue();
        }
        compareService.syncVerifiedUsers(guild, config, verifiedRoleId, verifiedLinks);

        RsiCompareReport report = compareService.runCompare(
                guildId, discordMembers, rsiMembers, config,
                verifiedHandles, gm
        );
        compareService.computeRoleRules(guild, report, config, gm);
        fillSuggestedRanks(report, config);
        return report;
    }

    /**
     * For each row with engagement score, set suggestedRank to the highest rank (by config order)
     * whose minEngagementScore the member meets.
     */
    private void fillSuggestedRanks(RsiCompareReport report, RsiCompareConfig config) {
        if (report == null || config == null) return;
        Map<String, String> rankMappings = config.getRankMappings();
        Map<String, RsiCompareConfig.RoleRule> roleRules = config.getRoleRules();
        if (rankMappings == null || rankMappings.isEmpty() || roleRules == null || roleRules.isEmpty()) return;

        List<String> sortedIds = rankMappings.keySet().stream()
                .sorted(Comparator.comparingInt(id -> {
                    try {
                        return Integer.parseInt(id);
                    } catch (NumberFormatException e) {
                        return Integer.MAX_VALUE;
                    }
                }))
                .collect(Collectors.toList());

        for (RsiCompareReport.ReportRow row : report.getRows()) {
            double engagement = row.getEngagementScore();
            boolean mainOrg = "main".equalsIgnoreCase(row.getOrgStatus());
            String suggested = null;
            for (String id : sortedIds) {
                String rankName = rankMappings.get(id);
                if (rankName == null || rankName.isBlank()) continue;
                RsiCompareConfig.RoleRule rule = getRoleRuleByRankName(roleRules, rankName);
                if (rule == null) continue;
                if (!rule.isAutoPromote() && !rule.isAutoDemote()) continue;
                if (rule.isRequireMainOrg() && !mainOrg) continue;
                if (engagement >= rule.getMinEngagementScore()) {
                    suggested = rankName;
                }
            }
            row.setSuggestedRank(suggested);
        }
    }

    /** Normalize rank name for lookup: trim, lowercase, single spaces (matches dashboard config key normalization). */
    private static String normalizeRankKey(String rankName) {
        if (rankName == null) return "";
        return rankName.trim().toLowerCase().replaceAll("\\s+", " ");
    }

    /** Find role rule by rank name; dashboard stores roleRules with normalized keys (lowercase, trimmed). */
    private static RsiCompareConfig.RoleRule getRoleRuleByRankName(Map<String, RsiCompareConfig.RoleRule> roleRules, String rankName) {
        if (roleRules == null || rankName == null) return null;
        String key = normalizeRankKey(rankName);
        if (key.isEmpty()) return null;
        RsiCompareConfig.RoleRule exact = roleRules.get(rankName);
        if (exact != null) return exact;
        RsiCompareConfig.RoleRule normalized = roleRules.get(key);
        if (normalized != null) return normalized;
        for (Map.Entry<String, RsiCompareConfig.RoleRule> e : roleRules.entrySet()) {
            if (normalizeRankKey(e.getKey()).equals(key)) return e.getValue();
        }
        return null;
    }

    /**
     * Run compare for a single guild on demand (e.g. from dashboard "Run report now").
     * Uses same logic as daily run: compare, apply role rules, save report, post to report channel.
     *
     * @param guildId guild snowflake ID
     * @return the saved report, or null if skipped (no channel, no data, etc.)
     * @throws Exception on run failure (e.g. fetch/compare error)
     */
    public RsiCompareReport runForGuildNow(String guildId) {
        if (Bot.jda == null) return null;
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return null;
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
        if (guildConfig == null) return null;
        GuildFeature feature = guildConfig.getFeature(GuildFeatureType.RSICOMPARE);
        if (!feature.isEnabled()) return null;
        String reportChannelId = feature.getOption("report_channel").getValue();
        if (reportChannelId == null || reportChannelId.isBlank() || "DEFAULT_VALUE".equals(reportChannelId) || "unknown".equals(reportChannelId)) {
            return null;
        }
        RsiCompareConfig config = configService.get(guildId);
        return doRunForGuild(guild, reportChannelId, config);
    }

    /**
     * Runs compare for one guild, saves report, posts to channel. Returns the report or null if skipped.
     */
    private RsiCompareReport doRunForGuild(Guild guild, String reportChannelId, RsiCompareConfig config) {
        String guildId = guild.getId();

        if (compareService.isStoredHtmlExpired(config)) {
            config.setStoredHtml(null);
            config.setStoredHtmlAt(0);
            config.updateSelf();
            configService.updateCache(guildId, config);
            MessageChannel channel = guild.getTextChannelById(reportChannelId);
            if (channel != null) {
                channel.sendMessage("Stored RSI roster HTML has expired. Upload via the dashboard Compare page or use `/rsi admin-upload` to refresh.").queue();
            }
        }

        if (config.getOrgSlug() == null || config.getOrgSlug().isBlank()) {
            if (config.getStoredHtml() == null || config.getStoredHtml().isBlank()) {
                Log.debug("RSI Compare: no org slug or stored HTML for guild " + guildId + ", skipping");
                return null;
            }
        }

        List<RsiMember> rsiMembers = compareService.getCombinedRsiMembers(config);
        if (rsiMembers.isEmpty()) {
            Log.warn("RSI Compare: no RSI members for guild " + guildId);
            postError(guild, reportChannelId, "No RSI members found. Check org slug or upload HTML.");
            return null;
        }

        List<Member> discordMembers = guild.getMembers().stream()
                .filter(m -> !m.getUser().isBot())
                .collect(Collectors.toList());

        List<RsiLink> verifiedLinks = new ArrayList<>();
        Map<String, String> verifiedHandles = new HashMap<>();
        for (RsiLink link : linkRepo.getByGuild(guildId)) {
            if (link.isVerified() && link.getRsiHandle() != null) {
                String sanitized = RsiProfileScraper.sanitizeHandle(link.getRsiHandle());
                if (sanitized != null) {
                    verifiedHandles.put(link.getDiscordUserId(), sanitized.toLowerCase());
                }
                verifiedLinks.add(link);
            }
        }

        dev.coolbot.bot.managers.GuildManager gm = Bot.guildManagers != null ? Bot.guildManagers.get(guildId) : null;

        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
        String verifiedRoleId = null;
        if (guildConfig != null && guildConfig.getFeature(GuildFeatureType.RSICOMPARE).isEnabled()) {
            verifiedRoleId = guildConfig.getFeature(GuildFeatureType.RSICOMPARE).getOption("verified_role").getValue();
        }
        compareService.syncVerifiedUsers(guild, config, verifiedRoleId, verifiedLinks);

        RsiCompareReport report = compareService.runCompare(
                guildId, discordMembers, rsiMembers, config,
                verifiedHandles, gm
        );

        compareService.computeRoleRules(guild, report, config, gm);
        fillSuggestedRanks(report, config);

        reportRepo.save(report);

        config.setLastSuccessfulRunAt(System.currentTimeMillis());
        config.updateSelf();
        configService.updateCache(guildId, config);

        String dashboardUrl = DashboardUrls.compareReport(guildId, report.getSnowflakeID());
        String csv = buildCsv(report);
        MessageChannel channel = guild.getTextChannelById(reportChannelId);
        if (channel != null) {
            Container container = buildReportContainer(report, dashboardUrl, csv);
            MessageCreateData msg = new MessageCreateBuilder()
                    .addContent("")
                    .useComponentsV2()
                    .setComponents(container)
                    .build();
            channel.sendMessage(msg).queue();
        }
        return report;
    }

    private Container buildReportContainer(RsiCompareReport report, String dashboardUrl, String csv) {
        List<ContainerChildComponent> children = new ArrayList<>();

        StringBuilder summarySb = new StringBuilder();
        summarySb.append("# RSI Compare Report\n");
        if (report.getSummary() != null) {
            summarySb.append("Perfect: ").append(report.getSummary().getPerfect()).append("\n")
                    .append("Wrong role: ").append(report.getSummary().getWrongRole()).append("\n")
                    .append("Name mismatch: ").append(report.getSummary().getNameMismatch()).append("\n")
                    .append("RSI only: ").append(report.getSummary().getRsiOnly()).append("\n")
                    .append("Discord only: ").append(report.getSummary().getDiscordOnly());
        }
        children.add(TextDisplay.of(summarySb.toString()));

        children.add(TextDisplay.of("## [View report](" + dashboardUrl + ")"));
        String csvFileName = "rsi_compare_" + report.getSnowflakeID() + ".csv";
        children.add(FileDisplay.fromFile(FileUpload.fromData(csv.getBytes(StandardCharsets.UTF_8), csvFileName)));
        children.add(Separator.create(true, Separator.Spacing.LARGE));

        var pending = report.getPendingRoleChanges();
        if (!pending.isEmpty()) {
            children.add(TextDisplay.of("### " + pending.size() + " pending role change(s)"));

            Map<String, RsiCompareReport.ReportRow> rowByDiscordId = new HashMap<>();
            for (RsiCompareReport.ReportRow row : report.getRows()) {
                if (row.getDiscordId() != null && !row.getDiscordId().isBlank() && !rowByDiscordId.containsKey(row.getDiscordId())) {
                    rowByDiscordId.put(row.getDiscordId(), row);
                }
            }

            StringBuilder listSb = new StringBuilder();
            for (int i = 0; i < pending.size(); i++) {
                var pc = pending.get(i);
                String actionLabel = "add".equals(pc.getAction()) ? "+ Add" : "- Remove";
                listSb.append("**").append(actionLabel).append("** <@").append(pc.getDiscordUserId()).append("> → <@&").append(pc.getDiscordRoleId()).append(">");
                if (pc.getRsiRank() != null && !pc.getRsiRank().isBlank()) {
                    listSb.append(" (").append(pc.getRsiRank()).append(")");
                }
                RsiCompareReport.ReportRow matchedRow = rowByDiscordId.get(pc.getDiscordUserId());
                if (matchedRow != null && matchedRow.getRsiHandle() != null && !matchedRow.getRsiHandle().isBlank()) {
                    listSb.append("\n  RSI: ").append(matchedRow.getRsiHandle()).append(" ").append(matchedRow.isVerified() ? "(✓)" : "(✗)");
                }
                if (pc.getReason() != null && !pc.getReason().isBlank()) {
                    listSb.append("\n  _").append(pc.getReason()).append("_");
                }
                listSb.append("\n");
            }
            children.add(TextDisplay.of(listSb.toString()));
            children.add(TextDisplay.of("-# Use dashboard for individual approve, or bulk approve below"));
            children.add(ActionRow.of(
                    Button.success("rsi_compare_approve:" + report.getSnowflakeID(), "Approve all role changes")
            ));
        } else {
            children.add(TextDisplay.of("-# No pending role changes"));
        }

        children.add(TextDisplay.of("-# Report ID: `" + report.getSnowflakeID() + "`"));
        return Container.of(children);
    }

    /** Builds the report container for edit after approval (no Approve button). */
    public static Container buildReportContainerApplied(RsiCompareReport report, String dashboardUrl) {
        List<ContainerChildComponent> children = new ArrayList<>();

        StringBuilder summarySb = new StringBuilder();
        summarySb.append("# RSI Compare Report\n");
        if (report.getSummary() != null) {
            summarySb.append("Perfect: ").append(report.getSummary().getPerfect()).append("\n")
                    .append("Wrong role: ").append(report.getSummary().getWrongRole()).append("\n")
                    .append("Name mismatch: ").append(report.getSummary().getNameMismatch()).append("\n")
                    .append("RSI only: ").append(report.getSummary().getRsiOnly()).append("\n")
                    .append("Discord only: ").append(report.getSummary().getDiscordOnly());
        }
        children.add(TextDisplay.of(summarySb.toString()));
        children.add(TextDisplay.of("## [View report](" + dashboardUrl + ")"));
        children.add(Separator.create(true, Separator.Spacing.LARGE));
        children.add(TextDisplay.of("-# Role changes applied"));
        children.add(TextDisplay.of("-# Report ID: `" + report.getSnowflakeID() + "`"));
        return Container.of(children);
    }

    private void postError(Guild guild, String channelId, String message) {
        MessageChannel channel = guild.getTextChannelById(channelId);
        if (channel != null) {
            channel.sendMessage("**RSI Compare Error**: " + message).queue();
        }
    }

    private String buildCsv(RsiCompareReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append("status,discord_id,discord_name,rsi_handle,rsi_rank,org_status,visibility,engagement_score,verified,report_flag\n");
        for (RsiCompareReport.ReportRow row : report.getRows()) {
            sb.append(escapeCsv(row.getStatus())).append(",");
            sb.append(escapeCsv(row.getDiscordId())).append(",");
            sb.append(escapeCsv(row.getDiscordName())).append(",");
            sb.append(escapeCsv(row.getRsiHandle())).append(",");
            sb.append(escapeCsv(row.getRsiRank())).append(",");
            sb.append(escapeCsv(row.getOrgStatus())).append(",");
            sb.append(escapeCsv(row.getVisibility())).append(",");
            sb.append(row.getEngagementScore()).append(",");
            sb.append(row.isVerified()).append(",");
            sb.append(escapeCsv(row.getReportFlag())).append("\n");
        }
        return sb.toString();
    }

    private static String escapeCsv(String s) {
        if (s == null) return "";
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
