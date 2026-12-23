package dev.coolbot.bot.utils;

import dev.coolbot.bot.db.objects.Roster;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.Set;

/** Limits for roster role structure (join menu lists top-level roles across VC groups). */
public final class RosterRoleLimits {

    public static final int MAX_ROLES_PER_VC_GROUP = 20;
    public static final int MAX_SUB_ROLES_PER_ROLE = 20;
    public static final int MAX_JOIN_SELECT_OPTIONS_PER_ROSTER = 25;

    private RosterRoleLimits() {
    }

    public static Optional<String> validate(Roster roster) {
        if (roster == null || roster.getVcGroups() == null || roster.getVcGroups().isEmpty()) {
            return Optional.empty();
        }

        LinkedHashMap<String, Roster.VCGroup> vcGroups = roster.getVcGroups();
        Set<String> allSubRoleIds = collectAllSubRoleIds(vcGroups);

        int totalTopLevel = 0;
        for (Roster.VCGroup vcGroup : vcGroups.values()) {
            if (vcGroup == null || vcGroup.getRoles() == null) {
                continue;
            }
            int topLevelInGroup = countTopLevelRoles(vcGroup, allSubRoleIds);
            if (topLevelInGroup > MAX_ROLES_PER_VC_GROUP) {
                return Optional.of("Maximum " + MAX_ROLES_PER_VC_GROUP + " roles per VC group.");
            }
            totalTopLevel += topLevelInGroup;

            for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                if (role == null) {
                    continue;
                }
                if (role.getSubRoles() != null && role.getSubRoles().size() > MAX_SUB_ROLES_PER_ROLE) {
                    return Optional.of("Maximum " + MAX_SUB_ROLES_PER_ROLE + " sub-roles per role.");
                }
            }
        }

        if (totalTopLevel > MAX_JOIN_SELECT_OPTIONS_PER_ROSTER) {
            return Optional.of("Maximum " + MAX_JOIN_SELECT_OPTIONS_PER_ROSTER + " roles per roster.");
        }

        return Optional.empty();
    }

    private static Set<String> collectAllSubRoleIds(LinkedHashMap<String, Roster.VCGroup> vcGroups) {
        Set<String> ids = new HashSet<>();
        for (Roster.VCGroup vcGroup : vcGroups.values()) {
            if (vcGroup == null || vcGroup.getRoles() == null) {
                continue;
            }
            for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                if (role == null || role.getSubRoles() == null) {
                    continue;
                }
                ids.addAll(role.getSubRoles().keySet());
            }
        }
        return ids;
    }

    private static int countTopLevelRoles(Roster.VCGroup vcGroup, Set<String> allSubRoleIds) {
        int count = 0;
        for (String roleId : vcGroup.getRoles().keySet()) {
            if (!allSubRoleIds.contains(roleId)) {
                count++;
            }
        }
        return count;
    }
}
