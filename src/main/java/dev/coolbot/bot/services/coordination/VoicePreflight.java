package dev.coolbot.bot.services.coordination;

import net.dv8tion.jda.api.*;
import net.dv8tion.jda.api.entities.Guild;
import java.util.*;

/** Read-only channel-specific matching; installation count alone is not usable capacity. */
public final class VoicePreflight {
    private VoicePreflight(){}
    public static Permission[] permissions(boolean source,boolean talkback){
        if (source && !talkback) {
            return new Permission[]{Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT};
        }
        return new Permission[]{Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT,
                Permission.VOICE_SPEAK, Permission.PRIORITY_SPEAKER};
    }
    public static Map<String,Object> check(Guild guild,String owner,String source,boolean talkback,Map<String,String> resolved,List<JDA> identities){
        return check(guild,owner,source,talkback,resolved,identities,false);
    }
    public static Map<String,Object> check(Guild guild,String owner,String source,boolean talkback,Map<String,String> resolved,List<JDA> identities,boolean plannedRestart){
        if(resolved.size()<2||resolved.size()>25||new HashSet<>(resolved.values()).size()!=resolved.size())throw new IllegalArgumentException("Choose command and 1–24 unique audience channels.");
        Map<String,List<String>> candidates=new LinkedHashMap<>();List<Map<String,Object>> checks=new ArrayList<>();
        Set<String> reclaimable=dev.coolbot.bot.utils.audio.PlayerManager.reclaimableWorkers(guild.getId());
        for(String channel:resolved.values()){
            List<String> allowed=new ArrayList<>();boolean exists=guild.getVoiceChannelById(channel)!=null;int installed=0,permitted=0;
            for(JDA j:identities){
                Guild worker=j.getGuildById(guild.getId());if(worker==null||j.getStatus()!=JDA.Status.CONNECTED)continue;installed++;
                var vc=worker.getVoiceChannelById(channel);if(vc==null||!worker.getSelfMember().hasPermission(vc,permissions(channel.equals(source),talkback)))continue;permitted++;
                String bot=j.getSelfUser().getId();var am=worker.getAudioManager();
                boolean alreadyOwned=VoiceResourcePool.claims(guild.getId()).stream().anyMatch(c->c.botId().equals(bot)&&(c.owner().equals(owner)||c.owner().startsWith(owner+":"))&&(plannedRestart||c.channelId().equals(channel)));
                if(alreadyOwned||reclaimable.contains(bot)||(VoiceResourcePool.available(guild.getId(),bot,"")&&!am.isConnected()&&!am.getConnectionStatus().name().startsWith("CONNECTING")))allowed.add(bot);
            }
            boolean channelFree=VoiceResourcePool.channelAvailable(guild.getId(),channel,owner);if(!channelFree)allowed.clear();
            candidates.put(channel,allowed);
            String code=!exists?"CHANNEL_UNAVAILABLE":!channelFree?"CHANNEL_IN_USE":installed==0?"IDENTITIES_MISSING":permitted==0?"MISSING_PERMISSIONS":allowed.isEmpty()?"CAPACITY_IN_USE":"READY";
            checks.add(Map.of("channelId",channel,"source",channel.equals(source),"code",code,"eligibleIdentities",allowed.size()));
        }
        boolean feasible;try{VoiceResourcePool.match(candidates);feasible=true;}catch(IllegalStateException noMatch){feasible=false;}
        return Map.of("ready",feasible,"required",resolved.size(),"checks",checks,"checkedAt",System.currentTimeMillis());
    }
}
