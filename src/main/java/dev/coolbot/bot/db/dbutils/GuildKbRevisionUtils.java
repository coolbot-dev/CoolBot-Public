package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;

import java.util.ArrayList;
import java.util.List;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Sorts.descending;

/**
 * Guild KB article revision history. Collection: guild_kb_revisions.
 * Documents: _id, guildId, articleId (hex string), title, content, category, order, viewRoles (optional), tags (optional),
 * updatedBy, updatedAt (createdAt of this revision).
 * One document per save (insert or update); restored content becomes a new revision.
 */
public class GuildKbRevisionUtils {

    private static final String COLLECTION = "guild_kb_revisions";

    private static MongoCollection<Document> getCollection() {
        return Bot.database.getCollection(COLLECTION);
    }

    /** Save a new revision (call after insert or update). */
    public static void saveRevision(String guildId, String articleIdHex, String title, String content, String category, int order, List<String> viewRoles, String updatedBy, List<String> tags) {
        if (guildId == null || articleIdHex == null) return;
        long now = System.currentTimeMillis();
        List<String> safeViewRoles = viewRoles != null ? new ArrayList<>(viewRoles) : new ArrayList<>();
        safeViewRoles.removeIf(s -> s == null || s.isBlank());
        List<String> safeTags = tags != null ? new ArrayList<>(tags) : new ArrayList<>();
        safeTags.removeIf(s -> s == null || s.isBlank());
        Document doc = new Document("guildId", guildId)
                .append("articleId", articleIdHex)
                .append("title", title != null ? title : "")
                .append("content", content != null ? content : "")
                .append("category", category != null ? category : "")
                .append("order", order)
                .append("viewRoles", safeViewRoles)
                .append("tags", safeTags)
                .append("updatedBy", updatedBy != null ? updatedBy : "")
                .append("updatedAt", now);
        getCollection().insertOne(doc);
    }

    /** List revisions for an article, newest first. */
    public static List<Document> list(String guildId, String articleIdHex, int limit) {
        if (guildId == null || articleIdHex == null) return List.of();
        Bson filter = and(eq("guildId", guildId), eq("articleId", articleIdHex));
        List<Document> out = new ArrayList<>();
        int max = Math.min(Math.max(limit, 1), 100);
        for (Document d : getCollection().find(filter).sort(descending("updatedAt")).limit(max)) {
            out.add(d);
        }
        return out;
    }

    /** Get one revision by id (must match guildId and articleId). */
    public static Document findById(String guildId, String articleIdHex, String revisionId) {
        if (guildId == null || articleIdHex == null || revisionId == null) return null;
        if (!GuildKbArticleUtils.isObjectId(revisionId)) return null;
        try {
            Document d = getCollection().find(and(
                    eq("guildId", guildId),
                    eq("articleId", articleIdHex),
                    eq("_id", new ObjectId(revisionId))
            )).first();
            return d;
        } catch (Exception e) {
            return null;
        }
    }
}
