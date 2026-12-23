package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.VCManChannel;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.entities.IMentionable;
import org.bson.Document;

import java.util.Set;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.db.dbutils.DBUtils.updateObjInDB;

public class VoiceChannelUtils {

    public static void addVoiceChannelToDB(VCManChannel VCManChannel) {
/*        if (!isVoiceChannelInDB(VCManChannel.getSnowflakeID())) {
            MongoCollection<Document> voicechannels = Bot.database.getCollection("voicechannels");
            Gson gson = GeneralUtils.getGson();
            Document doc = Document.parse(gson.toJson(VCManChannel));
            voicechannels.insertOne(doc);
            logInfo("Added voice channel " + VCManChannel.getSnowflakeID() + " to database!");
        }*/
        updateObjInDB(VCManChannel);
    }

    public static VCManChannel findVoiceChannelByID(String channelID) {
        MongoCollection<Document> voicechannels = Bot.database.getCollection("voicechannels");
        Document doc = voicechannels.find(eq("snowflakeID", channelID)).first();

        return (GsonUtils.getGson()).fromJson(doc.toJson(), VCManChannel.class);
    }

    public static boolean isVoiceChannelInDBByID(String channelID) {
        MongoCollection<Document> voicechannels = Bot.database.getCollection("voicechannels");
        Document doc = voicechannels.find(eq("snowflakeID", channelID)).first();

        return doc != null;

    }

    public static void addUserToVoiceChannelByID(String channelID, String userID, String userActivity) {
        VCManChannel VCManChannel = findVoiceChannelByID(channelID);
        Set<String> userList = VCManChannel.getUserList();
        userList.add(userID);
        VCManChannel.setUserList(userList);

        updateVoiceChannelByDBObject(VCManChannel);
    }

    public static void removeUserFromVoiceChannelByID(String channelID, String userID) {
        VCManChannel VCManChannel = findVoiceChannelByID(channelID);
        Set<String> userList = VCManChannel.getUserList();
        userList.remove(userID);
        VCManChannel.setUserList(userList);

        updateVoiceChannelByDBObject(VCManChannel);
    }


    public static void updateVoiceChannelByDBObject(VCManChannel VCManChannel) {
        updateObjInDB(VCManChannel);
    }

    public static boolean isVoiceChannelInDB(String channelID) {
        MongoCollection<Document> voicechannels = Bot.database.getCollection("voicechannels");
        Document doc = voicechannels.find(eq("snowflakeID", channelID)).first();
        return doc != null;
    }

    public static void removeVoiceChannelByID(String channelID) {
        MongoCollection<Document> voicechannels = Bot.database.getCollection("voicechannels");
        voicechannels.findOneAndDelete(eq("snowflakeID", channelID));
    }

    public static boolean isUserInVoiceChannelByID(String channelID, String userID) {
        VCManChannel VCManChannel = findVoiceChannelByID(channelID);
        Set<String> userList = VCManChannel.getUserList();
        return userList.contains(userID);
    }

    public static VCManChannel getConfig(Object obj) {
        if (obj instanceof IMentionable mentionable) {
            return findVoiceChannelByID(mentionable.getId());
        }
        if (obj instanceof String id) {
            return findVoiceChannelByID(id);
        }
        throw new IllegalArgumentException("Provided object was not a mentionable or string!");
    }

}
