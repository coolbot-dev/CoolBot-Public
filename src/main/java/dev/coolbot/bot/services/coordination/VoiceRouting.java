package dev.coolbot.bot.services.coordination;

import java.util.Set;

/** Pure audience rules shared by live admission and delivery-time revocation checks. */
public final class VoiceRouting {
    private VoiceRouting(){}
    public static boolean sourceAllowed(VoicePolicy p,Set<String> roles,boolean leader){
        return (p.includeLeaders()&&leader)||any(roles,p.callerRoleIds())||any(roles,p.globalCallerRoleIds())||p.teams().stream().anyMatch(t->any(roles,t.callerRoleIds()));
    }
    public static boolean returnAllowed(VoicePolicy p,Set<String> roles,boolean leader){
        return p.talkback()&&((p.includeLeaders()&&leader)||any(roles,p.talkbackRoleIds().isEmpty()?p.callerRoleIds():p.talkbackRoleIds()));
    }
    public static int priority(VoicePolicy p,Set<String> roles,String destination){
        if(any(roles,p.globalCallerRoleIds()))return 1000;
        if(p.teams().isEmpty())return 0;
        return p.teams().stream().filter(t->t.destinationIds().contains(destination)&&any(roles,t.callerRoleIds())).mapToInt(VoicePolicy.Team::priority).max().orElse(-1);
    }
    private static boolean any(Set<String> roles,java.util.List<String> allowed){return allowed.stream().anyMatch(roles::contains);}
}
