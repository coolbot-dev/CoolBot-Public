package dev.coolbot.bot.services.coordination;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import dev.coolbot.bot.Bot;
import org.bson.Document;
import com.mongodb.client.model.*;
import static com.mongodb.client.model.Filters.*;

/** Durable identity + physical channel reservations, shared by music and relay workloads. */
public final class VoiceResourcePool {
    private VoiceResourcePool() {}
    public record Claim(String guildId, String botId, String channelId, String owner) {}
    static final String PROCESS=UUID.randomUUID().toString();
    private static final Map<String, Claim> CLAIMS = new ConcurrentHashMap<>();
    static final long HEARTBEAT_SECONDS = 2;
    private static final long STALE_MILLIS = Math.max(60_000L, HEARTBEAT_SECONDS * 4_000L);
    private static final long LEASE_NANOS = 8_000_000_000L;
    private static volatile long deadline;
    private static boolean fenced;

    private static Document expired() {
        return new Document("$expr", expiredExpression());
    }

    private static Document expiredExpression() {
        return new Document("$lt",
                List.of("$heartbeatAt", new Document("$subtract", List.of("$$NOW", STALE_MILLIS))));
    }

    private static boolean reserve(String id, Claim claim) {
        var collection = Bot.database.getCollection("voice_resource_claims");
        var sameOwner = new Document("$and", List.of(
                new Document("$eq", List.of("$process", PROCESS)),
                new Document("$eq", List.of("$botId", claim.botId())),
                new Document("$eq", List.of("$owner", claim.owner()))));
        var mayReplace = new Document("$or", List.of(
                new Document("$eq", List.of(new Document("$type", "$process"), "missing")),
                new Document("$and", List.of(new Document("$ne", List.of("$process", PROCESS)), expiredExpression())),
                sameOwner));
        var replacement = new Document("_id", id).append("guildId", claim.guildId())
                .append("botId", claim.botId()).append("channelId", claim.channelId())
                .append("owner", claim.owner()).append("process", PROCESS).append("heartbeatAt", "$$NOW");
        try {
            Document result = collection.findOneAndUpdate(eq("_id", id),
                    List.of(new Document("$replaceWith", new Document("$cond",
                            List.of(mayReplace, replacement, "$$ROOT")))),
                    new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER));
            return result != null && PROCESS.equals(result.getString("process"))
                    && claim.botId().equals(result.getString("botId"))
                    && claim.owner().equals(result.getString("owner"));
        } catch (com.mongodb.MongoWriteException e) {
            if (e.getError().getCode() != 11000) throw e;
            return false;
        }
    }

    public static synchronized boolean acquire(String guild, String bot, String channel, String owner) {
        if (fenced || (!CLAIMS.isEmpty() && !leaseValid())) return false;
        long began = System.nanoTime();
        boolean firstClaim = CLAIMS.isEmpty();
        Claim old = CLAIMS.get(guild + ":" + bot);
        if (old != null && !old.owner().equals(owner)) return false;
        if (CLAIMS.values().stream().anyMatch(c -> c.guildId().equals(guild) && c.channelId().equals(channel) && !c.botId().equals(bot))) return false;
        Claim next=new Claim(guild,bot,channel,owner);String identity="identity:"+guild+":"+bot,physical="channel:"+guild+":"+channel;
        if(!reserve(identity,next))return false;
        try{
            if(!reserve(physical,next)){if(old==null)Bot.database.getCollection("voice_resource_claims").deleteOne(and(eq("_id",identity),eq("process",PROCESS),eq("owner",owner)));return false;}
            Bot.database.getCollection("voice_resource_claims").updateOne(and(eq("_id",identity),eq("process",PROCESS),eq("owner",owner)),Updates.set("channelId",channel));
            if(old!=null&&!old.channelId().equals(channel))Bot.database.getCollection("voice_resource_claims").deleteOne(and(eq("_id","channel:"+guild+":"+old.channelId()),eq("process",PROCESS),eq("owner",owner)));
            CLAIMS.put(guild+":"+bot,next);
            if (firstClaim) deadline = began + LEASE_NANOS;
            return true;
        }catch(RuntimeException e){
            // An uncertain write stays reserved. Only this process may clean its provisional claim.
            try{Bot.database.getCollection("voice_resource_claims").deleteOne(and(eq("_id",physical),eq("process",PROCESS),eq("owner",owner)));if(old==null)Bot.database.getCollection("voice_resource_claims").deleteOne(and(eq("_id",identity),eq("process",PROCESS),eq("owner",owner)));}catch(RuntimeException ignored){}
            throw e;
        }
    }
    public static synchronized boolean available(String guild, String bot, String owner) {
        Claim c = CLAIMS.get(guild + ":" + bot);if(c!=null)return c.owner().equals(owner);
        return Bot.database.getCollection("voice_resource_claims").countDocuments(and(eq("_id","identity:"+guild+":"+bot), nor(expired())))==0;
    }
    public static boolean owns(String guild, String bot, String owner) {
        Claim c = CLAIMS.get(guild + ":" + bot); return c != null && c.owner().equals(owner);
    }
    public static synchronized void release(String guild, String bot, String owner) {
        Claim c=CLAIMS.get(guild+":"+bot);if(c==null||!c.owner().equals(owner))return;
        Bot.database.getCollection("voice_resource_claims").deleteMany(and(eq("guildId",guild),eq("botId",bot),eq("owner",owner),eq("process",PROCESS)));
        CLAIMS.remove(guild+":"+bot,c);
    }
    public static List<Claim> claims(String guild) {
        return CLAIMS.values().stream().filter(c -> c.guildId().equals(guild)).toList();
    }
    public static boolean channelAvailable(String guild,String channel,String owner){
        for(Claim claim:CLAIMS.values())if(claim.guildId().equals(guild)&&claim.channelId().equals(channel))return claim.owner().equals(owner)||claim.owner().startsWith(owner+":");
        return Bot.database.getCollection("voice_resource_claims").countDocuments(and(eq("_id","channel:"+guild+":"+channel), nor(expired())))==0;
    }
    public static synchronized void heartbeat() {
        if (Bot.database == null || fenced) {
            deadline = 0;
            return;
        }
        long began = System.nanoTime();
        List<String> ids = new ArrayList<>();
        for (Claim claim : CLAIMS.values()) {
            ids.add("identity:" + claim.guildId() + ":" + claim.botId());
            ids.add("channel:" + claim.guildId() + ":" + claim.channelId());
        }
        if (!ids.isEmpty()) {
            var refreshed = Bot.database.getCollection("voice_resource_claims").updateMany(
                    and(in("_id", ids), eq("process", PROCESS), nor(expired())),
                    List.of(new Document("$set", new Document("heartbeatAt", "$$NOW"))));
            if (refreshed.getMatchedCount() != ids.size()) {
                deadline = 0;
                fenced = true;
                dev.coolbot.bot.utils.Log.warn("Voice reservations expired or were replaced. Restart this process to resume voice allocation.");
                return;
            }
        }
        deadline = began + LEASE_NANOS;
    }
    public static boolean leaseValid(){return System.nanoTime()<deadline;}
    public static List<Document> blocked(String guild){
        List<Document> result=new ArrayList<>();for(Document d:Bot.database.getCollection("voice_resource_claims").find(and(eq("guildId",guild),ne("process",PROCESS),new Document("_id",new Document("$regex","^identity:")))))result.add(new Document("botId",d.getString("botId")).append("process",d.getString("process")).append("heartbeatAt",d.get("heartbeatAt")));return result;
    }
    /** Explicit operator acknowledgement of infrastructure fencing; expiry alone never steals an identity. */
    public static synchronized void clearFenced(String guild,String bot,String previousProcess,boolean confirmed){
        if(!confirmed||PROCESS.equals(previousProcess))throw new IllegalArgumentException("Confirm the previous process has stopped before clearing its reservations.");
        Document expired = expired();
        var c=Bot.database.getCollection("voice_resource_claims");
        if(c.countDocuments(and(eq("_id","identity:"+guild+":"+bot),eq("process",previousProcess),expired))!=1)throw new IllegalStateException("That reservation is current or has changed. Refresh before clearing it.");
        c.deleteMany(and(eq("guildId",guild),eq("botId",bot),eq("process",previousProcess),expired));
    }
    /** Maximum matching prevents consuming a uniquely permitted identity on a flexible destination. */
    public static Map<String, String> match(Map<String, List<String>> candidates) {
        Map<String,String> byBot = new HashMap<>();
        for (String endpoint : candidates.keySet()) if (!augment(endpoint, candidates, byBot, new HashSet<>()))
            throw new IllegalStateException("Not enough eligible identities for the selected channels.");
        Map<String,String> result = new LinkedHashMap<>(); byBot.forEach((bot,endpoint) -> result.put(endpoint,bot)); return result;
    }
    private static boolean augment(String endpoint, Map<String,List<String>> candidates, Map<String,String> byBot, Set<String> seen) {
        for (String bot : candidates.getOrDefault(endpoint,List.of())) if (seen.add(bot)) {
            String prior = byBot.get(bot);
            if (prior == null || augment(prior,candidates,byBot,seen)) { byBot.put(bot,endpoint); return true; }
        }
        return false;
    }
}
