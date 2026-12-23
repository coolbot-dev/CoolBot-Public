package dev.coolbot.bot.api.v1.controllers;

import dev.coolbot.bot.api.AnalyticsAccess;
import com.mongodb.client.FindIterable;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Projections;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.services.analytics.UserAnalyticsService;
import dev.coolbot.bot.utils.GsonUtils;
import me.xdrop.fuzzywuzzy.FuzzySearch;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import org.bson.Document;
import spark.Spark;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static spark.Spark.get;
import static spark.Spark.post;

public class AnalyticsController {

    /** TTL for analytics document cache (ms). Short to keep behavior eventually consistent. */
    private static final long ANALYTICS_CACHE_TTL_MS = 60_000L;
    private static final ConcurrentHashMap<String, CachedDoc> analyticsDocCache = new ConcurrentHashMap<>();

    private static Document getCachedAnalyticsDoc(String collection, String key) {
        String cacheKey = collection + ":" + key;
        CachedDoc cached = analyticsDocCache.get(cacheKey);
        if (cached != null && System.currentTimeMillis() < cached.expiresAtMs) {
            return cached.doc;
        }
        if (cached != null) {
            analyticsDocCache.remove(cacheKey);
        }
        return null;
    }

    private static void putCachedAnalyticsDoc(String collection, String key, Document doc) {
        if (doc == null) return;
        String cacheKey = collection + ":" + key;
        analyticsDocCache.put(cacheKey, new CachedDoc(doc, System.currentTimeMillis() + ANALYTICS_CACHE_TTL_MS));
    }

    private static void invalidateCachedAnalyticsDoc(String collection, String key) {
        analyticsDocCache.remove(collection + ":" + key);
    }

    private static final class CachedDoc {
        final Document doc;
        final long expiresAtMs;
        CachedDoc(Document doc, long expiresAtMs) {
            this.doc = doc;
            this.expiresAtMs = expiresAtMs;
        }
    }

    public AnalyticsController() {
        // GET user analytics by user
        get("/api/v1/analytics/users/:guildId/:userId", (req, res) -> {
            String guildId = req.params(":guildId");
            if (!AnalyticsAccess.allowed(req, guildId, req.params(":userId"))) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }
            String userId = req.params(":userId");

            try {
                // Get cached UserAnalytics from GuildManager
                GuildManager guildManager = Bot.guildManagers.get(guildId);
                if (guildManager == null) {
                    res.status(404);
                    return ApiResponse.error("not_found", "Guild not found", null, req.pathInfo(), req);
                }
                
                UserAnalytics ua = guildManager.getUserAnalytics(userId);
                if (ua == null) {
                res.status(404);
                return ApiResponse.error("not_found", "User analytics not found", null, req.pathInfo(), req);
            }
                
                // Convert UserAnalytics to Document for API response
                String json = GsonUtils.toJson(ua);
                Document doc = Document.parse(json);
                
            res.type("application/json");
            return ApiResponse.success(doc, req.pathInfo(), req);
            } catch (Exception e) {
                dev.coolbot.bot.utils.Log.error("Failed to get user analytics from cache | guildId=" + guildId
                        + " userId=" + userId + " error=" + e.getMessage(), e);
                res.status(500);
                return ApiResponse.error("internal_error", "Failed to retrieve analytics", null, req.pathInfo(), req);
            }
        });

