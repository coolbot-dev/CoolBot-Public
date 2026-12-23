package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.VCManUserDefaults;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.Optional;

import static com.mongodb.client.model.Filters.eq;

public class VCManUserDefaultsUtils {

    private static final String COLLECTION = "vcman_user_defaults";

    public static Optional<VCManUserDefaults> findDefaults(String guildId, String userId) {
        MongoCollection<Document> defaults = Bot.database.getCollection(COLLECTION);
        Document doc = defaults.find(eq("snowflakeID", VCManUserDefaults.getDefaultsId(guildId, userId))).first();
        if (doc == null) {
            return Optional.empty();
        }
        return Optional.of(GsonUtils.getGson().fromJson(doc.toJson(), VCManUserDefaults.class));
    }

    public static VCManUserDefaults getOrCreateDefaults(String guildId, String userId) {
        return findDefaults(guildId, userId).orElseGet(() -> new VCManUserDefaults(guildId, userId));
    }

    public static void saveDefaults(VCManUserDefaults defaults) {
        defaults.updateSelf();
    }
}
