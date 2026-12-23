package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.operator.OwnerAuth;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.services.CcuService;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * REST controller for CCU community listings.
 *
 * Routes (all under /api/v2):
 *   GET  /users/ccus/ship-catalog
 *   PUT  /users/ccus/ship-catalog (bot owner)
 *   DELETE /users/ccus/ship-catalog?name=
 *   POST /users/ccus/listings
 *   PATCH /users/ccus/listings/:listingid
 *   DELETE /users/ccus/listings/:listingid
 *   GET  /users/ccus/community
 *   POST /users/ccus/uploads
 *   PUT  /users/ccus/pricing
 *   PUT  /guilds/:serverid/ccus/visibility
 *   GET  /users/ccus/:userid
 */
public class CcuController {

    private static final String BASE = "/api/v2";
    private static final Gson GSON = GsonUtils.getGson();

    public CcuController() {
        CcuService.ensureIndexes();

        Spark.get(path("/users/ccus/ship-catalog"), this::handleGetShipCatalog);
        Spark.put(path("/users/ccus/ship-catalog"), this::handlePutShipCatalog);
        Spark.delete(path("/users/ccus/ship-catalog"), this::handleDeleteShipCatalog);
        Spark.post(path("/users/ccus/listings"), this::handlePostListing);
        Spark.patch(path("/users/ccus/listings/:listingid"), this::handlePatchListing);
        Spark.delete(path("/users/ccus/listings/:listingid"), this::handleDeleteListing);

        Spark.get(path("/users/ccus/community"), this::handleGetCommunity);
        Spark.post(path("/users/ccus/uploads"), this::handlePostUploads);
        Spark.put(path("/users/ccus/pricing"), this::handlePutPricing);
        Spark.put(path("/guilds/:serverid/ccus/visibility"), this::handlePutServerVisibility);
        // More specific route must come before the parameterized one
        Spark.get(path("/users/ccus/:userid"), this::handleGetUserProfile);
    }

    // -------------------------------------------------------------------------
    // Ship catalog
    // -------------------------------------------------------------------------

    private Object handleGetShipCatalog(Request req, Response res) {
        res.type("application/json");
        try {
            Map<String, Object> payload = CcuService.getShipCatalogPayload();
            return ApiResponse.success(payload, "/users/ccus/ship-catalog", req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to load ship catalog",
                    null, "/users/ccus/ship-catalog");
        }
    }