        // List users analytics in a guild (paginated summaries)
        get("/api/v1/analytics/users/:guildId", (req, res) -> {
            String guildId = req.params(":guildId");
            if (!AnalyticsAccess.allowed(req, guildId, null)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }
            int page = ParamValidator.getInt(req, "page", 1, 1, Integer.MAX_VALUE);
            int pageSize = ParamValidator.getInt(req, "pageSize", 50, 1, 200);
            String sort = ParamValidator.getString(req, "sort", "updated");
            String order = ParamValidator.getString(req, "order", "desc");

            try {
                // Get cached UserAnalytics from GuildManager
                GuildManager guildManager = Bot.guildManagers.get(guildId);
                if (guildManager == null) {
                    res.status(404);
                    return ApiResponse.error("not_found", "Guild not found", null, req.pathInfo(), req);
                }
                
                // Get all user analytics for this guild
                List<Document> allResults = new ArrayList<>();
                for (String key : guildManager.getUserAnalyticsKeys()) {
                    String userId = key.split(":")[0];
                    UserAnalytics ua = guildManager.getUserAnalytics(userId);
                    if (ua == null) continue;
                    
                    // Convert to summary Document
                    Document summary = new Document();
                    summary.put("snowflakeID", key);
                    summary.put("userId", ua.getUserId());
                    summary.put("guildId", ua.getGuildId());
                    summary.put("engagementScore", ua.getEngagementScore());
                    summary.put("avgMessagesPerDay", ua.getAvgMessagesPerDay());
                    summary.put("avgVoiceMinutesPerDay", ua.getAvgVoiceMinutesPerDay());
                    summary.put("consistencyPercent", ua.getConsistencyPercent());
                    summary.put("lastUpdated", ua.getLastUpdatedIso());

                    // Apply score filters
            String minScoreStr = req.queryParams("minScore");
            String maxScoreStr = req.queryParams("maxScore");
                    boolean include = true;
                    
            if (minScoreStr != null) {
                try {
                            if (ua.getEngagementScore() < Double.parseDouble(minScoreStr)) {
                                include = false;
                            }
                        } catch (Exception ignored) {}
            }
                    if (maxScoreStr != null && include) {
                try {
                            if (ua.getEngagementScore() > Double.parseDouble(maxScoreStr)) {
                                include = false;
                            }
                        } catch (Exception ignored) {}
            }

                    if (include) {
                        allResults.add(summary);
                    }
            }

            // Sort in memory based on the sort parameter
            if ("score".equalsIgnoreCase(sort)) {
                allResults.sort((a, b) -> {
                    Double scoreA = a.getDouble("engagementScore");
                    Double scoreB = b.getDouble("engagementScore");
                    if (scoreA == null && scoreB == null) return 0;
                    if (scoreA == null) return 1;
                    if (scoreB == null) return -1;
                    return "desc".equalsIgnoreCase(order) ? scoreB.compareTo(scoreA) : scoreA.compareTo(scoreB);
                });
            } else if ("messages".equalsIgnoreCase(sort)) {
                allResults.sort((a, b) -> {
                    Double msgA = a.getDouble("avgMessagesPerDay");
                    Double msgB = b.getDouble("avgMessagesPerDay");
                    if (msgA == null && msgB == null) return 0;
                    if (msgA == null) return 1;
                    if (msgB == null) return -1;
                    return "desc".equalsIgnoreCase(order) ? msgB.compareTo(msgA) : msgA.compareTo(msgB);
                });
            } else if ("voice".equalsIgnoreCase(sort)) {
                allResults.sort((a, b) -> {
                    Double voiceA = a.getDouble("avgVoiceMinutesPerDay");
                    Double voiceB = b.getDouble("avgVoiceMinutesPerDay");
                    if (voiceA == null && voiceB == null) return 0;
                    if (voiceA == null) return 1;
                    if (voiceB == null) return -1;
                    return "desc".equalsIgnoreCase(order) ? voiceB.compareTo(voiceA) : voiceA.compareTo(voiceB);
                });
            } else if ("consistency".equalsIgnoreCase(sort)) {
                allResults.sort((a, b) -> {
                    Double consA = a.getDouble("consistencyPercent");
                    Double consB = b.getDouble("consistencyPercent");
                    if (consA == null && consB == null) return 0;
                    if (consA == null) return 1;
                    if (consB == null) return -1;
                    return "desc".equalsIgnoreCase(order) ? consB.compareTo(consA) : consA.compareTo(consB);
                });
            } else {
                // Default to lastUpdated
                allResults.sort((a, b) -> {
                    String timeA = a.getString("lastUpdated");
                    String timeB = b.getString("lastUpdated");
                    if (timeA == null && timeB == null) return 0;
                    if (timeA == null) return 1;
                    if (timeB == null) return -1;
                    return "desc".equalsIgnoreCase(order) ? timeB.compareTo(timeA) : timeA.compareTo(timeB);
                });
            }

            // Apply pagination after sorting
            int start = (page - 1) * pageSize;
            int end = Math.min(start + pageSize, allResults.size());
            List<Document> list = allResults.subList(start, end);
            Map<String, Object> envelope = Map.of(
                    "items", list,
                    "page", page,
                    "pageSize", pageSize,
                    "total", allResults.size(),
                    "hasMore", end < allResults.size()
            );
            res.type("application/json");
            return ApiResponse.success(envelope, req.pathInfo(), req);
            } catch (Exception e) {
                dev.coolbot.bot.utils.Log.error("Failed to list user analytics from cache | guildId=" + guildId
                        + " page=" + page + " pageSize=" + pageSize + " error=" + e.getMessage(), e);
                res.status(500);
                return ApiResponse.error("internal_error", "Failed to retrieve analytics", null, req.pathInfo(), req);
            }
        });

