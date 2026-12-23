package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.operator.OwnerAuth;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;
import org.bson.types.ObjectId;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.*;
import java.util.regex.Pattern;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.ne;
import static com.mongodb.client.model.Sorts.ascending;
import static com.mongodb.client.model.Sorts.orderBy;

/**
 * Knowledge Base: public read by slug or ObjectId; owner-only create/update/delete.
 * Slug is derived from title (max 40 chars, URL-safe). Articles accessible via GET /kb/:slugOrId.
 */
public class KbController {
    private static final String URL_SLUG = "/api/v2";
    private static final String COLLECTION = "kb_articles";
    private static final int SLUG_MAX_LENGTH = 40;
    private static final Gson gson = GsonUtils.getGson();
    private static final Pattern OBJECT_ID_PATTERN = Pattern.compile("^[a-fA-F0-9]{24}$");

    private String path(String route) {
        return URL_SLUG + route;
    }

    private static String getStringOrNull(JsonObject obj, String key) {
        if (obj == null || !obj.has(key)) return null;
        JsonElement e = obj.get(key);
        if (e == null || e.isJsonNull()) return null;
        if (e.isJsonPrimitive()) return e.getAsString();
        return null;
    }

    private static int getIntOrDefault(JsonObject obj, String key, int defaultValue) {
        if (obj == null || !obj.has(key)) return defaultValue;
        try {
            JsonElement e = obj.get(key);
            if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) return e.getAsInt();
        } catch (Exception ignored) {}
        return defaultValue;
    }

    public KbController() {
        Spark.get(path("/kb"), this::handleList);
        Spark.get(path("/kb/:slugOrId"), this::handleGetOne);
        Spark.post(path("/kb"), this::handleCreate);
        Spark.put(path("/kb/:idOrSlug"), this::handleUpdate);
        Spark.delete(path("/kb/:idOrSlug"), this::handleDelete);
    }

    private static String slugify(String title) {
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

    private static String ensureUniqueSlug(String baseSlug, ObjectId excludeId) {
        var coll = Bot.database.getCollection(COLLECTION);
        String slug = baseSlug;
        int n = 1;
        while (true) {
            Document existing = excludeId != null
                    ? coll.find(and(eq("slug", slug), ne("_id", excludeId))).first()
                    : coll.find(eq("slug", slug)).first();
            if (existing == null) return slug;
            String candidate = baseSlug.length() > SLUG_MAX_LENGTH - 4
                    ? baseSlug.substring(0, SLUG_MAX_LENGTH - 4) + "-" + n
                    : baseSlug + "-" + n;
            slug = candidate.length() > SLUG_MAX_LENGTH ? candidate.substring(0, SLUG_MAX_LENGTH) : candidate;
            n++;
        }
    }

    private static boolean isObjectId(String s) {
        return s != null && s.length() == 24 && OBJECT_ID_PATTERN.matcher(s).matches();
    }

    private Document resolveByIdOrSlug(String idOrSlug) {
        var coll = Bot.database.getCollection(COLLECTION);
        if (isObjectId(idOrSlug)) {
            try {
                Document byId = coll.find(eq("_id", new ObjectId(idOrSlug))).first();
                if (byId != null) return byId;
            } catch (Exception ignored) {}
        }
        return coll.find(eq("slug", idOrSlug)).first();
    }

    private Object handleList(Request req, Response res) {
        res.type("application/json");
        try {
            var cursor = Bot.database.getCollection(COLLECTION)
                    .find()
                    .sort(orderBy(ascending("order"), ascending("title")));

            List<Map<String, Object>> list = new ArrayList<>();
            for (Document doc : cursor) {
                Map<String, Object> item = new HashMap<>();
                Object id = doc.get("_id");
                item.put("id", id instanceof ObjectId ? ((ObjectId) id).toHexString() : id.toString());
                item.put("slug", doc.getString("slug"));
                item.put("title", doc.getString("title"));
                item.put("order", doc.getInteger("order", 0));
                list.add(item);
            }
            return ApiResponse.success(list, path("/kb"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to list KB articles", null, path("/kb"), req);
        }
    }

    private Object handleGetOne(Request req, Response res) {
        res.type("application/json");
        try {
            String slugOrId = req.params(":slugOrId");
            if (slugOrId == null || slugOrId.isEmpty()) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Missing slug or id", null, path("/kb/:slugOrId"), req);
            }
            Document doc = resolveByIdOrSlug(slugOrId);
            if (doc == null) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "KB article not found", null, path("/kb/:slugOrId"), req);
            }
            Map<String, Object> item = new HashMap<>();
            Object id = doc.get("_id");
            item.put("id", id instanceof ObjectId ? ((ObjectId) id).toHexString() : id.toString());
            item.put("slug", doc.getString("slug"));
            item.put("title", doc.getString("title"));
            item.put("content", doc.getString("content"));
            item.put("order", doc.getInteger("order", 0));
            item.put("createdAt", doc.getLong("createdAt"));
            item.put("updatedAt", doc.getLong("updatedAt"));
            item.put("updatedBy", doc.get("updatedBy"));
            return ApiResponse.success(item, path("/kb/:slugOrId"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to get KB article", null, path("/kb/:slugOrId"), req);
        }
    }

    private Object handleCreate(Request req, Response res) {
        res.type("application/json");
        try {
            if (!OwnerAuth.isBotOwner(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required to create KB articles", null, path("/kb"), req);
            }
            String updatedBy = JwtUtils.extractDiscordUserId(req);
            if (updatedBy == null) updatedBy = (String) req.attribute("_userId");

            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            if (body == null || !body.has("title")) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Missing required field: title", null, path("/kb"), req);
            }
            String title = getStringOrNull(body, "title");
            if (title == null || title.trim().isEmpty()) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "title cannot be empty", "title", path("/kb"), req);
            }
            title = title.trim();
            String content = getStringOrNull(body, "content");
            if (content == null) content = "";
            int order = getIntOrDefault(body, "order", 0);

            String baseSlug = slugify(title.trim());
            String slug = ensureUniqueSlug(baseSlug, null);
            long now = System.currentTimeMillis();
            ObjectId id = new ObjectId();

            Document doc = new Document("_id", id)
                    .append("slug", slug)
                    .append("title", title)
                    .append("content", content != null ? content : "")
                    .append("order", order)
                    .append("createdAt", now)
                    .append("updatedAt", now)
                    .append("updatedBy", updatedBy);

            Bot.database.getCollection(COLLECTION).insertOne(doc);

            Map<String, Object> data = new HashMap<>();
            data.put("id", id.toHexString());
            data.put("slug", slug);
            data.put("title", title);
            data.put("order", order);
            data.put("createdAt", now);
            return ApiResponse.success(data, path("/kb"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create KB article", null, path("/kb"), req);
        }
    }

    private Object handleUpdate(Request req, Response res) {
        res.type("application/json");
        try {
            if (!OwnerAuth.isBotOwner(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required to update KB articles", null, path("/kb/:idOrSlug"), req);
            }
            String updatedBy = JwtUtils.extractDiscordUserId(req);
            if (updatedBy == null) updatedBy = (String) req.attribute("_userId");

            String idOrSlug = req.params(":idOrSlug");
            if (idOrSlug == null || idOrSlug.isEmpty()) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Missing id or slug", null, path("/kb/:idOrSlug"), req);
            }
            Document existing = resolveByIdOrSlug(idOrSlug);
            if (existing == null) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "KB article not found", null, path("/kb/:idOrSlug"), req);
            }

            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            if (body == null) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Missing body", null, path("/kb/:idOrSlug"), req);
            }

            String title = existing.getString("title");
            if (body.has("title")) {
                String t = getStringOrNull(body, "title");
                if (t != null && !t.trim().isEmpty()) title = t.trim();
            }
            String content = existing.getString("content");
            if (body.has("content")) {
                String c = getStringOrNull(body, "content");
                if (c != null) content = c;
            }
            int order = getIntOrDefault(body, "order", existing.getInteger("order", 0));

            String slug = existing.getString("slug");
            if (body.has("title")) {
                String newSlugBase = slugify(title);
                ObjectId existingId = existing.getObjectId("_id");
                slug = ensureUniqueSlug(newSlugBase, existingId);
            }

            long now = System.currentTimeMillis();
            Document update = new Document("slug", slug)
                    .append("title", title)
                    .append("content", content)
                    .append("order", order)
                    .append("updatedAt", now)
                    .append("updatedBy", updatedBy);

            Bot.database.getCollection(COLLECTION).updateOne(
                    eq("_id", existing.getObjectId("_id")),
                    new Document("$set", update)
            );

            Map<String, Object> data = new HashMap<>();
            data.put("id", existing.getObjectId("_id").toHexString());
            data.put("slug", slug);
            data.put("title", title);
            data.put("order", order);
            data.put("updatedAt", now);
            return ApiResponse.success(data, path("/kb/:idOrSlug"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update KB article", null, path("/kb/:idOrSlug"), req);
        }
    }

    private Object handleDelete(Request req, Response res) {
        res.type("application/json");
        try {
            if (!OwnerAuth.isBotOwner(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required to delete KB articles", null, path("/kb/:idOrSlug"), req);
            }
            String idOrSlug = req.params(":idOrSlug");
            if (idOrSlug == null || idOrSlug.isEmpty()) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Missing id or slug", null, path("/kb/:idOrSlug"), req);
            }
            Document existing = resolveByIdOrSlug(idOrSlug);
            if (existing == null) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "KB article not found", null, path("/kb/:idOrSlug"), req);
            }
            Bot.database.getCollection(COLLECTION).deleteOne(eq("_id", existing.getObjectId("_id")));
            Map<String, Object> data = new HashMap<>();
            data.put("deleted", true);
            data.put("id", existing.getObjectId("_id").toHexString());
            return ApiResponse.success(data, path("/kb/:idOrSlug"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to delete KB article", null, path("/kb/:idOrSlug"), req);
        }
    }
}
