package dev.coolbot.bot.interactions.commands.poll;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.Poll;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.FeatureRoleUtil;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

import java.util.ArrayList;
import java.util.List;

public final class PollPermissionSupport {

    private PollPermissionSupport() {}

    public static boolean canView(Member member, Guild guild) {
        if (member == null || guild == null) {
            return false;
        }
        if (member.isOwner()) {
            return true;
        }
        try {
            var guildConfig = GuildsUtils.findGuildByID(guild.getId());
            if (guildConfig == null) return false;
            var pollFeature = guildConfig.getFeature(GuildFeatureType.POLL);
            if (pollFeature == null || !pollFeature.isEnabled()) return false;
            List<String> viewRoles = new ArrayList<>(pollFeature.getOption("view_role").getValues());
            if (viewRoles.isEmpty()) return true;
            viewRoles.addAll(pollFeature.getOption("create_role").getValues());
            viewRoles.addAll(pollFeature.getOption("manage_role").getValues());
            return FeatureRoleUtil.memberHasAnyRole(member, guild, viewRoles);
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean canCreate(Member member, Guild guild) {
        if (member == null || guild == null) {
            return false;
        }
        if (member.isOwner()) {
            return true;
        }
        try {
            var guildConfig = GuildsUtils.findGuildByID(guild.getId());
            if (guildConfig == null) return false;
            var pollFeature = guildConfig.getFeature(GuildFeatureType.POLL);
            if (pollFeature == null || !pollFeature.isEnabled()) return false;
            return FeatureRoleUtil.memberHasAnyRole(member, guild, pollFeature.getOption("create_role").getValues())
                || FeatureRoleUtil.memberHasAnyRole(member, guild, pollFeature.getOption("manage_role").getValues());
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean canManage(Poll poll, Member member) {
        if (poll == null || member == null) {
            return false;
        }
        if (member.getId().equals(poll.getOwnerID()) || member.isOwner()) {
            return true;
        }
        try {
            Guild guild = Bot.jda.getGuildById(poll.getGuildID());
            if (guild == null) return false;
            var guildConfig = GuildsUtils.findGuildByID(poll.getGuildID());
            if (guildConfig == null) return false;
            var pollFeature = guildConfig.getFeature(GuildFeatureType.POLL);
            if (pollFeature == null || !pollFeature.isEnabled()) return false;
            return FeatureRoleUtil.memberHasAnyRole(member, guild, pollFeature.getOption("manage_role").getValues());
        } catch (Exception e) {
            return false;
        }
    }

}