        // Search users with analytics data
        get("/api/v1/analytics/search/:guildId", (req, res) -> {
            String guildId = req.params(":guildId");
            if (!AnalyticsAccess.allowed(req, guildId, null)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }
            String query = req.queryParamOrDefault("q", null);
            dev.coolbot.bot.utils.Log.info("API: GET /api/v1/analytics/search/" + guildId + " - query='" + query + "'");
            
            try {
                String limitStr = req.queryParamOrDefault("limit", "10");
                String minScoreStr = req.queryParamOrDefault("minScore", "60");

                if (query == null || query.trim().isEmpty()) {
                    return ApiResponse.error("VALIDATION_ERROR", "Query parameter 'q' is required", "q", req.pathInfo(), req);
                }

                // Parse parameters
                int limit;
                int minScore;
                try {
                    limit = Math.max(1, Math.min(Integer.parseInt(limitStr), 50));
                    minScore = Math.max(0, Math.min(Integer.parseInt(minScoreStr), 100));
                } catch (NumberFormatException e) {
                    return ApiResponse.error("VALIDATION_ERROR", "Invalid numeric parameter", null, req.pathInfo(), req);
                }
                
                dev.coolbot.bot.utils.Log.info("API: Search params - limit=" + limit + ", minScore=" + minScore);

                // Get guild and members
                Guild guild = Bot.jda.getGuildById(guildId);
                if (guild == null) {
                    dev.coolbot.bot.utils.Log.warn("API: Guild not found: " + guildId);
                    return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", req.pathInfo(), req);
                }

                // Perform fuzzy search on members
                dev.coolbot.bot.utils.Log.info("API: Performing fuzzy member search");
                List<Member> matchingMembers = performFuzzyMemberSearch(guild, query, limit * 2, minScore);
                dev.coolbot.bot.utils.Log.info("API: Found " + matchingMembers.size() + " matching members");

                // Get analytics data for matching members from cache
                GuildManager guildManager = Bot.guildManagers.get(guildId);
                List<Map<String, Object>> results = new ArrayList<>();
                for (Member member : matchingMembers) {
                    try {
                        Map<String, Object> result = new HashMap<>();
                        result.put("member", new APIMember(member));

                        // Get analytics from cache
                        if (guildManager != null) {
                            UserAnalytics ua = guildManager.getUserAnalytics(member.getId());
                            if (ua != null) {
                            result.put("analytics", Map.of(
                                        "engagementScore", ua.getEngagementScore(),
                                        "avgMessagesPerDay", ua.getAvgMessagesPerDay(),
                                        "avgVoiceMinutesPerDay", ua.getAvgVoiceMinutesPerDay(),
                                        "consistencyPercent", ua.getConsistencyPercent(),
                                        "lastUpdated", ua.getLastUpdatedIso()
                            ));
                        } else {
                                result.put("analytics", Map.of(
                                        "engagementScore", 0.0,
                                        "avgMessagesPerDay", 0.0,
                                        "avgVoiceMinutesPerDay", 0.0,
                                        "consistencyPercent", 0.0,
                                        "lastUpdated", null
                                ));
                            }
                        } else {
                            result.put("analytics", Map.of(
                                    "engagementScore", 0.0,
                                    "avgMessagesPerDay", 0.0,
                                    "avgVoiceMinutesPerDay", 0.0,
                                    "consistencyPercent", 0.0,
                                    "lastUpdated", null
                            ));
                        }

                        results.add(result);

                        if (results.size() >= limit) break;
                    } catch (Exception e) {
                        dev.coolbot.bot.utils.Log.warn("API: Failed to fetch analytics for member | guildId=" + guildId
                                + " userId=" + member.getId() + " error=" + e.getMessage());
                        // Continue with next member
                    }
                }

                dev.coolbot.bot.utils.Log.info("API: Returning " + results.size() + " search results");

                Map<String, Object> response = Map.of(
                        "results", results,
                        "total", results.size(),
                        "query", query,
                        "guildId", guildId,
                        "minScore", minScore
                );

                res.type("application/json");
                return ApiResponse.success(response, req.pathInfo(), req);
            } catch (Exception e) {
                dev.coolbot.bot.utils.Log.error("API Error: GET /api/v1/analytics/search/" + guildId + " -> 500", e);
                res.status(500);
                return ApiResponse.error("INTERNAL_ERROR", "Failed to search users: " + e.getMessage(), null, req.pathInfo(), req);
            }
        });

        // Guild analytics document
        get("/api/v1/analytics/guilds/:guildId", (req, res) -> {
            String guildId = req.params(":guildId");
            if (!AnalyticsAccess.allowed(req, guildId, null)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }
            
            try {
                // Get cached GuildAnalytics from GuildManager
                GuildManager guildManager = Bot.guildManagers.get(guildId);
                if (guildManager == null) {
                    res.status(404);
                    return ApiResponse.error("not_found", "Guild not found", null, req.pathInfo(), req);
                }
                
                dev.coolbot.bot.db.objects.GuildAnalytics ga = guildManager.getGuildAnalytics();
                if (ga == null) {
                res.status(404);
                return ApiResponse.error("not_found", "Guild analytics not found", null, req.pathInfo(), req);
            }
                
                // Convert GuildAnalytics to Document for API response
                String json = GsonUtils.toJson(ga);
                Document doc = Document.parse(json);
                
            res.type("application/json");
            return ApiResponse.success(doc, req.pathInfo(), req);
            } catch (Exception e) {
                dev.coolbot.bot.utils.Log.error("Failed to get guild analytics from cache | guildId=" + guildId
                        + " error=" + e.getMessage(), e);
                res.status(500);
                return ApiResponse.error("internal_error", "Failed to retrieve analytics", null, req.pathInfo(), req);
            }
        });

