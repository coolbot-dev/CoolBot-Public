package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.FindIterable;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.AIUsageEvent;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;

import static com.mongodb.client.model.Filters.*;
import static com.mongodb.client.model.Sorts.descending;

public class AIUsageEventUtils {
    
    public static void saveUsageEvent(AIUsageEvent event) {
        DBUtils.updateObjInDB(event, false);
    }
    
    public static List<AIUsageEvent> getUsageEventsByGuild(String guildId, Long startTime, Long endTime, int limit) {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("ai_usage_events");
            List<org.bson.conversions.Bson> filters = new ArrayList<>();
            
            filters.add(eq("guildId", guildId));
            
            if (startTime != null) {
                filters.add(gte("timestamp", startTime));
            }
            
            if (endTime != null) {
                filters.add(lte("timestamp", endTime));
            }
            
            org.bson.conversions.Bson filter = filters.isEmpty() ? new org.bson.Document() : com.mongodb.client.model.Filters.and(filters);
            
            FindIterable<Document> docs = collection.find(filter)
                .sort(descending("timestamp"))
                .limit(limit);
            
            List<AIUsageEvent> events = new ArrayList<>();
            for (Document doc : docs) {
                events.add(GsonUtils.getGson().fromJson(doc.toJson(), AIUsageEvent.class));
            }
            
            return events;
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.error("Failed to query usage events: " + e.getMessage());
            return new ArrayList<>();
        }
    }
    
    public static void saveCreditTransaction(dev.coolbot.bot.db.objects.CreditTransaction transaction) {
        DBUtils.updateObjInDB(transaction, false);
    }
    
    public static List<dev.coolbot.bot.db.objects.CreditTransaction> getTransactionsByGuild(String guildId, int limit) {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("credit_transactions");
            
            FindIterable<Document> docs = collection.find(eq("guildId", guildId))
                .sort(descending("timestamp"))
                .limit(limit);
            
            List<dev.coolbot.bot.db.objects.CreditTransaction> transactions = new ArrayList<>();
            for (Document doc : docs) {
                transactions.add(GsonUtils.getGson().fromJson(doc.toJson(), dev.coolbot.bot.db.objects.CreditTransaction.class));
            }
            
            return transactions;
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.error("Failed to query credit transactions: " + e.getMessage());
            return new ArrayList<>();
        }
    }
}
