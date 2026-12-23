package dev.coolbot.bot.services.coordination;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.*;
import dev.coolbot.bot.db.objects.VCManChannel;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.utils.*;
import net.dv8tion.jda.api.entities.*;
import org.bson.Document;
import java.util.*;
import static com.mongodb.client.model.Filters.*;
import static com.mongodb.client.model.Updates.*;

/** Scoped dynamic channels: an administrator approves the route and the channel owner opts in. */
public final class ManagedVoiceIntegration {
    private ManagedVoiceIntegration(){}
    public static void setRoutes(String guild,String relay,List<String> routes,Member actor){
        CoordinationService.authorize(actor,null);if(routes==null||routes.size()>12)throw new IllegalArgumentException("Select at most 12 managed routes.");
        var gc=GuildsUtils.findGuildByID(guild);Set<String> valid=new HashSet<>(VCManagerRouteSupport.getManagedJoinChannelIds(gc));if(!valid.containsAll(routes))throw new IllegalArgumentException("Select configured join-to-create routes.");
        if(Bot.database.getCollection("voice_coordination_configs").updateOne(eq("_id",guild+":"+relay),combine(set("managedRoutes",routes),inc("revision",1))).getMatchedCount()!=1)throw new IllegalArgumentException("Relay not found.");
    }
    public static void participate(Guild guild,String channel,boolean enabled,Member actor){
        Document d=Bot.database.getCollection("voicechannels").find(eq("snowflakeID",channel)).first();
        if(d==null||guild.getVoiceChannelById(channel)==null)throw new IllegalArgumentException("Managed voice channel not found.");
        VCManChannel managed=GsonUtils.getGson().fromJson(d.toJson(),VCManChannel.class);
        if(actor==null||!actor.getGuild().getId().equals(guild.getId())||(!CoordinationService.canManage(actor)&&!actor.getId().equals(managed.getOwnerId())))throw new SecurityException("Only the channel owner or server manager may change relay participation.");
        Bot.database.getCollection("voicechannels").updateOne(eq("snowflakeID",channel),set("relayOptIn",enabled));
        if(!enabled)CoordinationService.INSTANCE.channelVacated(guild.getId(),channel);
    }
    public static Map<String,String> destinations(String guild,String relay){
        Document cfg=Bot.database.getCollection("voice_coordination_configs").find(eq("_id",guild+":"+relay)).first();
        List<String> routes=cfg==null?List.of():cfg.getList("managedRoutes",String.class,List.of());Map<String,String> result=new LinkedHashMap<>();Guild g=Bot.jda.getGuildById(guild);if(g==null||routes.isEmpty())return result;
        for(Document d:Bot.database.getCollection("voicechannels").find(and(in("sourceChannelId",routes),eq("relayOptIn",true)))){
            String id=d.getString("snowflakeID");var ch=g.getVoiceChannelById(id);
            if(ch!=null&&ch.getMembers().stream().anyMatch(m->!m.getUser().isBot()))result.put(id,id);
        }return result;
    }
}
