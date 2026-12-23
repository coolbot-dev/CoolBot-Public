package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.ModalInteractionContext;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.FeatureRoleUtil;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;

import java.util.ArrayList;
import java.util.List;

public class RosterChecks {

    /**
     * Guild-level actions that require the roster {@code manage_role} option only (not {@code create_role}).
     * When {@code manage_role} has no role IDs configured, matches dashboard/API semantics: any member may manage.
     */
    public static boolean canManageAtGuildLevel(String guildId, Member member) {
        if (guildId == null || member == null) return false;
        if (member.isOwner()) return true;

        var guildConfig = GuildsUtils.findGuildByID(guildId);
        if (guildConfig == null) return false;
        var rosterFeature = guildConfig.getFeature(GuildFeatureType.ROSTER);
        if (rosterFeature == null || !rosterFeature.isEnabled()) return false;

        List<String> manageRoles = rosterFeature.getOption("manage_role").getValues();
        if (manageRoles == null || manageRoles.isEmpty()) {
            return true;
        }

        var guild = Bot.jda.getGuildById(guildId);
        return FeatureRoleUtil.memberHasAnyRole(member, guild, manageRoles);
    }

    public static boolean canCreate(String guildId, Member member) {
        if (guildId == null || member == null) return false;
        if (member.isOwner()) return true;
        return hasAnyRosterRole(guildId, member, "create_role") || hasAnyRosterRole(guildId, member, "manage_role");
    }

    public static boolean canView(String guildId, Member member) {
        if (guildId == null || member == null) return false;
        if (member.isOwner()) return true;
        return hasAnyRosterRole(guildId, member, "view_role") || canCreate(guildId, member);
    }


    public static boolean canManage(Roster roster, SlashCommandContext ctx){
        return canManage(roster, ctx.getMember());
    }
    public static boolean canManage(Roster roster, ButtonInteractionContext ctx){
        return canManage(roster, ctx.getMember());
    }
    public static boolean canManage(Roster roster, ModalInteractionContext ctx){
        return canManage(roster, ctx.getMember());
    }
    public static boolean canManage(Roster roster, Member member){
        if (roster == null || member == null) return false;

        if(member.getId().equals(roster.getOwnerID())) {
            return true;
        }
        return hasAnyRosterRole(roster.getGuildID(), member, "manage_role");
    }

    public static boolean canView(Roster roster, Member member){
        if (roster == null || member == null) return false;

        if(member.getId().equals(roster.getOwnerID())) {
            return true;
        }

        return canView(roster.getGuildID(), member);
    }

    public static boolean canManageGuild(String guildId, Member member) {
        return canCreate(guildId, member);
    }

    private static boolean hasAnyRosterRole(String guildID, Member member, String optionName) {
        if (guildID == null || member == null || optionName == null || optionName.isBlank()) return false;
        if (member.isOwner()) return true;

        var guildConfig = GuildsUtils.findGuildByID(guildID);
        if (guildConfig == null) return false;
        var rosterFeature = guildConfig.getFeature(GuildFeatureType.ROSTER);
        if (rosterFeature == null) return false;
        var option = rosterFeature.getOption(optionName);
        if (option == null) return false;

        List<String> roleIds = option.getValues();
        if (roleIds == null || roleIds.isEmpty()) return false;

        var guild = Bot.jda.getGuildById(guildID);
        return FeatureRoleUtil.memberHasAnyRole(member, guild, roleIds);
    }

    /**
     * Matches {@code /rstr list} and other roster slash commands: if {@code view_role} is unset,
     * everyone may view; otherwise member needs view, create, or manage roster roles.
     */
    public static boolean canUsePublicRosterSlashCommands(Guild guild, Member member) {
        if (guild == null || member == null) {
            return false;
        }
        String guildId = guild.getId();
        var guildConfig = GuildsUtils.findGuildByID(guildId);
        if (guildConfig == null) {
            return false;
        }
        List<String> viewRoleIds = new ArrayList<>(guildConfig.getFeature(GuildFeatureType.ROSTER).getOption("view_role").getValues());
        if (viewRoleIds.isEmpty()) {
            return true;
        }
        viewRoleIds.addAll(guildConfig.getFeature(GuildFeatureType.ROSTER).getOption("create_role").getValues());
        viewRoleIds.addAll(guildConfig.getFeature(GuildFeatureType.ROSTER).getOption("manage_role").getValues());
        for (String roleId : viewRoleIds) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                continue;
            }
            Role role = guild.getRoleById(roleId);
            if (role != null && member.getRoles().contains(role)) {
                return true;
            }
        }
        return false;
    }

    public static boolean canEnd(Roster roster) {
        if(roster.isEnded()){
            return false;
        }
        return roster.isStarted();
    }

    public static boolean canArchive(Roster roster) {
        if (!roster.isStarted()) {
            return true;
        }
        return roster.isEnded();
    }

}
