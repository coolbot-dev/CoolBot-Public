package dev.coolbot.bot.api.realtime;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class RosterCollaborationAdapter implements CollaborationAdapter {

    @Override
    public AccessResult canAccess(String userId, String entityId) {
        if (entityId == null || entityId.isBlank()) {
            return AccessResult.fail("Invalid rosterId");
        }

        Roster roster = DBUtils.findRosterByID(entityId).orElse(null);
        if (roster == null) {
            return AccessResult.fail("Roster not found");
        }

        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            return AccessResult.fail("Guild not found");
        }

        Member member = guild.getMemberById(userId);
        if (member == null) {
            return AccessResult.fail("Not a guild member");
        }

        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return AccessResult.fail("Guild manager not found");
        }

        GuildFeature rosterFeature = guildManager.getConfig().getFeature(GuildFeatureType.ROSTER);
        if (rosterFeature == null || !rosterFeature.isEnabled()) {
            return AccessResult.fail("Roster feature disabled");
        }

        Set<String> allowed = new HashSet<>();
        allowed.addAll(rosterFeature.getOption("view_role").getValues());
        allowed.addAll(rosterFeature.getOption("create_role").getValues());
        allowed.addAll(rosterFeature.getOption("manage_role").getValues());

        if (allowed.isEmpty()) {
            return AccessResult.ok();
        }

        for (String roleId : allowed) {
            if (isInvalidRoleId(roleId)) {
                continue;
            }
            Role role = guild.getRoleById(roleId);
            if (role != null && member.getRoles().contains(role)) {
                return AccessResult.ok();
            }
        }

        return AccessResult.fail("Insufficient roster permissions");
    }

    @Override
    public AccessResult canManage(String userId, String entityId) {
        if (entityId == null || entityId.isBlank()) {
            return AccessResult.fail("Invalid rosterId");
        }

        Roster roster = DBUtils.findRosterByID(entityId).orElse(null);
        if (roster == null) {
            return AccessResult.fail("Roster not found");
        }

        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            return AccessResult.fail("Guild not found");
        }

        Member member = guild.getMemberById(userId);
        if (member == null) {
            return AccessResult.fail("Not a guild member");
        }

        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return AccessResult.fail("Guild manager not found");
        }

        GuildFeature rosterFeature = guildManager.getConfig().getFeature(GuildFeatureType.ROSTER);
        if (rosterFeature == null || !rosterFeature.isEnabled()) {
            return AccessResult.fail("Roster feature disabled");
        }

        List<String> manageRoles = rosterFeature.getOption("manage_role").getValues();
        if (manageRoles.isEmpty()) {
            return AccessResult.fail("No manage roles configured");
        }

        for (String roleId : manageRoles) {
            if (isInvalidRoleId(roleId)) {
                continue;
            }
            Role role = guild.getRoleById(roleId);
            if (role != null && member.getRoles().contains(role)) {
                return AccessResult.ok();
            }
        }

        return AccessResult.fail("Insufficient manage permissions");
    }

    private boolean isInvalidRoleId(String roleId) {
        return roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown");
    }
}
