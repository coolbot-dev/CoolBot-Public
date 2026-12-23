package dev.coolbot.bot.services.rsi;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.RsiCompareReport;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.lt;
import static com.mongodb.client.model.Sorts.descending;

/**
 * Repository for RSI Compare reports.
 */
public class RsiCompareReportRepository {

    private static final String COLLECTION = "rsi_compare_reports";
    private static final long RETENTION_MS = 30L * 24 * 60 * 60 * 1000; // 30 days

    public void save(RsiCompareReport report) {
        Document doc = Document.parse(GsonUtils.getGson().toJson(report));
        Bot.database.getCollection(COLLECTION).insertOne(doc);
    }

    public List<RsiCompareReport> listByGuild(String guildId, int limit) {
        var docs = Bot.database.getCollection(COLLECTION)
                .find(eq("guildId", guildId))
                .sort(descending("runAt"))
                .limit(limit);
        List<RsiCompareReport> result = new ArrayList<>();
        for (Document doc : docs) {
            result.add(GsonUtils.getGson().fromJson(doc.toJson(), RsiCompareReport.class));
        }
        return result;
    }

    public RsiCompareReport getByReportId(String guildId, String reportId) {
        Document doc = Bot.database.getCollection(COLLECTION)
                .find(and(eq("guildId", guildId), eq("snowflakeID", reportId)))
                .first();
        if (doc == null) return null;
        return GsonUtils.getGson().fromJson(doc.toJson(), RsiCompareReport.class);
    }

    public long deleteOlderThan(long cutoffMs) {
        return Bot.database.getCollection(COLLECTION).deleteMany(lt("runAt", cutoffMs)).getDeletedCount();
    }

    public void deleteReportsOlderThan30Days() {
        long cutoff = System.currentTimeMillis() - RETENTION_MS;
        deleteOlderThan(cutoff);
    }
}
