package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.services.DefaultFeatureLimits;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.dbutils.GuildEmbeddingUtils;
import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.db.dbutils.GuildKbRatingUtils;
import dev.coolbot.bot.db.dbutils.GuildKbRevisionUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.ChatCompletionExecutor;
import dev.coolbot.bot.services.EmbeddingService;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import org.bson.Document;
import org.bson.types.ObjectId;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Guild-scoped KB API. Base path /api/v2/guilds/kb. Requires guild in query or body; view/edit enforced via GUILD_KB feature roles.
 */
public class GuildKbController {

    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();

    public GuildKbController() {
        Spark.get(path("/guilds/kb"), this::handleList);
        Spark.get(path("/guilds/kb/categories"), this::handleCategories);
        Spark.get(path("/guilds/kb/editors"), this::handleEditors);
        Spark.get(path("/guilds/kb/search"), this::handleSearch);
        Spark.get(path("/guilds/kb/suggestions"), this::handleSuggestions);
        Spark.get(path("/guilds/kb/:slugOrId"), this::handleGetOne);
        Spark.post(path("/guilds/kb"), this::handleCreate);
        Spark.put(path("/guilds/kb/:idOrSlug"), this::handleUpdate);
        Spark.delete(path("/guilds/kb/:idOrSlug"), this::handleDelete);
        Spark.post(path("/guilds/kb/generate-draft"), this::handleGenerateDraft);
        Spark.post(path("/guilds/kb/:slugOrId/view"), this::handleRecordView);
        Spark.post(path("/guilds/kb/:slugOrId/rate"), this::handleRate);
        Spark.post(path("/guilds/kb/:slugOrId/restore"), this::handleRestore);
        Spark.get(path("/guilds/kb/:slugOrId/revisions"), this::handleListRevisions);
        Spark.get(path("/guilds/kb/:slugOrId/revisions/single/:revisionId"), this::handleGetRevision);
        Spark.get(path("/guilds/kb/:slugOrId/revisions/:revisionId"), this::handleGetRevision);
        Spark.post(path("/guilds/kb/:slugOrId/revisions/restore"), this::handleRestoreRevision);
        Spark.post(path("/guilds/kb/:slugOrId/transfer"), this::handleTransfer);
        Spark.get(path("/guilds/kb/:slugOrId/related"), this::handleRelated);
        Spark.post(path("/guilds/kb/:slugOrId/summarize"), this::handleSummarize);
        Spark.get(path("/guilds/kb/:slugOrId/suggested-tags"), this::handleSuggestedTags);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    private String getGuildId(Request req) {
        String q = req.queryParams("guild");
        if (q != null && !q.isEmpty()) return q;
        try {
            JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
            if (body != null && body.has("guild")) return body.get("guild").getAsString();
        } catch (Exception ignored) {}
        return null;
    }

    private boolean canViewGuildKb(Request req, Member member, Guild guild) {
        if (Authz.canManageServer(member)) return true;
        GuildManager gm = Bot.guildManagers.get(guild.getId());
        if (gm == null) return false;
        GuildFeature f = gm.getConfig().getFeature(GuildFeatureType.GUILD_KB);
        if (f == null || !f.isEnabled()) return false;
        List<String> viewRoles = f.getOption("view_role").getValues();
        if (viewRoles.isEmpty()) return true;
        for (String roleId : viewRoles) {
            if (roleId == null || "DEFAULT_VALUE".equals(roleId) || "unknown".equals(roleId)) continue;
            Role r = guild.getRoleById(roleId);
            if (r != null && member.getRoles().contains(r)) return true;
        }
        for (String roleId : f.getOption("edit_role").getValues()) {
            if (roleId == null || "DEFAULT_VALUE".equals(roleId) || "unknown".equals(roleId)) continue;
            Role r = guild.getRoleById(roleId);
            if (r != null && member.getRoles().contains(r)) return true;
        }
        return false;
    }

    private boolean canEditGuildKb(Request req, Member member, Guild guild) {
        if (Authz.canManageServer(member)) return true;
        return memberHasKbEditRole(member, guild);
    }

    /** True if the member has a GUILD_KB edit role (used for listing editors). */
    private boolean memberHasKbEditRole(Member member, Guild guild) {
        if (guild.getOwner() != null && guild.getOwner().getId().equals(member.getId())) return true;
        GuildManager gm = Bot.guildManagers.get(guild.getId());
        if (gm == null) return false;
        GuildFeature f = gm.getConfig().getFeature(GuildFeatureType.GUILD_KB);
        if (f == null || !f.isEnabled()) return false;
        for (String roleId : f.getOption("edit_role").getValues()) {
            if (roleId == null || "DEFAULT_VALUE".equals(roleId) || "unknown".equals(roleId)) continue;
            Role r = guild.getRoleById(roleId);
            if (r != null && member.getRoles().contains(r)) return true;
        }
        return false;
    }

    private Object requireGuildAndMember(Request req, Response res, String guildId, boolean requireEdit) {
        if (guildId == null || guildId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing guild", "guild", path("/guilds/kb"), req);
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Guild not found", null, path("/guilds/kb"), req);
        }
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) userId = JwtUtils.extractUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "User not identified", null, path("/guilds/kb"), req);
        }
        Member member = guild.getMemberById(userId);
        if (member == null) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Not a member of this guild", null, path("/guilds/kb"), req);
        }
        if (requireEdit ? !canEditGuildKb(req, member, guild) : !canViewGuildKb(req, member, guild)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Insufficient permissions for Guild KB", null, path("/guilds/kb"), req);
        }
        return null; // proceed
    }

    private static String getStringOrNull(JsonObject obj, String key) {
        if (obj == null || !obj.has(key)) return null;
        try {
            if (obj.get(key).isJsonNull()) return null;
            return obj.get(key).getAsString();
        } catch (Exception e) { return null; }
    }

    private static int getIntOrDefault(JsonObject obj, String key, int def) {
        if (obj == null || !obj.has(key)) return def;
        try {
            return obj.get(key).getAsInt();
        } catch (Exception e) { return def; }
    }

    private static Boolean getBooleanOrNull(JsonObject obj, String key) {
        if (obj == null || !obj.has(key)) return null;
        try {
            if (obj.get(key).isJsonNull()) return null;
            return obj.get(key).getAsBoolean();
        } catch (Exception e) { return null; }
    }

    /** Parse optional viewRoles array from JSON body. */
    private static List<String> getViewRolesFromBody(JsonObject body) {
        if (body == null || !body.has("viewRoles")) return List.of();
        try {
            if (!body.get("viewRoles").isJsonArray()) return List.of();
            var arr = body.getAsJsonArray("viewRoles");
            List<String> out = new ArrayList<>();
            for (var el : arr) {
                if (el != null && !el.isJsonNull()) {
                    String s = el.getAsString();
                    if (s != null && !s.isBlank()) out.add(s.trim());
                }
            }
            return out;
        } catch (Exception e) { return List.of(); }
    }

    /** Parse optional tags array from JSON body. */
    private static List<String> getTagsFromBody(JsonObject body) {
        if (body == null || !body.has("tags")) return null;
        try {
            if (!body.get("tags").isJsonArray()) return null;
            var arr = body.getAsJsonArray("tags");
            List<String> out = new ArrayList<>();
            for (var el : arr) {
                if (el != null && !el.isJsonNull()) {
                    String s = el.getAsString();
                    if (s != null && !s.isBlank()) out.add(s.trim());
                }
            }
            return out;
        } catch (Exception e) { return null; }
    }

    /** Parse optional relatedArticleIds array from JSON body (slugs). */
    private static List<String> getRelatedArticleIdsFromBody(JsonObject body) {
        if (body == null || !body.has("relatedArticleIds")) return null;
        try {
            if (!body.get("relatedArticleIds").isJsonArray()) return null;
            var arr = body.getAsJsonArray("relatedArticleIds");
            List<String> out = new ArrayList<>();
            for (var el : arr) {
                if (el != null && !el.isJsonNull()) {
                    String s = el.getAsString();
                    if (s != null && !s.isBlank()) out.add(s.trim());
                }
            }
            return out;
        } catch (Exception e) { return null; }
    }

    /** True if member can view this article (edit permission, or not deleted, published, and viewRoles). */
    private boolean canViewArticle(Request req, Member member, Guild guild, Document articleDoc) {
        if (canEditGuildKb(req, member, guild)) return true;
        if (articleDoc.get("deletedAt") != null) return false;
        if (!GuildKbArticleUtils.isPublished(articleDoc)) return false;
        List<String> articleViewRoles = GuildKbArticleUtils.getViewRoles(articleDoc);
        if (articleViewRoles.isEmpty()) return true;
        for (String roleId : articleViewRoles) {
            if (roleId == null || roleId.isBlank()) continue;
            Role r = guild.getRoleById(roleId);
            if (r != null && member.getRoles().contains(r)) return true;
        }
        return false;
    }

    private Object handleList(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, false);
        if (err != null) return err;
        Guild guild = Bot.jda.getGuildById(guildId);
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) userId = JwtUtils.extractUserId(req);
        Member member = guild != null ? guild.getMemberById(userId) : null;
        if (member == null) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Not a member", null, path("/guilds/kb"), req);
        }
        boolean canEdit = canEditGuildKb(req, member, guild);
        boolean trash = "1".equals(req.queryParams("trash"));
        try {
            List<Document> list;
            if (trash) {
                if (!canEdit) {
                    res.status(403);
                    return ApiResponse.error("FORBIDDEN", "Only editors can view trash", null, path("/guilds/kb"), req);
                }
                list = GuildKbArticleUtils.listTrash(guildId);
            } else {
                list = GuildKbArticleUtils.list(guildId, true, !canEdit);
            }
            List<Map<String, Object>> out = new ArrayList<>();
            for (Document d : list) {
                if (!trash && !canViewArticle(req, member, guild, d)) continue;
                Map<String, Object> item = new HashMap<>();
                ObjectId id = d.getObjectId("_id");
                item.put("id", id != null ? id.toHexString() : null);
                item.put("slug", d.getString("slug"));
                item.put("title", d.getString("title"));
                item.put("category", d.getString("category"));
                item.put("order", d.getInteger("order", 0));
                item.put("viewCount", d.getInteger("viewCount", 0));
                item.put("published", GuildKbArticleUtils.isPublished(d));
                item.put("publicArticle", GuildKbArticleUtils.isPublicArticle(d));
                if (trash) item.put("deletedAt", d.get("deletedAt"));
                List<String> vr = GuildKbArticleUtils.getViewRoles(d);
                if (!vr.isEmpty()) item.put("viewRoles", vr);
                List<String> tags = GuildKbArticleUtils.getTags(d);
                if (!tags.isEmpty()) item.put("tags", tags);
                if (canEdit) {
                    String ownerId = GuildKbArticleUtils.getOwnerId(d);
                    if (ownerId != null) {
                        item.put("ownerId", ownerId);
                        Member ownerMember = guild.getMemberById(ownerId);
                        if (ownerMember != null) {
                            Map<String, Object> ownerObj = new HashMap<>();
                            ownerObj.put("id", ownerId);
                            ownerObj.put("displayName", ownerMember.getEffectiveName());
                            ownerObj.put("avatarUrl", ownerMember.getEffectiveAvatarUrl());
                            item.put("owner", ownerObj);
                        }
                    }
                }
                out.add(item);
            }
            return ApiResponse.success(out, path("/guilds/kb"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to list articles", null, path("/guilds/kb"), req);
        }
    }

    /** GET /guilds/kb/suggestions - content cues / suggested articles to create (from guild_kb_cues storage). */
    @SuppressWarnings("unchecked")
    private Object handleSuggestions(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, false);
        if (err != null) return err;
        try {
            GuildManager gm = Bot.guildManagers.get(guildId);
            List<Map<String, Object>> out = new ArrayList<>();
            if (gm != null) {
                Map<String, Object> cues = gm.getConfig().getStorage("guild_kb_cues");
                Object suggestions = cues != null ? cues.get("suggestions") : null;
                if (suggestions instanceof List) {
                    for (Object o : (List<?>) suggestions) {
                        if (o instanceof Map) {
                            Map<String, Object> entry = new HashMap<>();
                            Map<String, Object> m = (Map<String, Object>) o;
                            if (m.get("question") != null) entry.put("question", String.valueOf(m.get("question")));
                            if (m.get("title") != null) entry.put("title", String.valueOf(m.get("title")));
                            if (m.get("body") != null) entry.put("body", String.valueOf(m.get("body")));
                            if (m.get("reason") != null) entry.put("reason", String.valueOf(m.get("reason")));
                            if (m.get("slug") != null) entry.put("slug", String.valueOf(m.get("slug")));
                            if (!entry.isEmpty()) out.add(entry);
                        }
                    }
                }
            }
            return ApiResponse.success(out, path("/guilds/kb/suggestions"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to get suggestions", null, path("/guilds/kb/suggestions"), req);
        }
    }

    /** GET /guilds/kb/categories - distinct category values (same visibility as list). */
    private Object handleCategories(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, false);
        if (err != null) return err;
        Guild guild = Bot.jda.getGuildById(guildId);
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) userId = JwtUtils.extractUserId(req);
        Member member = guild != null ? guild.getMemberById(userId) : null;
        if (member == null) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Not a member", null, path("/guilds/kb/categories"), req);
        }
        boolean canEdit = canEditGuildKb(req, member, guild);
        try {
            List<Document> list = GuildKbArticleUtils.list(guildId, true, !canEdit);
            Set<String> categories = new TreeSet<>();
            for (Document d : list) {
                if (!canViewArticle(req, member, guild, d)) continue;
                String cat = d.getString("category");
                if (cat != null && !cat.isBlank()) categories.add(cat);
            }
            return ApiResponse.success(new ArrayList<>(categories), path("/guilds/kb/categories"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to list categories", null, path("/guilds/kb/categories"), req);
        }
    }

    private Object handleSearch(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, false);
        if (err != null) return err;
        Guild guild = Bot.jda.getGuildById(guildId);
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) userId = JwtUtils.extractUserId(req);
        Member member = guild != null ? guild.getMemberById(userId) : null;
        if (member == null) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Not a member", null, path("/guilds/kb/search"), req);
        }
        boolean canEdit = canEditGuildKb(req, member, guild);
        String q = req.queryParams("q");
        if (q != null) q = q.trim();
        int limit = 20;
        try {
            String l = req.queryParams("limit");
            if (l != null && !l.isEmpty()) limit = Math.min(100, Math.max(1, Integer.parseInt(l)));
        } catch (Exception ignored) {}
        String searchMode = req.queryParams("searchMode");
        if (searchMode == null || searchMode.isEmpty()) searchMode = "both";
        if (!"keyword".equals(searchMode) && !"vector".equals(searchMode)) searchMode = "both";

        if ("vector".equals(searchMode) || "both".equals(searchMode)) {
            GuildManager gm = guild != null ? Bot.guildManagers.get(guild.getId()) : null;
            if (gm == null || !gm.getConfig().getFeature(GuildFeatureType.AI).isEnabled()) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "AI is not enabled for this guild", null, path("/guilds/kb/search"), req);
            }
        }

        try {
            Map<String, Map<String, Object>> byId = new HashMap<>();
            String lowerQ = (q != null && !q.isEmpty()) ? q.toLowerCase() : null;

            if (lowerQ != null && ("keyword".equals(searchMode) || "both".equals(searchMode))) {
                List<Document> list = GuildKbArticleUtils.list(guildId, true, !canEdit, null);
                for (Document d : list) {
                    if (!canViewArticle(req, member, guild, d)) continue;
                    String title = d.getString("title");
                    String category = d.getString("category");
                    boolean match = (title != null && title.toLowerCase().contains(lowerQ))
                            || (category != null && category.toLowerCase().contains(lowerQ));
                    if (!match) continue;
                    ObjectId id = d.getObjectId("_id");
                    if (id == null) continue;
                    String idHex = id.toHexString();
                    if (byId.containsKey(idHex)) continue;
                    byId.put(idHex, buildListItem(d, guild, canEdit));
                }
            }

            if (lowerQ != null && ("vector".equals(searchMode) || "both".equals(searchMode))) {
                EmbeddingService svc = new EmbeddingService();
                String model = EmbeddingService.getEmbeddingModelForGuild(guildId);
                EmbeddingService.EmbeddingResult embRes = svc.embed(guildId, model, q);
                if (embRes != null && embRes.getFirstEmbedding() != null) {
                    double[] embedding = embRes.getFirstEmbedding();
                    List<Document> vectorHits = GuildKbArticleUtils.vectorSearchForSearch(guildId, embedding, limit);
                    for (Document d : vectorHits) {
                        if (!canViewArticle(req, member, guild, d)) continue;
                        ObjectId id = d.getObjectId("_id");
                        if (id == null) continue;
                        String idHex = id.toHexString();
                        if (!byId.containsKey(idHex)) byId.put(idHex, buildListItem(d, guild, canEdit));
                    }
                }
            }

            if (lowerQ == null || lowerQ.isEmpty()) {
                List<Document> list = GuildKbArticleUtils.list(guildId, true, !canEdit, null);
                for (Document d : list) {
                    if (!canViewArticle(req, member, guild, d)) continue;
                    ObjectId id = d.getObjectId("_id");
                    if (id != null) byId.put(id.toHexString(), buildListItem(d, guild, canEdit));
                }
            }

            List<Map<String, Object>> out = new ArrayList<>(byId.values());
            return ApiResponse.success(out, path("/guilds/kb/search"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Search failed: " + e.getMessage(), null, path("/guilds/kb/search"), req);
        }
    }

    private Map<String, Object> buildListItem(Document d, Guild guild, boolean canEdit) {
        Map<String, Object> item = new HashMap<>();
        ObjectId id = d.getObjectId("_id");
        item.put("id", id != null ? id.toHexString() : null);
        item.put("slug", d.getString("slug"));
        item.put("title", d.getString("title"));
        item.put("category", d.getString("category"));
        item.put("order", d.getInteger("order", 0));
        item.put("viewCount", d.getInteger("viewCount", 0));
        item.put("published", GuildKbArticleUtils.isPublished(d));
        item.put("publicArticle", GuildKbArticleUtils.isPublicArticle(d));
        List<String> vr = GuildKbArticleUtils.getViewRoles(d);
        if (!vr.isEmpty()) item.put("viewRoles", vr);
        List<String> tags = GuildKbArticleUtils.getTags(d);
        if (!tags.isEmpty()) item.put("tags", tags);
        if (canEdit && guild != null) {
            String ownerId = GuildKbArticleUtils.getOwnerId(d);
            if (ownerId != null) {
                item.put("ownerId", ownerId);
                Member ownerMember = guild.getMemberById(ownerId);
                if (ownerMember != null) {
                    Map<String, Object> ownerObj = new HashMap<>();
                    ownerObj.put("id", ownerId);
                    ownerObj.put("displayName", ownerMember.getEffectiveName());
                    ownerObj.put("avatarUrl", ownerMember.getEffectiveAvatarUrl());
                    item.put("owner", ownerObj);
                }
            }
        }
        return item;
    }

    private Object handleGetOne(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, false);
        if (err != null) return err;
        String slugOrId = req.params(":slugOrId");
        if (slugOrId == null || slugOrId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing slug or id", null, path("/guilds/kb/:slugOrId"), req);
        }
        boolean includeDeleted = "1".equals(req.queryParams("includeDeleted"));
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, slugOrId, includeDeleted);
        if (doc == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/guilds/kb/:slugOrId"), req);
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) userId = JwtUtils.extractUserId(req);
        Member member = guild != null ? guild.getMemberById(userId) : null;
        boolean canEdit = member != null && canEditGuildKb(req, member, guild);
        if (doc.get("deletedAt") != null && !canEdit) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/guilds/kb/:slugOrId"), req);
        }
        if (member != null && !canViewArticle(req, member, guild, doc)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to view this article", null, path("/guilds/kb/:slugOrId"), req);
        }
        Map<String, Object> item = new HashMap<>();
        ObjectId id = doc.getObjectId("_id");
        String articleIdHex = id != null ? id.toHexString() : null;
        item.put("id", articleIdHex);
        item.put("slug", doc.getString("slug"));
        item.put("title", doc.getString("title"));
        item.put("content", doc.getString("content"));
        item.put("category", doc.getString("category"));
        item.put("order", doc.getInteger("order", 0));
        item.put("published", GuildKbArticleUtils.isPublished(doc));
        item.put("publicArticle", GuildKbArticleUtils.isPublicArticle(doc));
        item.put("viewCount", doc.getInteger("viewCount", 0));
        List<String> viewRoles = GuildKbArticleUtils.getViewRoles(doc);
        if (!viewRoles.isEmpty()) item.put("viewRoles", viewRoles);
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
                if (other != null && (canEdit || (member != null && canViewArticle(req, member, guild, other)))) {
                    Map<String, Object> ra = new HashMap<>();
                    ra.put("slug", other.getString("slug"));
                    ra.put("title", other.getString("title"));
                    ra.put("id", other.getObjectId("_id") != null ? other.getObjectId("_id").toHexString() : null);
                    relatedArticles.add(ra);
                }
            }
            if (!relatedArticles.isEmpty()) item.put("relatedArticles", relatedArticles);
        }
        double[] rating = articleIdHex != null ? GuildKbRatingUtils.getAverageRating(guildId, articleIdHex) : new double[]{0, 0};
        item.put("averageRating", Math.round(rating[0] * 10) / 10.0);
        item.put("ratingCount", (int) rating[1]);
        if (userId != null && articleIdHex != null) {
            Integer userRating = GuildKbRatingUtils.getUserRating(guildId, articleIdHex, userId);
            if (userRating != null) item.put("userRating", userRating);
        }
        item.put("createdAt", doc.getLong("createdAt"));
        item.put("updatedAt", doc.getLong("updatedAt"));
        item.put("updatedBy", doc.get("updatedBy"));
        if (canEdit) {
            String ownerId = GuildKbArticleUtils.getOwnerId(doc);
            if (ownerId != null) {
                item.put("ownerId", ownerId);
                if (guild != null) {
                    Member ownerMember = guild.getMemberById(ownerId);
                    if (ownerMember != null) {
                        Map<String, Object> ownerObj = new HashMap<>();
                        ownerObj.put("id", ownerId);
                        ownerObj.put("displayName", ownerMember.getEffectiveName());
                        ownerObj.put("avatarUrl", ownerMember.getEffectiveAvatarUrl());
                        item.put("owner", ownerObj);
                    }
                }
            }
        }
        return ApiResponse.success(item, path("/guilds/kb/:slugOrId"), req);
    }

    private Object handleRelated(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, false);
        if (err != null) return err;
        String slugOrId = req.params(":slugOrId");
        if (slugOrId == null || slugOrId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing slug or id", null, path("/guilds/kb/:slugOrId/related"), req);
        }
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, slugOrId);
        if (doc == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/guilds/kb/:slugOrId/related"), req);
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) userId = JwtUtils.extractUserId(req);
        Member member = guild != null ? guild.getMemberById(userId) : null;
        if (member != null && !canViewArticle(req, member, guild, doc)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Cannot view this article", null, path("/guilds/kb/:slugOrId/related"), req);
        }
        List<?> embeddingList = doc.getList("embedding", Double.class);
        if (embeddingList == null || embeddingList.isEmpty()) {
            return ApiResponse.success(List.of(), path("/guilds/kb/:slugOrId/related"), req);
        }
        double[] embedding = new double[embeddingList.size()];
        for (int i = 0; i < embeddingList.size(); i++) {
            embedding[i] = ((Number) embeddingList.get(i)).doubleValue();
        }
        int limit = 5;
        try {
            String l = req.queryParams("limit");
            if (l != null && !l.isEmpty()) limit = Math.min(20, Math.max(1, Integer.parseInt(l)));
        } catch (Exception ignored) {}
        ObjectId excludeId = doc.getObjectId("_id");
        List<Document> hits = GuildKbArticleUtils.vectorSearchRelatedArticles(guildId, excludeId, embedding, limit);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Document d : hits) {
            Document full = GuildKbArticleUtils.findByIdOrSlug(guildId, d.getObjectId("_id") != null ? d.getObjectId("_id").toHexString() : d.getString("slug"));
            if (full != null && (member == null || canViewArticle(req, member, guild, full))) {
                Map<String, Object> entry = new HashMap<>();
                entry.put("id", d.getObjectId("_id") != null ? d.getObjectId("_id").toHexString() : null);
                entry.put("slug", d.getString("slug"));
                entry.put("title", d.getString("title"));
                if (d.get("score") != null) entry.put("score", d.get("score"));
                out.add(entry);
            }
        }
        return ApiResponse.success(out, path("/guilds/kb/:slugOrId/related"), req);
    }

    /** POST /guilds/kb/:slugOrId/summarize - generate AI summary when guild has ai_summaries enabled. */
    private Object handleSummarize(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, true);
        if (err != null) return err;
        Guild guild = Bot.jda.getGuildById(guildId);
        GuildManager gm = guild != null ? Bot.guildManagers.get(guild.getId()) : null;
        if (gm == null) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Guild not available", null, path("/guilds/kb/:slugOrId/summarize"), req);
        }
        GuildFeature f = gm.getConfig().getFeature(GuildFeatureType.GUILD_KB);
        if (f == null || !f.isEnabled()) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Guild KB not enabled", null, path("/guilds/kb/:slugOrId/summarize"), req);
        }
        if (!gm.getConfig().getFeature(GuildFeatureType.AI).isEnabled()) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "AI is not enabled for this guild", null, path("/guilds/kb/:slugOrId/summarize"), req);
        }
        var kbFeature = gm.getConfig().getFeature(GuildFeatureType.GUILD_KB);
        var aiSummariesOpt = kbFeature != null ? kbFeature.getOption("ai_summaries") : null;
        if (aiSummariesOpt == null || !"true".equalsIgnoreCase(aiSummariesOpt.getValue())) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "AI summaries are disabled for this guild (enable in KB feature options)", null, path("/guilds/kb/:slugOrId/summarize"), req);
        }
        // Summarize allowed when ai_summaries is enabled; cost controlled by INSUFFICIENT_CREDITS (402) when no credits
        String slugOrId = req.params(":slugOrId");
        if (slugOrId == null || slugOrId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing slug or id", null, path("/guilds/kb/:slugOrId/summarize"), req);
        }
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, slugOrId);
        if (doc == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/guilds/kb/:slugOrId/summarize"), req);
        }
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) userId = JwtUtils.extractUserId(req);
        if (userId == null) userId = "unknown";
        Member member = guild.getMemberById(userId);
        if (member == null || !canEditGuildKb(req, member, guild)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to edit this article", null, path("/guilds/kb/:slugOrId/summarize"), req);
        }
        try {
            String title = doc.getString("title");
            String content = doc.getString("content");
            String plainText = GuildKbArticleUtils.stripHtmlForEmbedding(content != null ? content : "");
            String textForPrompt = (title != null ? title + "\n\n" : "") + (plainText.length() > 4000 ? plainText.substring(0, 4000) + "…" : plainText);
            var aiConfig = dev.coolbot.bot.db.dbutils.GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            var defaultAIModel = aiConfig.availableModels != null ? aiConfig.availableModels.get(aiConfig.defaultModel) : null;
            String openRouterModelId = defaultAIModel != null ? defaultAIModel.openRouterId : "openai/gpt-3.5-turbo";
            List<com.theokanning.openai.completion.chat.ChatMessage> messages = new ArrayList<>();
            String summarizePrompt = dev.coolbot.bot.db.dbutils.GlobalAiPromptsUtils.get(dev.coolbot.bot.db.GlobalAiPromptDefaults.KEY_KB_SUMMARIZE);
            messages.add(new com.theokanning.openai.completion.chat.SystemMessage(summarizePrompt != null ? summarizePrompt : "You summarize knowledge base articles. Reply with only a short summary (1-3 sentences), no preamble."));
            messages.add(new com.theokanning.openai.completion.chat.UserMessage("Summarize this article:\n\n" + textForPrompt));
            ChatCompletionExecutor executor = new ChatCompletionExecutor();
            ChatCompletionExecutor.Result result = executor.complete(guildId, userId, "kb_summary", openRouterModelId, messages, 0.3, 300);
            if (!result.tracked) {
                res.status(402);
                return ApiResponse.error("INSUFFICIENT_CREDITS", "Insufficient AI credits to generate summary", null, path("/guilds/kb/:slugOrId/summarize"), req);
            }
            String summary = result.content != null ? result.content.trim() : "";
            ObjectId id = doc.getObjectId("_id");
            if (id != null && GuildKbArticleUtils.updateSummary(guildId, id, summary)) {
                Map<String, Object> data = new HashMap<>();
                data.put("summary", summary);
                return ApiResponse.success(data, path("/guilds/kb/:slugOrId/summarize"), req);
            }
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to save summary", null, path("/guilds/kb/:slugOrId/summarize"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Summarize failed: " + e.getMessage(), null, path("/guilds/kb/:slugOrId/summarize"), req);
        }
    }

    /** Auto-generate and persist summary for an article (e.g. after create/update). Does not fail the request on credit or API errors. Only runs when guild has ai_summaries enabled. */
    private void generateAndSaveSummary(String guildId, String userId, Document doc) {
        if (doc == null) return;
        ObjectId id = doc.getObjectId("_id");
        if (id == null) return;
        Guild guild = Bot.jda.getGuildById(guildId);
        GuildManager gm = guild != null ? Bot.guildManagers.get(guild.getId()) : null;
        if (gm == null) return;
        GuildFeature kbFeature = gm.getConfig().getFeature(GuildFeatureType.GUILD_KB);
        if (kbFeature == null || !kbFeature.isEnabled()) return;
        var aiSummariesOpt = kbFeature.getOption("ai_summaries");
        if (aiSummariesOpt == null || !"true".equalsIgnoreCase(aiSummariesOpt.getValue())) return;
        try {
            String title = doc.getString("title");
            String content = doc.getString("content");
            String plainText = GuildKbArticleUtils.stripHtmlForEmbedding(content != null ? content : "");
            String textForPrompt = (title != null ? title + "\n\n" : "") + (plainText.length() > 4000 ? plainText.substring(0, 4000) + "…" : plainText);
            var aiConfig = dev.coolbot.bot.db.dbutils.GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            var defaultAIModel = aiConfig.availableModels != null ? aiConfig.availableModels.get(aiConfig.defaultModel) : null;
            String openRouterModelId = defaultAIModel != null ? defaultAIModel.openRouterId : "openai/gpt-3.5-turbo";
            List<com.theokanning.openai.completion.chat.ChatMessage> messages = new ArrayList<>();
            String summarizePrompt2 = dev.coolbot.bot.db.dbutils.GlobalAiPromptsUtils.get(dev.coolbot.bot.db.GlobalAiPromptDefaults.KEY_KB_SUMMARIZE);
            messages.add(new com.theokanning.openai.completion.chat.SystemMessage(summarizePrompt2 != null ? summarizePrompt2 : "You summarize knowledge base articles. Reply with only a short summary (1-3 sentences), no preamble."));
            messages.add(new com.theokanning.openai.completion.chat.UserMessage("Summarize this article:\n\n" + textForPrompt));
            ChatCompletionExecutor executor = new ChatCompletionExecutor();
            ChatCompletionExecutor.Result result = executor.complete(guildId, userId, "kb_summary", openRouterModelId, messages, 0.3, 300);
            if (!result.tracked) {
                Log.debug("KB auto-summary skipped (insufficient credits) for guild=" + guildId);
                return;
            }
            String summary = result.content != null ? result.content.trim() : "";
            GuildKbArticleUtils.updateSummary(guildId, id, summary);
        } catch (Exception e) {
            Log.warn("KB auto-summary failed for guild=" + guildId + ": " + e.getMessage());
        }
    }

    /** GET /guilds/kb/editors?guild= - list of members who can edit the guild KB (for transfer dropdown). */
    private Object handleEditors(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, true);
        if (err != null) return err;
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Guild not found", null, path("/guilds/kb/editors"), req);
        }
        List<Member> allMembers = guild.getMembers();
        List<APIMember> editors = new ArrayList<>();
        for (Member m : allMembers) {
            if (memberHasKbEditRole(m, guild)) {
                editors.add(new APIMember(m, true));
            }
        }
        Map<String, Object> response = new HashMap<>();
        response.put("editors", editors);
        response.put("total", editors.size());
        response.put("guildId", guildId);
        return ApiResponse.success(response, path("/guilds/kb/editors"), req);
    }

    /** GET /guilds/kb/:slugOrId/suggested-tags - AI-suggested tags for the article (editors only). */
    private Object handleSuggestedTags(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, true);
        if (err != null) return err;
        Guild guild = Bot.jda.getGuildById(guildId);
        String slugOrId = req.params(":slugOrId");
        if (slugOrId == null || slugOrId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing slug or id", null, path("/guilds/kb/:slugOrId/suggested-tags"), req);
        }
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, slugOrId);
        if (doc == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/guilds/kb/:slugOrId/suggested-tags"), req);
        }
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) userId = JwtUtils.extractUserId(req);
        if (userId == null) userId = "unknown";
        Member member = guild != null ? guild.getMemberById(userId) : null;
        if (member == null || !canEditGuildKb(req, member, guild)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You do not have permission to edit this article", null, path("/guilds/kb/:slugOrId/suggested-tags"), req);
        }
        GuildManager gm = guild != null ? Bot.guildManagers.get(guild.getId()) : null;
        if (gm != null && !gm.getConfig().getFeature(GuildFeatureType.AI).isEnabled()) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "AI is not enabled for this guild", null, path("/guilds/kb/:slugOrId/suggested-tags"), req);
        }
        try {
            String title = doc.getString("title");
            String content = doc.getString("content");
            String plainText = GuildKbArticleUtils.stripHtmlForEmbedding(content != null ? content : "");
            String textForPrompt = (title != null ? title + "\n\n" : "") + (plainText.length() > 3000 ? plainText.substring(0, 3000) + "…" : plainText);
            var aiConfig = dev.coolbot.bot.db.dbutils.GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            var defaultAIModel = aiConfig.availableModels != null ? aiConfig.availableModels.get(aiConfig.defaultModel) : null;
            String openRouterModelId = defaultAIModel != null ? defaultAIModel.openRouterId : "openai/gpt-3.5-turbo";
            List<com.theokanning.openai.completion.chat.ChatMessage> messages = new ArrayList<>();
            String tagsPrompt = dev.coolbot.bot.db.dbutils.GlobalAiPromptsUtils.get(dev.coolbot.bot.db.GlobalAiPromptDefaults.KEY_KB_SUGGESTED_TAGS);
            messages.add(new com.theokanning.openai.completion.chat.SystemMessage(tagsPrompt != null ? tagsPrompt : "You suggest tags for knowledge base articles. Reply with 3-8 short tags only: lowercase, hyphenated. One tag per line, no numbering or bullets."));
            messages.add(new com.theokanning.openai.completion.chat.UserMessage("Suggest tags for this article:\n\n" + textForPrompt));
            ChatCompletionExecutor executor = new ChatCompletionExecutor();
            ChatCompletionExecutor.Result result = executor.complete(guildId, userId, "kb_tags", openRouterModelId, messages, 0.3, 200);
            if (!result.tracked) {
                res.status(402);
                return ApiResponse.error("INSUFFICIENT_CREDITS", "Insufficient AI credits", null, path("/guilds/kb/:slugOrId/suggested-tags"), req);
            }
            List<String> suggested = new ArrayList<>();
            if (result.content != null && !result.content.isBlank()) {
                for (String line : result.content.split("\n")) {
                    String tag = line.replaceAll("^[-\\d.)\\s]+", "").trim().toLowerCase().replaceAll("\\s+", "-");
                    if (tag.length() > 1 && tag.length() <= 40 && !suggested.contains(tag)) {
                        suggested.add(tag);
                    }
                }
            }
            Map<String, Object> data = new HashMap<>();
            data.put("suggestedTags", suggested);
            return ApiResponse.success(data, path("/guilds/kb/:slugOrId/suggested-tags"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Suggested tags failed: " + e.getMessage(), null, path("/guilds/kb/:slugOrId/suggested-tags"), req);
        }
    }

    private Object handleTransfer(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, true);
        if (err != null) return err;
        String slugOrId = req.params(":slugOrId");
        if (slugOrId == null || slugOrId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing slug or id", null, path("/guilds/kb/:slugOrId/transfer"), req);
        }
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, slugOrId);
        if (doc == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/guilds/kb/:slugOrId/transfer"), req);
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) userId = JwtUtils.extractUserId(req);
        Member member = guild != null ? guild.getMemberById(userId) : null;
        if (member == null) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Not a member of this guild", null, path("/guilds/kb/:slugOrId/transfer"), req);
        }
        String currentOwnerId = GuildKbArticleUtils.getOwnerId(doc);
        boolean isCurrentOwner = currentOwnerId != null && currentOwnerId.equals(userId);
        boolean hasEditRole = canEditGuildKb(req, member, guild);
        if (!isCurrentOwner && !hasEditRole) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Only the current owner or users with edit permission can transfer ownership", null, path("/guilds/kb/:slugOrId/transfer"), req);
        }
        JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
        String newOwnerId = body != null && body.has("newOwnerId") ? getStringOrNull(body, "newOwnerId") : null;
        if (newOwnerId == null || newOwnerId.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing newOwnerId in body", "newOwnerId", path("/guilds/kb/:slugOrId/transfer"), req);
        }
        newOwnerId = newOwnerId.trim();
        if (newOwnerId.equals(currentOwnerId)) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "New owner must be different from current owner", "newOwnerId", path("/guilds/kb/:slugOrId/transfer"), req);
        }
        Member newOwnerMember = guild.getMemberById(newOwnerId);
        if (newOwnerMember == null) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "New owner must be a member of this guild", "newOwnerId", path("/guilds/kb/:slugOrId/transfer"), req);
        }
        ObjectId articleId = doc.getObjectId("_id");
        boolean updated = GuildKbArticleUtils.updateOwner(guildId, articleId, newOwnerId);
        if (!updated) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update ownership", null, path("/guilds/kb/:slugOrId/transfer"), req);
        }
        Map<String, Object> data = new HashMap<>();
        data.put("id", articleId.toHexString());
        data.put("slug", doc.getString("slug"));
        data.put("ownerId", newOwnerId);
        RealtimeEvents.publishKbUpdated(guildId, articleId.toHexString(), "transferred", userId);
        return ApiResponse.success(data, path("/guilds/kb/:slugOrId/transfer"), req);
    }

    private Object handleRecordView(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, false);
        if (err != null) return err;
        String slugOrId = req.params(":slugOrId");
        if (slugOrId == null || slugOrId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing slug or id", null, path("/guilds/kb/:slugOrId/view"), req);
        }
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, slugOrId);
        if (doc == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/guilds/kb/:slugOrId/view"), req);
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        Member member = guild != null ? guild.getMemberById(JwtUtils.extractDiscordUserId(req) != null ? JwtUtils.extractDiscordUserId(req) : JwtUtils.extractUserId(req)) : null;
        if (member != null && !canViewArticle(req, member, guild, doc)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Cannot view this article", null, path("/guilds/kb/:slugOrId/view"), req);
        }
        ObjectId id = doc.getObjectId("_id");
        if (id != null) GuildKbArticleUtils.incrementViewCount(guildId, id);
        return ApiResponse.success(Map.of("recorded", true), path("/guilds/kb/:slugOrId/view"), req);
    }

    private Object handleRate(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, false);
        if (err != null) return err;
        String slugOrId = req.params(":slugOrId");
        if (slugOrId == null || slugOrId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing slug or id", null, path("/guilds/kb/:slugOrId/rate"), req);
        }
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, slugOrId);
        if (doc == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/guilds/kb/:slugOrId/rate"), req);
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        Member member = guild != null ? guild.getMemberById(JwtUtils.extractDiscordUserId(req) != null ? JwtUtils.extractDiscordUserId(req) : JwtUtils.extractUserId(req)) : null;
        if (member != null && !canViewArticle(req, member, guild, doc)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Cannot rate this article", null, path("/guilds/kb/:slugOrId/rate"), req);
        }
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) userId = JwtUtils.extractUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "User not identified", null, path("/guilds/kb/:slugOrId/rate"), req);
        }
        JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
        if (body == null || !body.has("rating")) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing rating (1-5)", null, path("/guilds/kb/:slugOrId/rate"), req);
        }
        int rating;
        try { rating = body.get("rating").getAsInt(); } catch (Exception e) { rating = 0; }
        if (rating < 1 || rating > 5) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "rating must be 1-5", null, path("/guilds/kb/:slugOrId/rate"), req);
        }
        String articleIdHex = doc.getObjectId("_id").toHexString();
        GuildKbRatingUtils.upsertRating(guildId, articleIdHex, userId, rating);
        double[] avg = GuildKbRatingUtils.getAverageRating(guildId, articleIdHex);
        Map<String, Object> data = new HashMap<>();
        data.put("userRating", rating);
        data.put("averageRating", Math.round(avg[0] * 10) / 10.0);
        data.put("ratingCount", (int) avg[1]);
        RealtimeEvents.publishKbUpdated(guildId, articleIdHex, "rated", userId);
        return ApiResponse.success(data, path("/guilds/kb/:slugOrId/rate"), req);
    }

    private Object handleCreate(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, true);
        if (err != null) return err;
        String updatedBy = JwtUtils.extractDiscordUserId(req);
        if (updatedBy == null) updatedBy = JwtUtils.extractUserId(req);
        JsonObject body = gson.fromJson(req.body(), JsonObject.class);
        if (body == null || !body.has("title")) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing required field: title", null, path("/guilds/kb"), req);
        }
        String title = getStringOrNull(body, "title");
        if (title == null || title.trim().isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "title cannot be empty", "title", path("/guilds/kb"), req);
        }
        int kbLimit = DefaultFeatureLimits.KB_ARTICLES;
        if (kbLimit != Integer.MAX_VALUE && GuildKbArticleUtils.list(guildId).size() >= kbLimit) {
            res.status(403);
            return ApiResponse.error("PLAN_UPGRADE_REQUIRED", "Your current plan has reached the knowledge base article limit.", "planTier", path("/guilds/kb"), req);
        }
        title = title.trim();
        String content = getStringOrNull(body, "content");
        if (content == null) content = "";
        String category = getStringOrNull(body, "category");
        int order = getIntOrDefault(body, "order", 0);
        List<String> viewRoles = getViewRolesFromBody(body);
        List<String> tags = getTagsFromBody(body);
        if (tags == null) tags = List.of();
        List<String> relatedArticleIds = getRelatedArticleIdsFromBody(body);
        if (relatedArticleIds == null) relatedArticleIds = List.of();
        boolean published = getBooleanOrNull(body, "published") != Boolean.FALSE;
        boolean publicArticle = Boolean.TRUE.equals(getBooleanOrNull(body, "publicArticle"));
        String customSlug = getStringOrNull(body, "slug");
        String baseSlug = (customSlug != null && !customSlug.trim().isEmpty())
                ? GuildKbArticleUtils.slugify(customSlug.trim()) : GuildKbArticleUtils.slugify(title);
        String slug = GuildKbArticleUtils.ensureUniqueSlug(guildId, baseSlug, null);
        Document created = GuildKbArticleUtils.insert(guildId, slug, title, content, category, order, viewRoles, published, publicArticle, updatedBy, tags, relatedArticleIds);
        if (created == null) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create article", null, path("/guilds/kb"), req);
        }
        String articleIdHex = created.getObjectId("_id").toHexString();
        GuildKbRevisionUtils.saveRevision(guildId, articleIdHex, title, content, category, order, viewRoles, updatedBy, tags);
        generateAndSaveSummary(guildId, updatedBy, created);
        Map<String, Object> data = new HashMap<>();
        data.put("id", articleIdHex);
        data.put("slug", slug);
        data.put("title", title);
        data.put("category", category);
        data.put("order", order);
        data.put("published", published);
        data.put("publicArticle", publicArticle);
        if (!viewRoles.isEmpty()) data.put("viewRoles", viewRoles);
        if (!tags.isEmpty()) data.put("tags", tags);
        data.put("createdAt", created.getLong("createdAt"));
        RealtimeEvents.publishKbUpdated(guildId, articleIdHex, "created", updatedBy);
        return ApiResponse.success(data, path("/guilds/kb"), req);
    }

    private Object handleUpdate(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, true);
        if (err != null) return err;
        String idOrSlug = req.params(":idOrSlug");
        if (idOrSlug == null || idOrSlug.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing id or slug", null, path("/guilds/kb/:idOrSlug"), req);
        }
        Document existing = GuildKbArticleUtils.findByIdOrSlug(guildId, idOrSlug);
        if (existing == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/guilds/kb/:idOrSlug"), req);
        }
        ObjectId existingId = existing.getObjectId("_id");
        String articleIdHex = existingId.toHexString();
        String updatedBy = JwtUtils.extractDiscordUserId(req);
        if (updatedBy == null) updatedBy = JwtUtils.extractUserId(req);
        JsonObject body = gson.fromJson(req.body(), JsonObject.class);
        if (body == null) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing body", null, path("/guilds/kb/:idOrSlug"), req);
        }
        String title = body.has("title") ? getStringOrNull(body, "title") : existing.getString("title");
        if (title == null || title.trim().isEmpty()) title = existing.getString("title");
        else title = title.trim();
        String content = body.has("content") ? getStringOrNull(body, "content") : existing.getString("content");
        if (content == null) content = "";
        String category = body.has("category") ? getStringOrNull(body, "category") : existing.getString("category");
        int order = body.has("order") ? getIntOrDefault(body, "order", 0) : existing.getInteger("order", 0);
        List<String> viewRoles = body.has("viewRoles") ? getViewRolesFromBody(body) : GuildKbArticleUtils.getViewRoles(existing);
        List<String> tagsIfPresent = body.has("tags") ? getTagsFromBody(body) : null;
        if (tagsIfPresent == null && body.has("tags")) tagsIfPresent = List.of();
        List<String> relatedArticleIdsIfPresent = body.has("relatedArticleIds") ? getRelatedArticleIdsFromBody(body) : null;
        if (relatedArticleIdsIfPresent == null && body.has("relatedArticleIds")) relatedArticleIdsIfPresent = List.of();
        Boolean publishedIfPresent = getBooleanOrNull(body, "published");
        Boolean publicArticleIfPresent = getBooleanOrNull(body, "publicArticle");
        String customSlug = body.has("slug") ? getStringOrNull(body, "slug") : null;
        String baseSlug = (customSlug != null && !customSlug.trim().isEmpty())
                ? GuildKbArticleUtils.slugify(customSlug.trim()) : GuildKbArticleUtils.slugify(title);
        String slug = GuildKbArticleUtils.ensureUniqueSlug(guildId, baseSlug, existingId);
        Document updated = GuildKbArticleUtils.update(existingId, guildId, slug, title, content, category, order, viewRoles, publishedIfPresent, publicArticleIfPresent, updatedBy, tagsIfPresent, relatedArticleIdsIfPresent);
        if (updated == null) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update article", null, path("/guilds/kb/:idOrSlug"), req);
        }
        List<String> tagsForRev = tagsIfPresent != null ? tagsIfPresent : GuildKbArticleUtils.getTags(updated);
        GuildKbRevisionUtils.saveRevision(guildId, articleIdHex, title, content, category, order, viewRoles, updatedBy, tagsForRev);
        generateAndSaveSummary(guildId, updatedBy, updated);
        Map<String, Object> data = new HashMap<>();
        data.put("id", articleIdHex);
        data.put("slug", slug);
        data.put("title", title);
        data.put("category", category);
        data.put("order", order);
        if (publishedIfPresent != null) data.put("published", publishedIfPresent);
        if (publicArticleIfPresent != null) data.put("publicArticle", publicArticleIfPresent);
        if (!viewRoles.isEmpty()) data.put("viewRoles", viewRoles);
        List<String> tagsOut = GuildKbArticleUtils.getTags(updated);
        if (!tagsOut.isEmpty()) data.put("tags", tagsOut);
        data.put("updatedAt", updated.getLong("updatedAt"));
        RealtimeEvents.publishKbUpdated(guildId, articleIdHex, "updated", updatedBy);
        return ApiResponse.success(data, path("/guilds/kb/:idOrSlug"), req);
    }

    private Object handleDelete(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, true);
        if (err != null) return err;
        String idOrSlug = req.params(":idOrSlug");
        if (idOrSlug == null || idOrSlug.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing id or slug", null, path("/guilds/kb/:idOrSlug"), req);
        }
        boolean purge = "1".equals(req.queryParams("purge")) || "true".equalsIgnoreCase(req.queryParams("purge"));
        Document existing = GuildKbArticleUtils.findByIdOrSlug(guildId, idOrSlug, purge);
        if (existing == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/guilds/kb/:idOrSlug"), req);
        }
        ObjectId id = existing.getObjectId("_id");
        boolean done;
        if (purge) {
            if (existing.get("deletedAt") == null) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Only trashed articles can be purged", null, path("/guilds/kb/:idOrSlug"), req);
            }
            done = GuildKbArticleUtils.delete(guildId, id);
        } else {
            done = GuildKbArticleUtils.softDelete(guildId, id);
        }
        Map<String, Object> data = new HashMap<>();
        data.put("deleted", done);
        data.put("id", id.toHexString());
        String updatedBy = JwtUtils.extractDiscordUserId(req);
        if (updatedBy == null) updatedBy = JwtUtils.extractUserId(req);
        RealtimeEvents.publishKbUpdated(guildId, id.toHexString(), purge ? "purged" : "deleted", updatedBy);
        return ApiResponse.success(data, path("/guilds/kb/:idOrSlug"), req);
    }

    private Object handleRestore(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, true);
        if (err != null) return err;
        String slugOrId = req.params(":slugOrId");
        if (slugOrId == null || slugOrId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing slug or id", null, path("/guilds/kb/:slugOrId/restore"), req);
        }
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, slugOrId, true);
        if (doc == null || doc.get("deletedAt") == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found in trash", null, path("/guilds/kb/:slugOrId/restore"), req);
        }
        boolean restored = GuildKbArticleUtils.restore(guildId, doc.getObjectId("_id"));
        Map<String, Object> data = new HashMap<>();
        data.put("restored", restored);
        data.put("id", doc.getObjectId("_id").toHexString());
        data.put("slug", doc.getString("slug"));
        String updatedBy = JwtUtils.extractDiscordUserId(req);
        if (updatedBy == null) updatedBy = JwtUtils.extractUserId(req);
        RealtimeEvents.publishKbUpdated(guildId, doc.getObjectId("_id").toHexString(), "restored", updatedBy);
        return ApiResponse.success(data, path("/guilds/kb/:slugOrId/restore"), req);
    }

    private Object handleListRevisions(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, true);
        if (err != null) return err;
        String slugOrId = req.params(":slugOrId");
        if (slugOrId == null || slugOrId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing slug or id", null, path("/guilds/kb/:slugOrId/revisions"), req);
        }
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, slugOrId);
        if (doc == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/guilds/kb/:slugOrId/revisions"), req);
        }
        String articleIdHex = doc.getObjectId("_id").toHexString();
        int limit = 50;
        try {
            String l = req.queryParams("limit");
            if (l != null && !l.isEmpty()) limit = Math.min(100, Math.max(1, Integer.parseInt(l)));
        } catch (Exception ignored) {}
        Guild guild = Bot.jda.getGuildById(guildId);
        List<Document> revs = GuildKbRevisionUtils.list(guildId, articleIdHex, limit);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Document r : revs) {
            Map<String, Object> item = new HashMap<>();
            item.put("id", r.getObjectId("_id").toHexString());
            item.put("title", r.getString("title"));
            item.put("updatedBy", r.getString("updatedBy"));
            item.put("updatedAt", r.getLong("updatedAt"));
            String updatedBy = r.getString("updatedBy");
            if (updatedBy == null && r.get("updatedBy") != null) {
                Object ub = r.get("updatedBy");
                if (ub instanceof Number) updatedBy = String.valueOf(((Number) ub).longValue());
            }
            if (updatedBy != null && !updatedBy.isBlank()) {
                Member author = guild != null ? guild.getMemberById(updatedBy) : null;
                if (author != null) {
                    item.put("updatedByDisplayName", author.getEffectiveName());
                    item.put("updatedByAvatarUrl", author.getEffectiveAvatarUrl());
                } else {
                    User user = Bot.jda.getUserById(updatedBy);
                    if (user == null) {
                        try {
                            user = Bot.jda.retrieveUserById(updatedBy).complete();
                        } catch (Exception ignored) {}
                    }
                    if (user != null) {
                        item.put("updatedByDisplayName", user.getName());
                        item.put("updatedByAvatarUrl", user.getEffectiveAvatarUrl());
                    } else {
                        item.put("updatedByDisplayName", "User " + (updatedBy.length() > 8 ? updatedBy.substring(0, 8) + "…" : updatedBy));
                    }
                }
            }
            out.add(item);
        }
        return ApiResponse.success(out, path("/guilds/kb/:slugOrId/revisions"), req);
    }

    /** GET /guilds/kb/:slugOrId/revisions/:revisionId - full revision with content and author info. */
    private Object handleGetRevision(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, true);
        if (err != null) return err;
        String slugOrId = req.params(":slugOrId");
        String revisionId = req.params(":revisionId");
        if (slugOrId == null || slugOrId.isEmpty() || revisionId == null || revisionId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing slug or revision id", null, path("/guilds/kb/:slugOrId/revisions/:revisionId"), req);
        }
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, slugOrId);
        if (doc == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/guilds/kb/:slugOrId/revisions/:revisionId"), req);
        }
        String articleIdHex = doc.getObjectId("_id").toHexString();
        Document rev = GuildKbRevisionUtils.findById(guildId, articleIdHex, revisionId);
        if (rev == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Revision not found", null, path("/guilds/kb/:slugOrId/revisions/:revisionId"), req);
        }
        Map<String, Object> out = new HashMap<>();
        out.put("id", rev.getObjectId("_id").toHexString());
        out.put("title", rev.getString("title"));
        out.put("content", rev.getString("content"));
        out.put("category", rev.getString("category"));
        out.put("order", rev.getInteger("order", 0));
        out.put("updatedBy", rev.getString("updatedBy"));
        out.put("updatedAt", rev.getLong("updatedAt"));
        List<String> viewRoles = GuildKbArticleUtils.getViewRoles(rev);
        if (!viewRoles.isEmpty()) out.put("viewRoles", viewRoles);
        List<String> tags = GuildKbArticleUtils.getTags(rev);
        if (!tags.isEmpty()) out.put("tags", tags);
        Guild guild = Bot.jda.getGuildById(guildId);
        String updatedBy = rev.getString("updatedBy");
        if (updatedBy == null && rev.get("updatedBy") != null) {
            Object ub = rev.get("updatedBy");
            if (ub instanceof Number) updatedBy = String.valueOf(((Number) ub).longValue());
        }
        if (updatedBy != null && !updatedBy.isBlank()) {
            Member author = guild != null ? guild.getMemberById(updatedBy) : null;
            if (author != null) {
                out.put("updatedByDisplayName", author.getEffectiveName());
                out.put("updatedByAvatarUrl", author.getEffectiveAvatarUrl());
            } else {
                User user = Bot.jda.getUserById(updatedBy);
                if (user == null) {
                    try {
                        user = Bot.jda.retrieveUserById(updatedBy).complete();
                    } catch (Exception ignored) {}
                }
                if (user != null) {
                    out.put("updatedByDisplayName", user.getName());
                    out.put("updatedByAvatarUrl", user.getEffectiveAvatarUrl());
                } else {
                    out.put("updatedByDisplayName", "User " + (updatedBy.length() > 8 ? updatedBy.substring(0, 8) + "…" : updatedBy));
                }
            }
        }
        return ApiResponse.success(out, path("/guilds/kb/:slugOrId/revisions/:revisionId"), req);
    }

    private Object handleRestoreRevision(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, true);
        if (err != null) return err;
        String slugOrId = req.params(":slugOrId");
        if (slugOrId == null || slugOrId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing slug or id", null, path("/guilds/kb/:slugOrId/revisions/restore"), req);
        }
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, slugOrId);
        if (doc == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Article not found", null, path("/guilds/kb/:slugOrId/revisions/restore"), req);
        }
        ObjectId articleId = doc.getObjectId("_id");
        String articleIdHex = articleId.toHexString();
        JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
        String revisionId = body != null && body.has("revisionId") ? getStringOrNull(body, "revisionId") : null;
        if (revisionId == null || revisionId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing revisionId", null, path("/guilds/kb/:slugOrId/revisions/restore"), req);
        }
        Document rev = GuildKbRevisionUtils.findById(guildId, articleIdHex, revisionId);
        if (rev == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Revision not found", null, path("/guilds/kb/:slugOrId/revisions/restore"), req);
        }
        String updatedBy = JwtUtils.extractDiscordUserId(req);
        if (updatedBy == null) updatedBy = JwtUtils.extractUserId(req);
        String title = rev.getString("title");
        String content = rev.getString("content");
        String category = rev.getString("category");
        int order = rev.getInteger("order", 0);
        List<String> viewRoles = GuildKbArticleUtils.getViewRoles(rev);
        List<String> tags = GuildKbArticleUtils.getTags(rev);
        String slug = GuildKbArticleUtils.ensureUniqueSlug(guildId, GuildKbArticleUtils.slugify(title), articleId);
        Document updated = GuildKbArticleUtils.update(articleId, guildId, slug, title, content, category, order, viewRoles, null, null, updatedBy, tags != null ? tags : List.of(), null);
        if (updated == null) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to restore revision", null, path("/guilds/kb/:slugOrId/revisions/restore"), req);
        }
        GuildKbRevisionUtils.saveRevision(guildId, articleIdHex, title, content, category, order, viewRoles, updatedBy, tags != null ? tags : List.of());
        Map<String, Object> data = new HashMap<>();
        data.put("id", articleIdHex);
        data.put("slug", slug);
        data.put("title", title);
        data.put("updatedAt", updated.getLong("updatedAt"));
        RealtimeEvents.publishKbUpdated(guildId, articleIdHex, "revision_restored", updatedBy);
        return ApiResponse.success(data, path("/guilds/kb/:slugOrId/revisions/restore"), req);
    }

    private Object handleGenerateDraft(Request req, Response res) {
        res.type("application/json");
        String guildId = getGuildId(req);
        Object err = requireGuildAndMember(req, res, guildId, true);
        if (err != null) return err;
        Guild guild = Bot.jda.getGuildById(guildId);
        GuildManager gm = guild != null ? Bot.guildManagers.get(guild.getId()) : null;
        if (gm != null && !gm.getConfig().getFeature(GuildFeatureType.AI).isEnabled()) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "AI is not enabled for this guild", null, path("/guilds/kb/generate-draft"), req);
        }
        JsonObject body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), JsonObject.class) : null;
        String query = body != null ? getStringOrNull(body, "query") : null;
        if (query == null) query = getStringOrNull(body, "topic");
        if (query == null || query.trim().isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing query or topic", null, path("/guilds/kb/generate-draft"), req);
        }
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) userId = JwtUtils.extractUserId(req);
        if (userId == null) userId = "unknown";
        try {
            dev.coolbot.bot.services.KbDraftGenerator.DraftResult result = dev.coolbot.bot.services.KbDraftGenerator.generate(guildId, query.trim(), userId, "kb_draft");
            if (!result.tracked) {
                res.status(402);
                return ApiResponse.error("INSUFFICIENT_CREDITS", "Insufficient AI credits to generate draft", null, path("/guilds/kb/generate-draft"), req);
            }
            Map<String, Object> data = new HashMap<>();
            data.put("draft", result.body);
            data.put("format", "markdown");
            return ApiResponse.success(data, path("/guilds/kb/generate-draft"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Generate draft failed: " + e.getMessage(), null, path("/guilds/kb/generate-draft"), req);
        }
    }
}
