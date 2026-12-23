package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.utils.BsonNumbers;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;
import org.bson.conversions.Bson;
import java.util.*;
import static com.mongodb.client.model.Filters.*;

/** Optimistic field-level updates preserve independent configuration and runtime changes. */
public final class GuildConfigWrites {
    private GuildConfigWrites() {}

    public static void save(MongoCollection<Document> collection, GuildConfig config) {
        synchronized (config) {
            Document next = Document.parse(GsonUtils.getGson().toJson(config));
            Document previous = config.persistedSnapshot();
            if (previous == null) {
                collection.replaceOne(eq("snowflakeID", config.snowflakeID), next,
                    new com.mongodb.client.model.ReplaceOptions().upsert(true));
            } else {
                if(voiceEnabled(previous)!=voiceEnabled(next)){
                    Document priorStorage=previous.get("storage",Document.class);Document priorVoice=priorStorage==null?null:priorStorage.get("voiceCoordination",Document.class);
                    int revision=BsonNumbers.getInt(priorVoice,"revision",0)+1;
                    config.putStorageItem("voiceCoordination","revision",revision);
                    next=Document.parse(GsonUtils.getGson().toJson(config));
                }
                Document set = new Document(), unset = new Document();
                List<Bson> conditions = new ArrayList<>();
                conditions.add(eq("snowflakeID", config.snowflakeID));
                diff("", previous, next, set, unset, conditions);
                if (!set.isEmpty() || !unset.isEmpty()) {
                    Document update = new Document();
                    if (!set.isEmpty()) update.put("$set", set);
                    if (!unset.isEmpty()) update.put("$unset", unset);
                    if (collection.updateOne(and(conditions), update).getMatchedCount() != 1) {
                        DBObjectCache.remove("guilds", config.snowflakeID);
                        throw new ConcurrentModificationException("Guild settings changed. Reload before saving again.");
                    }
                }
            }
            config.capturePersistedSnapshot(next);
        }
    }

    private static boolean voiceEnabled(Document config){for(Document feature:config.getList("features",Document.class,List.of()))if("VOICE_COORDINATION".equals(feature.getString("type")))return feature.getBoolean("enabled",false);return false;}

    static void diff(String prefix, Document before, Document after, Document set, Document unset, List<Bson> conditions) {
        Set<String> keys = new LinkedHashSet<>(before.keySet());
        keys.addAll(after.keySet());
        for (String key : keys) {
            if (key.equals("_id")) continue;
            String path = prefix.isEmpty() ? key : prefix + "." + key;
            Object oldValue = before.get(key), newValue = after.get(key);
            if (Objects.equals(oldValue, newValue) && before.containsKey(key) == after.containsKey(key)) continue;
            if (oldValue instanceof Document oldDoc && newValue instanceof Document newDoc && safeKeys(oldDoc) && safeKeys(newDoc)) {
                diff(path, oldDoc, newDoc, set, unset, conditions);
                continue;
            }
            conditions.add(before.containsKey(key) ? eq(path, oldValue) : exists(path, false));
            if (after.containsKey(key)) set.put(path, newValue); else unset.put(path, "");
        }
    }

    private static boolean safeKeys(Document doc) {
        return doc.keySet().stream().noneMatch(key -> key.contains(".") || key.startsWith("$"));
    }
}
