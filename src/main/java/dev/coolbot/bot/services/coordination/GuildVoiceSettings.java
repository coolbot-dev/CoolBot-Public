package dev.coolbot.bot.services.coordination;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.BsonNumbers;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import static com.mongodb.client.model.Filters.*;

/** Guild feature state. Legacy limit/primary fields remain in the DTO for compatibility and are ignored. */
public record GuildVoiceSettings(boolean enabled, int maxSessions, int maxEndpoints, boolean allowPrimary, int revision, List<String> manageRoleIds) {
    public GuildVoiceSettings(boolean enabled,int maxSessions,int maxEndpoints,boolean allowPrimary,int revision){this(enabled,maxSessions,maxEndpoints,allowPrimary,revision,List.of());}
    public GuildVoiceSettings{manageRoleIds=manageRoleIds==null?List.of():List.copyOf(manageRoleIds);}
    private static final Map<String,GuildVoiceSettings> CACHE=new ConcurrentHashMap<>();
    public static GuildVoiceSettings defaults(){return new GuildVoiceSettings(false,8,25,true,0);}
    public static GuildVoiceSettings get(String guild){return CACHE.computeIfAbsent(guild,GuildVoiceSettings::load);}
    public static void invalidate(String guild){CACHE.remove(guild);}
    public static synchronized boolean configurationSaved(Document guild){String id=guild.getString("snowflakeID");GuildVoiceSettings current=parse(guild),old=CACHE.replace(id,current);return old!=null&&old.enabled()!=current.enabled();}
    private static GuildVoiceSettings load(String guild){return parse(Bot.database.getCollection("guilds").find(eq("snowflakeID",guild)).first());}
    private static GuildVoiceSettings parse(Document guild){
        if(guild==null)return defaults();
        Document silo=guild.get("storage",Document.class);Document d=silo==null?null:silo.get("voiceCoordination",Document.class);if(d==null)d=new Document();
        boolean enabled=false;List<String> managers=List.of();for(Document feature:guild.getList("features",Document.class,List.of()))if("VOICE_COORDINATION".equals(feature.getString("type"))){enabled=feature.getBoolean("enabled",false);var parsed=GsonUtils.getGson().fromJson(feature.toJson(),dev.coolbot.bot.managers.guild.features.GuildFeature.class);managers=parsed.getOption("manage_role").getValues().stream().filter(id->id!=null&&id.matches("[0-9]{1,22}")).toList();}
        return new GuildVoiceSettings(enabled,8,25,true,BsonNumbers.getInt(d,"revision",0),managers);
    }
    public static synchronized void refresh(){
        Set<String> pending=new HashSet<>(CACHE.keySet());if(pending.isEmpty())return;
        for(Document d:Bot.database.getCollection("guilds").find(in("snowflakeID",pending))){String guild=d.getString("snowflakeID");CACHE.put(guild,parse(d));pending.remove(guild);}
        for(String guild:pending)CACHE.put(guild,defaults());
    }
    public static synchronized GuildVoiceSettings save(String guild,GuildVoiceSettings next){
        var saved=new GuildVoiceSettings(next.enabled,8,25,true,next.revision+1);
        Document storage=Document.parse(GsonUtils.toJson(saved));storage.remove("enabled");storage.remove("maxSessions");storage.remove("maxEndpoints");storage.remove("allowPrimary");storage.remove("manageRoleIds");
        var collection=Bot.database.getCollection("guilds");Document before=collection.find(eq("snowflakeID",guild)).first();if(before==null||parse(before).revision()!=next.revision)throw new ConcurrentModificationException("Server voice settings changed. Reload before saving.");
        var config=GsonUtils.getGson().fromJson(before.toJson(),dev.coolbot.bot.db.objects.GuildConfig.class);config.capturePersistedSnapshot(before);
        config.setStorage("voiceCoordination",new HashMap<>(storage));
        var feature=config.getFeatures()==null?null:config.getFeatures().stream().filter(f->f.type==dev.coolbot.bot.managers.guild.features.GuildFeatureType.VOICE_COORDINATION).findFirst().orElse(null);if(feature==null)feature=new dev.coolbot.bot.managers.guild.features.GuildFeature("VOICE_COORDINATION",new HashSet<>());feature.enabled=next.enabled;config.updateFeature(feature,false);
        dev.coolbot.bot.db.dbutils.GuildConfigWrites.save(collection,config);dev.coolbot.bot.db.dbutils.DBObjectCache.remove("guilds",guild);
        GuildVoiceSettings canonical=load(guild);CACHE.put(guild,canonical);return canonical;
    }
}
