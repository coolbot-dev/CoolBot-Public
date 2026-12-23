package dev.coolbot.bot.services.federation;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Federation;
import dev.coolbot.bot.db.objects.Roster;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Visibility-safe federation payloads: together = display names cross-guild; versus = counts only for peers.
 */
public final class FederationViewService {

    private FederationViewService() {
    }

    public static Map<String, Object> buildDetail(Federation f, String viewerGuildId) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("id", f.getSnowflakeID());
        root.put("hostGuildId", f.getHostGuildId());
        root.put("mode", f.getMode());
        root.put("status", f.getStatus());
        root.put("title", f.getTitle());
        root.put("createdAt", f.getCreatedAt());
        root.put("bridgeEndsAt", f.getBridgeEndsAt());
        root.put("relayDegraded", f.isRelayDegraded());
        root.put("inviteToken", viewerGuildId.equals(f.getHostGuildId()) ? f.getInviteToken() : null);
        if (viewerGuildId.equals(f.getHostGuildId())) {
            root.put("linkedRosters", new LinkedHashMap<>(f.getLinkedRosters()));
        } else {
            root.put("linkedRosters", linkedRosterSummaryForMember(f, viewerGuildId));
        }
        root.put("maxSignupsByGuildId", new LinkedHashMap<>(f.getMaxSignupsByGuildId()));
        root.put("defaultPeerMaxSignups", f.getDefaultPeerMaxSignups());
        root.put("relayByGuildId", relayByViewer(f.getRelayByGuildId(), f.getHostGuildId(), viewerGuildId));
        root.put("memberGuilds", memberSummaries(f.getMemberGuilds()));

