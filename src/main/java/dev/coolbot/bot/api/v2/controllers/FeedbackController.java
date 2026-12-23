package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.operator.OwnerAuth;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.services.FeedbackTraceService;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.utils.FileUpload;
import org.bson.Document;
import org.bson.types.ObjectId;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.mongodb.client.model.Sorts.descending;

/**
 * API for feature requests and bug reports. Stored in CoolBot DB; on submit sends DM to bot owner.
 * GET /feedback is owner-only.
 */
public class FeedbackController {
    private static final String URL_SLUG = "/api/v2";
    private static final String COLLECTION = "feedback";
    private static final Gson gson = GsonUtils.getGson();
    private static final int DEFAULT_LIST_LIMIT = 50;
    private static final int MAX_LIST_LIMIT = 200;
    private static final int MAX_TITLE_LENGTH = 500;
    private static final int MAX_DESCRIPTION_LENGTH = 10_000;
    private static final int MAX_IMAGE_URLS = 10;
    private static final int MAX_CLIENT_TRACE_BYTES = 512_000;
    private static final int MAX_CLOSE_MESSAGE_LENGTH = 2000;
    private static final int DM_TIMEOUT_SECONDS = 15;
    private static final String STATUS_OPEN = "open";
    private static final String STATUS_CLOSED = "closed";

    private String path(String route) {
        return URL_SLUG + route;
    }

    private static String getStringOrNull(JsonObject obj, String key) {
        if (obj == null || !obj.has(key)) return null;
        return getStringOrNull(obj.get(key));
    }

    private static String getStringOrNull(JsonElement e) {
        if (e == null || e.isJsonNull()) return null;
        if (e.isJsonPrimitive()) return e.getAsString();
        return null;
    }

    public FeedbackController() {
        Spark.post(path("/feedback"), this::handleCreate);
        Spark.get(path("/feedback"), this::handleList);
        Spark.patch(path("/feedback/:id"), this::handleClose);
    }

    private Object handleCreate(Request req, Response res) {
        res.type("application/json");
        try {
            String submitterUserId = JwtUtils.extractDiscordUserId(req);
            if (submitterUserId == null) {
                res.status(401);
                return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, path("/feedback"), req);
            }

            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            if (body == null || !body.has("type") || !body.has("title") || !body.has("description")) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Missing required fields: type, title, description", null, path("/feedback"), req);
            }

