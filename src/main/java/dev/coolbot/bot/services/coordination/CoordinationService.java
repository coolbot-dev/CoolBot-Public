package dev.coolbot.bot.services.coordination;

import com.mongodb.client.model.*;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.services.GuildAuditService;
import dev.coolbot.bot.utils.BsonNumbers;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.RosterActions;
import net.dv8tion.jda.api.*;
import net.dv8tion.jda.api.audio.*;
import net.dv8tion.jda.api.audio.hooks.*;
import net.dv8tion.jda.api.entities.*;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import org.bson.Document;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static com.mongodb.client.model.Filters.*;

/** Control plane + bounded media adapter. Every transport calls this service; no browser owns a session. */
public final class CoordinationService {
    public static final CoordinationService INSTANCE = new CoordinationService();
    private final String processId = UUID.randomUUID().toString();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String,Long> lastStartAttempt=new ConcurrentHashMap<>();
    private final ScheduledExecutorService control = Executors.newSingleThreadScheduledExecutor(r -> { Thread t=new Thread(r,"CoolBot-VoiceCoordination");t.setDaemon(true);return t; });
    private final AtomicBoolean initialized = new AtomicBoolean();
    private final AtomicBoolean operationIndexReady = new AtomicBoolean();
    private volatile long leaseDeadline;
    private boolean recovered;
    private long recoveryAt;
    private final java.util.concurrent.atomic.AtomicLong eventRevision=new java.util.concurrent.atomic.AtomicLong();
    private final Map<String,String> publishedStates=new ConcurrentHashMap<>();
    private final ScheduledExecutorService metadata=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"CoolBot-VoiceInventory");t.setDaemon(true);return t;});
    private CoordinationService() {}
    /** Production feature availability; individual saved policies still control participation. */
    public static boolean enabled() { return true; }
    public void initialize() {
        if (!initialized.compareAndSet(false,true)) return;
        control.scheduleWithFixedDelay(this::tickSafe, VoiceResourcePool.HEARTBEAT_SECONDS, VoiceResourcePool.HEARTBEAT_SECONDS, TimeUnit.SECONDS);
        metadata.scheduleWithFixedDelay(()->{try{if(Bot.database!=null&&Bot.isReady){GuildVoiceSettings.refresh();VoiceIdentityRegistry.refresh();}}catch(RuntimeException e){Log.warn("Voice inventory refresh failed");}},0,15,TimeUnit.SECONDS);
        Runtime.getRuntime().addShutdownHook(new Thread(this::drain,"CoolBot-VoiceDrain"));
    }
    public void drain() { leaseDeadline=0; FederationVoiceService.INSTANCE.drain(); for (Session s : sessions.values()) s.close(); sessions.clear(); }
    public boolean runtimeReady(){return gate();}
    public boolean runtimeReady(String guild){return gate()&&GuildVoiceSettings.get(guild).enabled();}
    public synchronized void guildFeatureChanged(String guild){GuildVoiceSettings.invalidate(guild);if(!GuildVoiceSettings.get(guild).enabled()){for(Session s:List.copyOf(sessions.values()))if(s.guild.equals(guild))stopInternal(guild,s.id);FederationVoiceService.INSTANCE.guildDisabled(guild);}CommsAudit.record(guild,"server","","settings_changed","","Voice coordination feature updated");}
    public boolean isRunning(String guild,String id){Session s=sessions.get(guild+":"+id);return s!=null&&s.permitted();}
    public long activeSessionCount(String guild){return sessions.values().stream().filter(s->s.guild.equals(guild)).count()+FederationVoiceService.INSTANCE.incomingCount(guild);}
    public List<Map<String,Object>> rosterList(String guild,Member actor){
        checkGuild(guild,actor);List<Map<String,Object>> result=new ArrayList<>();
        for(Document d:Bot.database.getCollection("roster").find(and(eq("guildID",guild),eq("voiceCoordination.enabled",true),ne("template",true),ne("ended",true),ne("archived",true)))){
            Roster r=GsonUtils.getGson().fromJson(d.toJson(),Roster.class);if(!RosterChecks.canManage(r,actor))continue;
            result.add(Map.of("id",r.getSnowflakeID(),"name",r.getName(),"session",snapshot(guild,"roster-"+r.getSnowflakeID())));
        }return result;
    }
    private boolean gate() { return enabled() && Bot.isReady && Bot.jda!=null && Bot.jda.getStatus()==JDA.Status.CONNECTED && System.nanoTime() < leaseDeadline && VoiceResourcePool.leaseValid() && VoiceIdentityRegistry.ready(); }
    public synchronized GuildVoiceSettings saveGuildSettings(String guild,Member actor,GuildVoiceSettings settings){checkGuild(guild,actor);authorize(actor,null);GuildVoiceSettings saved=GuildVoiceSettings.save(guild,settings);if(!saved.enabled()){for(Session s:List.copyOf(sessions.values()))if(s.guild.equals(guild))stopInternal(guild,s.id);FederationVoiceService.INSTANCE.guildDisabled(guild);}CommsAudit.record(guild,"server","","settings_changed",actor.getId(),saved.enabled()?"Server voice settings updated":"Voice coordination paused for this server");return saved;}
    public Map<String,Object> diagnostics(String guild,Member actor){
        checkGuild(guild,actor);authorize(actor,null);var claims=VoiceResourcePool.claims(guild);
        return Map.of("metrics",VoiceMetrics.snapshot(guild),"sessions",sessions.values().stream().filter(s->s.guild.equals(guild)).map(Session::snapshot).toList(),"claims",claims,"blocked",VoiceResourcePool.blocked(guild),"capacity",capacity(actor.getGuild()),"musicClaims",claims.stream().filter(c->c.owner().startsWith("music:")).count(),"relayClaims",claims.stream().filter(c->!c.owner().startsWith("music:")).count());
    }
    private boolean renewOwner() {
        try {
            var c=Bot.database.getCollection("voice_coordination_owners");
            try { c.insertOne(new Document("_id","coordinator").append("owner","").append("expiresAt",new Date(0))); }
            catch(com.mongodb.MongoWriteException duplicate) { if (duplicate.getError().getCode()!=11000) throw duplicate; }
            long requestedAt=System.nanoTime();
            var expired=new Document("$expr",new Document("$lt",List.of("$expiresAt","$$NOW")));
            var updated=c.findOneAndUpdate(and(eq("_id","coordinator"),or(eq("owner",processId),expired)),
                List.of(new Document("$set",new Document("owner",processId).append("expiresAt",new Document("$add",List.of("$$NOW",10000))))),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
            if(updated==null){leaseDeadline=0;return false;}
            // Start the watchdog before the DB round trip, never after a potentially delayed response.
            leaseDeadline=requestedAt+8_000_000_000L; return System.nanoTime()<leaseDeadline;
        } catch(Exception e) { leaseDeadline=0; throw e; }
    }
    public static boolean canManage(Member actor){
        if(actor==null)return false;if(Authz.canManageServer(actor))return true;
        var settings=GuildVoiceSettings.get(actor.getGuild().getId());return settings.enabled()&&hasRole(actor,settings.manageRoleIds());
    }
    public static void authorize(Member actor, Roster roster) {
        if(actor==null || (roster==null ? !canManage(actor) : !actor.getGuild().getId().equals(roster.getGuildID()) || !RosterChecks.canManage(roster,actor)))
            throw new SecurityException("You cannot manage this voice relay.");
    }
    private static void checkGuild(String guild,Member actor){if(actor==null||actor.getGuild()==null||!guild.equals(actor.getGuild().getId()))throw new SecurityException("Actor and voice context must belong to the same server.");}
    public boolean canView(Member actor){return canManage(actor);}
    private void authorizeControl(String guild,String id,Member actor,Roster roster){checkGuild(guild,actor);if(roster!=null){authorize(actor,roster);return;}if(id!=null&&id.startsWith("roster-"))throw new IllegalArgumentException("Use the roster controls for this relay.");if(!canManage(actor))throw new SecurityException("You cannot operate this relay.");}
    public List<Map<String,Object>> list(String guild, Member actor) {
        checkGuild(guild,actor);if(!canView(actor))throw new SecurityException("You cannot view voice coordination.");
        List<Map<String,Object>> out=new ArrayList<>();
        for(Document d:Bot.database.getCollection("voice_coordination_configs").find(eq("guildId",guild))) {
            Map<String,Object> view=configView(d);view.put("canConfigure",true);out.add(view);
        }
        return out;
    }
    public Map<String,Object> configView(Document d) {
        Map<String,Object> v=new LinkedHashMap<>();String id=d.getString("id");
        v.put("id",id);v.put("name",d.getString("name"));v.put("revision",BsonNumbers.getInt(d,"revision",1));
        v.put("policy",GsonUtils.getGson().fromJson(((Document)d.get("policy")).toJson(),VoicePolicy.class));v.put("managedRoutes",d.getList("managedRoutes",String.class,List.of()));v.put("session",snapshot(d.getString("guildId"),id));Session running=sessions.get(d.getString("guildId")+":"+id);v.put("pendingChanges",running!=null&&!running.policy.equals(GsonUtils.getGson().fromJson(((Document)d.get("policy")).toJson(),VoicePolicy.class)));return v;
    }
    public synchronized Map<String,Object> save(String guild, String id, String name, int revision, VoicePolicy policy, Member actor) {
        checkGuild(guild,actor);
        authorize(actor,null);policy.validate();
        if(name==null||name.isBlank()||name.length()>100)throw new IllegalArgumentException("Name must contain 1–100 characters.");
        if(policy.includeLeaders()||policy.followGroups()||policy.autoStart())throw new IllegalArgumentException("Roster rules require a roster context.");
        validateChannels(actor.getGuild(),policy,actor);
        String actualId=id==null?UUID.randomUUID().toString():id;
        var c=Bot.database.getCollection("voice_coordination_configs");
        if(id==null&&c.countDocuments(eq("guildId",guild))>=100)throw new IllegalArgumentException("This server has reached the limit of 100 saved relays.");
        Document d=new Document("_id",guild+":"+actualId).append("guildId",guild).append("id",actualId).append("name",name.trim())
            .append("revision",revision+1).append("policy",Document.parse(GsonUtils.toJson(policy)));
        Document prior=c.find(eq("_id",guild+":"+actualId)).first();if(prior!=null&&prior.get("managedRoutes")!=null)d.append("managedRoutes",prior.get("managedRoutes"));
        if(id!=null&&(prior==null||BsonNumbers.getInt(prior,"revision",1)!=revision))throw new ConcurrentModificationException("This setup changed. Reload before saving.");
        d.append("versionId",VoicePolicyHistory.prepare(guild,actualId,prior,d,actor.getId()));
        if(id==null)c.insertOne(d);
        else if(c.replaceOne(and(eq("_id",guild+":"+id),eq("revision",revision)),d).getMatchedCount()!=1)throw new ConcurrentModificationException("This setup changed. Reload before saving.");
        Session running=sessions.get(guild+":"+actualId);if(running!=null){var operator=actor.getGuild().getMemberById(running.actor);if(operator==null||!canManage(operator))stopInternal(guild,actualId);}audit(guild,actualId,"saved",actor.getId());return configView(d);
    }
    public List<Map<String,Object>> versions(String guild,String id,Member actor){checkGuild(guild,actor);authorize(actor,null);return VoicePolicyHistory.committed(guild,id).stream().map(d->{Map<String,Object> view=new LinkedHashMap<>();view.put("id",d.getString("_id"));view.put("revision",BsonNumbers.getInt(d,"revision",0));view.put("name",d.getString("name"));view.put("createdBy",d.getString("createdBy"));view.put("createdAt",d.get("createdAt"));return view;}).toList();}
    public Map<String,Object> restore(String guild,String id,Member actor,String version,int expectedRevision){checkGuild(guild,actor);authorize(actor,null);Document historical=VoicePolicyHistory.version(guild,id,version);VoicePolicy p=GsonUtils.getGson().fromJson(((Document)historical.get("policy")).toJson(),VoicePolicy.class);return save(guild,id,historical.getString("name"),expectedRevision,p,actor);}
    public void delete(String guild,String id,Member actor) {
        checkGuild(guild,actor);
        authorize(actor,null); stop(guild,id,actor,null);
        Bot.database.getCollection("voice_coordination_configs").deleteOne(eq("_id",guild+":"+id));
        lastStartAttempt.remove(guild+":"+id);
    }
    public VoicePolicy policy(String guild,String id) {
        if(id!=null&&id.startsWith("roster-")){Roster r=DBUtils.findRosterByID(id.substring(7)).orElseThrow(()->new IllegalArgumentException("Roster not found."));if(!guild.equals(r.getGuildID())||r.getVoiceCoordination()==null)throw new IllegalArgumentException("Roster voice policy not found.");return r.getVoiceCoordination();}
        Document d=Bot.database.getCollection("voice_coordination_configs").find(eq("_id",guild+":"+id)).first();
        if(d==null)throw new IllegalArgumentException("Relay not found.");
        return GsonUtils.getGson().fromJson(((Document)d.get("policy")).toJson(),VoicePolicy.class);
    }
    public synchronized Map<String,Object> start(String guild,String id,Member actor,Roster roster) {
        return startWithPolicy(guild,id,actor,roster,null);
    }
    private synchronized Map<String,Object> startWithPolicy(String guild,String id,Member actor,Roster roster,VoicePolicy recoveredPolicy) {
        checkGuild(guild,actor);
        authorizeControl(guild,id,actor,roster);if(!runtimeReady(guild))throw new IllegalStateException("Voice coordination is paused for this server, warming up or owned by another process.");
        VoicePolicy policy=recoveredPolicy!=null?recoveredPolicy:roster==null?policy(guild,id):roster.getVoiceCoordination();
        if(policy==null||!policy.enabled())throw new IllegalArgumentException("Enable voice coordination first.");
        if(roster==null)validateChannels(actor.getGuild(),policy,actor);
        if(roster!=null&&(roster.isTemplate()||!roster.isStarted()||roster.isEnded()||roster.isArchived()))throw new IllegalArgumentException("Start this roster's voice channels first.");
        String key=guild+":"+id;Session old=sessions.get(key);
        if(old!=null) return old.snapshot();
        Map<String,String> resolved=resolve(policy,roster);
        if(roster==null)resolved.putAll(ManagedVoiceIntegration.destinations(guild,id));
        long now=System.nanoTime();Long priorAttempt=lastStartAttempt.get(key);if(priorAttempt!=null&&now-priorAttempt<5_000_000_000L)throw new IllegalStateException("Please wait a few seconds before retrying this relay.");lastStartAttempt.put(key,now);
        Session s=new Session(key,guild,id,actor.getId(),policy,roster,resolved);
        s.connect(resolved); // all resources reserved before any channel joins
        try {
            var doc=new Document("_id",key).append("guildId",guild).append("id",id).append("actorId",actor.getId())
                .append("rosterId",roster==null?null:roster.getSnowflakeID()).append("desired","LIVE").append("owner",processId);
            doc.append("policy",Document.parse(GsonUtils.toJson(policy)));
            Bot.database.getCollection("voice_coordination_sessions").replaceOne(eq("_id",key),doc,new ReplaceOptions().upsert(true));
            if(!runtimeReady(guild))throw new IllegalStateException("Voice ownership or server settings changed while connecting. Refresh before starting again.");
            sessions.put(key,s);s.open=true;audit(guild,id,"started",actor.getId());return s.snapshot();
        }catch(Exception e){s.close();throw e;}
    }
    public synchronized void stop(String guild,String id,Member actor,Roster roster) {
        checkGuild(guild,actor);
        authorizeControl(guild,id,actor,roster);stopInternal(guild,id);audit(guild,id,"stopped",actor.getId());
    }
    /** Durable receipts prevent a timed-out transport retry from repeating a start/stop. */
    public synchronized Map<String,Object> operate(String guild,String id,Member actor,Roster roster,String action,String requestId,String expectedGeneration){
        return operation(guild,id,actor,roster,action,requestId,expectedGeneration,()->{if("start".equals(action))return start(guild,id,actor,roster);if("stop".equals(action)){stop(guild,id,actor,roster);return snapshot(guild,id);}throw new IllegalArgumentException("Unknown voice operation.");});
    }
    private synchronized Map<String,Object> operation(String guild,String id,Member actor,Roster roster,String action,String requestId,String expectedGeneration,java.util.function.Supplier<Map<String,Object>> execute){
        checkGuild(guild,actor);
        authorizeControl(guild,id,actor,roster);
        if(requestId==null||!requestId.matches("[a-zA-Z0-9_-]{1,120}"))throw new IllegalArgumentException("A stable request ID is required.");
        var operations=Bot.database.getCollection("voice_coordination_operations");String key=guild+":"+requestId;
        if(operationIndexReady.compareAndSet(false,true))try{operations.createIndex(Indexes.ascending("at"),new IndexOptions().expireAfter(30L,TimeUnit.DAYS));}catch(RuntimeException e){operationIndexReady.set(false);throw e;}
        Document prior=operations.find(eq("_id",key)).first();
        if(prior!=null){if(!id.equals(prior.getString("target"))||!action.equals(prior.getString("action"))||!actor.getId().equals(prior.getString("actor")))throw new ConcurrentModificationException("Request ID belongs to another operation.");
            if("COMPLETED".equals(prior.getString("status")))return new LinkedHashMap<>((Document)prior.get("result"));
            throw new IllegalStateException("This operation is "+prior.getString("status").toLowerCase(Locale.ROOT)+". Refresh the session before trying another action.");}
        Session current=sessions.get(guild+":"+id);
        if(expectedGeneration!=null&&current!=null&&!expectedGeneration.equals(current.generation))throw new ConcurrentModificationException("The live session changed. Refresh before controlling it.");
        operations.insertOne(new Document("_id",key).append("target",id).append("guildId",guild).append("action",action).append("actor",actor.getId()).append("status","PENDING").append("at",new Date()));
        try{Map<String,Object> result=execute.get();
            operations.updateOne(eq("_id",key),Updates.combine(Updates.set("status","COMPLETED"),Updates.set("result",Document.parse(GsonUtils.toJson(result)))));return result;
        }catch(RuntimeException e){try{operations.updateOne(eq("_id",key),Updates.set("status","FAILED"));}catch(Exception ignored){}throw e;}
    }
    public synchronized Map<String,Object> review(String guild,String id,Member actor){
        checkGuild(guild,actor);authorize(actor,null);VoicePolicy desired=policy(guild,id);validateChannels(actor.getGuild(),desired,actor);
        Document config=Bot.database.getCollection("voice_coordination_configs").find(eq("_id",guild+":"+id)).first();if(config==null)throw new IllegalArgumentException("Relay not found.");
        Session current=sessions.get(guild+":"+id);Map<String,String> resolved=resolve(desired,null);resolved.putAll(ManagedVoiceIntegration.destinations(guild,id));
        Set<String> before=current==null?Set.of():Set.copyOf(current.legs.keySet());Set<String> after=desired.enabled()?Set.copyOf(resolved.values()):Set.of();
        Map<String,Object> result=new LinkedHashMap<>();result.put("expectedRevision",BsonNumbers.getInt(config,"revision",1));result.put("expectedGeneration",current==null?"":current.generation);
        result.put("added",after.stream().filter(ch->!before.contains(ch)).sorted().toList());result.put("removed",before.stream().filter(ch->!after.contains(ch)).sorted().toList());
        result.put("accessChanged",current!=null&&(!desired.callerRoleIds().equals(current.policy.callerRoleIds())||!desired.globalCallerRoleIds().equals(current.policy.globalCallerRoleIds())||!desired.talkbackRoleIds().equals(current.policy.talkbackRoleIds())||!desired.teams().equals(current.policy.teams())||desired.talkback()!=current.policy.talkback()));
        result.put("preflight",desired.enabled()?VoicePreflight.check(actor.getGuild(),sessions.containsKey(guild+":"+id)?sessions.get(guild+":"+id).claimOwner:guild+":"+id,resolved.get(desired.sourceId()),desired.talkback(),resolved,workers(actor.getGuild()),true):Map.of("ready",true));
        result.put("previewHash",hash(GsonUtils.toJson(desired)+GsonUtils.toJson(resolved)));return result;
    }
    public synchronized Map<String,Object> apply(String guild,String id,Member actor,int expectedRevision,String expectedGeneration,String previewHash,String requestId){
        return operation(guild,id,actor,null,"apply_"+expectedRevision+"_"+previewHash,requestId,expectedGeneration,()->{
            Map<String,Object> latest=review(guild,id,actor);
            if(!Objects.equals(latest.get("expectedRevision"),expectedRevision)||!Objects.equals(latest.get("previewHash"),previewHash)||!Objects.equals(latest.get("expectedGeneration"),expectedGeneration))throw new ConcurrentModificationException("The saved audience or live session changed. Review it again before applying.");
            if(!Boolean.TRUE.equals(((Map<?,?>)latest.get("preflight")).get("ready")))throw new IllegalStateException("The reviewed audience cannot connect with current permissions and capacity.");
            Session old=sessions.get(guild+":"+id);VoicePolicy previous=old==null?null:old.policy;
            stopInternal(guild,id);lastStartAttempt.remove(guild+":"+id);
            if(!policy(guild,id).enabled())return snapshot(guild,id);
            try{return start(guild,id,actor,null);}catch(RuntimeException failed){
                if(previous!=null){lastStartAttempt.remove(guild+":"+id);try{startWithPolicy(guild,id,actor,null,previous);}catch(RuntimeException restoreFailed){failed.addSuppressed(restoreFailed);}}
                throw failed;
            }
        });
    }
    private static String hash(String value){try{return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
    private synchronized void stopInternal(String guild,String id) {
        Session s=sessions.remove(guild+":"+id);if(s!=null)s.close();
        Bot.database.getCollection("voice_coordination_sessions").updateOne(eq("_id",guild+":"+id),Updates.combine(Updates.set("desired","STOPPED"),Updates.unset("error")));
    }
    public Map<String,Object> snapshot(String guild,String id) {
        Session s=sessions.get(guild+":"+id);if(s!=null)return s.snapshot();Document d=Bot.database.getCollection("voice_coordination_sessions").find(eq("_id",guild+":"+id)).first();String error=d==null?"":d.getString("error");return Map.of("state",error==null||error.isBlank()?"STOPPED":"FAILED","error",Objects.toString(error,""),"endpoints",List.of());
    }
    public synchronized Map<String,Object> repair(String guild,String id,Member actor,Roster roster){authorizeControl(guild,id,actor,roster);Session s=sessions.get(guild+":"+id);if(s==null)return start(guild,id,actor,roster);for(var l:List.copyOf(s.legs.values()))if(!l.connected()){s.legs.remove(l.channel);l.close();}var resolved=resolve(s.currentPolicy(),s.roster);if(s.roster==null)resolved.putAll(ManagedVoiceIntegration.destinations(guild,id));s.reconcile(resolved);return s.snapshot();}
    public Map<String,Object> rosterView(Roster roster,Member actor) { authorize(actor,roster);return Map.of("session",snapshot(roster.getGuildID(),"roster-"+roster.getSnowflakeID())); }
    public Map<String,Object> preflight(String guild,String id,Member actor,Roster roster){authorizeControl(guild,id,actor,roster);VoicePolicy p=roster==null?policy(guild,id):roster.getVoiceCoordination();if(p==null||!p.enabled())throw new IllegalArgumentException("Enable voice coordination first.");Map<String,String> resolved=resolve(p,roster);if(roster==null){validateChannels(actor.getGuild(),p,actor);resolved.putAll(ManagedVoiceIntegration.destinations(guild,id));}return VoicePreflight.check(actor.getGuild(),sessions.containsKey(guild+":"+id)?sessions.get(guild+":"+id).claimOwner:guild+":"+id,resolved.get(p.sourceId()),p.talkback(),resolved,workers(actor.getGuild()));}
    public Map<String,Object> capacity(Guild guild) {
        var workers=workers(guild);long free=workers.stream().filter(j->j.getStatus()==JDA.Status.CONNECTED&&VoiceResourcePool.available(guild.getId(),j.getSelfUser().getId(),"")&&!j.getGuildById(guild.getId()).getAudioManager().isConnected()).count();
        return Map.of("installed",workers.size(),"available",free,"enabled",GuildVoiceSettings.get(guild.getId()).enabled(),"ready",runtimeReady(guild.getId()));
    }
    private List<JDA> workers(Guild guild) {
        return VoiceIdentityRegistry.identities().stream().filter(j->j.getGuildById(guild.getId())!=null&&VoiceIdentityRegistry.eligible(guild.getId(),j)).toList();
    }
    private Map<String,String> resolve(VoicePolicy p,Roster r) {
        p.validate();if(r!=null)return p.resolve(r);
        Map<String,String> m=new LinkedHashMap<>();m.put(p.sourceId(),p.sourceId());p.destinationIds().forEach(c->m.put(c,c));return m;
    }
    private void validateChannels(Guild guild,VoicePolicy p,Member actor) {
        for(String id:resolve(p,null).values()) {
            if(id==null||!id.matches("[0-9]{1,22}")||guild.getVoiceChannelById(id)==null)throw new IllegalArgumentException("Choose voice channels in this server.");
            if(!actor.hasPermission(guild.getVoiceChannelById(id),Permission.VIEW_CHANNEL))throw new SecurityException("You cannot relay a channel you cannot view.");
        }
        for(String role:java.util.stream.Stream.of(p.callerRoleIds(),p.globalCallerRoleIds(),p.talkbackRoleIds(),p.teams().stream().flatMap(t->t.callerRoleIds().stream()).toList()).flatMap(java.util.Collection::stream).toList())if(!role.matches("[0-9]{1,22}")||guild.getRoleById(role)==null||role.equals(guild.getId()))throw new IllegalArgumentException("Choose explicit caller roles; @everyone is not allowed.");
    }
    /** Called before roster member evacuation, and on delete/archive. */
    public void rosterEnding(Roster r) {FederationVoiceService.INSTANCE.rosterEnding(r.getGuildID(),r.getSnowflakeID());try {stopInternal(r.getGuildID(),"roster-"+r.getSnowflakeID());}catch(Exception e){Log.error("Could not persist voice stop",e);} }
    public void channelVacated(String guild,String channel){
        for(Session s:List.copyOf(sessions.values()))if(s.guild.equals(guild)){var leg=s.legs.get(channel);if(leg!=null){if(leg.source){stopInternal(guild,s.id);}else {s.legs.remove(channel);leg.close();}}}
    }
    public void rosterChanged(Roster r) {
        Session current=sessions.get(r.getGuildID()+":roster-"+r.getSnowflakeID());if(current!=null)current.roster=r;
        if(r.isEnded()||r.isArchived()){rosterEnding(r);return;}
        if(!initialized.get())return;
        control.execute(()->{try{reconcileRoster(r);}catch(Exception e){recordFailure(r.getGuildID(),"roster-"+r.getSnowflakeID(),e);}});
    }
    private void reconcileRoster(Roster r) {
        String id="roster-"+r.getSnowflakeID();Session s=sessions.get(r.getGuildID()+":"+id);
        VoicePolicy p=r.getVoiceCoordination();
        if(p==null||!p.enabled()||r.isEnded()||r.isArchived()){if(s!=null)stopInternal(r.getGuildID(),id);return;}
        if(!runtimeReady(r.getGuildID())||r.isTemplate()||!r.isStarted())return;
        Guild guild=Bot.jda.getGuildById(r.getGuildID());
        if(guild!=null)RosterActions.syncTalkbackLeaderPriority(guild,r);
        if(s!=null){s.roster=r;s.reconcile(resolve(p,r));return;}
        Document intent=Bot.database.getCollection("voice_coordination_sessions").find(eq("_id",r.getGuildID()+":"+id)).first();
        // Roster Comms follows roster lifecycle: start with the occurrence unless an operator emergency-stopped it.
        if(intent==null||!"STOPPED".equals(intent.getString("desired"))) {
            Member owner=guild==null?null:guild.getMemberById(r.getOwnerID());start(r.getGuildID(),id,owner,r);
        }
    }
    private void recordFailure(String guild,String id,Exception e) {
        VoiceMetrics.increment(guild,"failures");CommsAudit.record(guild,id,"","failed","",Objects.toString(e.getMessage(),"Connection failed"));
        Log.warn("Voice coordination "+id+": "+e.getMessage());
        try{Bot.database.getCollection("voice_coordination_sessions").updateOne(eq("_id",guild+":"+id),Updates.combine(Updates.set("error",Objects.toString(e.getMessage(),"Connection failed")),Updates.set("guildId",guild),Updates.set("id",id)),new UpdateOptions().upsert(true));}catch(Exception ignored){}
    }
    private void tickSafe() {try{tick();}catch(Exception e){leaseDeadline=0;drain();recovered=false;Log.warn("Voice coordination paused: "+e.getMessage());}}
    private synchronized void tick() {
        VoiceResourcePool.heartbeat();
        if(!enabled()||!Bot.isReady||Bot.database==null||Bot.jda==null||Bot.jda.getStatus()!=JDA.Status.CONNECTED){drain();recovered=false;return;}
        if(!renewOwner()){for(Session s:sessions.values())VoiceMetrics.increment(s.guild,"ownership_expiry");drain();recovered=false;return;}
        if(!gate()){drain();recovered=false;return;}
        if(!recovered||System.nanoTime()-recoveryAt>30_000_000_000L){recovered=true;recoveryAt=System.nanoTime();for(Document d:Bot.database.getCollection("voice_coordination_sessions").find(eq("desired","LIVE"))){try{
            if(sessions.containsKey(d.getString("guildId")+":"+d.getString("id")))continue;
            String guildId=d.getString("guildId");Guild guild=Bot.jda.getGuildById(guildId);if(guild==null)continue;
            Roster r=d.getString("rosterId")==null?null:DBUtils.findRosterByID(d.getString("rosterId")).orElse(null);
            if(d.getString("rosterId")!=null&&r==null){stopInternal(guildId,d.getString("id"));continue;}
            if(r==null)policy(guildId,d.getString("id"));
            VoicePolicy saved=d.get("policy") instanceof Document p?GsonUtils.getGson().fromJson(p.toJson(),VoicePolicy.class):null;
            startWithPolicy(guildId,d.getString("id"),guild.getMemberById(d.getString("actorId")),r,r==null?saved:null);
        }catch(Exception e){recordFailure(d.getString("guildId"),d.getString("id"),e);}}}
        for(Session s:List.copyOf(sessions.values())) {
            Guild guild=Bot.jda.getGuildById(s.guild);Member actor=guild==null?null:guild.getMemberById(s.actor);
            try{if(!GuildVoiceSettings.get(s.guild).enabled()){stopInternal(s.guild,s.id);continue;}authorizeControl(s.guild,s.id,actor,s.roster);if(s.roster!=null){Roster r=DBUtils.findRosterByID(s.roster.getSnowflakeID()).orElse(null);if(r==null||r.isEnded()||r.isArchived()){stopInternal(s.guild,s.id);continue;}s.roster=r;s.reconcile(resolve(r.getVoiceCoordination(),r));}else{policy(s.guild,s.id);var resolved=resolve(s.policy,null);resolved.putAll(ManagedVoiceIntegration.destinations(s.guild,s.id));s.reconcile(resolved);}s.checkConnections();}
            catch(Exception e){stopInternal(s.guild,s.id);recordFailure(s.guild,s.id,e);}
        }
        for(Document d:Bot.database.getCollection("roster").find(and(eq("started",true),ne("ended",true),eq("voiceCoordination.enabled",true)))) {
            try{reconcileRoster(GsonUtils.getGson().fromJson(d.toJson(),Roster.class));}catch(Exception e){recordFailure(d.getString("guildID"),"roster-"+d.getString("snowflakeID"),e);}
        }
        FederationVoiceService.INSTANCE.tick();
        for(Session s:sessions.values()){
            String fingerprint=GsonUtils.toJson(s.snapshot());
            if(!fingerprint.equals(publishedStates.put(s.key,fingerprint)))publish(s.guild,s.id,s.roster);
        }
    }
    private void publish(String guild,String id,Roster roster){
        var g=Bot.jda.getGuildById(guild);if(g==null)return;
        dev.coolbot.bot.api.realtime.RealtimeSocketHub.publishGuildAuthorized(guild,"coordination.updated",Map.of("id",id,"generation",processId,"revision",eventRevision.incrementAndGet()),user->{try{authorizeControl(guild,id,g.getMemberById(user),roster);return true;}catch(SecurityException e){return false;}});
    }
    private void audit(String guild,String id,String action,String actor) {
        Session active=sessions.get(guild+":"+id);CommsAudit.record(guild,id,active==null?"":active.generation,action,actor,"");VoiceMetrics.increment(guild,action);
        publishedStates.remove(guild+":"+id);
        Roster roster=id.startsWith("roster-")?DBUtils.findRosterByID(id.substring(7)).orElse(null):null;
        if(!id.startsWith("roster-")||roster!=null)publish(guild,id,roster);
    }

    private final class Session {
        final String key,guild,id,actor;final String claimOwner;final String generation=UUID.randomUUID().toString();final VoicePolicy policy;volatile Roster roster;
        final Map<String,Leg> legs=new ConcurrentHashMap<>();final Map<String,String> logicalByChannel=new ConcurrentHashMap<>();
        volatile boolean open=false;volatile String error="";volatile String speaker="";volatile long spokenAt;
        final VoiceMediaRuntime media;
        final Set<String> announced=ConcurrentHashMap.newKeySet();
        volatile boolean initiallyReady;String reportedState="";
        final long createdAt=System.nanoTime();
        Session(String key,String guild,String id,String actor,VoicePolicy policy,Roster roster,Map<String,String> resolved){this.key=key;this.claimOwner=key+":"+generation;this.guild=guild;this.media=new VoiceMediaRuntime(guild);this.id=id;this.actor=actor;this.policy=policy;this.roster=roster;}
        VoicePolicy currentPolicy(){return roster==null?policy:roster.getVoiceCoordination();}
        boolean permitted(){if(!open||!runtimeReady(guild)||currentPolicy()==null||!currentPolicy().enabled())return false;if(roster==null){Guild g=Bot.jda.getGuildById(guild);Member m=g==null?null:g.getMemberById(actor);return m!=null&&canManage(m);}return true;}
        synchronized void connect(Map<String,String> resolved) {
            if(resolved.size()<2)throw new IllegalArgumentException("Choose at least one destination.");
            if(resolved.size()>25)throw new IllegalArgumentException("A relay supports up to 24 audience channels.");
            if(new HashSet<>(resolved.values()).size()!=resolved.size())throw new IllegalArgumentException("A channel cannot be both command and audience, or appear more than once.");
            Guild primary=Bot.jda.getGuildById(guild);if(primary==null)throw new IllegalStateException("Server unavailable.");
            Map<String,JDA> identities=new LinkedHashMap<>();for(JDA j:workers(primary))identities.put(j.getSelfUser().getId(),j);
            Map<String,List<String>> candidates=new LinkedHashMap<>();
            for(String channel:resolved.values())if(!legs.containsKey(channel)) {
                List<String> eligible=new ArrayList<>();for(var entry:identities.entrySet()) {
                    var wg=entry.getValue().getGuildById(guild);var vc=wg.getVoiceChannelById(channel);var am=wg.getAudioManager();
                    if(entry.getValue().getStatus()==JDA.Status.CONNECTED&&vc!=null&&wg.getSelfMember().hasPermission(vc,VoicePreflight.permissions(channel.equals(resolved.get(currentPolicy().sourceId())),currentPolicy().talkback()))
                            &&VoiceResourcePool.available(guild,entry.getKey(),claimOwner)&&!am.isConnected()&&!am.getConnectionStatus().name().startsWith("CONNECTING"))eligible.add(entry.getKey());
                }candidates.put(channel,eligible);
            }
            Map<String,String> assignment;try{assignment=VoiceResourcePool.match(candidates);}catch(IllegalStateException noCapacity){VoiceMetrics.increment(guild,"matching_failures");if(!dev.coolbot.bot.utils.audio.PlayerManager.reclaimableWorkers(guild).isEmpty()){dev.coolbot.bot.utils.audio.PlayerManager.releaseIdleWorkers(guild);connect(resolved);return;}throw noCapacity;}List<Leg> added=new ArrayList<>();
            try{
                for(var a:assignment.entrySet()) {
                    String legOwner=claimOwner+":"+UUID.randomUUID();if(!VoiceResourcePool.acquire(guild,a.getValue(),a.getKey(),legOwner))throw new IllegalStateException("Voice capacity changed. Try again.");
                    Leg l;try{l=new Leg(a.getKey(),identities.get(a.getValue()),resolved.get(currentPolicy().sourceId()).equals(a.getKey()),legOwner);}catch(RuntimeException|LinkageError e){VoiceMetrics.increment(guild,"native_codec_failures");VoiceResourcePool.release(guild,a.getValue(),legOwner);throw new IllegalStateException("The voice codec could not initialize on this platform.",e);}added.add(l);legs.put(l.channel,l);
                }
                logicalByChannel.clear();resolved.forEach((logical,ch)->logicalByChannel.put(ch,logical));
                for(Leg l:added)l.join();error="";
            }catch(Exception e){for(Leg l:added){legs.remove(l.channel);l.close();}throw e;}
        }
        synchronized void reconcile(Map<String,String> resolved) {
            // Revoke removed routes before attempting additions; never keep an obsolete audience alive.
            for(Leg l:List.copyOf(legs.values()))if(!resolved.containsValue(l.channel)||l.source!=l.channel.equals(resolved.get(currentPolicy().sourceId()))||l.talkback!=currentPolicy().talkback()){legs.remove(l.channel);l.close();}
            try{connect(resolved);}catch(Exception e){error=e.getMessage();}
        }
        void checkConnections(){
            for(Leg l:List.copyOf(legs.values())){
                if(!VoiceIdentityRegistry.eligible(guild,l.jda)){legs.remove(l.channel);l.close();error="Identity removed from this server's relay pool";continue;}
                l.check();if(initiallyReady&&!l.connected()&&(l.worker()==null||l.jda.getStatus()==JDA.Status.SHUTDOWN||l.jda.getStatus().name().contains("FAILED")||l.retries>=8)){legs.remove(l.channel);l.close();error="Replacing an unavailable voice identity";}
            }
            if(!initiallyReady&&error.isEmpty()&&legs.size()>=2&&legs.values().stream().allMatch(Leg::connected)){initiallyReady=true;VoiceMetrics.maximum(guild,"max_startup_ms",(System.nanoTime()-createdAt)/1_000_000);VoiceMetrics.increment(guild,"startup_success");}
            String nextState=initiallyReady?(!error.isEmpty()||legs.values().stream().anyMatch(l->!l.connected())?"degraded":"live"):"connecting";
            if(!nextState.equals(reportedState)){CommsAudit.record(guild,id,generation,nextState,actor,"");reportedState=nextState;}
            if(initiallyReady)for(Leg leg:legs.values())if(leg.connected()&&announced.add(leg.channel))VoiceAnnouncements.send(Bot.jda.getGuildById(guild),leg.channel,leg.source?"Voice relay is active. Approved callers in this channel are being relayed to the configured audience. No audio is recorded.":"Voice relay is active here. Approved command audio is being relayed into this channel. No audio is recorded.");
            if(!initiallyReady&&System.nanoTime()-createdAt>20_000_000_000L)throw new IllegalStateException("Required voice channels did not connect. Start again after fixing permissions or capacity.");
        }
        void receive(Leg input,OpusPacket packet) {
            if(!permitted()||!initiallyReady||!input.connected())return;
            if(input.source&&!currentSource(input))return;
            Guild primary=Bot.jda.getGuildById(guild);if(primary==null)return;
            Member member=primary.getMemberById(packet.getUserId());
            if(member==null||member.getUser().isBot()||member.getVoiceState()==null||!member.getVoiceState().inAudioChannel()||!input.channel.equals(member.getVoiceState().getChannel().getId())||member.getVoiceState().isMuted())return;
            VoicePolicy p=currentPolicy();boolean allowed=eligibleCaller(member,input);
            if(!allowed){VoiceMetrics.increment(guild,input.source?"source_admission_denied":"talkback_role_denied");return;}
            VoiceMetrics.increment(guild,"received_frames");
            if(input.source)FederationVoiceService.INSTANCE.forward(guild,id,member,packet.getOpusAudio(),()->sourceStillAllowedForExternal(input,member.getId()));
            if(!input.source) {
                if (!input.priority.contains(member.getId())) {
                    VoiceMetrics.increment(guild, "talkback_priority_flag_missing");
                    return;
                }
                var audienceChannel = primary.getVoiceChannelById(input.channel);
                if (audienceChannel == null || !member.hasPermission(audienceChannel, Permission.PRIORITY_SPEAKER)) {
                    VoiceMetrics.increment(guild, "talkback_priority_permission_missing");
                    return;
                }
            }
            long now=System.nanoTime();for(Leg output:legs.values()) {
                if(output==input||(!input.source&&!output.source)||(input.source&&output.source)||!output.connected())continue;
                if(input.source&&!currentAudience(output))continue;
                String logical=logicalByChannel.get(output.channel);int rank=0;
                if(!input.source&&output.source&&output.returnMixer!=null){final String userId=member.getId();output.returnMixer.offer(userId,packet.getOpusAudio(),()->sourceStillAllowed(input,output,userId));continue;}
                if(input.source){rank=VoiceRouting.priority(p,member.getRoles().stream().map(Role::getId).collect(java.util.stream.Collectors.toSet()),logical);if(rank<0)continue;}
                if(media.arbiter(output.channel).admit(member.getId(),rank,now)) {
                    final String userId=member.getId();
                    output.audio.offer(packet.getOpusAudio(),()->sourceStillAllowed(input,output,userId));speaker=member.getEffectiveName();spokenAt=now;
                }
            }
        }
        boolean sourceStillAllowed(Leg input,Leg output,String userId){
            if(!permitted()||!input.connected()||!output.connected())return false;
            if(input.source&&(!currentSource(input)||!currentAudience(output)))return false;
            if(input.source&&!media.arbiter(output.channel).current(userId))return false;
            Guild g=Bot.jda.getGuildById(guild);Member m=g==null?null:g.getMemberById(userId);VoicePolicy p=currentPolicy();
            if(m==null||m.getUser().isBot()||m.getVoiceState()==null||!m.getVoiceState().inAudioChannel()||m.getVoiceState().isMuted()||!input.channel.equals(m.getVoiceState().getChannel().getId()))return false;
            if(!eligibleCaller(m,input))return false;
            if(!input.source)return p.talkback()&&input.priority.contains(userId)&&m.hasPermission(g.getVoiceChannelById(input.channel),Permission.PRIORITY_SPEAKER);
            return VoiceRouting.priority(p,m.getRoles().stream().map(Role::getId).collect(java.util.stream.Collectors.toSet()),logicalByChannel.get(output.channel))>=0;
        }
        boolean sourceStillAllowedForExternal(Leg input,String userId){
            if(!permitted()||!input.connected()||!currentSource(input))return false;
            Guild g=Bot.jda.getGuildById(guild);Member m=g==null?null:g.getMemberById(userId);VoicePolicy p=currentPolicy();
            return m!=null&&!m.getUser().isBot()&&m.getVoiceState()!=null&&m.getVoiceState().inAudioChannel()&&!m.getVoiceState().isMuted()&&input.channel.equals(m.getVoiceState().getChannel().getId())&&eligibleCaller(m,input);
        }
        boolean eligibleCaller(Member member,Leg input){VoicePolicy p=currentPolicy();boolean leader=input.source?isLeader(member.getId()):isLeaderAt(input.channel,member.getId());Set<String> roles=member.getRoles().stream().map(Role::getId).collect(java.util.stream.Collectors.toSet());return input.source?VoiceRouting.sourceAllowed(p,roles,leader):VoiceRouting.returnAllowed(p,roles,leader);}
        boolean currentSource(Leg input){VoicePolicy p=currentPolicy();return roster==null?p.sourceId().equals(input.channel):roster.getVoiceChannels()!=null&&input.channel.equals(roster.getVoiceChannels().get(p.sourceId()));}
        boolean currentAudience(Leg output){VoicePolicy p=currentPolicy();if(roster==null)return true;String logical=logicalByChannel.get(output.channel);return logical!=null&&!logical.equals(p.sourceId())&&roster.getVoiceChannels()!=null&&output.channel.equals(roster.getVoiceChannels().get(logical))&&(p.followGroups()?roster.getVcGroups().containsKey(logical):p.destinationIds().contains(logical));}
        boolean isLeader(String user) {
            Roster r=roster;if(r==null)return false;if(user.equals(r.getOwnerID()))return true;
            return r.getVcGroups().values().stream().flatMap(g->g.getRoles().values().stream()).anyMatch(role->leader(role,user));
        }
        boolean isLeaderAt(String channel,String user){Roster r=roster;if(r==null)return false;if(user.equals(r.getOwnerID()))return true;var group=r.getVcGroups().get(logicalByChannel.get(channel));return group!=null&&group.getRoles().values().stream().anyMatch(role->leader(role,user));}
        boolean leader(Roster.RosterRole role,String id){return id.equals(role.getLeaderID())||(role.getSubRoles()!=null&&role.getSubRoles().values().stream().anyMatch(r->leader(r,id)));}
        synchronized void close(){boolean wasOpen=open;open=false;if(wasOpen)CommsAudit.record(guild,id,generation,"disconnected",actor,"");media.clear();for(String channel:announced)VoiceAnnouncements.send(Bot.jda==null?null:Bot.jda.getGuildById(guild),channel,"Voice relay stopped.");announced.clear();for(Leg l:legs.values())l.close();legs.clear();}
        Map<String,Object> snapshot(){List<Map<String,Object>> endpoints=legs.values().stream().sorted(Comparator.comparing(l->l.channel)).map(l->{Map<String,Object> m=new LinkedHashMap<>();m.put("channelId",l.channel);m.put("source",l.source);m.put("state",l.connected()?"CONNECTED":"CONNECTING");m.put("error",l.problem);m.put("droppedFrames",l.audio.droppedFrames());m.put("audio",l.audio.diagnostics());return m;}).toList();
            VoicePolicy visiblePolicy=currentPolicy();
            return Map.of("id",id,"generation",generation,"state",!permitted()?"STOPPED":!initiallyReady?"CONNECTING":!error.isEmpty()||legs.values().stream().anyMatch(l->!l.connected())?"DEGRADED":"LIVE","endpoints",endpoints,"error",error,"policy",visiblePolicy==null?policy:visiblePolicy,"speaker",System.nanoTime()-spokenAt<500_000_000L?speaker:"");}
        final class Leg {
            final String channel,bot,legOwner;final JDA jda;final VoiceTransport transport;final boolean source,talkback;final RelayAudioQueue audio;final TalkbackMixer returnMixer;final Set<String> priority=ConcurrentHashMap.newKeySet();
            volatile String problem="";volatile boolean alive=true;long joinedAt;int retries;
            Leg(String channel,JDA jda,boolean source,String legOwner){this.legOwner=legOwner;this.channel=channel;this.jda=jda;this.bot=jda.getSelfUser().getId();this.source=source;this.talkback=currentPolicy().talkback();this.transport=new JdaVoiceTransport(jda,guild,channel,source,talkback,()->VoiceResourcePool.owns(guild,bot,legOwner));audio=media.output(()->permitted()&&VoiceResourcePool.owns(guild,bot,legOwner));returnMixer=source&&talkback?media.returnMixer(()->permitted()&&VoiceResourcePool.owns(guild,bot,legOwner)):null;}
            Guild worker(){return jda.getGuildById(guild);}
            boolean connected(){return alive&&VoiceIdentityRegistry.eligible(guild,jda)&&transport.ready();}
            void join(){Guild w=worker();if(w==null)throw new IllegalStateException("Identity left the server.");VoiceChannel vc=w.getVoiceChannelById(channel);if(vc==null)throw new IllegalArgumentException("Voice channel was deleted.");
                priority.clear();
                transport.connect(returnMixer==null?audio:returnMixer,new AudioReceiveHandler(){public boolean canReceiveEncoded(){return source||currentPolicy().talkback();}public void handleEncodedAudio(OpusPacket packet){receive(Leg.this,packet);}},new ConnectionListener(){public void onUserSpeakingModeUpdate(User user,EnumSet<SpeakingMode> modes){onUserSpeakingModeUpdate((UserSnowflake)user,modes);}public void onUserSpeakingModeUpdate(UserSnowflake user,EnumSet<SpeakingMode> modes){if(modes.contains(SpeakingMode.PRIORITY))priority.add(user.getId());else priority.remove(user.getId());}public void onStatusChange(ConnectionStatus status){if(status!=ConnectionStatus.CONNECTED){priority.clear();audio.clear();if(returnMixer!=null)returnMixer.clear();}}});
                joinedAt=System.nanoTime();
            }
            void check(){if(connected()){problem="";retries=0;return;}audio.clear();Guild w=worker();if(w==null||w.getVoiceChannelById(channel)==null){problem="Channel or identity unavailable";return;}
                var vc=w.getVoiceChannelById(channel);if(!w.getSelfMember().hasPermission(vc,VoicePreflight.permissions(source,talkback))){problem="Missing voice permissions";return;}
                if(w.getSelfMember().getVoiceState()!=null&&w.getSelfMember().getVoiceState().isGuildMuted()){problem="Identity is server-muted";return;}
                long delay=Math.min(30,1L<<Math.min(retries,5));if(System.nanoTime()-joinedAt>TimeUnit.SECONDS.toNanos(Math.max(15,delay))&&retries<8){retries++;VoiceMetrics.increment(guild,"endpoint_reconnects");try{join();}catch(Exception e){problem=e.getMessage();}}else problem="Waiting for voice connection";
            }
            synchronized void close(){
                if(!alive)return;alive=false;media.remove(channel);audio.clear();priority.clear();
                try{if(returnMixer!=null)returnMixer.close();}catch(RuntimeException|LinkageError e){Log.warn("Voice mixer cleanup failed: "+bot);}
                try{Guild w=worker();if(w!=null&&VoiceResourcePool.owns(guild,bot,legOwner)){transport.close();}VoiceResourcePool.release(guild,bot,legOwner);}catch(Exception e){Log.warn("Voice identity cleanup failed; capacity remains reserved: "+bot);}
            }
        }
    }
    private static boolean hasRole(Member m,List<String> roles){return m.getRoles().stream().anyMatch(r->roles.contains(r.getId()));}
    static final class Arbiter extends VoiceMediaRuntime.Arbiter {}
}
