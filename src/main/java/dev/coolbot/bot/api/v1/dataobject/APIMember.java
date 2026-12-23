package dev.coolbot.bot.api.v1.dataobject;

import dev.coolbot.bot.db.objects.GuildActivity;
import net.dv8tion.jda.api.entities.Member;

import java.util.HashSet;
import java.util.Set;

public class APIMember extends APIObject {
    private final String avatar_url;
    private final String user_name;
    private final String global_name;
    private final GuildActivity activity;
    private Set<String> roleIds;

    public APIMember(Member member) {
        super(member.getId(), member.getEffectiveName(), APIObjectType.MEMBER);
        this.avatar_url = member.getEffectiveAvatarUrl();
        this.user_name = member.getEffectiveName();
        this.activity = null;
        this.global_name = null;
    }


    public APIMember(Member member, boolean inclRoles) {
        super(member.getId(), member.getEffectiveName(), APIObjectType.MEMBER);
        this.avatar_url = member.getEffectiveAvatarUrl();
        this.user_name = member.getEffectiveName();
        this.global_name = member.getUser().getName();
        this.activity = null;
        if(inclRoles){
            roleIds = new HashSet<>();
            member.getRoles().forEach(role -> roleIds.add(role.getId()));
        }
    }
    public APIMember(Member member, GuildActivity activity) {
        super(member.getId(), member.getEffectiveName(), APIObjectType.MEMBER);
        this.avatar_url = member.getEffectiveAvatarUrl();
        this.user_name = member.getEffectiveName();
        this.activity = activity;
        this.global_name = null;
    }
}