        boolean together = "together".equalsIgnoreCase(f.getMode());
        Map<String, Object> rosterViews = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : f.getLinkedRosters().entrySet()) {
            String gid = e.getKey();
            String rid = e.getValue();
            if (rid == null || rid.isBlank()) {
                rosterViews.put(gid, Map.of("linked", false));
                continue;
            }
            if (gid.equals(viewerGuildId)) {
                rosterViews.put(gid, Map.of("linked", true, "rosterId", rid, "scope", "full"));
            } else if (together) {
                rosterViews.put(gid, togetherPeerRoster(rid, gid));
            } else {
                rosterViews.put(gid, versusPeerRoster(rid, gid));
            }
        }
        root.put("rosterViews", rosterViews);
        return root;
    }

    private static Map<String, Object> linkedRosterSummaryForMember(Federation f, String viewerGuildId) {
        Map<String, Object> m = new LinkedHashMap<>();
        LinkedHashSet<String> gids = new LinkedHashSet<>();
        if (f.getHostGuildId() != null) {
            gids.add(f.getHostGuildId());
        }
        for (Federation.MemberEntry me : f.getMemberGuilds()) {
            if (me.guildId != null) {
                gids.add(me.guildId);
            }
        }
        for (String gid : gids) {
            String rid = f.getLinkedRosters().get(gid);
            boolean linked = rid != null && !rid.isBlank();
            if (viewerGuildId.equals(gid)) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("linked", linked);
                if (linked) {
                    row.put("rosterId", rid);
                }
                m.put(gid, row);
            } else {
                m.put(gid, Map.of("linked", linked));
            }
        }
        return m;
    }

    /**
     * Full relay/bridge config only for the viewer's guild; other guilds get a minimal summary (no channel/thread ids).
     */
    private static Map<String, Object> relayByViewer(
        Map<String, Federation.GuildRelayBundle> in,
        String hostGuildId,
        String viewerGuildId
    ) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (in == null) {
            return out;
        }
        boolean hostViewer = hostGuildId != null && hostGuildId.equals(viewerGuildId);
        for (Map.Entry<String, Federation.GuildRelayBundle> e : in.entrySet()) {
            String gid = e.getKey();
            Federation.GuildRelayBundle b = e.getValue();
            if (gid == null || b == null) {
                continue;
            }
            if (gid.equals(viewerGuildId)) {
                out.put(gid, b);
            } else if (hostViewer) {
                out.put(gid, relayPeerSummary(b));
            }
        }
        return out;
    }

    private static Map<String, Object> relayPeerSummary(Federation.GuildRelayBundle b) {
        Map<String, Object> m = new LinkedHashMap<>();
        boolean ann = b.announcements != null
            && (b.announcements.mode != null && !b.announcements.mode.isBlank()
                || hasAnyId(b.announcements));
        boolean br = b.bridge != null && b.bridge.enabled
            && (nonBlank(b.bridge.sourceChannelId) || nonBlank(b.bridge.sourceThreadId));
        m.put("announcementsConfigured", ann);
        m.put("bridgeEnabled", br);
        return m;
    }

    private static boolean hasAnyId(Federation.RelayTarget t) {
        return nonBlank(t.channelId) || nonBlank(t.threadId) || nonBlank(t.parentChannelId);
    }

    private static boolean nonBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static List<Map<String, Object>> memberSummaries(List<Federation.MemberEntry> members) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Federation.MemberEntry m : members) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("guildId", m.guildId);
            row.put("status", m.status);
            row.put("joinedAt", m.joinedAt);
            list.add(row);
        }
        return list;
    }

    private static Map<String, Object> togetherPeerRoster(String rosterId, String rosterGuildId) {
        Optional<Roster> opt = DBUtils.findRosterByID(rosterId);
        if (opt.isEmpty()) {
            return Map.of("linked", true, "scope", "together", "rows", List.of());
        }
        Roster r = opt.get();
        Guild g = Bot.jda != null ? Bot.jda.getGuildById(rosterGuildId) : null;
        List<Map<String, String>> rows = new ArrayList<>();
        if (r.getVcGroups() != null) {
            for (Roster.VCGroup vg : r.getVcGroups().values()) {
                if (vg.getRoles() == null) {
                    continue;
                }
                for (Roster.RosterRole role : vg.getRoles().values()) {
                    if (role.getMemberIDs() == null) {
                        continue;
                    }
                    for (String uid : role.getMemberIDs()) {
                        String display = displayName(g, uid);
                        Map<String, String> row = new HashMap<>();
                        row.put("displayName", display);
                        row.put("slotOrRoleLabel", role.getRoleName());
                        rows.add(row);
                    }
                }
            }
        }
        return Map.of("linked", true, "scope", "together", "rows", rows);
    }

    private static String displayName(Guild guild, String userId) {
        if (guild != null) {
            Member m = guild.getMemberById(userId);
            if (m != null) {
                return m.getEffectiveName();
            }
        }
        return "Participant";
    }

    private static Map<String, Object> versusPeerRoster(String rosterId, String rosterGuildId) {
        Optional<Roster> opt = DBUtils.findRosterByID(rosterId);
        if (opt.isEmpty()) {
            return Map.of("linked", true, "scope", "versus", "signedUpCount", 0, "tentativeCount", 0);
        }
        Roster r = opt.get();
        int confirmed = FederationVersusCapService.countUniqueSignedUp(r);
        int tentative = countTentative(r);
        return Map.of(
            "linked", true,
            "scope", "versus",
            "signedUpCount", confirmed,
            "tentativeCount", tentative
        );
    }

    private static int countTentative(Roster roster) {
        int n = 0;
        if (roster.getVcGroups() == null) {
            return 0;
        }
        for (Roster.VCGroup g : roster.getVcGroups().values()) {
            if (g.getRoles() == null) {
                continue;
            }
            for (Roster.RosterRole role : g.getRoles().values()) {
                if (role.getTentativeMemberIDs() != null) {
                    n += role.getTentativeMemberIDs().size();
                }
                if (role.getSubRoles() != null) {
                    for (Roster.RosterRole sub : role.getSubRoles().values()) {
                        if (sub.getTentativeMemberIDs() != null) {
                            n += sub.getTentativeMemberIDs().size();
                        }
                    }
                }
            }
        }
        return n;
    }
}
