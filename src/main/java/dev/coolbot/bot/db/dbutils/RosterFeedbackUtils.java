package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.RosterFeedback;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;

import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.and;
import static dev.coolbot.bot.utils.Log.logInfo;

public class RosterFeedbackUtils {

    public static void saveFeedback(RosterFeedback feedback) {
        MongoCollection<Document> collection = Bot.database.getCollection("roster_feedback");
        Document doc = Document.parse(GsonUtils.getGson().toJson(feedback));
        collection.insertOne(doc);
        logInfo("Saved roster feedback for roster " + feedback.getRosterId() + " by user " + feedback.getUserId());
    }

    public static List<RosterFeedback> getFeedbackForRoster(String rosterId) {
        MongoCollection<Document> collection = Bot.database.getCollection("roster_feedback");
        List<RosterFeedback> feedbackList = new ArrayList<>();
        
        for (Document doc : collection.find(eq("rosterId", rosterId))) {
            RosterFeedback feedback = GsonUtils.getGson().fromJson(doc.toJson(), RosterFeedback.class);
            feedbackList.add(feedback);
        }
        
        return feedbackList;
    }

    public static double getAverageRating(String rosterId) {
        List<RosterFeedback> feedbackList = getFeedbackForRoster(rosterId);
        
        if (feedbackList.isEmpty()) {
            return 0.0;
        }
        
        int totalRating = 0;
        for (RosterFeedback feedback : feedbackList) {
            totalRating += feedback.getRating();
        }
        
        return (double) totalRating / feedbackList.size();
    }

    public static boolean hasFeedback(String userId, String rosterId) {
        MongoCollection<Document> collection = Bot.database.getCollection("roster_feedback");
        Document doc = collection.find(and(
            eq("userId", userId),
            eq("rosterId", rosterId)
        )).first();
        
        return doc != null;
    }

    /** All feedback rows authored by this Discord user (any roster). */
    public static List<RosterFeedback> findFeedbackByUserId(String userId) {
        MongoCollection<Document> collection = Bot.database.getCollection("roster_feedback");
        List<RosterFeedback> out = new ArrayList<>();
        for (Document doc : collection.find(eq("userId", userId))) {
            out.add(GsonUtils.getGson().fromJson(doc.toJson(), RosterFeedback.class));
        }
        return out;
    }

    public static boolean deleteFeedback(String feedbackId) {
        MongoCollection<Document> collection = Bot.database.getCollection("roster_feedback");
        Document result = collection.findOneAndDelete(eq("snowflakeID", feedbackId));
        if (result != null) {
            logInfo("Deleted roster feedback with ID " + feedbackId);
            return true;
        }
        return false;
    }
}
