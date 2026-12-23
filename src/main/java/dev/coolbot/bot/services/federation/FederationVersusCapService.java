package dev.coolbot.bot.services.federation;

import dev.coolbot.bot.db.dbutils.FederationUtils;
import dev.coolbot.bot.db.objects.Federation;
import dev.coolbot.bot.db.objects.Roster;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class FederationVersusCapService {

    private FederationVersusCapService() {
    }

    public static String checkJoinAllowed(Roster roster, String userId) {
        if (roster == null || userId == null) {
            return null;
        }
        String guildId = roster.getGuildID();
        String rosterId = roster.getSnowflakeID();
        List<Federation> feds = FederationUtils.findVersusActiveForGuildRoster(guildId, rosterId);
        for (Federation f : feds) {
            Integer cap = f.getMaxSignupsByGuildId().get(guildId);
            if (cap == null || cap <= 0) {
                continue;
            }
            boolean already = isUserOnRoster(roster, userId);
            int unique = countUniqueSignedUp(roster);
            if (!already && unique >= cap) {
                return "This roster is capped at " + cap + " signups for the active versus federation.";
            }
        }
        return null;
    }

    private static boolean isUserOnRoster(Roster roster, String userId) {
        if (roster.getVcGroups() == null) {
            return false;
        }
        for (Roster.VCGroup g : roster.getVcGroups().values()) {
            if (g.getRoles() == null) {
                continue;
            }
            for (Roster.RosterRole role : g.getRoles().values()) {
                if (role.getMemberIDs() != null && role.getMemberIDs().contains(userId)) {
                    return true;
                }
                if (role.getSubRoles() != null) {
                    for (Roster.RosterRole sub : role.getSubRoles().values()) {
                        if (sub.getMemberIDs() != null && sub.getMemberIDs().contains(userId)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    static int countUniqueSignedUp(Roster roster) {
        Set<String> ids = new HashSet<>();
        if (roster.getVcGroups() == null) {
            return 0;
        }
        for (Roster.VCGroup g : roster.getVcGroups().values()) {
            if (g.getRoles() == null) {
                continue;
            }
            for (Roster.RosterRole role : g.getRoles().values()) {
                if (role.getMemberIDs() != null) {
                    ids.addAll(role.getMemberIDs());
                }
                if (role.getSubRoles() != null) {
                    for (Roster.RosterRole sub : role.getSubRoles().values()) {
                        if (sub.getMemberIDs() != null) {
                            ids.addAll(sub.getMemberIDs());
                        }
                    }
                }
            }
        }
        return ids.size();
    }
}
