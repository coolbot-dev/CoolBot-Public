package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import org.bson.Document;
import org.bson.types.ObjectId;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Public Guild KB API (read-only). Only articles marked publicArticle=true are visible.
 * Requires API Bearer token (server-to-server, e.g. dashboard embed). No JWT. No ratings.
 * Base path /api/v2/public/guilds/:guildId/kb.
 */
public class PublicGuildKbController {

    private static final String URL_SLUG = "/api/v2";

    public PublicGuildKbController() {
        Spark.get(path("/public/guilds/:guildId/kb"), this::handleList);
        Spark.get(path("/public/guilds/:guildId/kb/:slugOrId"), this::handleGetOne);
        Spark.get(path("/public/guilds/:guildId"), this::handleGuildInfo);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    /** GET /public/guilds/:guildId - guild name for embed branding (no auth). */
    private Object handleGuildInfo(Request req, Response res) {
        res.type("application/json");
        String guildId = req.params(":guildId");
        if (guildId == null || guildId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing guildId", null, path("/public/guilds/:guildId"), req);
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Guild not found", null, path("/public/guilds/:guildId"), req);
        }
        Map<String, Object> data = new HashMap<>();
        data.put("guildId", guildId);
        data.put("name", guild.getName());
        if (guild.getIconUrl() != null) data.put("iconUrl", guild.getIconUrl());
        return ApiResponse.success(data, path("/public/guilds/:guildId"), req);
    }

    /** GET /public/guilds/:guildId/kb - list public articles only (no auth). */
    private Object handleList(Request req, Response res) {
        res.type("application/json");
        String guildId = req.params(":guildId");
        if (guildId == null || guildId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing guildId", null, path("/public/guilds/:guildId/kb"), req);
        }
        try {
            List<Document> list = GuildKbArticleUtils.listPublic(guildId);
            List<Map<String, Object>> out = new ArrayList<>();
            for (Document d : list) {
                Map<String, Object> item = new HashMap<>();
                ObjectId id = d.getObjectId("_id");
                item.put("id", id != null ? id.toHexString() : null);
                item.put("slug", d.getString("slug"));
                item.put("title", d.getString("title"));
                item.put("category", d.getString("category"));
                item.put("order", d.getInteger("order", 0));
                List<String> tags = GuildKbArticleUtils.getTags(d);
                if (!tags.isEmpty()) item.put("tags", tags);
                out.add(item);
            }
            return ApiResponse.success(out, path("/public/guilds/:guildId/kb"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to list public articles", null, path("/public/guilds/:guildId/kb"), req);
        }
    }

    /** GET /public/guilds/:guildId/kb/:slugOrId - get one article if public (no auth). */
    private Object handleGetOne(Request req, Response res) {
        res.type("application/json");
        String guildId = req.params(":guildId");
        String slugOrId = req.params(":slugOrId");
        if (guildId == null || guildId.isEmpty() || slugOrId == null || slugOrId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing guildId or slugOrId", null, path("/public/guilds/:guildId/kb/:slugOrId"), req);
        }
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, slugOrId, false);
        if (doc == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/public/guilds/:guildId/kb/:slugOrId"), req);
        }
        if (!GuildKbArticleUtils.isPublicArticle(doc)) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/public/guilds/:guildId/kb/:slugOrId"), req);
        }
        if (!GuildKbArticleUtils.isPublished(doc)) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/public/guilds/:guildId/kb/:slugOrId"), req);
        }
        try {
            ObjectId id = doc.getObjectId("_id");
            String articleIdHex = id != null ? id.toHexString() : null;
            Map<String, Object> item = new HashMap<>();
            item.put("id", articleIdHex);
            item.put("slug", doc.getString("slug"));
            item.put("title", doc.getString("title"));
            item.put("content", doc.getString("content"));
            item.put("category", doc.getString("category"));
            item.put("order", doc.getInteger("order", 0));
            item.put("viewCount", doc.getInteger("viewCount", 0));
            List<String> tags = GuildKbArticleUtils.getTags(doc);
            if (!tags.isEmpty()) item.put("tags", tags);
            String summary = GuildKbArticleUtils.getSummary(doc);
            if (summary != null) item.put("summary", summary);
            List<String> relatedIds = GuildKbArticleUtils.getRelatedArticleIds(doc);
            if (!relatedIds.isEmpty()) {
                item.put("relatedArticleIds", relatedIds);
                List<Map<String, Object>> relatedArticles = new ArrayList<>();
                for (String slug : relatedIds) {
                    Document other = GuildKbArticleUtils.findByIdOrSlug(guildId, slug);
                    if (other != null && GuildKbArticleUtils.isPublicArticle(other) && GuildKbArticleUtils.isPublished(other)) {
                        Map<String, Object> ra = new HashMap<>();
                        ra.put("slug", other.getString("slug"));
                        ra.put("title", other.getString("title"));
                        ra.put("id", other.getObjectId("_id") != null ? other.getObjectId("_id").toHexString() : null);
                        relatedArticles.add(ra);
                    }
                }
                if (!relatedArticles.isEmpty()) item.put("relatedArticles", relatedArticles);
            }
            item.put("createdAt", doc.getLong("createdAt"));
            item.put("updatedAt", doc.getLong("updatedAt"));
            return ApiResponse.success(item, path("/public/guilds/:guildId/kb/:slugOrId"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to get article", null, path("/public/guilds/:guildId/kb/:slugOrId"), req);
        }
    }
}
