package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildAICredits;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import static com.mongodb.client.model.Filters.eq;

public class GuildAICreditsUtils {
    
    public static GuildAICredits findGuildAICredits(String guildId) {
        Document doc = DBUtils.getDBObjectByCollAndID("guild_ai_credits", guildId);
        if (doc != null) {
            return GsonUtils.getGson().fromJson(doc.toJson(), GuildAICredits.class);
        }
        return null;
    }
    
    public static GuildAICredits getOrCreateGuildAICredits(String guildId) {
        GuildAICredits credits = findGuildAICredits(guildId);
        if (credits == null) {
            credits = new GuildAICredits(guildId);
            updateGuildAICredits(credits);
        }
        return credits;
    }
    
    public static void updateGuildAICredits(GuildAICredits credits) {
        DBUtils.updateObjInDB(credits, true);
    }
}
