package dev.coolbot.bot.services.coordination;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.db.dbutils.FederationUtils;
import dev.coolbot.bot.db.objects.Federation;
import dev.coolbot.bot.services.GuildAuditService;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.*;
import net.dv8tion.jda.api.audio.hooks.ConnectionStatus;
import net.dv8tion.jda.api.entities.*;
import org.bson.Document;
import java.util.*;
import java.util.concurrent.*;
import static com.mongodb.client.model.Filters.*;
import static com.mongodb.client.model.Updates.*;

/** Explicit one-way federation grants. Existing text links never authorize audio. */
public final class FederationVoiceService {
    public static final FederationVoiceService INSTANCE=new FederationVoiceService();
    private final Map<String,Audience> audiences=new ConcurrentHashMap<>();
    private final Map<String,String> failures=new ConcurrentHashMap<>();
    private FederationVoiceService(){}
    public long incomingCount(String guild){return audiences.values().stream().filter(a->a.targetGuild.equals(guild)).count();}
    public void guildDisabled(String guild){for(Audience a:List.copyOf(audiences.values()))if(a.sourceGuild.equals(guild)||a.targetGuild.equals(guild)){audiences.remove(a.id);a.close();}}
    public static boolean participant(Federation f,String guild){return guild.equals(f.getHostGuildId())||f.getMemberGuilds().stream().anyMatch(m->guild.equals(m.guildId)&&"active".equals(m.status));}
    public static void validateFederation(Federation f,String source,String target){
        if(f==null||!"together".equals(f.getMode())||!"active".equals(f.getStatus())||source.equals(target)||!participant(f,source)||!participant(f,target))throw new IllegalArgumentException("Voice needs an active together federation with both servers accepted.");
    }
    public List<Document> list(String guild,Member actor){CoordinationService.authorize(actor,null);List<Document> out=new ArrayList<>();for(Document d:Bot.database.getCollection("federation_voice_grants").find(or(eq("sourceGuild",guild),eq("targetGuild",guild))).sort(com.mongodb.client.model.Sorts.descending("expiresAt")).limit(200)){Document view=new Document(d);view.remove("_id");view.remove("policyHash");if(!guild.equals(d.getString("targetGuild")))view.remove("channels");String id=d.getString("id");Audience live=audiences.get(id);boolean expired=d.getLong("expiresAt")<=System.currentTimeMillis();if(expired&&!"REVOKED".equals(d.getString("status")))view.put("status","EXPIRED");view.put("runtimeState",live==null?"WAITING":live.outputs.values().stream().allMatch(Output::connected)?"LIVE":"CONNECTING");view.put("runtimeError",failures.getOrDefault(id,""));out.add(view);}return out;}
    public String propose(String guild,Member actor,String federationId,String targetGuild,String relayId,String team){
        CoordinationService.authorize(actor,null);Federation f=FederationUtils.findById(federationId).orElse(null);validateFederation(f,guild,targetGuild);
        VoicePolicy policy=CoordinationService.INSTANCE.policy(guild,relayId);policy.validate();
        if(Bot.database.getCollection("federation_voice_grants").countDocuments(and(eq("sourceGuild",guild),ne("status","REVOKED"),gt("expiresAt",System.currentTimeMillis())))>=100)throw new IllegalArgumentException("This server has reached its active voice request limit.");
        if(!policy.teams().isEmpty()&&policy.teams().stream().noneMatch(t->t.name().equals(team)))throw new IllegalArgumentException("Choose the source team for this cross-server audience.");
        String id=UUID.randomUUID().toString();
        Bot.database.getCollection("federation_voice_grants").insertOne(new Document("_id",id).append("id",id).append("federationId",federationId).append("sourceGuild",guild).append("targetGuild",targetGuild).append("relayId",relayId).append("team",Objects.toString(team,""))
            .append("policyHash",GsonUtils.toJson(policy)).append("sourceActor",actor.getId()).append("status","PENDING").append("expiresAt",System.currentTimeMillis()+8*60*60*1000L));
        audit(guild,id,"requested",actor.getId());return id;
    }
    public void approve(String guild,Member actor,String id,List<String> channels){
        CoordinationService.authorize(actor,null);Document d=find(id);if(!guild.equals(d.getString("targetGuild"))||!"PENDING".equals(d.getString("status"))||d.getLong("expiresAt")<=System.currentTimeMillis())throw new SecurityException("This voice request is not available to this server.");
        validateFederation(FederationUtils.findById(d.getString("federationId")).orElse(null),d.getString("sourceGuild"),guild);
        if(channels==null||channels.isEmpty()||channels.size()>12||new HashSet<>(channels).size()!=channels.size())throw new IllegalArgumentException("Choose 1–12 unique destination channels.");
        for(String ch:channels){var vc=actor.getGuild().getVoiceChannelById(ch);if(vc==null||!actor.hasPermission(vc,Permission.VIEW_CHANNEL))throw new IllegalArgumentException("Choose accessible voice channels in this server.");}
        if(Bot.database.getCollection("federation_voice_grants").updateOne(and(eq("_id",id),eq("status","PENDING")),combine(set("channels",channels),set("targetActor",actor.getId()),set("status","APPROVED"))).getMatchedCount()!=1)throw new ConcurrentModificationException("This request was already processed.");
        audit(guild,id,"approved",actor.getId());
    }
    public synchronized void revoke(String guild,Member actor,String id){CoordinationService.authorize(actor,null);Document d=find(id);if(!guild.equals(d.getString("sourceGuild"))&&!guild.equals(d.getString("targetGuild")))throw new SecurityException("This request belongs to other servers.");Audience a=audiences.remove(id);if(a!=null)a.close();Bot.database.getCollection("federation_voice_grants").updateOne(eq("_id",id),set("status","REVOKED"));audit(guild,id,"revoked",actor.getId());}
    private Document find(String id){Document d=Bot.database.getCollection("federation_voice_grants").find(eq("_id",id)).first();if(d==null)throw new IllegalArgumentException("Voice request not found.");return d;}
    public synchronized void tick(){
        Set<String> alive=new HashSet<>(),considered=new HashSet<>();
        for(Document d:Bot.database.getCollection("federation_voice_grants").find(and(eq("status","APPROVED"),gt("expiresAt",System.currentTimeMillis())))){
            String id=d.getString("id");considered.add(id);try{
                String source=d.getString("sourceGuild"),target=d.getString("targetGuild");validateFederation(FederationUtils.findById(d.getString("federationId")).orElse(null),source,target);
                Guild sg=Bot.jda.getGuildById(source),tg=Bot.jda.getGuildById(target);if(sg==null||tg==null)continue;
                CoordinationService.authorize(sg.getMemberById(d.getString("sourceActor")),null);CoordinationService.authorize(tg.getMemberById(d.getString("targetActor")),null);
                VoicePolicy p=CoordinationService.INSTANCE.policy(source,d.getString("relayId"));if(!GsonUtils.toJson(p).equals(d.getString("policyHash"))){Bot.database.getCollection("federation_voice_grants").updateOne(eq("_id",id),set("status","INVALIDATED"));continue;}
                String peerRoster=FederationUtils.findById(d.getString("federationId")).orElseThrow().getLinkedRosters().get(target);
                if(peerRoster!=null){var r=dev.coolbot.bot.db.dbutils.DBUtils.findRosterByID(peerRoster).orElse(null);if(r==null||r.isEnded()||r.isArchived())continue;}
                if(d.getList("channels",String.class).stream().anyMatch(ch->tg.getVoiceChannelById(ch)==null))continue;
                if(!CoordinationService.INSTANCE.runtimeReady(target)||!CoordinationService.INSTANCE.isRunning(source,d.getString("relayId")))continue;
                Audience a=audiences.get(id);if(a!=null&&a.outputs.values().stream().anyMatch(o->!o.healthy())){audiences.remove(id).close();a=null;}
                if(a==null){a=new Audience(d,p);a.connect();audiences.put(id,a);}a.validUntil=System.nanoTime()+5_000_000_000L;alive.add(id);failures.remove(id);
            }catch(Exception failure){failures.put(id,Objects.toString(failure.getMessage(),"Partner voice is unavailable"));}
        }
        for(String id:List.copyOf(audiences.keySet()))if(!alive.contains(id)){audiences.remove(id).close();}
        failures.keySet().retainAll(considered);
    }
    public void forward(String guild,String relay,Member caller,byte[] opus,java.util.function.BooleanSupplier sourceAllowed){
        for(Audience a:audiences.values())if(a.sourceGuild.equals(guild)&&a.relayId.equals(relay)&&a.allowed(caller))for(Output o:a.outputs.values())if(o.arbiter.admit(caller.getId(),a.rank(caller),System.nanoTime()))o.queue.offer(opus,()->sourceAllowed.getAsBoolean()&&a.allowed(caller)&&o.arbiter.current(caller.getId()));
    }
    public void drain(){for(Audience a:audiences.values())a.close();audiences.clear();}
    public void rosterEnding(String guild,String roster){for(Audience a:List.copyOf(audiences.values()))if((a.sourceGuild.equals(guild)&&a.relayId.equals("roster-"+roster))||(a.targetGuild.equals(guild)&&roster.equals(a.targetRoster))){audiences.remove(a.id);a.close();}}
    public void federationChanged(Federation f){for(Audience a:List.copyOf(audiences.values()))if(a.federationId.equals(f.getSnowflakeID())){try{validateFederation(f,a.sourceGuild,a.targetGuild);}catch(IllegalArgumentException revoked){audiences.remove(a.id);a.close();}}}
    private void audit(String guild,String id,String action,String actor){GuildAuditService.record(guild,"federation_voice",id,"Federation voice",action,actor,"user","api",List.of(),Map.of());}
    private final class Audience {
        final String claimOwner="federation:"+UUID.randomUUID();final String id,sourceGuild,targetGuild,relayId,team,federationId,targetRoster,sourceActor,targetActor;final List<String> channels;final VoicePolicy policy;final Map<String,Output> outputs=new ConcurrentHashMap<>();volatile long validUntil;
        Audience(Document d,VoicePolicy p){id=d.getString("id");sourceGuild=d.getString("sourceGuild");targetGuild=d.getString("targetGuild");relayId=d.getString("relayId");team=d.getString("team");channels=d.getList("channels",String.class);policy=p;federationId=d.getString("federationId");targetRoster=FederationUtils.findById(federationId).orElseThrow().getLinkedRosters().get(targetGuild);sourceActor=d.getString("sourceActor");targetActor=d.getString("targetActor");}
        int rank(Member member){Set<String> roles=member.getRoles().stream().map(Role::getId).collect(java.util.stream.Collectors.toSet());if(policy.globalCallerRoleIds().stream().anyMatch(roles::contains))return 1000;if(policy.teams().isEmpty())return 0;return policy.teams().stream().filter(t->t.name().equals(team)&&t.callerRoleIds().stream().anyMatch(roles::contains)).mapToInt(VoicePolicy.Team::priority).max().orElse(-1);}
        boolean allowed(Member member){Guild g=Bot.jda.getGuildById(sourceGuild),target=Bot.jda.getGuildById(targetGuild);Member m=g==null?null:g.getMemberById(member.getId());return m!=null&&target!=null&&CoordinationService.canManage(g.getMemberById(sourceActor))&&CoordinationService.canManage(target.getMemberById(targetActor))&&System.nanoTime()<validUntil&&CoordinationService.INSTANCE.runtimeReady(targetGuild)&&CoordinationService.INSTANCE.isRunning(sourceGuild,relayId)&&rank(m)>=0;}
        void connect(){Guild g=Bot.jda.getGuildById(targetGuild);var gm=Bot.guildManagers.get(targetGuild);if(g==null||gm==null)throw new IllegalStateException("Partner is unavailable.");Map<String,JDA> workers=new HashMap<>();gm.getAudioWorkerPool().stream().filter(j->VoiceIdentityRegistry.eligible(targetGuild,j)).forEach(j->workers.put(j.getSelfUser().getId(),j));Map<String,List<String>> candidates=new LinkedHashMap<>();
            for(String ch:channels)candidates.put(ch,workers.entrySet().stream().filter(e->{Guild wg=e.getValue().getGuildById(targetGuild);var vc=wg==null?null:wg.getVoiceChannelById(ch);return vc!=null&&e.getValue().getStatus()==JDA.Status.CONNECTED&&wg.getSelfMember().hasPermission(vc,VoicePreflight.permissions(false,false))&&VoiceResourcePool.available(targetGuild,e.getKey(),"")&&!wg.getAudioManager().isConnected()&&!wg.getAudioManager().getConnectionStatus().name().startsWith("CONNECTING");}).map(Map.Entry::getKey).toList());
            try{for(var a:VoiceResourcePool.match(candidates).entrySet()){if(!VoiceResourcePool.acquire(targetGuild,a.getValue(),a.getKey(),claimOwner))throw new IllegalStateException("Partner capacity changed.");Output o=new Output(workers.get(a.getValue()).getGuildById(targetGuild),a.getKey(),this);outputs.put(a.getKey(),o);}for(Output o:outputs.values())o.join();}catch(Exception e){close();throw e;}
        }
        void close(){validUntil=0;for(Output o:outputs.values())o.close();outputs.clear();}
    }
    private static final class Output {
        final Guild guild;final VoiceTransport transport;final String channel;final Audience audience;final RelayAudioQueue queue;final CoordinationService.Arbiter arbiter=new CoordinationService.Arbiter();
        volatile long joinedAt;
        Output(Guild g,String ch,Audience a){guild=g;channel=ch;audience=a;transport=new JdaVoiceTransport(g.getJDA(),g.getId(),ch,false,false,()->VoiceResourcePool.owns(g.getId(),g.getSelfMember().getId(),a.claimOwner));queue=new RelayAudioQueue(g.getId(),()->System.nanoTime()<a.validUntil&&CoordinationService.INSTANCE.runtimeReady(g.getId())&&connected()&&VoiceResourcePool.owns(g.getId(),g.getSelfMember().getId(),a.claimOwner));}
        void join(){joinedAt=System.nanoTime();transport.connect(queue,null,null);}
        boolean connected(){return VoiceIdentityRegistry.eligible(guild.getId(),guild.getJDA())&&transport.ready();}
        boolean healthy(){return connected()||(System.nanoTime()-joinedAt<20_000_000_000L&&guild.getAudioManager().getConnectionStatus().name().startsWith("CONNECTING"));}
        void close(){queue.clear();try{if(VoiceResourcePool.owns(guild.getId(),guild.getSelfMember().getId(),audience.claimOwner)){transport.close();VoiceResourcePool.release(guild.getId(),guild.getSelfMember().getId(),audience.claimOwner);}}catch(RuntimeException e){dev.coolbot.bot.utils.Log.warn("Federation voice cleanup failed; capacity remains reserved: "+guild.getId());}}
    }
}