        // Guild users with APIMember enrichment
        get("/api/v1/analytics/guilds/:guildId/users", (req, res) -> {
            String guildId = req.params(":guildId");
            if (!AnalyticsAccess.allowed(req, guildId, null)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }
            dev.coolbot.bot.utils.Log.info("API: GET /api/v1/analytics/guilds/" + guildId + "/users - Starting request");
            
            try {
                int page = ParamValidator.getInt(req, "page", 1, 1, Integer.MAX_VALUE);
                int pageSize = ParamValidator.getInt(req, "pageSize", 50, 1, 200);
                String sort = ParamValidator.getString(req, "sort", "updated");
                String order = ParamValidator.getString(req, "order", "desc");
                
                dev.coolbot.bot.utils.Log.info("API: Request params - page=" + page + ", pageSize=" + pageSize + ", sort=" + sort + ", order=" + order);

                // Get cached UserAnalytics from GuildManager
                GuildManager guildManager = Bot.guildManagers.get(guildId);
                if (guildManager == null) {
                    res.status(404);
                    return ApiResponse.error("not_found", "Guild not found", null, req.pathInfo(), req);
                }
                
                // Get all user analytics for this guild
                List<Document> allResults = new ArrayList<>();
                for (String key : guildManager.getUserAnalyticsKeys()) {
                    String userId = key.split(":")[0];
                    UserAnalytics ua = guildManager.getUserAnalytics(userId);
                    if (ua == null) continue;
                    
                    // Apply score filters
                String minScoreStr = req.queryParams("minScore");
                String maxScoreStr = req.queryParams("maxScore");
                    boolean include = true;
                    
                if (minScoreStr != null) {
                    try {
                            if (ua.getEngagementScore() < Double.parseDouble(minScoreStr)) {
                                include = false;
                            }
                        } catch (Exception ignored) {}
                }
                    if (maxScoreStr != null && include) {
                    try {
                            if (ua.getEngagementScore() > Double.parseDouble(maxScoreStr)) {
                                include = false;
                            }
                        } catch (Exception ignored) {}
                }

                    if (include) {
                        // Convert to summary Document
                        Document summary = new Document();
                        summary.put("snowflakeID", key);
                        summary.put("userId", ua.getUserId());
                        summary.put("guildId", ua.getGuildId());
                        summary.put("engagementScore", ua.getEngagementScore());
                        summary.put("avgMessagesPerDay", ua.getAvgMessagesPerDay());
                        summary.put("avgVoiceMinutesPerDay", ua.getAvgVoiceMinutesPerDay());
                        summary.put("consistencyPercent", ua.getConsistencyPercent());
                        summary.put("lastUpdated", ua.getLastUpdated());
                        allResults.add(summary);
                    }
                }
                dev.coolbot.bot.utils.Log.info("API: Found " + allResults.size() + " user analytics records");

                // Sort in memory based on the sort parameter
                if ("score".equalsIgnoreCase(sort)) {
                allResults.sort((a, b) -> {
                    Double scoreA = a.getDouble("engagementScore");
                    Double scoreB = b.getDouble("engagementScore");
                    if (scoreA == null && scoreB == null) return 0;
                    if (scoreA == null) return 1;
                    if (scoreB == null) return -1;
                    return "desc".equalsIgnoreCase(order) ? scoreB.compareTo(scoreA) : scoreA.compareTo(scoreB);
                });
            } else if ("messages".equalsIgnoreCase(sort)) {
                allResults.sort((a, b) -> {
                    Double msgA = a.getDouble("avgMessagesPerDay");
                    Double msgB = b.getDouble("avgMessagesPerDay");
                    if (msgA == null && msgB == null) return 0;
                    if (msgA == null) return 1;
                    if (msgB == null) return -1;
                    return "desc".equalsIgnoreCase(order) ? msgB.compareTo(msgA) : msgA.compareTo(msgB);
                });
            } else if ("voice".equalsIgnoreCase(sort)) {
                allResults.sort((a, b) -> {
                    Double voiceA = a.getDouble("avgVoiceMinutesPerDay");
                    Double voiceB = b.getDouble("avgVoiceMinutesPerDay");
                    if (voiceA == null && voiceB == null) return 0;
                    if (voiceA == null) return 1;
                    if (voiceB == null) return -1;
                    return "desc".equalsIgnoreCase(order) ? voiceB.compareTo(voiceA) : voiceA.compareTo(voiceB);
                });
            } else if ("consistency".equalsIgnoreCase(sort)) {
                allResults.sort((a, b) -> {
                    Double consA = a.getDouble("consistencyPercent");
                    Double consB = b.getDouble("consistencyPercent");
                    if (consA == null && consB == null) return 0;
                    if (consA == null) return 1;
                    if (consB == null) return -1;
                    return "desc".equalsIgnoreCase(order) ? consB.compareTo(consA) : consA.compareTo(consB);
                });
            } else {
                // Default to lastUpdated
                allResults.sort((a, b) -> {
                    String timeA = a.getString("lastUpdated");
                    String timeB = b.getString("lastUpdated");
                    if (timeA == null && timeB == null) return 0;
                    if (timeA == null) return 1;
                    if (timeB == null) return -1;
                    return "desc".equalsIgnoreCase(order) ? timeB.compareTo(timeA) : timeA.compareTo(timeB);
                });
            }

                // Apply pagination after sorting
                dev.coolbot.bot.utils.Log.info("API: Applying pagination - start=" + ((page - 1) * pageSize) + ", end=" + Math.min((page - 1) * pageSize + pageSize, allResults.size()));
                int start = (page - 1) * pageSize;
                int end = Math.min(start + pageSize, allResults.size());
                List<Document> pageResults = allResults.subList(start, end);

                // Retrieve guild for member enrichment
                Guild guild = Bot.jda.getGuildById(guildId);
                if (guild == null) {
                    dev.coolbot.bot.utils.Log.warn("API: Guild not found in JDA cache: " + guildId);
                } else {
                    dev.coolbot.bot.utils.Log.info("API: Guild found, enriching " + pageResults.size() + " results with member data");
                }

                List<Map<String, Object>> items = new ArrayList<>();
                int memberEnrichmentSuccesses = 0;
                int memberEnrichmentFailures = 0;
                
                for (Document d : pageResults) {
                    Map<String, Object> row = new java.util.HashMap<>(d);
                    String userId = d.getString("userId");
                    
                    if (guild != null && userId != null) {
                        try {
                            // Use cached member lookup
                            var member = guild.getMemberById(userId);
                            if (member != null) {
                                APIMember apiMember = new APIMember(member);
                                row.put("member", apiMember);
                                memberEnrichmentSuccesses++;
                            } else {
                                dev.coolbot.bot.utils.Log.debug("API: Member not found in cache, likely left server | guildId=" + guildId
                                        + " userId=" + userId);
                                memberEnrichmentFailures++;
                            }
                        } catch (Exception e) {
                            // Other errors
                            dev.coolbot.bot.utils.Log.warn("API: Failed to get member | guildId=" + guildId
                                    + " userId=" + userId + " error=" + e.getMessage());
                            memberEnrichmentFailures++;
                        }
                    }
                    items.add(row);
                }
                
                dev.coolbot.bot.utils.Log.info("API: Member enrichment complete - successes=" + memberEnrichmentSuccesses + ", failures=" + memberEnrichmentFailures);
                
                Map<String, Object> envelope = Map.of(
                        "items", items,
                        "page", page,
                        "pageSize", pageSize,
                        "total", allResults.size(),
                        "hasMore", end < allResults.size()
                );
                res.type("application/json");
                return ApiResponse.success(envelope, req.pathInfo(), req);
            } catch (Exception e) {
                dev.coolbot.bot.utils.Log.error("API Error: GET /api/v1/analytics/guilds/" + guildId + "/users -> 500", e);
                res.status(500);
                return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve guild users analytics: " + e.getMessage(), null, req.pathInfo(), req);
            }
        });

