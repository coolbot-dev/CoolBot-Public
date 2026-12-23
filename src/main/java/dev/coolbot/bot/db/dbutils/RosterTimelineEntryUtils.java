package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.RosterTimelineEntry;
import dev.coolbot.bot.services.RosterTimelineService;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public class RosterTimelineEntryUtils {
    private static final String COLLECTION = "roster_timeline_entries";

    private static final Bson MANUAL_NOTE_FILTER = Filters.in("entryType", List.of("note", "tag"));

    public static Optional<RosterTimelineEntry> findById(String entryId) {
        return DBUtils.getObjInDB(COLLECTION, entryId, RosterTimelineEntry.class);
    }

    public static List<RosterTimelineEntry> findByRosterId(String rosterId) {
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION);
        Bson filter = Filters.eq("rosterId", rosterId);
        FindIterable<Document> docs = collection.find(filter).sort(Sorts.descending("eventAt"));

        List<RosterTimelineEntry> rows = new ArrayList<>();
        for (Document doc : docs) {
            rows.add(GsonUtils.getGson().fromJson(doc.toJson(), RosterTimelineEntry.class));
        }
        return rows;
    }

    public static List<RosterTimelineEntry> findManualNotesByRosterId(String rosterId) {
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION);
        Bson filter = Filters.and(Filters.eq("rosterId", rosterId), MANUAL_NOTE_FILTER);
        FindIterable<Document> docs = collection.find(filter).sort(Sorts.descending("eventAt"));

        List<RosterTimelineEntry> rows = new ArrayList<>();
        for (Document doc : docs) {
            RosterTimelineEntry entry = GsonUtils.getGson().fromJson(doc.toJson(), RosterTimelineEntry.class);
            if (RosterTimelineService.isManualNote(entry)) {
                rows.add(entry);
            }
        }
        return rows;
    }

    public static List<String> findNoteLabelsByGuild(String guildId) {
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION);
        Bson filter = Filters.and(Filters.eq("guildId", guildId), MANUAL_NOTE_FILTER);
        Set<String> labels = new LinkedHashSet<>();
        for (Document doc : collection.find(filter)) {
            String label = doc.getString("label");
            if (label != null && !label.isBlank()) {
                labels.add(label.trim());
            }
        }
        return new ArrayList<>(labels);
    }

    public static Set<String> findRosterIdsByGuildAndLabels(String guildId, List<String> labels) {
        Set<String> rosterIds = new HashSet<>();
        if (guildId == null || labels == null || labels.isEmpty()) {
            return rosterIds;
        }
        List<String> normalized = labels.stream()
                .filter(l -> l != null && !l.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
        if (normalized.isEmpty()) {
            return rosterIds;
        }
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION);
        Bson filter = Filters.and(
                Filters.eq("guildId", guildId),
                MANUAL_NOTE_FILTER,
                Filters.in("label", normalized)
        );
        for (Document doc : collection.find(filter)) {
            String rosterId = doc.getString("rosterId");
            if (rosterId != null && !rosterId.isBlank()) {
                rosterIds.add(rosterId);
            }
        }
        return rosterIds;
    }

    public static boolean save(RosterTimelineEntry entry) {
        return DBUtils.updateObjInDB(entry, true);
    }
}
