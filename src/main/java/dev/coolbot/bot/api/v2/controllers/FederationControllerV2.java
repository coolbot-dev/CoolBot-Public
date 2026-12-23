package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.FederationUtils;
import dev.coolbot.bot.db.objects.Federation;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.services.GuildAuditService;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.services.federation.FederationBridgeRegistry;
import dev.coolbot.bot.services.federation.FederationRelayConfigValidator;
import dev.coolbot.bot.services.federation.FederationRelayService;
import dev.coolbot.bot.services.federation.FederationService;
import dev.coolbot.bot.services.federation.FederationViewService;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class FederationControllerV2 {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();

    public FederationControllerV2() {
        Spark.get(path("/federations/invite-preview"), this::handleInvitePreview);
        Spark.post(path("/guilds/:guildid/federations/accept"), this::handleAccept);
        Spark.get(path("/guilds/:guildid/federations"), this::handleList);
        Spark.post(path("/guilds/:guildid/federations"), this::handleCreate);
        Spark.get(path("/guilds/:guildid/federations/:fedid"), this::handleGetOne);
        Spark.patch(path("/guilds/:guildid/federations/:fedid"), this::handlePatchFederation);
        Spark.post(path("/guilds/:guildid/federations/:fedid/invite/publish"), this::handlePublishInvite);
        Spark.post(path("/guilds/:guildid/federations/:fedid/invite/revoke"), this::handleRevokeInvite);
        Spark.put(path("/guilds/:guildid/federations/:fedid/members/:membergid/roster"), this::handlePutRoster);
        Spark.put(path("/guilds/:guildid/federations/:fedid/members/:membergid/relay"), this::handlePutRelay);
        Spark.post(path("/guilds/:guildid/federations/:fedid/transition"), this::handleTransition);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    private Object[] requireMember(Request req, Response res, String guildId, String endpoint) {
        ParamValidationResult g = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!g.isOk()) {
            res.status(400);
            return new Object[]{ApiResponse.error("VALIDATION_ERROR", g.getError(), "guildid", endpoint, req)};
        }
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            res.status(404);
            return new Object[]{ApiResponse.error("NOT_FOUND", "Guild not found", "guildid", endpoint, req)};
        }
        String userId = ParamValidator.convertUserID(JwtUtils.extractUserId(req));
        ParamValidationResult u = ParamValidator.requireSnowflake(userId, "User ID");
        if (!u.isOk()) {
            res.status(401);
            return new Object[]{ApiResponse.error("UNAUTHORIZED", "User could not be resolved", null, endpoint, req)};
        }
        Member member = guild.getMemberById(userId);
        if (member == null) {
            res.status(403);
            return new Object[]{ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", endpoint, req)};
        }
        return new Object[]{guild, member, userId};
    }

    private boolean rosterManagerOk(Request req, Member member, String guildId) {
        if (member == null || guildId == null) {
            return false;
        }
        return RosterChecks.canCreate(guildId, member);
    }

    private boolean canViewFederations(Request req, Member member, String guildId) {
        if (member == null || guildId == null) {
            return false;
        }
        return RosterChecks.canView(guildId, member);
    }

    private Object handleList(Request req, Response res) {
        String guildId = req.params(":guildid");
        String ep = path("/guilds/:guildid/federations");
        Object[] a = requireMember(req, res, guildId, ep);
        if (a.length == 1) {
            return a[0];
        }
        Member member = (Member) a[1];
        if (!canViewFederations(req, member, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Roster view permission is required", "user", ep, req);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Federation f : FederationUtils.findInvolvingGuild(guildId)) {
            if (!FederationService.guildParticipates(f, guildId)) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", f.getSnowflakeID());
            m.put("title", f.getTitle());
            m.put("status", f.getStatus());
            m.put("mode", f.getMode());
            m.put("hostGuildId", f.getHostGuildId());
            rows.add(m);
        }
        return ApiResponse.success(Map.of("federations", rows), ep, req);
    }

    private Object handleCreate(Request req, Response res) {
        String guildId = req.params(":guildid");
        String ep = path("/guilds/:guildid/federations");
        Object[] a = requireMember(req, res, guildId, ep);
        if (a.length == 1) {
            return a[0];
        }
        Guild guild = (Guild) a[0];
        Member member = (Member) a[1];
        String userId = (String) a[2];
        if (!rosterManagerOk(req, member, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "A roster create or manage role is required", null, ep, req);
        }
        if (!FederationService.hostMayCreateFederation(guildId)) {
            res.status(403);
            return ApiResponse.error("PLAN_UPGRADE_REQUIRED", "Hosting federations requires Pro.", "planTier", ep, req);
        }
        JsonObject body = parseBody(req);
        String mode = body.has("mode") ? body.get("mode").getAsString() : "together";
        if (!"together".equalsIgnoreCase(mode) && !"versus".equalsIgnoreCase(mode)) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "mode must be together or versus", "mode", ep, req);
        }
        Federation f = new Federation();
        f.setSnowflakeID(Federation.newFederationId());
        f.setHostGuildId(guildId);
        f.setMode(mode.toLowerCase());
        f.setTitle(body.has("title") && !body.get("title").isJsonNull() ? body.get("title").getAsString() : null);
        f.setCreatedByUserId(userId);
        f.setStatus("draft");
        Federation.MemberEntry hostRow = new Federation.MemberEntry();
        hostRow.guildId = guildId;
        hostRow.status = "active";
        hostRow.joinedAt = System.currentTimeMillis();
        hostRow.invitedByUserId = userId;
        f.getMemberGuilds().add(hostRow);
        if (body.has("maxSignupsByGuildId") && body.get("maxSignupsByGuildId").isJsonObject()) {
            Map<String, Integer> caps = gson.fromJson(body.get("maxSignupsByGuildId"), new TypeToken<Map<String, Integer>>() {}.getType());
            if (caps != null) {
                f.getMaxSignupsByGuildId().putAll(caps);
            }
        }
        if (body.has("defaultPeerMaxSignups") && !body.get("defaultPeerMaxSignups").isJsonNull()) {
            int v = body.get("defaultPeerMaxSignups").getAsInt();
            if (v >= 1) {
                f.setDefaultPeerMaxSignups(v);
            }
        }
        FederationUtils.save(f);
        audit(guildId, f, userId, "federation_create", Map.of());
        return ApiResponse.success(FederationViewService.buildDetail(f, guildId), ep, req);
    }

    private Object handleGetOne(Request req, Response res) {
        String guildId = req.params(":guildid");
        String fedId = req.params(":fedid");
        String ep = path("/guilds/:guildid/federations/:fedid");
        Object[] a = requireMember(req, res, guildId, ep);
        if (a.length == 1) {
            return a[0];
        }
        Member member = (Member) a[1];
        if (!canViewFederations(req, member, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Roster view permission is required", "user", ep, req);
        }
        Optional<Federation> opt = FederationUtils.findById(fedId);
        if (opt.isEmpty() || !FederationService.guildParticipates(opt.get(), guildId)) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Federation not found", "fedid", ep, req);
        }
        return ApiResponse.success(FederationViewService.buildDetail(opt.get(), guildId), ep, req);
    }

    /** Host-only: merge max signup caps per guild (versus). Values less than 1 remove that guild's cap. */
    private Object handlePatchFederation(Request req, Response res) {
        String guildId = req.params(":guildid");
        String fedId = req.params(":fedid");
        String ep = path("/guilds/:guildid/federations/:fedid");
        JsonObject body = parseBody(req);
        return mutateHost(req, res, guildId, fedId, ep, (f, userId) -> {
            if (!FederationService.hostMayMutateHostedFederation(guildId, f)) {
                return error(res, 403, "FORBIDDEN", "Host plan no longer supports federation management", null, ep, req);
            }
            if (body.has("title")) {
                if (body.get("title").isJsonNull()) {
                    f.setTitle(null);
                } else {
                    String t = body.get("title").getAsString();
                    f.setTitle(t != null && t.isBlank() ? null : t);
                }
            }
            if (body.has("mode") && !body.get("mode").isJsonNull()) {
                String newMode = body.get("mode").getAsString().trim().toLowerCase();
                if (!"together".equals(newMode) && !"versus".equals(newMode)) {
                    return error(res, 400, "VALIDATION_ERROR", "mode must be together or versus", "mode", ep, req);
                }
                if (!"draft".equals(f.getStatus())) {
                    return error(res, 400, "VALIDATION_ERROR", "mode can only be changed while federation is draft", "mode", ep, req);
                }
                String cur = f.getMode() == null ? "" : f.getMode().toLowerCase();
                if (!cur.equals(newMode)) {
                    f.setMode(newMode);
                    if ("together".equals(newMode)) {
                        f.getMaxSignupsByGuildId().clear();
                        f.setDefaultPeerMaxSignups(null);
                    }
                }
            }
            if (body.has("maxSignupsByGuildId") && body.get("maxSignupsByGuildId").isJsonObject()) {
                Map<String, Integer> caps =
                    gson.fromJson(body.get("maxSignupsByGuildId"), new TypeToken<Map<String, Integer>>() {}.getType());
                if (caps != null) {
                    for (Map.Entry<String, Integer> e : caps.entrySet()) {
                        String k = e.getKey();
                        Integer v = e.getValue();
                        if (k == null || k.isBlank()) {
                            continue;
                        }
                        if (v == null || v <= 0) {
                            f.getMaxSignupsByGuildId().remove(k);
                        } else {
                            f.getMaxSignupsByGuildId().put(k, v);
                        }
                    }
                }
            }
            if (body.has("defaultPeerMaxSignups")) {
                if (body.get("defaultPeerMaxSignups").isJsonNull()) {
                    f.setDefaultPeerMaxSignups(null);
                } else {
                    int v = body.get("defaultPeerMaxSignups").getAsInt();
                    if (v < 1) {
                        f.setDefaultPeerMaxSignups(null);
                    } else {
                        f.setDefaultPeerMaxSignups(v);
                    }
                }
            }
            FederationUtils.save(f);
            audit(guildId, f, userId, "federation_patch", Map.of());
            return ApiResponse.success(FederationViewService.buildDetail(f, guildId), ep, req);
        });
    }

    /**
     * Invite preview for dashboard accept flow: authenticated user, token in query (does not require guild context).
     */
    private Object handleInvitePreview(Request req, Response res) {
        String ep = path("/federations/invite-preview");
        String userId = ParamValidator.convertUserID(JwtUtils.extractUserId(req));
        ParamValidationResult u = ParamValidator.requireSnowflake(userId, "User ID");
        if (!u.isOk()) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", u.getError(), null, ep, req);
        }
        String token = req.queryParams("token");
        if (token == null || token.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "token query parameter is required", "token", ep, req);
        }
        Optional<Federation> opt = FederationUtils.findByInviteToken(token.trim());
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Invalid or revoked invite token", "token", ep, req);
        }
        Federation f = opt.get();
        if (!"inviting".equals(f.getStatus())) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "This federated operation is not accepting invites right now", "status", ep, req);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", f.getSnowflakeID());
        payload.put("title", f.getTitle());
        payload.put("mode", f.getMode());
        payload.put("status", f.getStatus());
        payload.put("hostGuildId", f.getHostGuildId());
        payload.put("maxSignupsByGuildId", new LinkedHashMap<>(f.getMaxSignupsByGuildId()));
        payload.put("defaultPeerMaxSignups", f.getDefaultPeerMaxSignups());
        Guild hostGuild = Bot.jda != null && f.getHostGuildId() != null ? Bot.jda.getGuildById(f.getHostGuildId()) : null;
        Map<String, Object> hostGuildOut = new LinkedHashMap<>();
        if (hostGuild != null) {
            hostGuildOut.put("name", hostGuild.getName());
            String icon = hostGuild.getIconUrl();
            if (icon != null) {
                hostGuildOut.put("iconUrl", icon);
            }
        }
        payload.put("hostGuild", hostGuildOut);
        return ApiResponse.success(payload, ep, req);
    }

    private Object handleAccept(Request req, Response res) {
        String guildId = req.params(":guildid");
        String ep = path("/guilds/:guildid/federations/accept");
        Object[] a = requireMember(req, res, guildId, ep);
        if (a.length == 1) {
            return a[0];
        }
        Member member = (Member) a[1];
        String userId = (String) a[2];
        if (!rosterManagerOk(req, member, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "A roster create or manage role is required", null, ep, req);
        }
        JsonObject body = parseBody(req);
        if (!body.has("token") || body.get("token").isJsonNull()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "token is required", "token", ep, req);
        }
        String token = body.get("token").getAsString();
        Optional<Federation> opt = FederationUtils.findByInviteToken(token);
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Invalid or revoked invite token", "token", ep, req);
        }
        Federation f = opt.get();
        if (!"inviting".equals(f.getStatus())) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Federation is not accepting invites", "status", ep, req);
        }
        if (guildId.equals(f.getHostGuildId())) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Host guild cannot accept its own invite", "guildid", ep, req);
        }
        boolean exists = f.getMemberGuilds().stream().anyMatch(m -> guildId.equals(m.guildId));
        if (!exists) {
            Federation.MemberEntry row = new Federation.MemberEntry();
            row.guildId = guildId;
            row.status = "active";
            row.joinedAt = System.currentTimeMillis();
            row.invitedByUserId = userId;
            f.getMemberGuilds().add(row);
            Integer peerCap = f.getDefaultPeerMaxSignups();
            if (peerCap != null && peerCap >= 1 && !f.getMaxSignupsByGuildId().containsKey(guildId)) {
                f.getMaxSignupsByGuildId().put(guildId, peerCap);
            }
        }
        FederationUtils.save(f);
        audit(guildId, f, userId, "federation_accept", Map.of());
        audit(f.getHostGuildId(), f, userId, "federation_accept_partner", Map.of("partnerGuildId", guildId));
        return ApiResponse.success(FederationViewService.buildDetail(f, guildId), ep, req);
    }

    private Object handlePublishInvite(Request req, Response res) {
        String guildId = req.params(":guildid");
        String fedId = req.params(":fedid");
        String ep = path("/guilds/:guildid/federations/:fedid/invite/publish");
        return mutateHost(req, res, guildId, fedId, ep, (f, userId) -> {
            if (!FederationService.hostMayMutateHostedFederation(guildId, f)) {
                return error(res, 403, "FORBIDDEN", "Host plan no longer supports federation management", null, ep, req);
            }
            if ("draft".equals(f.getStatus())) {
                f.setStatus("inviting");
                f.setInviteToken(FederationService.newInviteToken());
                FederationUtils.save(f);
                audit(guildId, f, userId, "federation_invite_publish", Map.of());
                return ApiResponse.success(FederationViewService.buildDetail(f, guildId), ep, req);
            }
            if ("inviting".equals(f.getStatus())) {
                String tok = f.getInviteToken();
                if (tok != null && !tok.isBlank()) {
                    return error(res, 400, "VALIDATION_ERROR", "Invite token is already active; revoke it first to rotate", "inviteToken", ep, req);
                }
                f.setInviteToken(FederationService.newInviteToken());
                FederationUtils.save(f);
                audit(guildId, f, userId, "federation_invite_publish", Map.of());
                return ApiResponse.success(FederationViewService.buildDetail(f, guildId), ep, req);
            }
            return error(res, 400, "VALIDATION_ERROR", "Invite can only be published from draft or inviting (no token) state", "status", ep, req);
        });
    }

    private Object handleRevokeInvite(Request req, Response res) {
        String guildId = req.params(":guildid");
        String fedId = req.params(":fedid");
        String ep = path("/guilds/:guildid/federations/:fedid/invite/revoke");
        return mutateHost(req, res, guildId, fedId, ep, (f, userId) -> {
            if (!FederationService.hostMayMutateHostedFederation(guildId, f)) {
                return error(res, 403, "FORBIDDEN", "Host plan no longer supports federation management", null, ep, req);
            }
            f.setInviteToken(null);
            FederationUtils.save(f);
            audit(guildId, f, userId, "federation_invite_revoke", Map.of());
            return ApiResponse.success(FederationViewService.buildDetail(f, guildId), ep, req);
        });
    }

    private Object handlePutRoster(Request req, Response res) {
        String guildId = req.params(":guildid");
        String fedId = req.params(":fedid");
        String memberGid = req.params(":membergid");
        String ep = path("/guilds/:guildid/federations/:fedid/members/:membergid/roster");
        Object[] a = requireMember(req, res, guildId, ep);
        if (a.length == 1) {
            return a[0];
        }
        Member member = (Member) a[1];
        String userId = (String) a[2];
        if (!rosterManagerOk(req, member, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "A roster create or manage role is required", null, ep, req);
        }
        if (!guildId.equals(memberGid)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Roster link must be updated from that guild's context", "membergid", ep, req);
        }
        Optional<Federation> opt = FederationUtils.findById(fedId);
        if (opt.isEmpty() || !FederationService.guildParticipates(opt.get(), guildId)) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Federation not found", "fedid", ep, req);
        }
        Federation f = opt.get();
        if ("read_only".equals(f.getStatus())) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Federation is read-only after host plan change", "status", ep, req);
        }
        if (!f.allowsRosterLinkMutations()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Roster linking is only allowed while federation is in progress", "status", ep, req);
        }
        JsonObject body = parseBody(req);
        boolean unlink = !body.has("rosterId")
            || body.get("rosterId").isJsonNull()
            || (body.get("rosterId").isJsonPrimitive() && body.get("rosterId").getAsString().isBlank());
        if (unlink) {
            f.getLinkedRosters().remove(memberGid);
            FederationUtils.save(f);
            audit(guildId, f, userId, "federation_roster_unlink", Map.of());
            return ApiResponse.success(FederationViewService.buildDetail(f, guildId), ep, req);
        }
        String rosterId = body.get("rosterId").getAsString();
        ParamValidationResult rc = ParamValidator.requireRosterId(rosterId, "Roster ID");
        if (!rc.isOk()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", rc.getError(), "rosterId", ep, req);
        }
        Optional<Roster> rOpt = DBUtils.findRosterByID(rosterId);
        if (rOpt.isEmpty() || !guildId.equals(rOpt.get().getGuildID())) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Roster not in this guild", "rosterId", ep, req);
        }
        f.getLinkedRosters().put(memberGid, rosterId);
        FederationUtils.save(f);
        audit(guildId, f, userId, "federation_roster_link", Map.of("rosterId", rosterId));
        return ApiResponse.success(FederationViewService.buildDetail(f, guildId), ep, req);
    }

    private Object handlePutRelay(Request req, Response res) {
        String guildId = req.params(":guildid");
        String fedId = req.params(":fedid");
        String memberGid = req.params(":membergid");
        String ep = path("/guilds/:guildid/federations/:fedid/members/:membergid/relay");
        Object[] a = requireMember(req, res, guildId, ep);
        if (a.length == 1) {
            return a[0];
        }
        Member member = (Member) a[1];
        String userId = (String) a[2];
        if (!rosterManagerOk(req, member, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "A roster create or manage role is required", null, ep, req);
        }
        if (!guildId.equals(memberGid)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Relay config must be updated from that guild's context", "membergid", ep, req);
        }
        Optional<Federation> opt = FederationUtils.findById(fedId);
        if (opt.isEmpty() || !FederationService.guildParticipates(opt.get(), guildId)) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Federation not found", "fedid", ep, req);
        }
        Federation f = opt.get();
        Federation.GuildRelayBundle bundle = req.body() != null && !req.body().isBlank()
            ? gson.fromJson(req.body(), Federation.GuildRelayBundle.class)
            : new Federation.GuildRelayBundle();
        if (bundle == null) {
            bundle = new Federation.GuildRelayBundle();
        }
        String relayErr = FederationRelayConfigValidator.validateBundle(f, memberGid, bundle);
        if (relayErr != null) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", relayErr, "relay", ep, req);
        }
        f.getRelayByGuildId().put(memberGid, bundle);
        FederationUtils.save(f);
        audit(guildId, f, userId, "federation_relay_update", Map.of());
        return ApiResponse.success(FederationViewService.buildDetail(f, guildId), ep, req);
    }

    private Object handleTransition(Request req, Response res) {
        String guildId = req.params(":guildid");
        String fedId = req.params(":fedid");
        String ep = path("/guilds/:guildid/federations/:fedid/transition");
        Object[] a = requireMember(req, res, guildId, ep);
        if (a.length == 1) {
            return a[0];
        }
        Member member = (Member) a[1];
        String userId = (String) a[2];
        if (!rosterManagerOk(req, member, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "A roster create or manage role is required", null, ep, req);
        }
        Optional<Federation> opt = FederationUtils.findById(fedId);
        if (opt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Federation not found", "fedid", ep, req);
        }
        Federation f = opt.get();
        if (!guildId.equals(f.getHostGuildId())) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Only the host guild can transition federation state", null, ep, req);
        }
        JsonObject body = parseBody(req);
        if (!body.has("action") || body.get("action").isJsonNull()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "action is required", "action", ep, req);
        }
        String action = body.get("action").getAsString().trim().toLowerCase();
        return switch (action) {
            case "activate" -> doActivate(res, ep, req, f, userId, guildId);
            case "complete" -> doComplete(res, ep, req, f, userId, guildId);
            case "cancel" -> doCancel(res, ep, req, f, userId, guildId);
            default -> {
                res.status(400);
                yield ApiResponse.error("VALIDATION_ERROR", "Unknown action", "action", ep, req);
            }
        };
    }

    private Object doActivate(Response res, String ep, Request req, Federation f, String userId, String hostGuildId) {
        if (!FederationService.hostMayMutateHostedFederation(hostGuildId, f)) {
            return error(res, 403, "FORBIDDEN", "Host plan no longer supports activating federations", null, ep, req);
        }
        if (!"inviting".equals(f.getStatus()) && !"draft".equals(f.getStatus())) {
            return error(res, 400, "VALIDATION_ERROR", "Only draft or inviting federations can be activated", "status", ep, req);
        }
        Set<String> participants = participantGuildIds(f);
        if (participants.size() < 2) {
            return error(res, 400, "VALIDATION_ERROR", "At least two guilds are required to activate", "members", ep, req);
        }
        for (String gid : participants) {
            String rid = f.getLinkedRosters().get(gid);
            if (rid == null || rid.isBlank()) {
                return error(res, 400, "VALIDATION_ERROR", "Every guild must link a roster before activation (missing for " + gid + ")", "linkedRosters", ep, req);
            }
            Optional<Roster> rOpt = DBUtils.findRosterByID(rid);
            if (rOpt.isEmpty() || rOpt.get().isDraft()) {
                return error(res, 400, "VALIDATION_ERROR", "Linked roster must be published (not draft) for guild " + gid, "rosterId", ep, req);
            }
        }
        long now = System.currentTimeMillis();
        f.setStatus("active");
        f.setActiveStartedAt(now);
        f.setBridgeEndsAt(now + Federation.BRIDGE_WINDOW_MINUTES * 60_000L);
        FederationUtils.save(f);
        FederationBridgeRegistry.register(f);
        FederationRelayService.announceFederationActivated(f, userId);
        audit(hostGuildId, f, userId, "federation_activate", Map.of());
        for (String gid : participants) {
            if (!gid.equals(hostGuildId)) {
                audit(gid, f, userId, "federation_activate_notice", Map.of());
            }
        }
        return ApiResponse.success(FederationViewService.buildDetail(f, hostGuildId), ep, req);
    }

    private Object doComplete(Response res, String ep, Request req, Federation f, String userId, String hostGuildId) {
        if (!hostGuildId.equals(f.getHostGuildId())) {
            return error(res, 403, "FORBIDDEN", "Only host can complete", null, ep, req);
        }
        if ("completed".equals(f.getStatus()) || "cancelled".equals(f.getStatus())) {
            return error(res, 400, "VALIDATION_ERROR", "Already terminal", "status", ep, req);
        }
        f.setStatus("completed");
        f.setCompletedAt(System.currentTimeMillis());
        FederationUtils.save(f);
        FederationBridgeRegistry.unregister(f.getSnowflakeID());
        audit(hostGuildId, f, userId, "federation_complete", Map.of());
        return ApiResponse.success(FederationViewService.buildDetail(f, hostGuildId), ep, req);
    }

    private Object doCancel(Response res, String ep, Request req, Federation f, String userId, String hostGuildId) {
        if (!hostGuildId.equals(f.getHostGuildId())) {
            return error(res, 403, "FORBIDDEN", "Only host can cancel", null, ep, req);
        }
        if ("completed".equals(f.getStatus()) || "cancelled".equals(f.getStatus())) {
            return error(res, 400, "VALIDATION_ERROR", "Already terminal", "status", ep, req);
        }
        f.setStatus("cancelled");
        f.setCancelledAt(System.currentTimeMillis());
        FederationUtils.save(f);
        FederationBridgeRegistry.unregister(f.getSnowflakeID());
        audit(hostGuildId, f, userId, "federation_cancel", Map.of());
        return ApiResponse.success(FederationViewService.buildDetail(f, hostGuildId), ep, req);
    }

    private Set<String> participantGuildIds(Federation f) {
        Set<String> ids = new LinkedHashSet<>();
        if (f.getHostGuildId() != null) {
            ids.add(f.getHostGuildId());
        }
        for (Federation.MemberEntry m : f.getMemberGuilds()) {
            if (m.guildId != null && !"declined".equals(m.status) && !"left".equals(m.status)) {
                ids.add(m.guildId);
            }
        }
        return ids;
    }

    @FunctionalInterface
    private interface HostMutation {
        Object apply(Federation f, String userId);
    }

    private Object mutateHost(Request req, Response res, String guildId, String fedId, String ep, HostMutation fn) {
        Object[] a = requireMember(req, res, guildId, ep);
        if (a.length == 1) {
            return a[0];
        }
        Member member = (Member) a[1];
        String userId = (String) a[2];
        if (!rosterManagerOk(req, member, guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "A roster create or manage role is required", null, ep, req);
        }
        Optional<Federation> opt = FederationUtils.findById(fedId);
        if (opt.isEmpty() || !guildId.equals(opt.get().getHostGuildId())) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Federation not found", "fedid", ep, req);
        }
        return fn.apply(opt.get(), userId);
    }

    private static JsonObject parseBody(Request req) {
        if (req.body() == null || req.body().isBlank()) {
            return new JsonObject();
        }
        return gson.fromJson(req.body(), JsonObject.class);
    }

    private static Object error(Response res, int code, String err, String msg, String field, String ep, Request req) {
        res.status(code);
        return ApiResponse.error(err, msg, field, ep, req);
    }

    private void audit(String guildId, Federation f, String userId, String action, Map<String, Object> meta) {
        Map<String, Object> m = new LinkedHashMap<>(meta);
        m.put("federationId", f.getSnowflakeID());
        GuildAuditService.record(
            guildId,
            "federation",
            f.getSnowflakeID(),
            f.getTitle(),
            action,
            userId,
            "user",
            "api_v2",
            List.of(),
            m
        );
    }
}
