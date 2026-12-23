package dev.coolbot.bot.services.coordination;

import dev.coolbot.bot.db.objects.Roster;
import java.util.*;

/** Channel IDs in standalone policies; stable VC group IDs in roster policies. Never contains bot identities. */
public record VoicePolicy(boolean enabled, String sourceId, List<String> destinationIds,
        List<String> callerRoleIds, boolean includeLeaders, boolean autoStart, boolean followGroups,
        boolean talkback, List<Team> teams, List<String> globalCallerRoleIds, List<String> talkbackRoleIds) {
    public VoicePolicy(boolean enabled,String sourceId,List<String> destinationIds,List<String> callerRoleIds,boolean includeLeaders,boolean autoStart,boolean followGroups,boolean talkback,List<Team> teams){this(enabled,sourceId,destinationIds,callerRoleIds,includeLeaders,autoStart,followGroups,talkback,teams,List.of(),List.of());}
    public record Team(String name, List<String> callerRoleIds, List<String> destinationIds, int priority) {
        public Team { callerRoleIds=clean(callerRoleIds);destinationIds=clean(destinationIds); }
    }

    public VoicePolicy {
        destinationIds = clean(destinationIds); callerRoleIds = clean(callerRoleIds);
        globalCallerRoleIds=clean(globalCallerRoleIds);talkbackRoleIds=clean(talkbackRoleIds);
        if(teams!=null&&teams.stream().anyMatch(Objects::isNull))throw new IllegalArgumentException("Team entries cannot be null.");
        teams = teams == null ? List.of() : List.copyOf(teams);
    }
    private static List<String> clean(List<String> values) {
        return values == null ? List.of() : values.stream().filter(Objects::nonNull).distinct().toList();
    }
    public void validate() {
        if (!enabled) return;
        if (sourceId == null || sourceId.isBlank() || sourceId.length() > 64) throw new IllegalArgumentException("Choose a command channel or group.");
        if (destinationIds.size() > 24 || callerRoleIds.size() > 30 || teams.size() > 12) throw new IllegalArgumentException("Voice policy exceeds supported capacity.");
        if (destinationIds.contains(sourceId)) throw new IllegalArgumentException("Command cannot also be a destination.");
        if (callerRoleIds.isEmpty() && globalCallerRoleIds.isEmpty() && teams.isEmpty() && !includeLeaders) throw new IllegalArgumentException("Choose allowed callers.");
        if(globalCallerRoleIds.size()>30||talkbackRoleIds.size()>30)throw new IllegalArgumentException("Too many voice access roles.");
        if (destinationIds.isEmpty() && !followGroups) throw new IllegalArgumentException("Choose at least one destination.");
        Set<String> teamNames=new HashSet<>();
        for (Team t : teams) {
            if (t == null || t.name() == null || t.name().isBlank() || t.name().length() > 80
                    || t.callerRoleIds() == null || t.destinationIds() == null || t.callerRoleIds().isEmpty()
                    || t.priority() < 0 || t.priority() > 100) throw new IllegalArgumentException("Invalid team audience.");
            if (t.destinationIds().contains(sourceId)) throw new IllegalArgumentException("Teams cannot relay into command.");
            if(t.callerRoleIds().size()>30||t.destinationIds().size()>24)throw new IllegalArgumentException("Choose a bounded, explicit audience for each team.");
            if(!teamNames.add(t.name().toLowerCase(Locale.ROOT)))throw new IllegalArgumentException("Team names must be unique.");
        }
    }
    /** Structural roster edits can remove groups without broadening any existing audience. */
    public VoicePolicy forRoster(Roster roster){
        Set<String> groups=roster.getVcGroups()==null?Set.of():roster.getVcGroups().keySet();
        List<String> destinations=destinationIds.stream().filter(groups::contains).toList();
        List<Team> adjusted=teams.stream().map(t->new Team(t.name(),t.callerRoleIds(),t.destinationIds().stream().filter(groups::contains).toList(),t.priority())).toList();
        boolean on=enabled&&groups.contains(sourceId)&&(followGroups||!destinations.isEmpty());
        return new VoicePolicy(on,sourceId,destinations,callerRoleIds,includeLeaders,autoStart,followGroups,talkback,adjusted,globalCallerRoleIds,talkbackRoleIds);
    }
    public void validateRoster(Roster roster) {
        validate(); if (!enabled) return;
        var groups = roster.getVcGroups();
        if (groups == null || !groups.containsKey(sourceId) || !groups.keySet().containsAll(destinationIds))
            throw new IllegalArgumentException("Voice setup refers to a missing roster VC group.");
        for (Team team : teams) if (!groups.keySet().containsAll(team.destinationIds()))
            throw new IllegalArgumentException("A team refers to a missing roster VC group.");
    }
    public Map<String, String> resolve(Roster roster) {
        validateRoster(roster);
        Map<String, String> channels = new LinkedHashMap<>();
        if (!enabled || roster.getVoiceChannels() == null) return channels;
        var ids = followGroups ? roster.getVcGroups().keySet() : new LinkedHashSet<>(destinationIds);
        String source = roster.getVoiceChannels().get(sourceId);
        if (source == null) throw new IllegalArgumentException("Waiting for the command roster channel.");
        channels.put(sourceId, source);
        for (String id : ids) if (!id.equals(sourceId)) {
            String channel = roster.getVoiceChannels().get(id);
            if (channel == null) throw new IllegalArgumentException("Waiting for roster channel " + id + ".");
            channels.put(id, channel);
        }
        return channels;
    }
}
