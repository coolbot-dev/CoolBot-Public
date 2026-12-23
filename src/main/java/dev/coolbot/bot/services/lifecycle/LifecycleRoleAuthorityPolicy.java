package dev.coolbot.bot.services.lifecycle;

import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;

import java.util.Collection;
import java.util.List;

public interface LifecycleRoleAuthorityPolicy {
    boolean isCompareAuthorityEnabled(Guild guild);
    List<Role> filterRolesForRestore(Guild guild, Member member, Collection<Role> candidates);
    List<Role> filterRolesForStageAdds(Guild guild, Member member, Collection<Role> candidates);
    List<Role> filterRolesForStageRemovals(Guild guild, Member member, Collection<Role> candidates);
}
