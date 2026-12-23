package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.services.EmbeddingService;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.exists;
import static com.mongodb.client.model.Filters.in;
import static com.mongodb.client.model.Filters.ne;
import static com.mongodb.client.model.Filters.or;
import static com.mongodb.client.model.Filters.size;
import static com.mongodb.client.model.Sorts.ascending;
import static com.mongodb.client.model.Sorts.orderBy;

/**
 * Guild-scoped knowledge base articles. Collection: guild_kb_articles.
 * Documents: _id, guildId, slug, title, content (HTML), category (optional), order, viewRoles (optional list of role IDs),
 * viewCount (optional, default 0), published (optional, default true), publicArticle (optional, default false; when true, article is visible without login),
 * deletedAt (optional, null = active), ownerId (optional, Discord user ID of article owner; set on create from updatedBy),
 * tags (optional array of strings, e.g. ["getting-started", "faq"]),
 * relatedArticleIds (optional array of slugs for manual related articles),
 * embedding, createdAt, updatedAt, updatedBy.
 * Slug is unique per guild. If viewRoles is set, only users with one of those roles (or guild KB edit) can view the article.
 * Embedding is recomputed on every insert/update (title + stripped content).
 * Requires Atlas vector search index "guild_kb_vector" on "embedding" with filter fields guildId (and optionally category).
 * Index dimensions must match the guild's embedding model (4096 for qwen3-embedding-8b).
 */
public class GuildKbArticleUtils {

    private static final String COLLECTION = "guild_kb_articles";
    private static final String VECTOR_INDEX_NAME = "guild_kb_vector";
    private static final int SLUG_MAX_LENGTH = 40;
    private static final int DEFAULT_NUM_CANDIDATES = 50;
    private static final Pattern OBJECT_ID_PATTERN = Pattern.compile("^[a-fA-F0-9]{24}$");

    private static MongoCollection<Document> getCollection() {
        return Bot.database.getCollection(COLLECTION);
    }

    public static String slugify(String title) {
        if (title == null || title.isEmpty()) return "article";
        String s = title.toLowerCase().trim()
                .replaceAll("[^a-z0-9\\s-]", "")
                .replaceAll("\\s+", "-")
                .replaceAll("-+", "-")
                .replaceAll("^-|-$", "");
        if (s.isEmpty()) s = "article";
        if (s.length() > SLUG_MAX_LENGTH) {
            s = s.substring(0, SLUG_MAX_LENGTH).replaceAll("-+$", "");
            if (s.isEmpty()) s = "article";
        }
        return s;
    }

    /** Strip HTML tags for embedding text. */
    public static String stripHtmlForEmbedding(String html) {
        if (html == null || html.isEmpty()) return "";
        return html.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
    }

    private static final Pattern IMG_SRC = Pattern.compile("<img[^>]+src\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>", Pattern.CASE_INSENSITIVE);

    /**
     * Extract the first image URL from HTML content.
     * @return first img src URL, or null if none
     */
    public static String extractFirstImageUrl(String html) {
        if (html == null || html.isEmpty()) return null;
        Matcher m = IMG_SRC.matcher(html);
        return m.find() ? m.group(1).trim() : null;
    }

    /**
     * Extract image URLs from HTML content for Components V2 MediaGallery (e.g. up to 4).
     * @param html HTML content
     * @param max maximum number of URLs to return
     * @return list of img src URLs, in order, at most max
     */
    public static List<String> extractImageUrls(String html, int max) {
        if (html == null || html.isEmpty() || max <= 0) return List.of();
        List<String> out = new ArrayList<>();
        Matcher m = IMG_SRC.matcher(html);
        while (m.find() && out.size() < max) {
            String url = m.group(1).trim();
            if (!url.isBlank()) out.add(url);
        }
        return out;
    }

