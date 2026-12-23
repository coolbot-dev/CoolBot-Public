package dev.coolbot.bot.utils;

import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;

import java.util.Collection;
import java.util.Set;

public final class FeatureRoleUtil {

    private static final Set<String> UNCONFIGURED_ROLE_IDS = Set.of("DEFAULT_VALUE", "unknown");

    private FeatureRoleUtil() {}

    public static boolean isConfiguredRoleId(String roleId) {
        if (roleId == null || roleId.isBlank() || UNCONFIGURED_ROLE_IDS.contains(roleId)) {
            return false;
        }
        try {
            Long.parseLong(roleId);
            return true;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    public static boolean hasExplicitConfiguredRoles(Collection<String> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            return false;
        }
        for (String roleId : roleIds) {
            if (isConfiguredRoleId(roleId)) {
                return true;
            }
        }
        return false;
    }

    public static boolean memberHasAnyRole(Member member, Guild guild, Collection<String> roleIds) {
        if (member == null || guild == null || roleIds == null || roleIds.isEmpty()) {
            return false;
        }
        for (String roleId : roleIds) {
            if (!isConfiguredRoleId(roleId)) {
                continue;
            }
            Role role = guild.getRoleById(roleId);
            if (role != null && member.getRoles().contains(role)) {
                return true;
            }
        }
        return false;
    }
}
