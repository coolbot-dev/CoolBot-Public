package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.ReactionRole;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.Map;
import java.util.Objects;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.db.dbutils.DBUtils.updateObjInDB;
import static dev.coolbot.bot.utils.Log.logInfo;

public class ReactionRoleUtils {

    public static void addReactionRoleToDB(ReactionRole reactionRole) {
/*        if (!isReactionRoleInDB(reactionRole.getSnowflakeID())) {
            MongoCollection<Document> reactionRoles = Bot.database.getCollection("reactionroles");
            Gson gson = GeneralUtils.getGson();
            Document doc = Document.parse(gson.toJson(reactionRole));
            reactionRoles.insertOne(doc);
            logInfo("Added reaction role " + reactionRole + " to database!");
        }*/
        updateObjInDB(reactionRole);
    }

    public static ReactionRole findReactionRoleByID(String messageID) {
        MongoCollection<Document> reactionRoles = Bot.database.getCollection("reactionroles");
        Document doc = reactionRoles.find(eq("snowflakeID", messageID)).first();

        return (GsonUtils.getGson()).fromJson(doc.toJson(), ReactionRole.class);
    }

    public static boolean isReactionRoleInDB(String messageID) {
        MongoCollection<Document> reactionRoles = Bot.database.getCollection("reactionroles");
        Document doc = reactionRoles.find(eq("snowflakeID", messageID)).first();
        return doc != null;
    }

    public static boolean isReactionRoleReactionRoleInDB(String messageID, String roleID, String emoteString) {
        MongoCollection<Document> reactionRoles = Bot.database.getCollection("reactionroles");
        Document doc = reactionRoles.find(eq("snowflakeID", messageID)).first();


        ReactionRole reactionRole = null;
        try {
            reactionRole = (GsonUtils.getGson()).fromJson(doc.toJson(), ReactionRole.class);
        } catch (NullPointerException e) {
            return false;
        }


        Map<String, String> roles = reactionRole.getRolesInMessage();
        String role = roles.get(emoteString);
        return Objects.equals(role, roleID);
    }

    public static void addReactionRoleToReactionRoleByID(String messageID, String roleID, String emoteString) {
        ReactionRole reactionRole = findReactionRoleByID(messageID);
        reactionRole.addReactionRole(emoteString, roleID);

        MongoCollection<Document> reactionRoles = Bot.database.getCollection("reactionroles");
        updateObjInDB(reactionRole);

    }

    public static void removeReactionRoleFromReactionRoleByID(String messageID, String emoteString) {
        ReactionRole reactionRole = findReactionRoleByID(messageID);
        boolean delete = reactionRole.removeReactionRole(emoteString);

        if (delete) {
            removeReactionRoleByID(messageID);
            logInfo("Deleting reaction role " + reactionRole + " from database!");
        } else {
            updateObjInDB(reactionRole);
        }

    }

    public static void removeReactionRoleByID(String messageID) {
        MongoCollection<Document> reactionRoles = Bot.database.getCollection("reactionroles");
        reactionRoles.findOneAndDelete(eq("snowflakeID", messageID));
    }

}
