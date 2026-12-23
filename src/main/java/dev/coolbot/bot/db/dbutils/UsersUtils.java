package dev.coolbot.bot.db.dbutils;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.bson.Document;

import com.google.gson.Gson;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import static com.mongodb.client.model.Filters.eq;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.SpotifySong;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.db.dbutils.GuildBasicUserStatsUtils;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.IMentionable;

public class UsersUtils {
    public static void addUserToDB(UserConfig config) {
/*        if (!isUserInDB(config.getUserID())) {
            MongoCollection<Document> users = Bot.database.getCollection("users");
            Gson gson = GeneralUtils.getGson();
            Document doc = Document.parse(gson.toJson(config));
            users.insertOne(doc);
            logInfo("Added user " + config.getUserID() + " to database!");
        }*/
        DBUtils.updateObjInDB(config);
    }

    public static UserConfig findUserByID(String userID) {
        MongoCollection<Document> users = Bot.database.getCollection("users");
        Document doc = users.find(eq("snowflakeID", userID)).first();
        if (doc == null) {
            return (UserConfig) new UserConfig(userID).updateSelf();
        }
        return (GsonUtils.getGson()).fromJson(doc.toJson(), UserConfig.class);
    }

    public static UserConfig findUserByTrackr(String token) {
        MongoCollection<Document> users = Bot.database.getCollection("users");
        Document doc = users.find(eq("trackrToken", token)).first();
        if(doc == null) return null;
        return (GsonUtils.getGson()).fromJson(doc.toJson(), UserConfig.class);
    }    

    public static boolean isUserAlertsByID(String userID) {
        MongoCollection<Document> users = Bot.database.getCollection("users");
        Document doc = users.find(eq("snowflakeID", userID)).first();

        UserConfig userConfig = (GsonUtils.getGson()).fromJson(doc.toJson(), UserConfig.class);
        return userConfig.isAlerts();
    }

    public static boolean isUserProtectedByID(String userID) {
        MongoCollection<Document> users = Bot.database.getCollection("users");
        Document doc = users.find(eq("snowflakeID", userID)).first();

        UserConfig userConfig = (GsonUtils.getGson()).fromJson(doc.toJson(), UserConfig.class);
        return userConfig.isProtect();
    }

    public static void updateUserByConfigObject(UserConfig userConfig) {
        updateUserByConfigObject(userConfig, true);
    }

    public static void updateUserByConfigObject(UserConfig userConfig, boolean log) {
/*        MongoCollection<Document> users = Bot.database.getCollection("users");
        Gson gson = GeneralUtils.getGson();
        Document doc = users.find(eq("snowflakeID", userConfig.getUserID())).first();
        users.findOneAndReplace(eq("snowflakeID", userConfig.getUserID()), Document.parse(gson.toJson(userConfig)));*/
        DBUtils.updateObjInDB(userConfig, log);
    }

    public static void addMessageToUserByID(String userID) {
        UserConfig userConfig = findUserByID(userID);
        userConfig.addMessageSent();

        Gson gson = GsonUtils.getGson();
        MongoCollection<Document> users = Bot.database.getCollection("users");

    }

    public static void addSongToUserByID(String userID, String songString) {
        UserStorage storage = DBUtils.findStorageById(userID);
        Map<String, SpotifySong> songs = storage.getSongs();
        if (songs == null) {
            songs = new HashMap<>();
        }
        storage.setLastSongString(songString);
        storage.setLastSongTime(new Date().getTime());

        SpotifySong existing = songs.get(songString);
        songs.put(songString, existing != null ? existing.addTimePlayed() : SpotifySong.fromOld(songString, 1));
        storage.setSongs(songs);

        DBUtils.updateObjInDB(storage, false);
    }

    public static long getSongDeltaByID(String userID) {
        UserStorage storage = DBUtils.findStorageById(userID);
        long lastSongTime = storage != null ? storage.getLastSongTime() : new Date().getTime();
        return new Date().getTime() - lastSongTime;

    }

    public static void setTimeJoinedVCNowByID(String serverID, String userID) {
        GuildBasicUserStatsUtils.setTimeJoinedVCNow(serverID, userID);
    }

    public static void setTimeLeftVCNowByID(String serverID, String userID) {
        GuildBasicUserStatsUtils.setTimeLeftVCNow(serverID, userID);
    }

    public static Long timeJoinedVCByID(String serverID, String userID) {
        return GuildBasicUserStatsUtils.getLastJoinedVC(serverID, userID);
    }

    public static Long timeLeftVCByID(String serverID, String userID) {
        return GuildBasicUserStatsUtils.getLastLeftVC(serverID, userID);
    }


    public static Map<String, SpotifySong> getSongsFromUserByID(String userID) {
        UserStorage storage = DBUtils.findStorageById(userID);
        return storage.getSongs();
    }

    public static String getSongStringFromUserByID(String userID) {
        UserStorage storage = DBUtils.findStorageById(userID);
        return storage.getLastSongString();
    }

    public static UserConfig getConfig(Object obj) {
        if (obj instanceof IMentionable mentionable) {
            return findUserByID(mentionable.getId());
        }
        if (obj instanceof String id) {
            return findUserByID(id);
        }
        throw new IllegalArgumentException("Provided object was not a mentionable or string!");
    }

    public static String findUserByDashId(String dashId) {
        MongoCollection<Document> users = Bot.database.getCollection("users");
        try {
            return users.find(eq("dashId", dashId)).first().get("snowflakeID").toString();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Returns the dashboard user id linked to a Discord snowflake, or null when unknown / unlinked.
     */
    public static String findDashIdFromSnowflake(String snowflakeId) {
        if (snowflakeId == null || snowflakeId.isBlank()) {
            return null;
        }
        MongoCollection<Document> users = Bot.database.getCollection("users");
        try {
            Document doc = users.find(eq("snowflakeID", snowflakeId.trim())).first();
            if (doc == null) {
                return null;
            }
            Object dash = doc.get("dashId");
            return dash != null ? dash.toString().trim() : null;
        } catch (Exception e) {
            return null;
        }
    }

    public static List<UserConfig> getAllUsers() {
        try{
            FindIterable<Document> users = DBUtils.getAllObjectByColl("users");
            List<UserConfig> userConfigs = new ArrayList<>();
            users.forEach(user -> userConfigs.add(GsonUtils.getGson().fromJson(user.toJson(), UserConfig.class)));
            return userConfigs;
        } catch (Exception e){
            Log.logStackTrace(e);
            return List.of();
        }
    }
}
