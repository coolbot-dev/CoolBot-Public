package dev.coolbot.bot.services.coordination;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.BsonNumbers;
import org.bson.Document;
import java.util.*;
import static com.mongodb.client.model.Filters.*;

/** Immutable revisions become visible only through the config's CAS-updated version pointer. */
public final class VoicePolicyHistory {
    private VoicePolicyHistory(){}
    public static String prepare(String guild,String configId,Document previous,Document next,String actor){
        String previousId=previous==null?null:previous.getString("versionId");
        if(previous!=null&&previousId==null)previousId=insert(guild,configId,previous,null,"legacy");
        return insert(guild,configId,next,previousId,actor);
    }
    private static String insert(String guild,String configId,Document config,String prior,String actor){
        String id=UUID.randomUUID().toString();
        Bot.database.getCollection("voice_coordination_versions").insertOne(new Document("_id",id).append("guildId",guild).append("configId",configId)
            .append("revision",BsonNumbers.getInt(config,"revision",1)).append("name",config.getString("name")).append("policy",config.get("policy"))
            .append("previousVersionId",prior).append("createdBy",actor).append("createdAt",System.currentTimeMillis()));return id;
    }
    public static List<Document> committed(String guild,String configId){
        Document config=Bot.database.getCollection("voice_coordination_configs").find(eq("_id",guild+":"+configId)).first();
        if(config==null)throw new IllegalArgumentException("Relay not found.");
        String id=config.getString("versionId");List<Document> history=new ArrayList<>();Set<String> seen=new HashSet<>();
        while(id!=null&&history.size()<50&&seen.add(id)){
            Document row=Bot.database.getCollection("voice_coordination_versions").find(and(eq("_id",id),eq("guildId",guild),eq("configId",configId))).first();if(row==null)break;
            history.add(row);id=row.getString("previousVersionId");
        }return history;
    }
    public static Document version(String guild,String configId,String version){return committed(guild,configId).stream().filter(d->Objects.equals(version,d.getString("_id"))).findFirst().orElseThrow(()->new IllegalArgumentException("This version is not in the relay's published history."));}
}
