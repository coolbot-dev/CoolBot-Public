package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import org.bson.Document;

import java.util.List;

/**
 * KB view permission checks without HTTP Request (e.g. for AI tools).
 * Mirrors GuildKbController logic: edit implies view; article viewRoles; guild view_role.
 */
public final class KbViewPermissionUtil {

    private KbViewPermissionUtil() {}

    /** True if the member can view the guild KB at all (view_role or edit or manage server). */
    public static boolean canViewGuildKb(Member member, Guild guild) {
        if (member == null || guild == null) return false;
        if (member.hasPermission(Permission.MANAGE_SERVER)) return true;
        GuildManager gm = Bot.guildManagers.get(guild.getId());
        if (gm == null) return false;
        GuildFeature f = gm.getConfig().getFeature(GuildFeatureType.GUILD_KB);
        if (f == null || !f.isEnabled()) return false;
        if (memberHasKbEditRole(member, guild)) return true;
        List<String> viewRoles = f.getOption("view_role").getValues();
        if (viewRoles == null || viewRoles.isEmpty()) return true;
        for (String roleId : viewRoles) {
            if (roleId == null || "DEFAULT_VALUE".equals(roleId) || "unknown".equals(roleId)) continue;
            var role = guild.getRoleById(roleId);
            if (role != null && member.getRoles().contains(role)) return true;
        }
        return false;
    }

    /** True if the member can view this specific article (edit, or published + viewRoles). */
    public static boolean canViewArticle(Member member, Guild guild, Document articleDoc) {
        if (member == null || guild == null || articleDoc == null) return false;
        if (memberHasKbEditRole(member, guild)) return true;
        if (articleDoc.get("deletedAt") != null) return false;
        if (!GuildKbArticleUtils.isPublished(articleDoc)) return false;
        List<String> articleViewRoles = GuildKbArticleUtils.getViewRoles(articleDoc);
        if (articleViewRoles.isEmpty()) return true;
        for (String roleId : articleViewRoles) {
            if (roleId == null || roleId.isBlank()) continue;
            var r = guild.getRoleById(roleId);
            if (r != null && member.getRoles().contains(r)) return true;
        }
        return false;
    }

    private static boolean memberHasKbEditRole(Member member, Guild guild) {
        if (guild.getOwner() != null && guild.getOwner().getId().equals(member.getId())) return true;
        GuildManager gm = Bot.guildManagers.get(guild.getId());
        if (gm == null) return false;
        GuildFeature f = gm.getConfig().getFeature(GuildFeatureType.GUILD_KB);
        if (f == null || !f.isEnabled()) return false;
        for (String roleId : f.getOption("edit_role").getValues()) {
            if (roleId == null || "DEFAULT_VALUE".equals(roleId) || "unknown".equals(roleId)) continue;
            var role = guild.getRoleById(roleId);
            if (role != null && member.getRoles().contains(role)) return true;
        }
        return false;
    }
}
