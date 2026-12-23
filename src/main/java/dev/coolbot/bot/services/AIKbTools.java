package dev.coolbot.bot.services;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.utils.KbViewPermissionUtil;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;

/**
 * KB tools for the AI chat. Respects guild KB view permission and per-article viewRoles.
 * Only returns articles the requesting member is allowed to see.
 */
public final class AIKbTools {

    private static final int DEFAULT_SEARCH_LIMIT = 10;
    private static final int DEFAULT_LIST_LIMIT = 20;
    private static final int MAX_SEARCH_LIMIT = 25;
    private static final int MAX_LIST_LIMIT = 50;

    private AIKbTools() {}

    public static boolean isKbTool(String toolName) {
        return "search_kb".equals(toolName) || "list_kb_articles".equals(toolName);
    }

    /**
     * Run a KB tool. Member must be non-null; results are filtered by KB view permission.
     */
    public static String run(String guildId, Member member, String toolName, String argsJson) {
        if (!isKbTool(toolName)) return "[Unknown KB tool: " + toolName + "]";
        if (member == null) return "[KB tools require the user context.]";
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return "Guild not found.";
        if (!KbViewPermissionUtil.canViewGuildKb(member, guild)) {
            return "You don't have permission to view this server's knowledge base.";
        }
        try {
            switch (toolName) {
                case "search_kb":
                    return runSearchKb(guildId, member, guild, argsJson);
                case "list_kb_articles":
                    return runListKbArticles(guildId, member, guild, argsJson);
                default:
                    return "[Unknown KB tool: " + toolName + "]";
            }
        } catch (Exception e) {
            Log.warn("AIKbTools " + toolName + " failed: " + e.getMessage());
            return "[Error: " + e.getMessage() + "]";
        }
    }

    private static String runSearchKb(String guildId, Member member, Guild guild, String argsJson) {
        String query = "";
        int limit = DEFAULT_SEARCH_LIMIT;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("query")) query = args.get("query").getAsString();
                if (args.has("limit")) limit = Math.min(MAX_SEARCH_LIMIT, Math.max(1, args.get("limit").getAsInt()));
            } catch (Exception ignored) {}
        }
        if (query == null || query.isBlank()) {
            Log.warn("[AIKbTools] search_kb missing required 'query'; args=" + (argsJson != null ? argsJson : "null"));
            return "Please provide a search query.";
        }
        EmbeddingService embSvc = new EmbeddingService();
        EmbeddingService.EmbeddingResult emb = embSvc.embed(guildId, EmbeddingService.getEmbeddingModelForGuild(guildId), query);
        if (emb == null || emb.getFirstEmbedding() == null) return "Search is not available (embedding service unavailable).";
        List<Document> docs = GuildKbArticleUtils.vectorSearchForSearch(guildId, emb.getFirstEmbedding(), limit * 2);
        List<String> lines = new ArrayList<>();
        for (Document d : docs) {
            if (!KbViewPermissionUtil.canViewArticle(member, guild, d)) continue;
            String title = d.getString("title");
            String slug = d.getString("slug");
            String cat = d.getString("category");
            if (title == null) title = "(no title)";
            if (slug == null) slug = "";
            String line = "• " + title + " (slug: " + slug + ")";
            if (cat != null && !cat.isBlank()) line += " - " + cat;
            lines.add(line);
            if (lines.size() >= limit) break;
        }
        if (lines.isEmpty()) return "No matching articles you can view.";
        return "KB search results for \"" + query + "\":\n" + String.join("\n", lines);
    }

    private static String runListKbArticles(String guildId, Member member, Guild guild, String argsJson) {
        int limit = DEFAULT_LIST_LIMIT;
        String category = null;
        if (argsJson != null && !argsJson.isBlank()) {
            try {
                JsonObject args = JsonParser.parseString(argsJson).getAsJsonObject();
                if (args.has("limit")) limit = Math.min(MAX_LIST_LIMIT, Math.max(1, args.get("limit").getAsInt()));
                if (args.has("category")) category = args.get("category").getAsString();
            } catch (Exception ignored) {}
        }
        List<Document> list = GuildKbArticleUtils.list(guildId, true, true);
        List<String> lines = new ArrayList<>();
        for (Document d : list) {
            if (!KbViewPermissionUtil.canViewArticle(member, guild, d)) continue;
            String cat = d.getString("category");
            if (category != null && !category.isBlank() && (cat == null || !cat.equalsIgnoreCase(category))) continue;
            String title = d.getString("title");
            String slug = d.getString("slug");
            if (title == null) title = "(no title)";
            if (slug == null) slug = "";
            String line = "• " + title + " (slug: " + slug + ")";
            if (cat != null && !cat.isBlank()) line += " - " + cat;
            lines.add(line);
            if (lines.size() >= limit) break;
        }
        if (lines.isEmpty()) return "No articles you can view." + (category != null && !category.isBlank() ? " Try a different category." : "");
        return "KB articles:\n" + String.join("\n", lines);
    }
}
