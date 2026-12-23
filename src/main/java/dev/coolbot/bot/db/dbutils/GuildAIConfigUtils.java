package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildAIConfig;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;

import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Updates.combine;
import static com.mongodb.client.model.Updates.set;

public class GuildAIConfigUtils {

    /**
     * Whether message-context (embeddings) is enabled for this guild.
     * Reads from the AI feature option "embeddings_enabled" only.
     */
    public static boolean isEmbeddingsEnabled(String guildId) {
        GuildConfig gConfig = GuildsUtils.findGuildByID(guildId);
        if (gConfig == null) return false;
        GuildFeature aiFeature = gConfig.getFeature(GuildFeatureType.AI);
        if (aiFeature == null || !aiFeature.isEnabled()) return false;
        FeatureOption opt = aiFeature.getOption("embeddings_enabled");
        return opt != null && "true".equalsIgnoreCase(opt.getValue());
    }
    
    public static GuildAIConfig findGuildAIConfig(String guildID) {
        Document doc = DBUtils.getDBObjectByCollAndID("guild_ai_configs", guildID);
        if (doc != null) {
            return GsonUtils.getGson().fromJson(doc.toJson(), GuildAIConfig.class);
        }
        return null;
    }
    
    public static GuildAIConfig getOrCreateGuildAIConfig(String guildID) {
        GuildAIConfig config = findGuildAIConfig(guildID);
        if (config == null) {
            config = new GuildAIConfig(guildID);
            updateGuildAIConfig(config);
        }
        return config;
    }
    
    public static void updateGuildAIConfig(GuildAIConfig config) {
        DBUtils.updateObjInDB(config, true);
    }

    /**
     * Atomically set only defaultModel. Does not replace the document, so concurrent
     * add/remove model or other fields are never overwritten.
     */
    public static boolean updateDefaultModel(String guildID, String modelId) {
        MongoCollection<Document> coll = Bot.database.getCollection("guild_ai_configs");
        return coll.updateOne(
            eq("snowflakeID", guildID),
            combine(
                set("defaultModel", modelId),
                set("lastUpdated", System.currentTimeMillis())
            )
        ).getModifiedCount() > 0 || coll.find(eq("snowflakeID", guildID)).first() != null;
    }

    /**
     * Atomically set only defaultSystemPrompt. Does not replace the document.
     */
    public static boolean updateDefaultSystemPrompt(String guildID, String promptId) {
        MongoCollection<Document> coll = Bot.database.getCollection("guild_ai_configs");
        return coll.updateOne(
            eq("snowflakeID", guildID),
            combine(
                set("defaultSystemPrompt", promptId),
                set("lastUpdated", System.currentTimeMillis())
            )
        ).getModifiedCount() > 0 || coll.find(eq("snowflakeID", guildID)).first() != null;
    }
    
    public static List<GuildAIConfig> getAllGuildAIConfigs() {
        MongoCollection<Document> collection = Bot.database.getCollection("guild_ai_configs");
        List<GuildAIConfig> configs = new ArrayList<>();
        
        for (Document doc : collection.find()) {
            configs.add(GsonUtils.getGson().fromJson(doc.toJson(), GuildAIConfig.class));
        }
        return configs;
    }
}
