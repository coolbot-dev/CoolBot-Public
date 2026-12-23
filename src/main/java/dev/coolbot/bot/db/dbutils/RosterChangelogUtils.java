package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.RosterChangelog;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.utils.Log.logInfo;

public class RosterChangelogUtils {

    public static void recordChange(String rosterId, String editorId, List<RosterChangelog.FieldChange> changes) {
        if (changes == null || changes.isEmpty()) {
            return; // No changes to record
        }
        
        MongoCollection<Document> collection = Bot.database.getCollection("roster_changelog");
        RosterChangelog changelog = new RosterChangelog(rosterId, editorId, changes);
        Document doc = Document.parse(GsonUtils.getGson().toJson(changelog));
        collection.insertOne(doc);
        logInfo("Recorded changelog for roster " + rosterId + " by editor " + editorId + ": " + changes.size() + " changes");
    }

    public static List<RosterChangelog> getChangelog(String rosterId) {
        MongoCollection<Document> collection = Bot.database.getCollection("roster_changelog");
        List<RosterChangelog> changelogList = new ArrayList<>();
        
        for (Document doc : collection.find(eq("rosterId", rosterId))) {
            RosterChangelog changelog = GsonUtils.getGson().fromJson(doc.toJson(), RosterChangelog.class);
            changelogList.add(changelog);
        }
        
        // Sort by timestamp descending (most recent first)
        changelogList.sort(Comparator.comparingLong(RosterChangelog::getTimestamp).reversed());
        
        return changelogList;
    }

    public static void deleteChangelog(String rosterId) {
        MongoCollection<Document> collection = Bot.database.getCollection("roster_changelog");
        collection.deleteMany(eq("rosterId", rosterId));
        logInfo("Deleted changelog for roster " + rosterId);
    }
}
