package dev.coolbot.bot.services.coordination;

import dev.coolbot.bot.services.GuildAuditService;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.Log;
import java.util.*;

/** Comms events use the existing guild CoolBot audit stream, with no separate activity store. */
public final class CommsAudit {
    private CommsAudit(){}
    public static void record(String guild,String relay,String generation,String action,String actor,String detail){
        boolean system=actor==null||actor.isBlank()||Set.of("live","connecting","degraded","disconnected","failed").contains(action);
        Map<String,Object> metadata=new LinkedHashMap<>();
        if(generation!=null&&!generation.isBlank())metadata.put("generation",generation);
        if(detail!=null&&!detail.isBlank())metadata.put("detail",detail);
        if(system&&actor!=null&&!actor.isBlank())metadata.put("initiatorId",actor);
        if(relay!=null&&relay.startsWith("roster-"))metadata.put("rosterId",relay.substring(7));
        try{
            String label="Comms";
            if(relay!=null&&!"server".equals(relay)){
                boolean roster=relay.startsWith("roster-");
                var filter=roster?com.mongodb.client.model.Filters.and(com.mongodb.client.model.Filters.eq("snowflakeID",relay.substring(7)),com.mongodb.client.model.Filters.eq("guildID",guild)):com.mongodb.client.model.Filters.eq("_id",guild+":"+relay);
                var document=Bot.database.getCollection(roster?"roster":"voice_coordination_configs").find(filter).projection(new org.bson.Document("name",1)).first();
                if(document!=null&&document.getString("name")!=null)label=document.getString("name");
            }
            GuildAuditService.record(guild,"voice_coordination",relay,label,action,system?null:actor,system?"system":"user",system?"system":"api",List.of(),metadata);
        }
        catch(RuntimeException e){Log.warn("Could not append Comms event to the guild audit log");}
    }
}