        // Top users by score
        get("/api/v1/analytics/guilds/:guildId/top", (req, res) -> {
            String guildId = req.params(":guildId");
            if (!AnalyticsAccess.allowed(req, guildId, null)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }
            dev.coolbot.bot.utils.Log.info("API: GET /api/v1/analytics/guilds/" + guildId + "/top - Starting request");
            
            try {
                int limit = ParamValidator.getInt(req, "limit", 10, 1, 100);
                dev.coolbot.bot.utils.Log.info("API: Request params - limit=" + limit);

                // Get cached UserAnalytics from GuildManager
                GuildManager guildManager = Bot.guildManagers.get(guildId);
                if (guildManager == null) {
                    res.status(404);
                    return ApiResponse.error("not_found", "Guild not found", null, req.pathInfo(), req);
                }
                
                // Get all user analytics for this guild
                List<Document> allResults = new ArrayList<>();
                for (String key : guildManager.getUserAnalyticsKeys()) {
                    String userId = key.split(":")[0];
                    UserAnalytics ua = guildManager.getUserAnalytics(userId);
                    if (ua == null || ua.getEngagementScore() <= 0.0) continue;
                    
                    // Convert to summary Document
                    Document summary = new Document();
                    summary.put("snowflakeID", key);
                    summary.put("userId", ua.getUserId());
                    summary.put("guildId", ua.getGuildId());
                    summary.put("engagementScore", ua.getEngagementScore());
                    summary.put("avgMessagesPerDay", ua.getAvgMessagesPerDay());
                    summary.put("avgVoiceMinutesPerDay", ua.getAvgVoiceMinutesPerDay());
                    summary.put("consistencyPercent", ua.getConsistencyPercent());
                    summary.put("lastUpdated", ua.getLastUpdatedIso());
                    allResults.add(summary);
                }
                dev.coolbot.bot.utils.Log.info("API: Found " + allResults.size() + " users with engagement scores > 0");

                // Sort by engagement score in descending order
                allResults.sort((a, b) -> {
                    Double scoreA = a.getDouble("engagementScore");
                    Double scoreB = b.getDouble("engagementScore");
                    if (scoreA == null && scoreB == null) return 0;
                    if (scoreA == null) return 1;
                    if (scoreB == null) return -1;
                    return scoreB.compareTo(scoreA); // Descending order
                });

                // Take only the requested limit and create numbered map
                List<Document> list = allResults.stream().limit(limit).collect(java.util.stream.Collectors.toList());

                // Create a map with numbered positions
                Map<String, Object> result = new java.util.LinkedHashMap<>();
                result.put("guildId", guildId);
                result.put("limit", limit);
                result.put("totalUsers", allResults.size());

                // Enrich with APIMember data if possible
                Guild guild = Bot.jda.getGuildById(guildId);
                if (guild == null) {
                    dev.coolbot.bot.utils.Log.warn("API: Guild not found in JDA cache: " + guildId);
                } else {
                    dev.coolbot.bot.utils.Log.info("API: Enriching top " + list.size() + " users with member data");
                }

                // Add numbered users
                Map<String, Object> users = new java.util.LinkedHashMap<>();
                int memberEnrichmentSuccesses = 0;
                int memberEnrichmentFailures = 0;
                
                for (int i = 0; i < list.size(); i++) {
                    Document d = list.get(i);
                    Map<String, Object> userData = new java.util.HashMap<>(d);

                    // Add position number
                    userData.put("position", i + 1);
                    userData.put("engagementScore", d.getDouble("engagementScore"));

                    // Enrich with APIMember data if possible
                    String userId = d.getString("userId");
                    if (guild != null && userId != null) {
                        try {
                            var member = guild.getMemberById(userId);
                            if (member != null) {
                                APIMember apiMember = new APIMember(member);
                                userData.put("member", apiMember);
                                memberEnrichmentSuccesses++;
                            } else {
                                dev.coolbot.bot.utils.Log.debug("API: Member not found in cache, likely left server | guildId=" + guildId
                                        + " userId=" + userId);
                                memberEnrichmentFailures++;
                            }
                        } catch (Exception e) {
                            dev.coolbot.bot.utils.Log.warn("API: Failed to get member | guildId=" + guildId
                                    + " userId=" + userId + " error=" + e.getMessage());
                            memberEnrichmentFailures++;
                        }
                    }

                    users.put(String.valueOf(i + 1), userData);
                }
                
                dev.coolbot.bot.utils.Log.info("API: Top users member enrichment complete - successes=" + memberEnrichmentSuccesses + ", failures=" + memberEnrichmentFailures);

                result.put("users", users);

                res.type("application/json");
                return ApiResponse.success(result, req.pathInfo(), req);
            } catch (Exception e) {
                dev.coolbot.bot.utils.Log.error("API Error: GET /api/v1/analytics/guilds/" + guildId + "/top -> 500", e);
                res.status(500);
                return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve top users: " + e.getMessage(), null, req.pathInfo(), req);
            }
        });


