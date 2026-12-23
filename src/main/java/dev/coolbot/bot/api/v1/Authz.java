package dev.coolbot.bot.api.v1;

import dev.coolbot.bot.Bot;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;

/**
 * Centralized authorization helpers for guild API requests.
 */
public final class Authz {
    private Authz() {}

    public static boolean isOwnerUser(String userId) {
        return userId != null && userId.equals(Bot.config.getOwnerID());
    }

    public static boolean canManageServer(Member member) {
        return member != null && member.hasPermission(Permission.MANAGE_SERVER);
    }

    public static boolean hasRole(Member member, net.dv8tion.jda.api.entities.Role role) {
        return member != null && role != null && member.getRoles().contains(role);
    }
}
