package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.*;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.services.coordination.*;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.Permission;
import spark.*;
import java.util.*;

public final class VoiceCoordinationController {
    private final CoordinationService service=CoordinationService.INSTANCE;
    private record Save(String name,int revision,VoicePolicy policy) {}
    private record VoiceInvite(String federationId,String targetGuild,String relayId,String team,List<String> channels) {}
    private record ActionBody(String requestId,String expectedGeneration) {}
    private record ApplyBody(String requestId,String expectedGeneration,int expectedRevision,String previewHash) {}
    private record RestoreBody(String versionId,int expectedRevision) {}
    private record Managed(List<String> routes,boolean enabled) {}
    private record IdentityAction(String process,boolean confirmedOwnerStopped) {}
    public VoiceCoordinationController() {
        service.initialize();
        String base="/api/v2/voice-coordination/:guild";
        Spark.get(base+"/settings",(q,s)->handle(q,s,()->{Member m=member(q);CoordinationService.authorize(m,null);return GuildVoiceSettings.get(m.getGuild().getId());}));
        Spark.put(base+"/settings",(q,s)->handle(q,s,()->{Member m=member(q);return service.saveGuildSettings(m.getGuild().getId(),m,parse(q,GuildVoiceSettings.class));}));
        Spark.get(base+"/diagnostics",(q,s)->handle(q,s,()->{Member m=member(q);return service.diagnostics(m.getGuild().getId(),m);}));
        Spark.post(base+"/identities/:bot/release-stale",(q,s)->handle(q,s,()->{Member m=member(q);CoordinationService.authorize(m,null);IdentityAction b=parse(q,IdentityAction.class);VoiceResourcePool.clearFenced(m.getGuild().getId(),q.params(":bot"),b.process(),b.confirmedOwnerStopped());CommsAudit.record(m.getGuild().getId(),"server","","reservation_cleared",m.getId(),"Previous owner confirmed stopped");return Map.of("released",true);}));
        Spark.get(base+"/access",(q,s)->handle(q,s,()->{Member m=member(q);return Map.of("view",service.canView(m),"configure",CoordinationService.canManage(m),"enabled",GuildVoiceSettings.get(m.getGuild().getId()).enabled());}));
        Spark.get(base+"/options",(q,s)->handle(q,s,()->{Member m=member(q);return Map.of("roles",m.getGuild().getRoles().stream().filter(r->!r.isPublicRole()).map(r->Map.of("id",r.getId(),"name",r.getName())).toList());}));
        Spark.get(base+"/identities",(q,s)->handle(q,s,()->{Member m=member(q);CoordinationService.authorize(m,null);return Map.of("identities",VoiceIdentityRegistry.view(m),"capacity",service.capacity(m.getGuild()));}));
        Spark.get(base+"/federation/requests",(q,s)->handle(q,s,()->{Member m=member(q);CoordinationService.authorize(m,null);var federations=dev.coolbot.bot.db.dbutils.FederationUtils.findInvolvingGuild(m.getGuild().getId());return Map.of("requests",FederationVoiceService.INSTANCE.list(m.getGuild().getId(),m),"rosterRelays",rosterRelays(m),"federations",federations.stream().filter(f->"active".equals(f.getStatus())&&"together".equals(f.getMode())).map(f->Map.of("id",f.getSnowflakeID(),"name",Objects.toString(f.getTitle(),"Federation"),"guilds",java.util.stream.Stream.concat(java.util.stream.Stream.of(f.getHostGuildId()),f.getMemberGuilds().stream().filter(row->"active".equals(row.status)).map(row->row.guildId)).distinct().filter(id->!id.equals(m.getGuild().getId())).map(id->Map.of("id",id,"name",Bot.jda.getGuildById(id)==null?id:Bot.jda.getGuildById(id).getName())).toList())).toList());}));
        Spark.post(base+"/federation/requests",(q,s)->handle(q,s,()->{Member m=member(q);VoiceInvite b=parse(q,VoiceInvite.class);return Map.of("id",FederationVoiceService.INSTANCE.propose(m.getGuild().getId(),m,b.federationId(),b.targetGuild(),b.relayId(),b.team()));}));
        Spark.post(base+"/federation/:request/approve",(q,s)->handle(q,s,()->{Member m=member(q);VoiceInvite b=parse(q,VoiceInvite.class);FederationVoiceService.INSTANCE.approve(m.getGuild().getId(),m,q.params(":request"),b.channels());return Map.of("approved",true);}));
        Spark.post(base+"/federation/:request/revoke",(q,s)->handle(q,s,()->{Member m=member(q);FederationVoiceService.INSTANCE.revoke(m.getGuild().getId(),m,q.params(":request"));return Map.of("revoked",true);}));
        Spark.get(base+"/managed/routes",(q,s)->handle(q,s,()->{Member m=member(q);CoordinationService.authorize(m,null);var gc=dev.coolbot.bot.db.dbutils.GuildsUtils.findGuildByID(m.getGuild().getId());return Map.of("routes",dev.coolbot.bot.utils.VCManagerRouteSupport.getManagedJoinChannelIds(gc).stream().map(id->Map.of("id",id,"name",m.getGuild().getVoiceChannelById(id)==null?id:m.getGuild().getVoiceChannelById(id).getName())).toList());}));
        Spark.post(base+"/:id/managed-routes",(q,s)->handle(q,s,()->{Member m=member(q);Managed b=parse(q,Managed.class);ManagedVoiceIntegration.setRoutes(m.getGuild().getId(),q.params(":id"),b.routes(),m);return Map.of("saved",true);}));
        Spark.post(base+"/managed/:channel/participation",(q,s)->handle(q,s,()->{Member m=member(q);Managed b=parse(q,Managed.class);ManagedVoiceIntegration.participate(m.getGuild(),q.params(":channel"),b.enabled(),m);return Map.of("saved",true);}));
        Spark.get(base,(q,s)->handle(q,s,()->{Member m=member(q);return Map.of("canConfigure",CoordinationService.canManage(m),"items",service.list(m.getGuild().getId(),m),"rosters",service.rosterList(m.getGuild().getId(),m),"capacity",service.capacity(m.getGuild()),"channels",m.getGuild().getVoiceChannels().stream().filter(c->m.hasPermission(c,Permission.VIEW_CHANNEL)).map(c->Map.of("id",c.getId(),"name",c.getName())).toList(),"roles",m.getGuild().getRoles().stream().filter(r->!r.isPublicRole()).map(r->Map.of("id",r.getId(),"name",r.getName())).toList());}));
        Spark.post(base,(q,s)->handle(q,s,()->{Member m=member(q);Save b=body(q);return service.save(m.getGuild().getId(),null,b.name(),0,b.policy(),m);}));
        Spark.put(base+"/:id",(q,s)->handle(q,s,()->{Member m=member(q);Save b=body(q);return service.save(m.getGuild().getId(),q.params(":id"),b.name(),b.revision(),b.policy(),m);}));
        Spark.delete(base+"/:id",(q,s)->handle(q,s,()->{Member m=member(q);service.delete(m.getGuild().getId(),q.params(":id"),m);return Map.of("deleted",true);}));
        Spark.post(base+"/:id/start",(q,s)->handle(q,s,()->{Member m=member(q);return operation(q,m,null,"start");}));
        Spark.post(base+"/:id/stop",(q,s)->handle(q,s,()->{Member m=member(q);return operation(q,m,null,"stop");}));
        Spark.post(base+"/:id/reconcile",(q,s)->handle(q,s,()->{Member m=member(q);return service.repair(m.getGuild().getId(),q.params(":id"),m,null);}));
        Spark.post(base+"/:id/preflight",(q,s)->handle(q,s,()->{Member m=member(q);return service.preflight(m.getGuild().getId(),q.params(":id"),m,null);}));
        Spark.post(base+"/:id/review",(q,s)->handle(q,s,()->{Member m=member(q);return service.review(m.getGuild().getId(),q.params(":id"),m);}));
        Spark.post(base+"/:id/apply",(q,s)->handle(q,s,()->{Member m=member(q);ApplyBody b=parse(q,ApplyBody.class);return service.apply(m.getGuild().getId(),q.params(":id"),m,b.expectedRevision(),b.expectedGeneration(),b.previewHash(),b.requestId());}));
        Spark.get(base+"/:id/versions",(q,s)->handle(q,s,()->{Member m=member(q);return Map.of("versions",service.versions(m.getGuild().getId(),q.params(":id"),m));}));
        Spark.post(base+"/:id/restore",(q,s)->handle(q,s,()->{Member m=member(q);RestoreBody b=parse(q,RestoreBody.class);return service.restore(m.getGuild().getId(),q.params(":id"),m,b.versionId(),b.expectedRevision());}));
        Spark.get(base+"/roster/:roster",(q,s)->handle(q,s,()->{Member m=member(q);return service.rosterView(roster(q,m),m);}));
        Spark.post(base+"/roster/:roster/preflight",(q,s)->handle(q,s,()->{Member m=member(q);Roster r=roster(q,m);return service.preflight(m.getGuild().getId(),"roster-"+r.getSnowflakeID(),m,r);}));
        Spark.post(base+"/roster/:roster/start",(q,s)->handle(q,s,()->{Member m=member(q);Roster r=roster(q,m);return operation(q,m,r,"start");}));
        Spark.post(base+"/roster/:roster/stop",(q,s)->handle(q,s,()->{Member m=member(q);Roster r=roster(q,m);return operation(q,m,r,"stop");}));
    }
    private Map<String,Object> operation(Request q,Member actor,Roster roster,String action){ActionBody body=parse(q,ActionBody.class);String id=roster==null?q.params(":id"):"roster-"+roster.getSnowflakeID();return service.operate(actor.getGuild().getId(),id,actor,roster,action,body.requestId(),body.expectedGeneration());}
    private List<Map<String,Object>> rosterRelays(Member member){
        List<Map<String,Object>> result=new ArrayList<>();
        for(org.bson.Document doc:Bot.database.getCollection("roster").find(com.mongodb.client.model.Filters.and(com.mongodb.client.model.Filters.eq("guildID",member.getGuild().getId()),com.mongodb.client.model.Filters.eq("voiceCoordination.enabled",true),com.mongodb.client.model.Filters.ne("template",true),com.mongodb.client.model.Filters.ne("ended",true)))) {
            result.add(Map.of("id","roster-"+doc.getString("snowflakeID"),"name",doc.getString("name"),"revision",0,"policy",doc.get("voiceCoordination"),"session",Map.of("state","STOPPED","endpoints",List.of())));
        }return result;
    }
    private Save body(Request q){if(q.body().length()>32768)throw new IllegalArgumentException("Setup is too large.");Save b=parse(q,Save.class);if(b==null||b.policy()==null)throw new IllegalArgumentException("Missing voice setup.");return b;}
    private Long before(Request q){String value=q.queryParams("before");if(value==null)return null;try{return Long.parseLong(value);}catch(NumberFormatException e){throw new IllegalArgumentException("Invalid activity cursor.");}}
    private <T> T parse(Request q,Class<T> type){if(q.body().length()>32768)throw new IllegalArgumentException("Request is too large.");try{T value=GsonUtils.getGson().fromJson(q.body(),type);if(value==null)throw new IllegalArgumentException("Missing request body.");return value;}catch(com.google.gson.JsonParseException e){throw new IllegalArgumentException("Invalid request body.");}}
    private Member member(Request q){String user=JwtUtils.extractDiscordUserId(q);var g=Bot.jda==null?null:Bot.jda.getGuildById(q.params(":guild"));Member m=g==null||user==null?null:g.getMemberById(user);if(m==null)throw new SecurityException("You must be a member of this server.");return m;}
    private Roster roster(Request q,Member m){Roster r=DBUtils.findRosterByID(q.params(":roster")).orElseThrow(()->new IllegalArgumentException("Roster not found."));if(!m.getGuild().getId().equals(r.getGuildID()))throw new SecurityException("Roster belongs to another server.");return r;}
    private Object handle(Request q,Response s,java.util.function.Supplier<Object> action){s.type("application/json");try{return ApiResponse.success(action.get(),q.pathInfo(),q);}catch(SecurityException e){s.status(403);return ApiResponse.error("FORBIDDEN",e.getMessage(),null,q.pathInfo(),q);}catch(ConcurrentModificationException e){s.status(409);return ApiResponse.error("CONFLICT",e.getMessage(),null,q.pathInfo(),q);}catch(IllegalArgumentException e){s.status(422);return ApiResponse.error("INVALID_POLICY",e.getMessage(),null,q.pathInfo(),q);}catch(IllegalStateException e){s.status(503);return ApiResponse.error("VOICE_UNAVAILABLE",e.getMessage(),null,q.pathInfo(),q);} }
}
