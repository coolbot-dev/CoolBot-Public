package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.FindIterable;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildBasicUserStatsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.guildsync.GuildSyncConfig;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Optional;

import static dev.coolbot.bot.db.dbutils.DBUtils.getAllObjectByColl;
import static dev.coolbot.bot.db.dbutils.DBUtils.getObjInDB;
import static dev.coolbot.bot.db.dbutils.DBUtils.updateObjInDB;

public class GuildsUtils {


    public static String getGuildPrefixByID(String guildID) {
        return getObjInDB("guilds", guildID, GuildConfig.class)
                .map(GuildConfig::getPrefix)
                .orElse(Bot.config.getPrefix());
    }

    public static void addGuildToDB(GuildConfig config) {
        /*        if (!isGuildInDB(config.getGuildID())) {
            MongoCollection<Document> guilds = Bot.database.getCollection("guilds");
            Gson gson = GeneralUtils.getGson();
            Document doc = Document.parse(gson.toJson(config));
            guilds.insertOne(doc);
            logInfo("Added guild " + config.getGuildID() + " to database!");
        }*/
        updateObjInDB(config);
    }

    public static GuildConfig findGuildByID(String guildID) {
        Optional<GuildConfig> opt = getObjInDB("guilds", guildID, GuildConfig.class);
        if (opt.isEmpty()) {
            updateGuildByConfigObject(new GuildConfig(guildID));
            return findGuildByID(guildID);
        }
        return opt.get();
    }

    /**
     * Persists guild config to Mongo and write-through updates {@link DBObjectCache}
     * (via {@link DBUtils#updateObjInDB}). Prefer mutating the cached instance from
     * {@link #findGuildByID(String)} before calling this so optimistic snapshots stay valid.
     */
    public static void updateGuildByConfigObject(GuildConfig guildConfig) {
        updateObjInDB(guildConfig);
    }

    public static void addGuildMessageToUserByID(String guildID, String userID) {
        GuildBasicUserStatsUtils.addMessage(guildID, userID);
    }

    public static int getGuildMessagesFromUserByID(String guildID, String userID) {
        return GuildBasicUserStatsUtils.getMessagesSent(guildID, userID);
    }

    public static Date getLastGuildMessageFromUserByID(String guildID, String userID) {
        Date d = GuildBasicUserStatsUtils.getLastMessageFromUserByID(guildID, userID);
        return d != null ? d : new Date(0);
    }

    public static boolean isGuildInDB(String guildID) {
        return getObjInDB("guilds", guildID, GuildConfig.class).isPresent();
    }

    public static boolean isUserInGuildByID(String guildID, String userID) {
        return GuildBasicUserStatsUtils.isUserInGuildByID(guildID, userID);
    }

    public static int fixGuildConfigs() {
        FindIterable<Document> guilds = getAllObjectByColl("guilds");
        int updateTotal = 0;
        for (Document guild : guilds) {
            GuildConfig guildConfig = (GsonUtils.getGson()).fromJson(guild.toJson(), GuildConfig.class);
            if (guildConfig.syncConfig == null) {
                guildConfig.syncConfig = new GuildSyncConfig();
                updateTotal++;
            }
            if (guildConfig.autoNick == null) {
                guildConfig.autoNick = new HashMap<>();
                updateTotal++;
            }
            if (guildConfig.tagMap == null) {
                guildConfig.tagMap = new HashMap<>();
                updateTotal++;
            }
            guildConfig.features = new HashSet<>();

            updateTotal++;
            guildConfig.updateSelf();
        }
        return updateTotal;
    }
}


