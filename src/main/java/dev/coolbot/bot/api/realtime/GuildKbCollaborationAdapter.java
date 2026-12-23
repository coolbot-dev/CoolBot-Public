package dev.coolbot.bot.api.realtime;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import org.bson.Document;

public final class GuildKbCollaborationAdapter implements CollaborationAdapter {

    @Override
    public AccessResult canAccess(String userId, String entityId) {
        if (entityId == null || entityId.isBlank()) {
            return AccessResult.fail("Invalid article id");
        }

        Document doc = GuildKbArticleUtils.findById(entityId);
        if (doc == null) {
            return AccessResult.fail("Article not found");
        }

        String guildId = doc.getString("guildId");
        if (guildId == null || guildId.isBlank()) {
            return AccessResult.fail("Article has no guild");
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return AccessResult.fail("Guild not found");
        }

        Member member = guild.getMemberById(userId);
        if (member == null) {
            return AccessResult.fail("Not a guild member");
        }

        // Only editors can subscribe to the collab room
        if (!canEditGuildKb(userId, member, guild)) {
            return AccessResult.fail("Insufficient permissions for Guild KB");
        }

        return AccessResult.ok();
    }

    @Override
    public AccessResult canManage(String userId, String entityId) {
        return canAccess(userId, entityId);
    }

    private static boolean canEditGuildKb(String userId, Member member, Guild guild) {
        if (member.hasPermission(Permission.MANAGE_SERVER)) return true;
        return memberHasKbEditRole(member, guild);
    }

    private static boolean memberHasKbEditRole(Member member, Guild guild) {
        if (guild.getOwner() != null && guild.getOwner().getId().equals(member.getId())) return true;
        GuildManager gm = Bot.guildManagers.get(guild.getId());
        if (gm == null) return false;
        GuildFeature f = gm.getConfig().getFeature(GuildFeatureType.GUILD_KB);
        if (f == null || !f.isEnabled()) return false;
        for (String roleId : f.getOption("edit_role").getValues()) {
            if (roleId == null || "DEFAULT_VALUE".equals(roleId) || "unknown".equals(roleId)) continue;
            Role r = guild.getRoleById(roleId);
            if (r != null && member.getRoles().contains(r)) return true;
        }
        return false;
    }
}