            String type = getStringOrNull(body, "type");
            if (type == null) type = "";
            if (!"feature".equals(type) && !"bug".equals(type)) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "type must be 'feature' or 'bug'", "type", path("/feedback"), req);
            }
            String title = getStringOrNull(body, "title");
            String description = getStringOrNull(body, "description");
            if (title == null || title.trim().isEmpty()) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "title cannot be empty", "title", path("/feedback"), req);
            }
            if (description == null || description.trim().isEmpty()) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "description cannot be empty", "description", path("/feedback"), req);
            }
            title = title.trim();
            if (title.length() > MAX_TITLE_LENGTH) {
                title = title.substring(0, MAX_TITLE_LENGTH);
            }
            description = description.trim();
            if (description.length() > MAX_DESCRIPTION_LENGTH) {
                description = description.substring(0, MAX_DESCRIPTION_LENGTH);
            }

            String submitterName = getStringOrNull(body, "submitterName");

            JsonElement clientTrace = null;
            if (body.has("clientTrace")) {
                clientTrace = body.get("clientTrace");
                String traceJson = gson.toJson(clientTrace);
                if (traceJson != null && traceJson.length() > MAX_CLIENT_TRACE_BYTES) {
                    res.status(400);
                    return ApiResponse.error("VALIDATION_ERROR", "clientTrace exceeds maximum size", "clientTrace", path("/feedback"), req);
                }
            }

            List<String> imageUrls = new ArrayList<>();
            if (body.has("imageUrls") && body.get("imageUrls").isJsonArray()) {
                JsonArray arr = body.get("imageUrls").getAsJsonArray();
                for (int i = 0; i < arr.size() && imageUrls.size() < MAX_IMAGE_URLS; i++) {
                    String url = getStringOrNull(arr.get(i));
                    if (url != null && !url.isBlank()) {
                        imageUrls.add(url.trim());
                    }
                }
            }

            ObjectId id = new ObjectId();
            long createdAt = System.currentTimeMillis();

            Document doc = new Document("_id", id)
                    .append("type", type)
                    .append("title", title)
                    .append("description", description)
                    .append("submitterUserId", submitterUserId)
                    .append("submitterName", submitterName != null && !submitterName.isEmpty() ? submitterName.trim() : null)
                    .append("imageUrls", imageUrls)
                    .append("createdAt", createdAt);

            Bot.database.getCollection(COLLECTION).insertOne(doc);

            String feedbackId = id.toHexString();
            JsonElement traceForZip = clientTrace;
            sendOwnerDMAsync(feedbackId, type, title, description, submitterUserId, submitterName, imageUrls, traceForZip);

            Map<String, Object> data = new HashMap<>();
            data.put("id", id.toHexString());
            data.put("type", type);
            data.put("title", title);
            data.put("createdAt", createdAt);
            return ApiResponse.success(data, path("/feedback"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to submit feedback", null, path("/feedback"), req);
        }
    }

    private void sendOwnerDMAsync(String feedbackId, String type, String title, String description,
                                  String submitterUserId, String submitterName, List<String> imageUrls,
                                  JsonElement clientTrace) {
        Thread traceThread = new Thread(() -> {
            byte[] traceZip = null;
            try {
                traceZip = FeedbackTraceService.buildTraceZip(feedbackId, submitterUserId, clientTrace);
            } catch (Exception e) {
                Log.logStackTrace(e);
            }
            sendOwnerDM(feedbackId, type, title, description, submitterUserId, submitterName, imageUrls, traceZip);
        }, "feedback-trace-dm");
        traceThread.setDaemon(true);
        traceThread.start();
    }

    private void sendOwnerDM(String feedbackId, String type, String title, String description,
                             String submitterUserId, String submitterName, List<String> imageUrls,
                             byte[] traceZip) {
        try {
            String ownerId = Bot.config.getOwnerID();
            if (ownerId == null || ownerId.isEmpty()) {
                Log.warn("Feedback submitted but bot owner ID not configured; skipping DM.");
                return;
            }
            Bot.jda.retrieveUserById(ownerId).queue(owner -> {
                if (owner == null) {
                    Log.error("Bot owner " + ownerId + " not found; cannot send feedback DM.");
                    return;
                }
                StringBuilder msg = new StringBuilder();
                msg.append("**New ").append("feature".equals(type) ? "Feature Request" : "Bug Report").append("**\n\n");
                msg.append("**Title:** ").append(title).append("\n\n");
                msg.append("**Description:**\n").append(description.length() > 1500 ? description.substring(0, 1500) + "..." : description).append("\n\n");
                msg.append("**From:** <@").append(submitterUserId).append(">");
                if (submitterName != null && !submitterName.isEmpty()) {
                    msg.append(" (").append(submitterName).append(")");
                }
                msg.append("\n**ID:** `").append(feedbackId).append("`");
                if (traceZip != null && traceZip.length > 0) {
                    msg.append("\n**Trace:** attached (client + server, last 5 min)");
                }
                if (!imageUrls.isEmpty()) {
                    msg.append("\n\n**Images:**");
                    for (String url : imageUrls) {
                        if (msg.length() + url.length() + 2 <= 2000) {
                            msg.append("\n").append(url);
                        } else {
                            msg.append("\n...(truncated)");
                            break;
                        }
                    }
                }
                String finalMsg = msg.length() > 2000 ? msg.substring(0, 1997) + "..." : msg.toString();
                owner.openPrivateChannel().queue(channel -> {
                    var action = channel.sendMessage(finalMsg);
                    if (traceZip != null && traceZip.length > 0) {
                        action = action.addFiles(FileUpload.fromData(traceZip, "feedback-" + feedbackId + "-trace.zip"));
                    }
                    action.queue(
                            success -> Log.format(LogLevel.API, "Sent feedback DM to owner for id %s", feedbackId),
                            failure -> Log.error("Failed to send feedback DM to owner: " + failure.getMessage())
                    );
                }, failure -> Log.error("Could not open DM channel for owner: " + failure.getMessage()));
            }, failure -> Log.error("Failed to retrieve bot owner for feedback DM: " + failure.getMessage()));
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
    }

    private Object handleList(Request req, Response res) {
        res.type("application/json");
        try {
            if (!OwnerAuth.isBotOwner(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required to list feedback", null, path("/feedback"), req);
            }

            int limit = DEFAULT_LIST_LIMIT;
            int skip = 0;
            if (req.queryParams("limit") != null) {
                try {
                    limit = Math.min(MAX_LIST_LIMIT, Math.max(1, Integer.parseInt(req.queryParams("limit"))));
                } catch (NumberFormatException ignored) {}
            }
            if (req.queryParams("skip") != null) {
                try {
                    skip = Math.max(0, Integer.parseInt(req.queryParams("skip")));
                } catch (NumberFormatException ignored) {}
            }

            var cursor = Bot.database.getCollection(COLLECTION)
                    .find()
                    .sort(descending("createdAt"))
                    .skip(skip)
                    .limit(limit);

            Map<String, String> avatarCache = new HashMap<>();
            List<Map<String, Object>> list = new ArrayList<>();
            for (Document doc : cursor) {
                Map<String, Object> item = documentToFeedbackItem(doc, avatarCache);
                list.add(item);
            }

            Map<String, Object> data = new HashMap<>();
            data.put("feedback", list);
            data.put("count", list.size());
            return ApiResponse.success(data, path("/feedback"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to list feedback", null, path("/feedback"), req);
        }
    }

    private Object handleClose(Request req, Response res) {
        res.type("application/json");
        try {
            if (!OwnerAuth.isBotOwner(req)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Bot owner access required to close feedback", null, path("/feedback/:id"), req);
            }

            String feedbackId = req.params(":id");
            if (feedbackId == null || feedbackId.isBlank()) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Feedback id is required", "id", path("/feedback/:id"), req);
            }

            ObjectId objectId;
            try {
                objectId = new ObjectId(feedbackId);
            } catch (IllegalArgumentException e) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Feedback not found", "id", path("/feedback/:id"), req);
            }

            Document existing = Bot.database.getCollection(COLLECTION)
                    .find(Filters.eq("_id", objectId))
                    .first();
            if (existing == null) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Feedback not found", "id", path("/feedback/:id"), req);
            }

            String currentStatus = existing.getString("status");
            if (currentStatus == null) {
                currentStatus = STATUS_OPEN;
            }
            if (STATUS_CLOSED.equals(currentStatus)) {
                res.status(409);
                return ApiResponse.error("CONFLICT", "Feedback is already closed", "id", path("/feedback/:id"), req);
            }

            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            if (body == null) {
                body = new JsonObject();
            }

            boolean sendDm = body.has("sendDm") && body.get("sendDm").getAsBoolean();
            String closeMessage = getStringOrNull(body, "message");
            if (closeMessage != null) {
                closeMessage = closeMessage.trim();
                if (closeMessage.isEmpty()) {
                    closeMessage = null;
                } else if (closeMessage.length() > MAX_CLOSE_MESSAGE_LENGTH) {
                    closeMessage = closeMessage.substring(0, MAX_CLOSE_MESSAGE_LENGTH);
                }
            }

            if (sendDm && (closeMessage == null || closeMessage.isEmpty())) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "message is required when sendDm is true", "message", path("/feedback/:id"), req);
            }

            long closedAt = System.currentTimeMillis();
            String submitterUserId = existing.getString("submitterUserId");
            String type = existing.getString("type");
            String title = existing.getString("title");

            String dmError = null;
            boolean dmSent = false;
            if (sendDm && submitterUserId != null && !submitterUserId.isBlank()) {
                DmResult dmResult = sendSubmitterCloseDm(submitterUserId, type, title, feedbackId, closeMessage);
                dmSent = dmResult.sent;
                dmError = dmResult.error;
            }

            List<org.bson.conversions.Bson> updates = new ArrayList<>();
            updates.add(Updates.set("status", STATUS_CLOSED));
            updates.add(Updates.set("closedAt", closedAt));
            if (closeMessage != null) {
                updates.add(Updates.set("closeMessage", closeMessage));
            }
            updates.add(Updates.set("dmSent", dmSent));

            Bot.database.getCollection(COLLECTION).updateOne(
                    Filters.eq("_id", objectId),
                    Updates.combine(updates)
            );

            Document updated = Bot.database.getCollection(COLLECTION)
                    .find(Filters.eq("_id", objectId))
                    .first();

            Map<String, Object> data = new HashMap<>();
            data.put("feedback", documentToFeedbackItem(updated, new HashMap<>()));
            data.put("dmSent", dmSent);
            if (dmError != null) {
                data.put("dmError", dmError);
            }
            return ApiResponse.success(data, path("/feedback/:id"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to close feedback", null, path("/feedback/:id"), req);
        }
    }

    private Map<String, Object> documentToFeedbackItem(Document doc, Map<String, String> avatarCache) {
        Map<String, Object> item = new HashMap<>();
        Object id = doc.get("_id");
        item.put("id", id instanceof ObjectId ? ((ObjectId) id).toHexString() : id.toString());
        item.put("type", doc.getString("type"));
        item.put("title", doc.getString("title"));
        item.put("description", doc.getString("description"));
        item.put("submitterUserId", doc.getString("submitterUserId"));
        item.put("submitterName", doc.get("submitterName"));
        item.put("imageUrls", doc.get("imageUrls") != null ? doc.getList("imageUrls", String.class) : List.of());
        item.put("createdAt", doc.getLong("createdAt"));
        String status = doc.getString("status");
        item.put("status", status != null ? status : STATUS_OPEN);
        if (doc.get("closedAt") != null) {
            item.put("closedAt", doc.getLong("closedAt"));
        }
        if (doc.get("closeMessage") != null) {
            item.put("closeMessage", doc.getString("closeMessage"));
        }
        if (doc.get("dmSent") != null) {
            item.put("dmSent", doc.getBoolean("dmSent"));
        }
        String submitterUserId = doc.getString("submitterUserId");
        if (submitterUserId != null) {
            item.put("submitterAvatarUrl", resolveAvatarUrl(submitterUserId, avatarCache));
        }
        return item;
    }

    private String resolveAvatarUrl(String userId, Map<String, String> cache) {
        if (userId == null || userId.isBlank()) {
            return null;
        }
        if (cache.containsKey(userId)) {
            return cache.get(userId);
        }
        String avatarUrl = null;
        try {
            User cached = Bot.jda.getUserById(userId);
            if (cached != null) {
                avatarUrl = cached.getEffectiveAvatarUrl();
            } else {
                User user = Bot.jda.retrieveUserById(userId).complete();
                if (user != null) {
                    avatarUrl = user.getEffectiveAvatarUrl();
                }
            }
        } catch (Exception e) {
            Log.warn("Could not resolve avatar for user " + userId + ": " + e.getMessage());
        }
        cache.put(userId, avatarUrl);
        return avatarUrl;
    }

    private record DmResult(boolean sent, String error) {}

    private DmResult sendSubmitterCloseDm(String submitterUserId, String type, String title, String feedbackId, String closeMessage) {
        try {
            User user = Bot.jda.retrieveUserById(submitterUserId).complete();
            if (user == null) {
                return new DmResult(false, "Submitter user not found");
            }

            StringBuilder msg = new StringBuilder();
            msg.append("**Your ").append("feature".equals(type) ? "feature request" : "bug report");
            msg.append(" has been closed**\n\n");
            msg.append("**Title:** ").append(title != null ? title : "(untitled)").append("\n");
            msg.append("**ID:** `").append(feedbackId).append("`\n\n");
            msg.append("**Response:**\n").append(closeMessage);

            String finalMsg = msg.length() > 2000 ? msg.substring(0, 1997) + "..." : msg.toString();

            CompletableFuture<Void> dmFuture = new CompletableFuture<>();
            user.openPrivateChannel().queue(
                    channel -> channel.sendMessage(finalMsg).queue(
                            success -> dmFuture.complete(null),
                            failure -> dmFuture.completeExceptionally(failure)
                    ),
                    failure -> dmFuture.completeExceptionally(failure)
            );

            try {
                dmFuture.get(DM_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                Log.format(LogLevel.API, "Sent feedback close DM to submitter %s for id %s", submitterUserId, feedbackId);
                return new DmResult(true, null);
            } catch (TimeoutException e) {
                return new DmResult(false, "Timed out sending DM - the user may have DMs disabled or blocked the bot");
            } catch (Exception e) {
                String message = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                if (message.contains("Cannot open private channel")) {
                    return new DmResult(false, "Could not open DM - user may have DMs disabled or blocked the bot");
                }
                return new DmResult(false, "Failed to send DM: " + message);
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
            String message = e.getMessage() != null ? e.getMessage() : "Unknown error";
            return new DmResult(false, "Failed to send DM: " + message);
        }
    }
}