    private Object handlePutShipCatalog(Request req, Response res) {
        res.type("application/json");
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required to edit ship catalog",
                    null, "/users/ccus/ship-catalog");
        }
        JsonObject body;
        try {
            body = GSON.fromJson(req.body(), JsonObject.class);
            if (body == null) throw new IllegalArgumentException("Empty request body");
        } catch (Exception e) {
            res.status(400);
            return ApiResponse.error("INVALID_BODY", "Request body must be valid JSON",
                    null, "/users/ccus/ship-catalog");
        }
        try {
            JsonArray entries = body.has("entries") && body.get("entries").isJsonArray()
                    ? body.getAsJsonArray("entries")
                    : null;
            int n = CcuService.upsertShipCatalogEntries(entries);
            return ApiResponse.success(Map.of("upserted", n), "/users/ccus/ship-catalog", req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(),
                    null, "/users/ccus/ship-catalog");
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update ship catalog",
                    null, "/users/ccus/ship-catalog");
        }
    }

    private Object handleDeleteShipCatalog(Request req, Response res) {
        res.type("application/json");
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required to delete ship catalog entries",
                    null, "/users/ccus/ship-catalog");
        }
        String name = req.queryParams("name");
        if (name == null || name.isBlank()) {
            res.status(400);
            return ApiResponse.error("MISSING_PARAM", "name query parameter is required",
                    "name", "/users/ccus/ship-catalog");
        }
        try {
            boolean ok = CcuService.deleteShipCatalogEntry(name);
            if (!ok) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Ship not found in catalog",
                        "name", "/users/ccus/ship-catalog");
            }
            return ApiResponse.success(Map.of("ok", true), "/users/ccus/ship-catalog", req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to delete ship catalog entry",
                    null, "/users/ccus/ship-catalog");
        }
    }

    // -------------------------------------------------------------------------
    // Single listing CRUD
    // -------------------------------------------------------------------------

    private Object handlePostListing(Request req, Response res) {
        res.type("application/json");
        String dashboardUserId = JwtUtils.extractUserId(req);
        if (dashboardUserId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required",
                    null, "/users/ccus/listings");
        }
        String userParam = req.queryParamOrDefault("user", null);
        if (userParam != null && !userParam.equals(dashboardUserId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "user parameter does not match authenticated identity",
                    "user", "/users/ccus/listings");
        }
        String discordUserId = JwtUtils.extractDiscordUserId(req);
        JsonObject body;
        try {
            body = GSON.fromJson(req.body(), JsonObject.class);
            if (body == null) throw new IllegalArgumentException("Empty request body");
        } catch (Exception e) {
            res.status(400);
            return ApiResponse.error("INVALID_BODY", "Request body must be valid JSON",
                    null, "/users/ccus/listings");
        }
        try {
            Map<String, Object> result = CcuService.createSingleListing(dashboardUserId, discordUserId, body);
            res.status(201);
            return ApiResponse.success(result, "/users/ccus/listings", req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(),
                    null, "/users/ccus/listings");
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create listing",
                    null, "/users/ccus/listings");
        }
    }

    private Object handlePatchListing(Request req, Response res) {
        res.type("application/json");
        String dashboardUserId = JwtUtils.extractUserId(req);
        if (dashboardUserId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required",
                    null, "/users/ccus/listings");
        }
        String listingId = req.params(":listingid");
        if (listingId == null || listingId.isBlank()) {
            res.status(400);
            return ApiResponse.error("MISSING_PARAM", "listingId is required",
                    "listingId", "/users/ccus/listings");
        }
        JsonObject body;
        try {
            body = GSON.fromJson(req.body(), JsonObject.class);
            if (body == null) throw new IllegalArgumentException("Empty request body");
        } catch (Exception e) {
            res.status(400);
            return ApiResponse.error("INVALID_BODY", "Request body must be valid JSON",
                    null, "/users/ccus/listings");
        }
        try {
            CcuService.patchListing(dashboardUserId, listingId, body);
            return ApiResponse.success(Map.of("ok", true), "/users/ccus/listings", req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(),
                    null, "/users/ccus/listings");
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update listing",
                    null, "/users/ccus/listings");
        }
    }

    private Object handleDeleteListing(Request req, Response res) {
        res.type("application/json");
        String dashboardUserId = JwtUtils.extractUserId(req);
        if (dashboardUserId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required",
                    null, "/users/ccus/listings");
        }
        String listingId = req.params(":listingid");
        if (listingId == null || listingId.isBlank()) {
            res.status(400);
            return ApiResponse.error("MISSING_PARAM", "listingId is required",
                    "listingId", "/users/ccus/listings");
        }
        try {
            boolean ok = CcuService.deleteListing(dashboardUserId, listingId);
            if (!ok) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Listing not found",
                        "listingId", "/users/ccus/listings");
            }
            return ApiResponse.success(Map.of("ok", true), "/users/ccus/listings", req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to delete listing",
                    null, "/users/ccus/listings");
        }
    }

    // -------------------------------------------------------------------------
    // GET /users/ccus/community
    // -------------------------------------------------------------------------

    private Object handleGetCommunity(Request req, Response res) {
        res.type("application/json");

        String scope = req.queryParamOrDefault("scope", "public");
        boolean includeOfficial = "1".equals(req.queryParamOrDefault("includeOfficial", "0"));
        String[] serverIdParams = req.queryParamsValues("serverId") != null
                ? req.queryParamsValues("serverId") : new String[0];
        List<String> filterServerIds = Arrays.asList(serverIdParams);

        // Auth required for scope=servers or scope=mine
        String dashboardUserId = null;
        String discordUserId = null;
        if ("servers".equals(scope) || "mine".equals(scope)) {
            dashboardUserId = JwtUtils.extractUserId(req);
            if (dashboardUserId == null) {
                res.status(401);
                return ApiResponse.error("UNAUTHORIZED", "Authentication required for this scope",
                        null, "/users/ccus/community");
            }
            discordUserId = JwtUtils.extractDiscordUserId(req);
        } else {
            // Optional auth for public scope (enables availableServers)
            dashboardUserId = JwtUtils.extractUserId(req);
            if (dashboardUserId != null) {
                discordUserId = JwtUtils.extractDiscordUserId(req);
            }
        }

        try {
            Map<String, Object> feed = CcuService.getCommunityFeed(
                    scope, filterServerIds, dashboardUserId, discordUserId, includeOfficial);
            if (discordUserId != null && !discordUserId.isBlank()) {
                feed.put("viewerDiscordUserId", discordUserId.trim());
            }
            return ApiResponse.success(feed, "/users/ccus/community", req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve community feed",
                    null, "/users/ccus/community");
        }
    }

    // -------------------------------------------------------------------------
    // POST /users/ccus/uploads
    // -------------------------------------------------------------------------

    private Object handlePostUploads(Request req, Response res) {
        res.type("application/json");

        String dashboardUserId = JwtUtils.extractUserId(req);
        if (dashboardUserId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required",
                    null, "/users/ccus/uploads");
        }

        // Optional: verify ?user= matches JWT identity
        String userParam = req.queryParamOrDefault("user", null);
        if (userParam != null && !userParam.equals(dashboardUserId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "user parameter does not match authenticated identity",
                    "user", "/users/ccus/uploads");
        }

        String discordUserId = JwtUtils.extractDiscordUserId(req);

        JsonObject body;
        try {
            body = GSON.fromJson(req.body(), JsonObject.class);
            if (body == null) throw new IllegalArgumentException("Empty request body");
        } catch (Exception e) {
            res.status(400);
            return ApiResponse.error("INVALID_BODY", "Request body must be valid JSON",
                    null, "/users/ccus/uploads");
        }

        try {
            Map<String, Object> result = CcuService.createUpload(dashboardUserId, discordUserId, body);
            res.status(201);
            return ApiResponse.success(result, "/users/ccus/uploads", req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(),
                    null, "/users/ccus/uploads");
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to process upload",
                    null, "/users/ccus/uploads");
        }
    }

    // -------------------------------------------------------------------------
    // PUT /users/ccus/pricing
    // -------------------------------------------------------------------------

    private Object handlePutPricing(Request req, Response res) {
        res.type("application/json");

        String dashboardUserId = JwtUtils.extractUserId(req);
        if (dashboardUserId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required",
                    null, "/users/ccus/pricing");
        }

        String userParam = req.queryParamOrDefault("user", null);
        if (userParam != null && !userParam.equals(dashboardUserId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "user parameter does not match authenticated identity",
                    "user", "/users/ccus/pricing");
        }

        JsonObject body;
        try {
            body = GSON.fromJson(req.body(), JsonObject.class);
            if (body == null) throw new IllegalArgumentException("Empty request body");
        } catch (Exception e) {
            res.status(400);
            return ApiResponse.error("INVALID_BODY", "Request body must be valid JSON",
                    null, "/users/ccus/pricing");
        }

        try {
            CcuService.updatePricingPolicy(dashboardUserId, body);
            return ApiResponse.success(Map.of("ok", true), "/users/ccus/pricing", req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(),
                    null, "/users/ccus/pricing");
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update pricing policy",
                    null, "/users/ccus/pricing");
        }
    }

    // -------------------------------------------------------------------------
    // PUT /guilds/:serverid/ccus/visibility
    // -------------------------------------------------------------------------

    private Object handlePutServerVisibility(Request req, Response res) {
        res.type("application/json");

        String dashboardUserId = JwtUtils.extractUserId(req);
        if (dashboardUserId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required",
                    null, "/guilds/ccus/visibility");
        }

        String serverId = req.params(":serverid");
        if (serverId == null || serverId.isBlank()) {
            res.status(400);
            return ApiResponse.error("MISSING_PARAM", "serverId is required",
                    "serverId", "/guilds/ccus/visibility");
        }

        // Verify the requesting user has MANAGE_SERVER permission in the target guild
        String discordUserId = JwtUtils.extractDiscordUserId(req);
        if (discordUserId != null) {
            Guild guild = dev.coolbot.bot.Bot.jda.getGuildById(serverId);
            if (guild == null) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Guild not found",
                        "serverId", "/guilds/ccus/visibility");
            }
            Member member = guild.getMemberById(discordUserId);
            if (!Authz.canManageServer(member)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN",
                        "You do not have permission to manage this server",
                        "serverId", "/guilds/ccus/visibility");
            }
        } else if (discordUserId == null) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Could not resolve Discord identity",
                    null, "/guilds/ccus/visibility");
        }

        JsonObject body;
        try {
            body = GSON.fromJson(req.body(), JsonObject.class);
            if (body == null) throw new IllegalArgumentException("Empty request body");
        } catch (Exception e) {
            res.status(400);
            return ApiResponse.error("INVALID_BODY", "Request body must be valid JSON",
                    null, "/guilds/ccus/visibility");
        }

        if (!body.has("enabled")) {
            res.status(400);
            return ApiResponse.error("MISSING_FIELD", "enabled field is required",
                    "enabled", "/guilds/ccus/visibility");
        }

        boolean enabled = body.get("enabled").getAsBoolean();

        try {
            CcuService.updateServerVisibility(serverId, enabled, dashboardUserId);
            return ApiResponse.success(Map.of("ok", true, "serverId", serverId, "enabled", enabled),
                    "/guilds/ccus/visibility", req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update server visibility",
                    null, "/guilds/ccus/visibility");
        }
    }

    // -------------------------------------------------------------------------
    // GET /users/ccus/:userid
    // -------------------------------------------------------------------------

    private Object handleGetUserProfile(Request req, Response res) {
        res.type("application/json");

        String targetUserId = req.params(":userid");
        if (targetUserId == null || targetUserId.isBlank()) {
            res.status(400);
            return ApiResponse.error("MISSING_PARAM", "userId is required",
                    "userId", "/users/ccus/:userid");
        }

        // Optional auth for visibility filtering of server-scoped listings
        String requestingDiscordId = JwtUtils.extractDiscordUserId(req);

        try {
            Map<String, Object> profile = CcuService.getUserListingProfile(targetUserId, requestingDiscordId);
            return ApiResponse.success(profile, "/users/ccus/" + targetUserId, req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve user listing profile",
                    null, "/users/ccus/:userid");
        }
    }

    // -------------------------------------------------------------------------

    private String path(String route) {
        return BASE + route;
    }
}
