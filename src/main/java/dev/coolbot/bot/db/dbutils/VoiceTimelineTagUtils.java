package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.VoiceTimelineTag;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class VoiceTimelineTagUtils {
    private static final String COLLECTION = "voice_timeline_tags";

    public static List<VoiceTimelineTag> findByTimeline(String guildId, String timelineId) {
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION);
        Bson filter = Filters.and(
            Filters.eq("guildId", guildId),
            Filters.eq("timelineId", timelineId)
        );

        FindIterable<Document> docs = collection.find(filter).sort(Sorts.ascending("createdAt"));
        List<VoiceTimelineTag> tags = new ArrayList<>();
        for (Document doc : docs) {
            tags.add(GsonUtils.getGson().fromJson(doc.toJson(), VoiceTimelineTag.class));
        }
        return tags;
    }

    public static Optional<VoiceTimelineTag> findById(String tagId) {
        return DBUtils.getObjInDB(COLLECTION, tagId, VoiceTimelineTag.class);
    }

    public static void save(VoiceTimelineTag tag) {
        DBUtils.updateObjInDB(tag, true);
    }

    public static boolean deleteById(String tagId) {
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION);
        return collection.deleteOne(Filters.eq("snowflakeID", tagId)).getDeletedCount() > 0;
    }
}