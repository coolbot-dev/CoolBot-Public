package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.objects.RsiCompareReport;
import dev.coolbot.bot.db.objects.RsiLink;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.services.rsi.RsiCompareConfigService;
import dev.coolbot.bot.services.rsi.RsiCompareService;
import dev.coolbot.bot.services.rsi.RsiLinkRepository;
import dev.coolbot.bot.services.rsi.RsiMember;
import dev.coolbot.bot.services.rsi.RsiProfileScraper;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * When a Discord member's nickname or roles change, computes the single updated compare row
 * and publishes rsi_compare.member.updated so the dashboard can patch that row instead of refetching the whole table.
 */
public final class RsiCompareRealtimeHelper {

    private static final RsiCompareConfigService configService = new RsiCompareConfigService();
    private static final RsiLinkRepository linkRepo = new RsiLinkRepository();
    private static final RsiCompareService compareService = new RsiCompareService();

    private RsiCompareRealtimeHelper() {}

    /**
     * Called from RealtimeGuildMemberListener when nickname or roles change.
     * If we can find the RSI member paired with this Discord user and compute the row, publish rsi_compare.member.updated.
     * Otherwise publish guild.member.updated so the frontend can do a full refresh.
     */
    public static void onGuildMemberUpdated(Guild guild, Member member, String changeType) {
        if (guild == null || member == null || member.getUser().isBot()) {
            if (guild != null && member != null) {
                RealtimeEvents.publishGuildMemberUpdated(guild.getId(), member.getId(), changeType);
            }
            return;
        }
        String guildId = guild.getId();
        var config = configService.get(guildId);
        List<RsiMember> roster = config != null ? config.getStoredRoster() : null;
        if (config == null || roster == null || roster.isEmpty()) {
            RealtimeEvents.publishGuildMemberUpdated(guildId, member.getId(), changeType);
            return;
        }

        Map<String, String> verifiedHandles = new HashMap<>();
        for (RsiLink link : linkRepo.getByGuild(guildId)) {
            if (link.isVerified() && link.getRsiHandle() != null) {
                String sanitized = RsiProfileScraper.sanitizeHandle(link.getRsiHandle());
                if (sanitized != null) {
                    verifiedHandles.put(link.getDiscordUserId(), sanitized.toLowerCase());
                }
            }
        }

        RsiMember rsiMember = findRsiMemberForDiscordUser(member, roster, verifiedHandles);
        if (rsiMember == null) {
            RealtimeEvents.publishGuildMemberUpdated(guildId, member.getId(), changeType);
            return;
        }

        GuildManager gm = Bot.guildManagers != null ? Bot.guildManagers.get(guildId) : null;
        RsiCompareReport.ReportRow row = compareService.computeRowForMember(guildId, member, rsiMember, config, verifiedHandles, gm);
        if (row != null) {
            RealtimeEvents.publishRsiCompareMemberUpdated(guildId, "updated", rsiMember.getMemberId(), member.getId(), row.getStatus(), row);
        } else {
            RealtimeEvents.publishGuildMemberUpdated(guildId, member.getId(), changeType);
        }
    }

    private static RsiMember findRsiMemberForDiscordUser(
            Member member,
            List<RsiMember> roster,
            Map<String, String> verifiedHandles
    ) {
        String displayLower = (member.getEffectiveName() != null ? member.getEffectiveName() : "").toLowerCase();
        String verifiedHandle = verifiedHandles.get(member.getId());

        if (verifiedHandle != null) {
            Optional<RsiMember> byHandle = roster.stream()
                    .filter(r -> !r.isSyntheticHandle() && r.getHandle().toLowerCase().equals(verifiedHandle))
                    .findFirst();
            if (byHandle.isPresent()) return byHandle.get();
        }
        return roster.stream()
                .filter(r -> !r.isSyntheticHandle() && r.getHandle().toLowerCase().equals(displayLower))
                .findFirst()
                .orElse(null);
    }
}
