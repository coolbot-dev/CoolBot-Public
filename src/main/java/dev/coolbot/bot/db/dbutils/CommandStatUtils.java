package dev.coolbot.bot.db.dbutils;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.util.CommandStat;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import static com.mongodb.client.model.Filters.eq;

public class CommandStatUtils {

    public static void updateCommandStat(CommandStat commandStat) {
        if (!isCommandStatInDB(commandStat.getName())) {
            MongoCollection<Document> commandStatColl = Bot.database.getCollection("commandstat");
            Gson gson = GsonUtils.getGson();
            Document doc = Document.parse(gson.toJson(commandStat));
            commandStatColl.insertOne(doc);
            Log.debug("Added CommandStat " + commandStat.getName() + " to database!");
        } else {
            MongoCollection<Document> collection = Bot.database.getCollection("commandstat");
            Gson gson = new GsonBuilder().enableComplexMapKeySerialization().serializeNulls().setPrettyPrinting().create();
            collection.findOneAndReplace(eq("name", commandStat.getName()), Document.parse(gson.toJson(commandStat)));
            Log.debug("Updated CommandStat " + commandStat.getName() + " in database!");
        }
    }

    public static CommandStat findCommandStat(CommandBase command) {
        MongoCollection<Document> commandStatColl = Bot.database.getCollection("commandstat");
        Document doc = commandStatColl.find(eq("name", command.getName())).first();

        if (doc != null) {
            CommandStat commandStat = (GsonUtils.getGson()).fromJson(doc.toJson(), CommandStat.class);
            Log.debug("Retrieved CommandStat " + commandStat.getName() + " from database!");
            return commandStat;
        } else {
            updateCommandStat(new CommandStat(command));
            return findCommandStat(command);
        }


    }

    public static boolean isCommandStatInDB(String name) {
        MongoCollection<Document> commandStat = Bot.database.getCollection("commandstat");
        Document doc = commandStat.find(eq("name", name)).first();
        return doc != null;
    }

    public static void addRunSuccess(CommandBase command) {
        CommandStat commandStat = findCommandStat(command);
        commandStat.addUse(true);
        updateCommandStat(commandStat);
    }

    public static void addRunFailure(CommandBase command) {
        CommandStat commandStat = findCommandStat(command);
        commandStat.addUse(false);
        updateCommandStat(commandStat);
    }


}