        // Recent events for a user
        get("/api/v1/analytics/users/:guildId/:userId/events", (req, res) -> {
            String guildId = req.params(":guildId");
            if (!AnalyticsAccess.allowed(req, guildId, req.params(":userId"))) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }
            String userId = req.params(":userId");
            String key = userId + ":" + guildId;

            Document doc = getCachedAnalyticsDoc("user_analytics", key);
            if (doc == null) {
                doc = DBUtils.getAllDocumentsInColl("user_analytics").find(Filters.eq("snowflakeID", key)).first();
                if (doc != null) putCachedAnalyticsDoc("user_analytics", key, doc);
            }
            if (doc == null) {
                res.status(404);
                return ApiResponse.error("not_found", "User analytics not found", null, req.pathInfo(), req);
            }
            List<?> events = doc.getList("eventsRecent", Object.class);
            res.type("application/json");
            return ApiResponse.success(events != null ? events : java.util.List.of(), req.pathInfo(), req);
        });

        // Config get
        get("/api/v1/analytics/config/:guildId", (req, res) -> {
            String guildId = req.params(":guildId");
            if (!AnalyticsAccess.allowed(req, guildId, null)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }
            Document doc = getCachedAnalyticsDoc("analytics_config", guildId);
            if (doc == null) {
                doc = DBUtils.getAllDocumentsInColl("analytics_config").find(Filters.eq("snowflakeID", guildId)).first();
                if (doc == null) {
                    // create default
                    dev.coolbot.bot.db.objects.AnalyticsConfig cfg = new dev.coolbot.bot.db.objects.AnalyticsConfig(guildId);
                    cfg.updateSelf();
                    doc = DBUtils.getAllDocumentsInColl("analytics_config").find(Filters.eq("snowflakeID", guildId)).first();
                }
                if (doc != null) putCachedAnalyticsDoc("analytics_config", guildId, doc);
            }
            res.type("application/json");
            return ApiResponse.success(doc != null ? doc : new Document(), req.pathInfo(), req);
        });

        // Config update
        Spark.put("/api/v1/analytics/config/:guildId", (req, res) -> {
            String guildId = req.params(":guildId");
            if (!AnalyticsAccess.allowed(req, guildId, null)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }
            Document body = Document.parse(req.body());
            Document existing = DBUtils.getAllDocumentsInColl("analytics_config").find(Filters.eq("snowflakeID", guildId)).first();
            Document toSave = new Document();
            if (existing != null) {
                toSave.putAll(existing);
            }
            toSave.put("snowflakeID", guildId);
            for (var entry : body.entrySet()) {
                if (!AnalyticsAccess.valid(entry.getKey(), entry.getValue())) {
                    res.status(400);
                    return ApiResponse.error("VALIDATION_ERROR", "Invalid analytics setting", null, req.pathInfo(), req);
                }
                toSave.put(entry.getKey(), entry.getValue());
            }
            // Upsert
            DBUtils.getAllDocumentsInColl("analytics_config").replaceOne(Filters.eq("snowflakeID", guildId), toSave, new com.mongodb.client.model.ReplaceOptions().upsert(true));
            invalidateCachedAnalyticsDoc("analytics_config", guildId);
            res.type("application/json");
            return ApiResponse.success(toSave, req.pathInfo(), req);
        });

        // Trigger on-demand aggregation
        post("/api/v1/analytics/guilds/:guildId/aggregate", (req, res) -> {
            String guildId = req.params(":guildId");
            if (!AnalyticsAccess.allowed(req, guildId, null)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }
            new dev.coolbot.bot.services.analytics.GuildAnalyticsService().aggregateGuild(guildId);
            return ApiResponse.success(Map.of("queued", true), req.pathInfo(), req);
        });

        // Get user activity sessions (last 7 days)
        get("/api/v1/analytics/users/:guildId/:userId/sessions", (req, res) -> {
            String guildId = req.params(":guildId");
            if (!AnalyticsAccess.allowed(req, guildId, req.params(":userId"))) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }
            String userId = req.params(":userId");
            String key = userId + ":" + guildId;

            Document doc = getCachedAnalyticsDoc("user_analytics", key);
            if (doc == null) {
                doc = DBUtils.getAllDocumentsInColl("user_analytics").find(Filters.eq("snowflakeID", key)).first();
                if (doc != null) putCachedAnalyticsDoc("user_analytics", key, doc);
            }
            if (doc == null) {
                res.status(404);
                return ApiResponse.error("not_found", "User analytics not found", null, req.pathInfo(), req);
            }

            // Extract activity sessions
            List<Document> sessions = doc.getList("activitySessionsRecent", Document.class);
            if (sessions == null) {
                sessions = new ArrayList<>();
            }

            res.type("application/json");
            return ApiResponse.success(Map.of("sessions", sessions, "count", sessions.size()), req.pathInfo(), req);
        });

        // Get all activity sessions for a guild (last 7 days)
        get("/api/v1/analytics/guilds/:guildId/sessions", (req, res) -> {
            String guildId = req.params(":guildId");
            if (!AnalyticsAccess.allowed(req, guildId, null)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }

            // Parse pagination parameters
            int page = 1;
            int pageSize = 50;
            try {
                if (req.queryParams("page") != null) {
                    page = Math.max(1, Integer.parseInt(req.queryParams("page")));
                }
                if (req.queryParams("pageSize") != null) {
                    pageSize = Math.min(200, Math.max(1, Integer.parseInt(req.queryParams("pageSize"))));
                }
            } catch (NumberFormatException e) {
                res.status(400);
                return ApiResponse.error("invalid_params", "Invalid pagination parameters", null, req.pathInfo(), req);
            }

            // Get all user analytics for this guild
            FindIterable<Document> it = DBUtils.getAllDocumentsInColl("user_analytics")
                    .find(Filters.eq("guildId", guildId))
                    .projection(Projections.include("userId", "guildId", "activitySessionsRecent"));

            List<Document> allSessions = new ArrayList<>();
            for (Document userDoc : it) {
                List<Document> userSessions = userDoc.getList("activitySessionsRecent", Document.class);
                if (userSessions != null) {
                    // Add userId to each session for identification
                    for (Document session : userSessions) {
                        session.put("userId", userDoc.getString("userId"));
                        session.put("guildId", userDoc.getString("guildId"));
                    }
                    allSessions.addAll(userSessions);
                }
            }

            // Sort by start time (newest first)
            allSessions.sort((a, b) -> {
                String timeA = a.getString("startTime");
                String timeB = b.getString("startTime");
                if (timeA == null && timeB == null) return 0;
                if (timeA == null) return 1;
                if (timeB == null) return -1;
                return timeB.compareTo(timeA);
            });

            // Paginate
            int start = (page - 1) * pageSize;
            int end = Math.min(start + pageSize, allSessions.size());
            List<Document> pageSessions = allSessions.subList(start, end);

            Map<String, Object> envelope = Map.of(
                    "sessions", pageSessions,
                    "page", page,
                    "pageSize", pageSize,
                    "total", allSessions.size(),
                    "hasMore", end < allSessions.size()
            );

            res.type("application/json");
            return ApiResponse.success(envelope, req.pathInfo(), req);
        });

        // Query users by activity name with optional time filtering
        get("/api/v1/analytics/guilds/:guildId/activities/:activityName", (req, res) -> {
            String guildId = req.params(":guildId");
            if (!AnalyticsAccess.allowed(req, guildId, null)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Insufficient guild permissions", null, req.pathInfo(), req);
            }
            String activityName = req.params(":activityName");

            // Parse optional time parameters
            String startTime = req.queryParams("startTime");
            String endTime = req.queryParams("endTime");

            // Default to 7 days ago if no start time provided
            if (startTime == null) {
                startTime = java.time.Instant.now().minus(7, java.time.temporal.ChronoUnit.DAYS).toString();
            }
            if (endTime == null) {
                endTime = java.time.Instant.now().toString();
            }

            // Parse pagination parameters
            int page = 1;
            int pageSize = 50;
            try {
                if (req.queryParams("page") != null) {
                    page = Math.max(1, Integer.parseInt(req.queryParams("page")));
                }
                if (req.queryParams("pageSize") != null) {
                    pageSize = Math.min(200, Math.max(1, Integer.parseInt(req.queryParams("pageSize"))));
                }
            } catch (NumberFormatException e) {
                res.status(400);
                return ApiResponse.error("invalid_params", "Invalid pagination parameters", null, req.pathInfo(), req);
            }

            // Parse time parameters
            java.time.Instant startInstant, endInstant;
            try {
                startInstant = java.time.Instant.parse(startTime);
                endInstant = java.time.Instant.parse(endTime);
            } catch (Exception e) {
                res.status(400);
                return ApiResponse.error("invalid_params", "Invalid time format. Use ISO-8601 format", null, req.pathInfo(), req);
            }

            // Get all user analytics for this guild
            FindIterable<Document> it = DBUtils.getAllDocumentsInColl("user_analytics")
                    .find(Filters.eq("guildId", guildId))
                    .projection(Projections.include("userId", "guildId", "activitySessionsRecent"));

            List<Document> matchingUsers = new ArrayList<>();
            Map<String, Document> userSessions = new HashMap<>(); // userId -> session data

            for (Document userDoc : it) {
                List<Document> sessions = userDoc.getList("activitySessionsRecent", Document.class);
                if (sessions == null) continue;

                String userId = userDoc.getString("userId");
                boolean hasMatchingActivity = false;
                List<Document> userMatchingSessions = new ArrayList<>();

                for (Document session : sessions) {
                    String sessionActivityName = session.getString("activityName");
                    String sessionActivityType = session.getString("activityType");
                    String sessionStartTime = session.getString("startTime");
                    String sessionEndTime = session.getString("endTime");

                    // Skip Spotify listening activities
                    if ("Spotify".equalsIgnoreCase(sessionActivityName) && "LISTENING".equals(sessionActivityType)) {
                        continue;
                    }

                    if (sessionActivityName == null || !sessionActivityName.equalsIgnoreCase(activityName)) {
                        continue;
                    }

                    // Check if session overlaps with the time range
                    try {
                        java.time.Instant sessionStart = java.time.Instant.parse(sessionStartTime);
                        java.time.Instant sessionEnd = sessionEndTime != null ?
                                java.time.Instant.parse(sessionEndTime) : java.time.Instant.now();

                        // Check if session overlaps with our time range
                        if (sessionStart.isBefore(endInstant) && sessionEnd.isAfter(startInstant)) {
                            hasMatchingActivity = true;
                            userMatchingSessions.add(session);
                        }
                    } catch (Exception e) {
                        // Skip invalid timestamps
                        continue;
                    }
                }

                if (hasMatchingActivity) {
                    Document userData = new Document()
                            .append("userId", userId)
                            .append("guildId", guildId)
                            .append("matchingSessions", userMatchingSessions)
                            .append("sessionCount", userMatchingSessions.size());
                    matchingUsers.add(userData);
                    userSessions.put(userId, userData);
                }
            }

            // Sort by session count (descending)
            matchingUsers.sort((a, b) -> Integer.compare(
                    b.getInteger("sessionCount"),
                    a.getInteger("sessionCount")
            ));

            // Paginate
            int start = (page - 1) * pageSize;
            int end = Math.min(start + pageSize, matchingUsers.size());
            List<Document> pageUsers = matchingUsers.subList(start, end);

            // Enrich with APIMember data from Discord
            List<Document> enrichedUsers = new ArrayList<>();
            for (Document userData : pageUsers) {
                String userId = userData.getString("userId");

                Document enrichedUser = new Document(userData);

                try {
                    // Get guild and member from Discord
                    Guild guild = dev.coolbot.bot.Bot.jda.getGuildById(guildId);
                    if (guild != null) {
                        net.dv8tion.jda.api.entities.Member discordMember = guild.getMemberById(userId);
                        if (discordMember != null) {
                            // Convert Discord Member to APIMember format
                            Document memberDoc = new Document()
                                    .append("id", discordMember.getId())
                                    .append("username", discordMember.getUser().getName())
                                    .append("displayName", discordMember.getEffectiveName())
                                    .append("discriminator", discordMember.getUser().getDiscriminator())
                                    .append("avatar", discordMember.getUser().getAvatarUrl())
                                    .append("joinedAt", discordMember.getTimeJoined().toString())
                                    .append("premiumSince", discordMember.getTimeBoosted() != null ? discordMember.getTimeBoosted().toString() : null)
                                    .append("pending", discordMember.isPending())
                                    .append("communicationDisabledUntil", discordMember.getTimeOutEnd() != null ? discordMember.getTimeOutEnd().toString() : null);
                            enrichedUser.append("member", memberDoc);
                        } else {
                            // Member not found in guild, create minimal data
                            Document memberData = new Document()
                                    .append("id", userId)
                                    .append("username", "User " + userId)
                                    .append("displayName", null)
                                    .append("discriminator", null)
                                    .append("avatar", null)
                                    .append("joinedAt", null)
                                    .append("premiumSince", null)
                                    .append("pending", false)
                                    .append("communicationDisabledUntil", null);
                            enrichedUser.append("member", memberData);
                        }
                    } else {
                        // Guild not found, create minimal data
                        Document memberData = new Document()
                                .append("id", userId)
                                .append("username", "User " + userId)
                                .append("displayName", null)
                                .append("discriminator", null)
                                .append("avatar", null)
                                .append("joinedAt", null)
                                .append("premiumSince", null)
                                .append("pending", false)
                                .append("communicationDisabledUntil", null);
                        enrichedUser.append("member", memberData);
                    }
                } catch (Exception e) {
                    // Error fetching member data, create minimal data
                    Document memberData = new Document()
                            .append("id", userId)
                            .append("username", "User " + userId)
                            .append("displayName", null)
                            .append("discriminator", null)
                            .append("avatar", null)
                            .append("joinedAt", null)
                            .append("premiumSince", null)
                            .append("pending", false)
                            .append("communicationDisabledUntil", null);
                    enrichedUser.append("member", memberData);
                }

                enrichedUsers.add(enrichedUser);
            }

            Map<String, Object> envelope = Map.of(
                    "users", enrichedUsers,
                    "activityName", activityName,
                    "timeRange", Map.of(
                            "startTime", startTime,
                            "endTime", endTime
                    ),
                    "page", page,
                    "pageSize", pageSize,
                    "total", matchingUsers.size(),
                    "hasMore", end < matchingUsers.size()
            );

            res.type("application/json");
            return ApiResponse.success(envelope, req.pathInfo(), req);
        });
    }

    private List<Member> performFuzzyMemberSearch(Guild guild, String query, int limit, int minScore) {
        String searchQuery = query.toLowerCase();
        List<Member> members = guild.getMembers();

        return members.stream()
                .map(member -> {
                    String username = member.getUser().getName().toLowerCase();
                    String nickname = member.getNickname();
                    String displayName = nickname != null ? nickname.toLowerCase() : username;

                    // Use FuzzyWuzzy to calculate similarity scores
                    int usernameScore = FuzzySearch.ratio(searchQuery, username);
                    int displayNameScore = FuzzySearch.ratio(searchQuery, displayName);

                    // Also check partial matches for better results
                    int usernamePartialScore = FuzzySearch.partialRatio(searchQuery, username);
                    int displayNamePartialScore = FuzzySearch.partialRatio(searchQuery, displayName);

                    // Take the highest score
                    int maxScore = Math.max(
                            Math.max(usernameScore, displayNameScore),
                            Math.max(usernamePartialScore, displayNamePartialScore)
                    );

                    return new MemberScore(member, maxScore);
                })
                .filter(score -> score.score >= minScore)
                .sorted((a, b) -> Integer.compare(b.score, a.score))
                .limit(limit)
                .map(score -> score.member)
                .collect(Collectors.toList());
    }

    private static class MemberScore {
        final Member member;
        final int score;

        MemberScore(Member member, int score) {
            this.member = member;
            this.score = score;
        }
    }
}