    /**
     * Convert HTML to Discord-friendly markdown for Components V2 / embeds.
     * Preserves bold, italic, links, and newlines (paragraphs/line breaks).
     */
    public static String htmlToDiscordMarkdown(String html, int maxLength) {
        if (html == null || html.isEmpty()) return "";
        String s = html;
        // Decode common entities first
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"");
        // Replace block elements with newlines so output has proper line breaks
        s = s.replaceAll("(?i)</(p|div|tr|li|h[1-6])>", "\n").replaceAll("(?i)<br\\s*/?>", "\n");
        s = s.replaceAll("(?i)<(p|div|li|h[1-6])(\\s[^>]*)?>", "\n");
        // Bold: <strong>, <b>
        s = s.replaceAll("(?i)<strong>", "**").replaceAll("(?i)</strong>", "**");
        s = s.replaceAll("(?i)<b>", "**").replaceAll("(?i)</b>", "**");
        // Italic: <em>, <i>
        s = s.replaceAll("(?i)<em>", "*").replaceAll("(?i)</em>", "*");
        s = s.replaceAll("(?i)<i>", "*").replaceAll("(?i)</i>", "*");
        // Links: <a href="url">text</a> -> [text](url)
        s = s.replaceAll("(?i)<a\\s+[^>]*href\\s*=\\s*[\"']([^\"']*)[\"'][^>]*>\\s*([^<]*)\\s*</a>", "[$2]($1)");
        // Remove img tags (handled separately via MediaGallery)
        s = s.replaceAll("(?i)<img[^>]*>", "");
        // Strip remaining tags
        s = s.replaceAll("<[^>]+>", " ");
        // Normalize: preserve newlines, collapse spaces within a line, trim
        s = s.replaceAll(" *\n *", "\n");
        s = s.replaceAll("[ \t]+", " ");
        s = s.replaceAll("\n{3,}", "\n\n");
        s = s.trim().replaceAll("^\n+|\n+$", "");
        if (s.length() > maxLength) s = s.substring(0, maxLength - 3) + "...";
        return s;
    }

    /** Ensure slug is unique within the guild; optionally exclude an existing document by id. */
    public static String ensureUniqueSlug(String guildId, String baseSlug, ObjectId excludeId) {
        var coll = getCollection();
        Bson guildFilter = eq("guildId", guildId);
        String slug = baseSlug;
        int n = 1;
        while (true) {
            Bson slugFilter = eq("slug", slug);
            Document existing = excludeId != null
                    ? coll.find(and(guildFilter, slugFilter, ne("_id", excludeId))).first()
                    : coll.find(and(guildFilter, slugFilter)).first();
            if (existing == null) return slug;
            String candidate = baseSlug.length() > SLUG_MAX_LENGTH - 4
                    ? baseSlug.substring(0, SLUG_MAX_LENGTH - 4) + "-" + n
                    : baseSlug + "-" + n;
            slug = candidate.length() > SLUG_MAX_LENGTH ? candidate.substring(0, SLUG_MAX_LENGTH) : candidate;
            n++;
        }
    }

    public static boolean isObjectId(String s) {
        return s != null && s.length() == 24 && OBJECT_ID_PATTERN.matcher(s).matches();
    }

    /** Find by id or slug; excludes soft-deleted unless includeDeleted. */
    public static Document findByIdOrSlug(String guildId, String idOrSlug, boolean includeDeleted) {
        var coll = getCollection();
        Bson base = eq("guildId", guildId);
        if (!includeDeleted) base = and(base, or(exists("deletedAt", false), eq("deletedAt", null)));
        if (isObjectId(idOrSlug)) {
            try {
                Document byId = coll.find(and(base, eq("_id", new ObjectId(idOrSlug)))).first();
                if (byId != null) return byId;
            } catch (Exception ignored) {}
        }
        return coll.find(and(base, eq("slug", idOrSlug))).first();
    }

    public static Document findByIdOrSlug(String guildId, String idOrSlug) {
        return findByIdOrSlug(guildId, idOrSlug, false);
    }

    /** Find guild KB article by id only (no guildId filter). Used by collaboration adapter to resolve article and its guildId. */
    public static Document findById(String articleIdHex) {
        if (articleIdHex == null || !isObjectId(articleIdHex)) return null;
        try {
            return getCollection().find(eq("_id", new ObjectId(articleIdHex))).first();
        } catch (Exception ignored) {
            return null;
        }
    }

    /** List articles. excludeDeleted: if true, only return where deletedAt is null. publishedOnly: if true, only return published. tag: if non-null and non-empty, only return articles that have this tag. */
    public static List<Document> list(String guildId, boolean excludeDeleted, boolean publishedOnly, String tag) {
        if (guildId == null) return List.of();
        Bson filter = eq("guildId", guildId);
        if (excludeDeleted) filter = and(filter, or(exists("deletedAt", false), eq("deletedAt", null)));
        if (publishedOnly) filter = and(filter, or(eq("published", true), exists("published", false)));
        if (tag != null && !tag.isBlank()) filter = and(filter, eq("tags", tag));
        List<Document> out = new ArrayList<>();
        for (Document d : getCollection().find(filter).sort(orderBy(ascending("order"), ascending("title")))) {
            out.add(d);
        }
        return out;
    }

    /** List only public articles (publicArticle=true, published, not deleted). Used for unauthenticated / embed access. */
    public static List<Document> listPublic(String guildId) {
        if (guildId == null) return List.of();
        Bson filter = eq("guildId", guildId);
        filter = and(filter, or(exists("deletedAt", false), eq("deletedAt", null)));
        filter = and(filter, or(eq("published", true), exists("published", false)));
        filter = and(filter, eq("publicArticle", true));
        List<Document> out = new ArrayList<>();
        for (Document d : getCollection().find(filter).sort(orderBy(ascending("order"), ascending("title")))) {
            out.add(d);
        }
        return out;
    }

    /** List articles (no tag filter). */
    public static List<Document> list(String guildId, boolean excludeDeleted, boolean publishedOnly) {
        return list(guildId, excludeDeleted, publishedOnly, null);
    }

    /** List only soft-deleted articles (for trash). */
    public static List<Document> listTrash(String guildId) {
        if (guildId == null) return List.of();
        Bson filter = and(eq("guildId", guildId), exists("deletedAt", true), ne("deletedAt", null));
        List<Document> out = new ArrayList<>();
        for (Document d : getCollection().find(filter).sort(orderBy(ascending("deletedAt")))) {
            out.add(d);
        }
        return out;
    }

    public static List<Document> list(String guildId, String tag) {
        return list(guildId, true, false, tag);
    }

    public static List<Document> list(String guildId) {
        return list(guildId, true, false, null);
    }

    /** True if article is published (missing field = true for backward compat). */
    public static boolean isPublished(Document doc) {
        if (doc == null) return true;
        Object v = doc.get("published");
        if (v == null) return true;
        return Boolean.TRUE.equals(v);
    }

    /** True if article is marked public (visible without login; missing field = false for backward compat). */
    public static boolean isPublicArticle(Document doc) {
        if (doc == null) return false;
        Object v = doc.get("publicArticle");
        return Boolean.TRUE.equals(v);
    }

    /** Extract ownerId from a document (Discord user ID; may be null for legacy articles). */
    public static String getOwnerId(Document doc) {
        if (doc == null) return null;
        Object v = doc.get("ownerId");
        return (v != null && !String.valueOf(v).isBlank()) ? String.valueOf(v) : null;
    }

    /** Extract viewRoles from a document (optional list of role IDs for article-level view restriction). */
    @SuppressWarnings("unchecked")
    public static List<String> getViewRoles(Document doc) {
        if (doc == null) return List.of();
        Object v = doc.get("viewRoles");
        if (v instanceof List) {
            List<String> out = new ArrayList<>();
            for (Object o : (List<?>) v) {
                if (o != null && !String.valueOf(o).isBlank()) out.add(String.valueOf(o));
            }
            return out;
        }
        return List.of();
    }

    /** Extract tags from a document (optional list of strings, e.g. ["getting-started", "faq"]). */
    @SuppressWarnings("unchecked")
    public static List<String> getTags(Document doc) {
        if (doc == null) return List.of();
        Object v = doc.get("tags");
        if (v instanceof List) {
            List<String> out = new ArrayList<>();
            for (Object o : (List<?>) v) {
                if (o != null && !String.valueOf(o).isBlank()) out.add(String.valueOf(o).trim());
            }
            return out;
        }
        return List.of();
    }

    /** Extract summary from a document (optional AI-generated short summary; may be null). */
    public static String getSummary(Document doc) {
        if (doc == null) return null;
        Object v = doc.get("summary");
        return (v != null && !String.valueOf(v).isBlank()) ? String.valueOf(v).trim() : null;
    }

    /** Update only the summary field of an article. */
    public static boolean updateSummary(String guildId, ObjectId articleId, String summary) {
        if (guildId == null || articleId == null) return false;
        String value = (summary != null && !summary.isBlank()) ? summary.trim() : null;
        if (value == null) {
            return getCollection().updateOne(
                    and(eq("_id", articleId), eq("guildId", guildId)),
                    new Document("$unset", new Document("summary", ""))
            ).getModifiedCount() > 0;
        }
        return getCollection().updateOne(
                and(eq("_id", articleId), eq("guildId", guildId)),
                new Document("$set", new Document("summary", value))
        ).getModifiedCount() > 0;
    }

    /** Extract relatedArticleIds from a document (optional list of slugs for manual related articles). */
    @SuppressWarnings("unchecked")
    public static List<String> getRelatedArticleIds(Document doc) {
        if (doc == null) return List.of();
        Object v = doc.get("relatedArticleIds");
        if (v instanceof List) {
            List<String> out = new ArrayList<>();
            for (Object o : (List<?>) v) {
                if (o != null && !String.valueOf(o).isBlank()) out.add(String.valueOf(o).trim());
            }
            return out;
        }
        return List.of();
    }

    /**
     * Insert a new article and compute embedding. Returns the created document (with _id).
     * viewRoles and tags optional. published: if false, only editors see it until published.
     * publicArticle: if true, article is visible without login (for embed/public KB).
     */
    public static Document insert(String guildId, String slug, String title, String content, String category, int order, List<String> viewRoles, boolean published, boolean publicArticle, String updatedBy, List<String> tags, List<String> relatedArticleIds) {
        if (guildId == null || slug == null || title == null) return null;
        String safeContent = content != null ? content : "";
        long now = System.currentTimeMillis();
        ObjectId id = new ObjectId();

        String textForEmbedding = (title + " " + stripHtmlForEmbedding(safeContent)).trim();
        double[] embedding = null;
        if (!textForEmbedding.isEmpty()) {
            EmbeddingService svc = new EmbeddingService();
            String model = EmbeddingService.getEmbeddingModelForGuild(guildId);
            EmbeddingService.EmbeddingResult res = svc.embed(guildId, model, textForEmbedding);
            if (res != null && res.getFirstEmbedding() != null) {
                embedding = res.getFirstEmbedding();
            }
        }

        List<Double> embeddingList = new ArrayList<>();
        if (embedding != null) {
            for (double v : embedding) embeddingList.add(v);
        }

        List<String> safeViewRoles = viewRoles != null ? new ArrayList<>(viewRoles) : new ArrayList<>();
        safeViewRoles.removeIf(s -> s == null || s.isBlank());
        List<String> safeTags = tags != null ? new ArrayList<>(tags) : new ArrayList<>();
        safeTags.removeIf(s -> s == null || s.isBlank());
        List<String> safeRelated = relatedArticleIds != null ? new ArrayList<>(relatedArticleIds) : new ArrayList<>();
        safeRelated.removeIf(s -> s == null || s.isBlank());

        String ownerId = updatedBy != null && !updatedBy.isBlank() ? updatedBy : null;
        Document doc = new Document("_id", id)
                .append("guildId", guildId)
                .append("slug", slug)
                .append("title", title)
                .append("content", safeContent)
                .append("category", category != null ? category : "")
                .append("order", order)
                .append("viewRoles", safeViewRoles)
                .append("viewCount", 0)
                .append("published", published)
                .append("publicArticle", publicArticle)
                .append("ownerId", ownerId != null ? ownerId : "")
                .append("tags", safeTags)
                .append("relatedArticleIds", safeRelated)
                .append("embedding", embeddingList)
                .append("createdAt", now)
                .append("updatedAt", now)
                .append("updatedBy", updatedBy != null ? updatedBy : "");

        getCollection().insertOne(doc);
        return doc;
    }

    /**
     * Update an existing article by id; re-compute embedding if content or title changed.
     * publishedIfPresent: if non-null, set published to this value; otherwise leave existing.
     * publicArticleIfPresent: if non-null, set publicArticle to this value; otherwise leave existing.
     * tagsIfPresent: if non-null, set tags to this list; otherwise leave existing.
     */
    public static Document update(ObjectId id, String guildId, String slug, String title, String content, String category, int order, List<String> viewRoles, Boolean publishedIfPresent, Boolean publicArticleIfPresent, String updatedBy, List<String> tagsIfPresent, List<String> relatedArticleIdsIfPresent) {
        if (id == null || guildId == null) return null;
        var coll = getCollection();
        Document existing = coll.find(and(eq("_id", id), eq("guildId", guildId))).first();
        if (existing == null) return null;

        String safeContent = content != null ? content : "";
        long now = System.currentTimeMillis();

        String textForEmbedding = (title + " " + stripHtmlForEmbedding(safeContent)).trim();
        List<Double> embeddingList = existing.getList("embedding", Double.class);
        if (embeddingList == null) embeddingList = new ArrayList<>();
        if (!textForEmbedding.isEmpty()) {
            EmbeddingService svc = new EmbeddingService();
            String model = EmbeddingService.getEmbeddingModelForGuild(guildId);
            EmbeddingService.EmbeddingResult res = svc.embed(guildId, model, textForEmbedding);
            if (res != null && res.getFirstEmbedding() != null) {
                embeddingList.clear();
                for (double v : res.getFirstEmbedding()) embeddingList.add(v);
            }
        }

        List<String> safeViewRoles = viewRoles != null ? new ArrayList<>(viewRoles) : new ArrayList<>();
        safeViewRoles.removeIf(s -> s == null || s.isBlank());

        Document update = new Document("slug", slug)
                .append("title", title)
                .append("content", safeContent)
                .append("category", category != null ? category : "")
                .append("order", order)
                .append("viewRoles", safeViewRoles)
                .append("embedding", embeddingList)
                .append("updatedAt", now)
                .append("updatedBy", updatedBy != null ? updatedBy : "");
        if (publishedIfPresent != null) update.append("published", publishedIfPresent);
        if (publicArticleIfPresent != null) update.append("publicArticle", publicArticleIfPresent);
        if (tagsIfPresent != null) {
            List<String> safeTags = new ArrayList<>(tagsIfPresent);
            safeTags.removeIf(s -> s == null || s.isBlank());
            update.append("tags", safeTags);
        }
        if (relatedArticleIdsIfPresent != null) {
            List<String> safeRelated = new ArrayList<>(relatedArticleIdsIfPresent);
            safeRelated.removeIf(s -> s == null || s.isBlank());
            update.append("relatedArticleIds", safeRelated);
        }

        coll.updateOne(and(eq("_id", id), eq("guildId", guildId)), new Document("$set", update));
        return coll.find(eq("_id", id)).first();
    }

    /** Transfer ownership: set ownerId. Caller must have verified permission (current owner or edit_role). */
    public static boolean updateOwner(String guildId, ObjectId articleId, String newOwnerId) {
        if (guildId == null || articleId == null || newOwnerId == null || newOwnerId.isBlank()) return false;
        return getCollection().updateOne(
                and(eq("_id", articleId), eq("guildId", guildId)),
                new Document("$set", new Document("ownerId", newOwnerId))
        ).getModifiedCount() > 0;
    }

    /** Soft-delete: set deletedAt. */
    public static boolean softDelete(String guildId, ObjectId id) {
        if (guildId == null || id == null) return false;
        long now = System.currentTimeMillis();
        return getCollection().updateOne(
                and(eq("_id", id), eq("guildId", guildId)),
                new Document("$set", new Document("deletedAt", now))
        ).getModifiedCount() > 0;
    }

    /** Restore from trash: clear deletedAt. */
    public static boolean restore(String guildId, ObjectId id) {
        if (guildId == null || id == null) return false;
        return getCollection().updateOne(
                and(eq("_id", id), eq("guildId", guildId)),
                new Document("$unset", new Document("deletedAt", ""))
        ).getModifiedCount() > 0;
    }

    /** Hard delete (purge from trash). */
    public static boolean delete(String guildId, ObjectId id) {
        if (guildId == null || id == null) return false;
        return getCollection().deleteOne(and(eq("_id", id), eq("guildId", guildId))).getDeletedCount() > 0;
    }

    /** Increment viewCount for an article. No-op if article not found. */
    public static void incrementViewCount(String guildId, ObjectId articleId) {
        if (guildId == null || articleId == null) return;
        getCollection().updateOne(
                and(eq("_id", articleId), eq("guildId", guildId)),
                new Document("$inc", new Document("viewCount", 1))
        );
    }

    /**
     * Vector similarity search over guild KB articles. Returns content snippets (title + stripped content) for context.
     * Optional category filter; pass null to search all.
     */
    public static List<String> vectorSearch(String guildId, double[] queryEmbedding, String category, int limit) {
        return vectorSearch(guildId, queryEmbedding, category, limit, null);
    }

    /**
     * Vector similarity search over guild KB articles for a specific viewer's roles.
     * Returns only snippets the viewer can access based on article viewRoles.
     */
    public static List<String> vectorSearch(String guildId, double[] queryEmbedding, String category, int limit, List<String> viewerRoleIds) {
        if (guildId == null || queryEmbedding == null || queryEmbedding.length == 0 || limit <= 0) {
            return List.of();
        }
        List<Double> queryList = new ArrayList<>(queryEmbedding.length);
        for (double v : queryEmbedding) queryList.add(v);

        Bson filter = eq("guildId", guildId);
        filter = and(filter, or(exists("deletedAt", false), eq("deletedAt", null)));
        filter = and(filter, or(eq("published", true), exists("published", false)));
        if (category != null && !category.isEmpty()) {
            filter = and(filter, eq("category", category));
        }
        List<String> safeViewerRoles = viewerRoleIds != null ? viewerRoleIds.stream().filter(r -> r != null && !r.isBlank()).toList() : List.of();
        Bson viewRolesFilter = or(exists("viewRoles", false), eq("viewRoles", null), size("viewRoles", 0));
        if (!safeViewerRoles.isEmpty()) {
            viewRolesFilter = or(viewRolesFilter, in("viewRoles", safeViewerRoles));
        }
        filter = and(filter, viewRolesFilter);

        Document inner = new Document()
                .append("index", VECTOR_INDEX_NAME)
                .append("path", "embedding")
                .append("queryVector", queryList)
                .append("numCandidates", Math.max(limit * 2, DEFAULT_NUM_CANDIDATES))
                .append("limit", limit)
                .append("filter", filter);

        List<Bson> pipeline = new ArrayList<>();
        pipeline.add(new Document("$vectorSearch", inner));
        pipeline.add(new Document("$project", new Document("title", 1).append("content", 1).append("_id", 0)));

        List<String> results = new ArrayList<>();
        try {
            for (Document d : getCollection().aggregate(pipeline)) {
                String title = d.getString("title");
                String content = d.getString("content");
                String snippet = (title != null ? title : "") + ": " + (content != null ? stripHtmlForEmbedding(content) : "");
                if (snippet.length() > 800) snippet = snippet.substring(0, 797) + "...";
                results.add(snippet);
            }
        } catch (Exception e) {
            Log.error("GuildKbArticleUtils: vector search failed (index may not exist): " + e.getMessage());
            return List.of();
        }
        return results;
    }

    /**
     * Vector similarity search returning article ids, slugs, titles and scores for "related articles".
     * Excludes the article with excludeArticleId. Caller must have already verified view permission.
     */
    public static List<Document> vectorSearchRelatedArticles(String guildId, ObjectId excludeArticleId, double[] queryEmbedding, int limit) {
        if (guildId == null || queryEmbedding == null || queryEmbedding.length == 0 || limit <= 0) {
            return List.of();
        }
        List<Double> queryList = new ArrayList<>(queryEmbedding.length);
        for (double v : queryEmbedding) queryList.add(v);

        Bson filter = eq("guildId", guildId);
        filter = and(filter, or(exists("deletedAt", false), eq("deletedAt", null)));
        filter = and(filter, or(eq("published", true), exists("published", false)));
        if (excludeArticleId != null) {
            filter = and(filter, ne("_id", excludeArticleId));
        }
        Document inner = new Document()
                .append("index", VECTOR_INDEX_NAME)
                .append("path", "embedding")
                .append("queryVector", queryList)
                .append("numCandidates", Math.max(limit * 2, DEFAULT_NUM_CANDIDATES))
                .append("limit", limit)
                .append("filter", filter);

        List<Bson> pipeline = new ArrayList<>();
        pipeline.add(new Document("$vectorSearch", inner));
        pipeline.add(new Document("$project", new Document("_id", 1).append("slug", 1).append("title", 1).append("score", new Document("$meta", "vectorSearchScore"))));

        List<Document> results = new ArrayList<>();
        try {
            for (Document d : getCollection().aggregate(pipeline)) {
                results.add(d);
            }
        } catch (Exception e) {
            Log.error("GuildKbArticleUtils: vectorSearchRelatedArticles failed: " + e.getMessage());
            return List.of();
        }
        return results;
    }

    /**
     * Vector similarity search for general search: returns full article documents (id, slug, title, category, etc.)
     * for the given query embedding. Used by search API.
     */
    public static List<Document> vectorSearchForSearch(String guildId, double[] queryEmbedding, int limit) {
        if (guildId == null || queryEmbedding == null || queryEmbedding.length == 0 || limit <= 0) {
            return List.of();
        }
        List<Double> queryList = new ArrayList<>(queryEmbedding.length);
        for (double v : queryEmbedding) queryList.add(v);
        Bson filter = eq("guildId", guildId);
        filter = and(filter, or(exists("deletedAt", false), eq("deletedAt", null)));
        filter = and(filter, or(eq("published", true), exists("published", false)));
        Document inner = new Document()
                .append("index", VECTOR_INDEX_NAME)
                .append("path", "embedding")
                .append("queryVector", queryList)
                .append("numCandidates", Math.max(limit * 2, DEFAULT_NUM_CANDIDATES))
                .append("limit", limit)
                .append("filter", filter);
        List<Bson> pipeline = new ArrayList<>();
        pipeline.add(new Document("$vectorSearch", inner));
        pipeline.add(new Document("$project", new Document("_id", 1).append("slug", 1).append("title", 1).append("category", 1).append("order", 1).append("viewRoles", 1).append("published", 1).append("viewCount", 1).append("ownerId", 1).append("tags", 1)));
        List<Document> results = new ArrayList<>();
        try {
            for (Document d : getCollection().aggregate(pipeline)) {
                results.add(d);
            }
        } catch (Exception e) {
            Log.error("GuildKbArticleUtils: vectorSearchForSearch failed: " + e.getMessage());
            return List.of();
        }
        return results;
    }

    /**
     * Returns the best-matching article's vector similarity score for the given query embedding, or null if no articles or search fails.
     * Used by KB suggestions runnable to detect "gaps" (chat messages with no good matching article).
     */
    public static Double getBestArticleScore(String guildId, double[] queryEmbedding) {
        if (guildId == null || queryEmbedding == null || queryEmbedding.length == 0) {
            return null;
        }
        List<Double> queryList = new ArrayList<>(queryEmbedding.length);
        for (double v : queryEmbedding) queryList.add(v);
        Bson filter = eq("guildId", guildId);
        filter = and(filter, or(exists("deletedAt", false), eq("deletedAt", null)));
        filter = and(filter, or(eq("published", true), exists("published", false)));
        Document inner = new Document()
                .append("index", VECTOR_INDEX_NAME)
                .append("path", "embedding")
                .append("queryVector", queryList)
                .append("numCandidates", DEFAULT_NUM_CANDIDATES)
                .append("limit", 1)
                .append("filter", filter);
        List<Bson> pipeline = new ArrayList<>();
        pipeline.add(new Document("$vectorSearch", inner));
        pipeline.add(new Document("$project", new Document("score", new Document("$meta", "vectorSearchScore"))));
        try {
            Document first = getCollection().aggregate(pipeline).first();
            if (first != null && first.get("score") != null) {
                Object s = first.get("score");
                if (s instanceof Number) return ((Number) s).doubleValue();
            }
        } catch (Exception e) {
            Log.error("GuildKbArticleUtils: getBestArticleScore failed: " + e.getMessage());
        }
        return null;
    }
}
