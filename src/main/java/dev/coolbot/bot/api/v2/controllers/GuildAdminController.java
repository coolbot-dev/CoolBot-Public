package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.*;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.*;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.dbutils.*;
import dev.coolbot.bot.db.objects.*;
import dev.coolbot.bot.managers.guild.features.*;
import dev.coolbot.bot.services.GuildAdminSettings;
import dev.coolbot.bot.services.GuildAuditService;
import dev.coolbot.bot.services.analytics.AnalyticsConfigService;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.*;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import org.bson.Document;
import org.bson.conversions.Bson;
import spark.*;
import java.util.*;
import static com.mongodb.client.model.Filters.*;
import static com.mongodb.client.model.Updates.*;

/** Additive administration endpoints. Existing settings routes and response shapes remain available. */
public final class GuildAdminController {
    private static final String ROOT = "/api/v2/guilds/:guildid/admin/:section";
    private static final Gson GSON = GsonUtils.getGson();
    private static final Set<String> SECTIONS = Set.of("general", "features", "timeline", "nicknames", "tags", "sync", "grants", "reaction-roles", "reports", "history", "backup", "export");

    public GuildAdminController() {
        Spark.get(ROOT, (req, res) -> handle(req, res, false));
        Spark.patch(ROOT, (req, res) -> handle(req, res, true));
        Spark.get("/api/v2/guilds/:guildid/admin/export/:jobid/download", this::downloadExport);
    }

    private Object handle(Request req, Response res, boolean write) {
        res.type("application/json");
        try {
            String guildId = req.params(":guildid"), section = req.params(":section");
            if (!SECTIONS.contains(section)) return failure(res, 404, "NOT_FOUND", "Settings section not found");
            String actor = JwtUtils.extractDiscordUserId(req);
            if (actor == null) return failure(res, 401, "UNAUTHORIZED", "Sign in to continue");
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) return failure(res, 404, "NOT_FOUND", "Guild not found");
            Member member = guild.getMemberById(actor);
            if (!Authz.canManageServer(member)) return failure(res, 403, "FORBIDDEN", "Manage Server permission is required");
            if (section.equals("export")) return export(req, res, guild, member, write);
            Document raw = guildDocument(guildId);
            Object before = read(guild, section, raw);
            List<String> warnings = new ArrayList<>();
            if (write) {
                if (section.equals("backup") || section.equals("history")) throw new IllegalArgumentException("This section is read only");
                if (req.body() == null || req.body().length() > 300_000) throw new IllegalArgumentException("Request is too large");
                JsonElement parsed = JsonParser.parseString(req.body());
                if (!parsed.isJsonObject()) throw new IllegalArgumentException("Request body must be a JSON object");
                JsonObject body = parsed.getAsJsonObject();
                if (!revision(section, before).equals(string(body, "expectedRevision")))
                    return failure(res, 409, "CONFLICT", "Settings changed since you loaded this page. Reload to review the latest values; your draft has been kept.");
                warnings.addAll(apply(guild, member, section, raw, body));
                Object after = read(guild, section, guildDocument(guildId));
                if (!section.equals("sync") && !section.equals("grants")) {
                    GuildAuditService.record(guildId, "guild_config", section, section, "updated", actor,
                        "user", "dashboard_api", GuildAuditService.diffSimpleFields(before, after, auditFields(section)), Map.of("section", section));
                    if (Set.of("general", "features", "timeline", "reports").contains(section)) {
                        try {
                            Bot.database.getCollection("guild_settings_history").insertOne(new Document("guildId", guildId)
                                .append("section", section).append("actorId", actor).append("createdAt", System.currentTimeMillis())
                                .append("before", toDocument(before)).append("after", toDocument(after)));
                        } catch (Exception e) { warnings.add("Settings saved, but the history entry could not be recorded."); }
                    }
                }
                RealtimeEvents.publishGuildConfigSaved(guildId, actor);
                before = after;
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("settings", before);
            payload.put("revision", revision(section, before));
            payload.put("warnings", warnings);
            payload.put("channels", guild.getChannels().stream().map(c -> Map.of("id", c.getId(), "name", c.getName(), "type", c.getType().name())).toList());
            payload.put("roles", guild.getRoles().stream().filter(r -> !r.isPublicRole()).map(r -> Map.of("id", r.getId(), "name", r.getName())).toList());
            return ApiResponse.success(payload, ROOT, req);
        } catch (IllegalArgumentException | JsonParseException e) {
            dev.coolbot.bot.utils.Log.warn("Guild admin settings validation failed guild=" + req.params(":guildid")
                + " section=" + req.params(":section") + " message=" + e.getMessage() + " body=" + req.body());
            return failure(res, 400, "VALIDATION_ERROR", e.getMessage());
        } catch (ConcurrentModificationException e) { return failure(res, 409, "CONFLICT", "Settings changed. Reload before saving again.");
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.warn("Guild admin settings failed guild=" + req.params(":guildid")
                + " section=" + req.params(":section") + " message=" + e.getMessage() + " body=" + req.body());
            dev.coolbot.bot.utils.Log.logStackTrace(e);
            return failure(res, 500, "SAVE_FAILED", "The operation did not complete. Reload to check the current state before retrying.");
        }
    }

    private static String[] auditFields(String section) {
        return switch (section) {
            case "features" -> new String[]{"features", "vcManagerRoutes"};
            case "general" -> new String[]{"prefix", "botNotificationsChannelId"};
            case "timeline" -> new String[]{"ignoredChannelIds"};
            case "reports" -> new String[]{"enabled", "channelId", "intervalDays"};
            default -> new String[]{"items"};
        };
    }

    private static String revision(String section, Object values) {
        JsonElement tree = GSON.toJsonTree(values);
        if (section.equals("tags")) tree.getAsJsonObject().getAsJsonObject("items").entrySet()
            .forEach(entry -> entry.getValue().getAsJsonObject().remove("usages"));
        return GuildAdminSettings.revision(tree);
    }

    private Document guildDocument(String id) {
        GuildsUtils.findGuildByID(id);
        Document doc = Bot.database.getCollection("guilds").find(eq("snowflakeID", id)).first();
        if (doc == null) throw new IllegalStateException("Guild settings unavailable");
        return doc;
    }

    private Object read(Guild guild, String section, Document raw) {
        GuildConfig config = GuildAdminSettings.detached(raw);
        return switch (section) {
            case "features" -> featureView(config);
            case "general" -> new Document("prefix", config.getPrefix()).append("botNotificationsChannelId", config.getBotNotificationsChannelId());
            case "timeline" -> Map.of("ignoredChannelIds", config.getStorage("timeline-ignored").keySet());
            case "nicknames" -> Map.of("items", config.autoNick == null ? Map.of() : config.autoNick);
            case "tags" -> Map.of("items", config.getTagMap());
            case "sync" -> syncView(config);
            case "grants" -> Map.of("items", config.getAuthTokens().stream().filter(Objects::nonNull).map(t -> Map.of(
                "handle", GuildAdminSettings.revision(t.getId()), "label", dev.coolbot.bot.utils.GeneralUtils.censorString(t.getId()),
                "types", t.getAuthorizedTypes(), "remaining", t.getUsesLeft(), "enabled", t.canUse())).toList());
            case "reaction-roles" -> Map.of("items", reactionPanels(guild));
            case "reports" -> reportView(guild.getId());
            case "history" -> Map.of("items", Bot.database.getCollection("guild_settings_history").find(eq("guildId", guild.getId()))
                .sort(new Document("createdAt", -1)).limit(100).projection(new Document("_id", 0)).into(new ArrayList<>()));
            case "backup" -> backup(guild, config);
            default -> throw new IllegalArgumentException("Unknown section");
        };
    }

    private Document featureView(GuildConfig config) {
        Map<GuildFeatureType, GuildFeature> byType = new EnumMap<>(GuildFeatureType.class);
        if (config.getFeatures() != null) for (GuildFeature feature : config.getFeatures()) if (feature.type != null) byType.put(feature.type, feature);
        List<GuildFeature> features = new ArrayList<>();
        for (GuildFeatureType type : GuildFeatureType.values()) {
            GuildFeature saved = byType.get(type);
            GuildFeature feature = new GuildFeature(type.name(), new LinkedHashSet<>());
            feature.enabled = saved != null && saved.enabled;
            for (FeatureOption definition : type.options()) {
                FeatureOption option = definition.copy();
                if (saved != null) {
                    FeatureOption old = saved.getOption(definition.name);
                    if (!old.name.equals("unknown")) option.setValue(old.getValues().toArray(String[]::new));
                }
                feature.setOption(option);
            }
            features.add(feature);
        }
        config.setFeatures(new LinkedHashSet<>(features));
        return new Document("features", features).append("vcManagerRoutes", config.getVCManagerRoutes());
    }

    private Document syncView(GuildConfig config) {
        if (config.syncConfig == null) config.syncConfig = new dev.coolbot.bot.managers.guild.guildsync.GuildSyncConfig();
        List<Document> subscriptions = new ArrayList<>();
        config.syncConfig.channelsSyncFrom.forEach((source, pass) -> {
            String[] ids = source.split(":");
            if (ids.length == 2) subscriptions.add(new Document("sourceGuildId", ids[0]).append("sourceChannelId", ids[1])
                .append("destinationChannelId", config.syncConfig.whereToSyncChannels.get(ids[1])));
        });
        return new Document("sources", config.syncConfig.enabledSyncChannels.keySet()).append("subscriptions", subscriptions);
    }

    private Document reportView(String id) {
        AnalyticsConfigService service = new AnalyticsConfigService();
        service.refresh(id);
        AnalyticsConfig cfg = service.get(id);
        return new Document("enabled", cfg.isScheduledAnalyticsReportEnabled()).append("channelId", cfg.getScheduledAnalyticsReportChannelId())
            .append("intervalDays", cfg.getScheduledAnalyticsReportIntervalDays());
    }

    private List<Document> reactionPanels(Guild guild) {
        List<String> channels = guild.getTextChannels().stream().map(TextChannel::getId).toList();
        return Bot.database.getCollection("reactionroles").find(or(eq("guildId", guild.getId()), in("channelSnowflakeID", channels)))
            .projection(new Document("_id", 0)).limit(500).into(new ArrayList<>());
    }

    private Document backup(Guild guild, GuildConfig config) {
        JsonObject tags = GSON.toJsonTree(config.getTagMap()).getAsJsonObject();
        tags.entrySet().forEach(entry -> entry.getValue().getAsJsonObject().remove("usages"));
        Document sections = new Document("general", read(guild, "general", toDocument(config)))
            .append("features", featureView(config)).append("timeline", Map.of("ignoredChannelIds", config.getStorage("timeline-ignored").keySet()))
            .append("tags", tags).append("nicknames", config.autoNick).append("reports", reportView(guild.getId()))
            .append("reaction-roles", reactionPanels(guild));
        for (String collection : List.of("analytics_config", "roster_vote_config", "roster_vote_board_config", "roster_showcase_config", "rsi_compare_config", "guild_ai_configs")) {
            Document doc = Bot.database.getCollection(collection).find(eq("snowflakeID", guild.getId())).first();
            if (doc != null) {
                doc.remove("_id"); doc.remove("usageStats"); doc.remove("lastModelSync"); doc.remove("lastScheduledAnalyticsReportAt");
                for (String runtime : List.of("storedHtml", "storedHtmlAt", "storedRoster", "storedRosterAt", "lastSuccessfulRunAt", "updatedAtMs", "lastUpdated")) doc.remove(runtime);
                if (collection.equals("roster_vote_board_config")) doc.remove("messageId");
                sections.put(collection, doc);
            }
        }
        sections.put("lifecycle", config.getStorage("lifecycle"));
        return new Document("schema", "coolbot-guild-settings").append("schemaVersion", 1).append("guildId", guild.getId())
            .append("exportedAt", System.currentTimeMillis()).append("sections", sections)
            .append("excluded", List.of("authorization tokens", "channel sync passwords", "runtime counters and publication state"));
    }

    private List<String> apply(Guild guild, Member actor, String section, Document raw, JsonObject body) throws Exception {
        GuildConfig config = GuildAdminSettings.detached(raw);
        if (!body.has("values") || !body.get("values").isJsonObject()) throw new IllegalArgumentException("values must be a JSON object");
        JsonObject values = body.getAsJsonObject("values");
        String action = string(body, "action");
        Set<String> actions = switch (section) {
            case "sync" -> Set.of("open", "close", "follow", "unfollow");
            case "tags", "nicknames" -> Set.of("upsert", "remove");
            case "grants" -> Set.of("register", "remove");
            case "reaction-roles" -> Set.of("upsert", "remove", "remove-binding");
            default -> Set.of("save");
        };
        if (!actions.contains(action)) throw new IllegalArgumentException("Unknown action for this settings section");
        List<String> warnings = new ArrayList<>();
        switch (section) {
            case "features" -> {
                GuildConfig input = GSON.fromJson(values, GuildConfig.class);
                Set<GuildFeature> normalized = GuildAdminSettings.normalizeFeatures(guild, input.getFeatures());
                List<dev.coolbot.bot.utils.VCManagerRouteSupport.Route> routes = input.getStoredVCManagerRoutes();
                Set<String> joins = new HashSet<>();
                for (var route : routes) {
                    if (route == null || guild.getVoiceChannelById(route.joinChannelId()) == null || guild.getCategoryById(route.categoryId()) == null || !joins.add(route.joinChannelId()))
                        throw new IllegalArgumentException("VC routes need unique voice channels and valid categories");
                    if (!guild.getSelfMember().hasPermission(guild.getCategoryById(route.categoryId()), Permission.MANAGE_CHANNEL))
                        throw new IllegalArgumentException("Bot needs Manage Channels in each VC route category");
                }
                GuildAdminSettings.validateRequired(guild, normalized, routes);
                Map<GuildFeatureType, Boolean> previous = new EnumMap<>(GuildFeatureType.class);
                if (config.getFeatures() != null) config.getFeatures().forEach(f -> previous.put(f.type, f.enabled));
                config.setFeatures(normalized); config.setVCManagerRoutes(routes);
                save(config);
                for (GuildFeature feature : normalized) {
                    if (previous.getOrDefault(feature.type, false) != feature.enabled) {
                        var callback = feature.enabled ? feature.type.getOnEnable() : feature.type.getOnDisable();
                        if (callback != null) {
                            try { callback.accept(guild); warnings.add(feature.getName() + ": Discord resource changes have been requested; check the feature before use."); }
                            catch (Exception e) { warnings.add(feature.getName() + ": settings saved, but Discord setup failed. Check bot permissions and retry the feature setup."); }
                        }
                    }
                }
                if (Bot.guildManagers.get(guild.getId()) != null) {
                    try { Bot.guildManagers.get(guild.getId()).addGuildSpecificCommands(); }
                    catch (Exception e) { warnings.add("Settings saved, but command registration needs to be retried."); }
                }
                return warnings;
            }
            case "general" -> {
                only(values, "prefix", "botNotificationsChannelId");
                if (values.has("prefix")) {
                    String prefix = string(values, "prefix");
                    if (prefix.isBlank() || prefix.length() > 16 || prefix.chars().anyMatch(Character::isWhitespace)) throw new IllegalArgumentException("Prefix must be 1–16 characters without spaces");
                    config.setPrefix(prefix);
                }
                if (values.has("botNotificationsChannelId")) {
                    String id = nullable(values, "botNotificationsChannelId");
                    if (id != null) textChannel(guild, id);
                    config.setBotNotificationsChannelId(id);
                }
            }
            case "timeline" -> {
                only(values, "ignoredChannelIds");
                if (!values.has("ignoredChannelIds") || !values.get("ignoredChannelIds").isJsonArray()) throw new IllegalArgumentException("ignoredChannelIds must be an array");
                JsonArray ids = values.getAsJsonArray("ignoredChannelIds");
                if (ids == null || ids.size() > 500) throw new IllegalArgumentException("Provide up to 500 voice channels");
                Map<String, Object> ignored = new LinkedHashMap<>();
                for (JsonElement item : ids) {
                    var channel = guild.getVoiceChannelById(item.getAsString());
                    if (channel == null) throw new IllegalArgumentException("Choose voice channels from this guild");
                    ignored.put(channel.getId(), channel.getName());
                }
                config.setStorage("timeline-ignored", ignored);
            }
            case "tags" -> {
                String name = string(values, "name");
                if (!name.matches("[\\p{L}\\p{N}_-]{1,32}")) throw new IllegalArgumentException("Tag names need 1–32 letters, numbers, underscores or hyphens");
                Map<String, Tag> tags = new LinkedHashMap<>(config.getTagMap());
                if (action.equals("remove")) tags.remove(name);
                else {
                    String content = string(values, "content"), title = nullable(values, "title");
                    if (content.isBlank() || content.length() > 4000 || (title != null && title.length() > 256)) throw new IllegalArgumentException("Tags need content up to 4,000 characters and a title up to 256 characters");
                    Tag old = tags.get(name);
                    String ownerId = nullable(values, "ownerId");
                    if (ownerId != null && guild.retrieveMemberById(ownerId).complete() == null) throw new IllegalArgumentException("Tag owner must be a guild member");
                    Tag tag = new Tag(ownerId != null ? ownerId : old != null ? old.ownerID : actor.getId(), name, title, content);
                    tag.usages = old == null ? 0 : old.usages;
                    tags.put(name, tag);
                }
                config.setTagMap(tags);
            }
            case "nicknames" -> {
                String userId = string(values, "userId");
                if (!userId.matches("[0-9]{17,20}")) throw new IllegalArgumentException("Enter a Discord member ID");
                if (config.autoNick == null) config.autoNick = new HashMap<>();
                if (action.equals("remove")) config.autoNick.remove(userId);
                else {
                    String nickname = string(values, "nickname");
                    if (nickname.isBlank() || nickname.length() > 32) throw new IllegalArgumentException("Nickname must be 1–32 characters");
                    Member target = guild.retrieveMemberById(userId).complete();
                    if (!guild.getSelfMember().hasPermission(Permission.NICKNAME_MANAGE) || !guild.getSelfMember().canInteract(target) || (!actor.isOwner() && !actor.canInteract(target)))
                        throw new IllegalArgumentException("Bot and administrator must be able to manage this member");
                    target.modifyNickname(nickname).complete();
                    config.autoNick.put(userId, nickname);
                }
            }
            case "sync" -> updateSync(guild, config, action, values);
            case "grants" -> {
                if (action.equals("remove")) {
                    String handle = string(values, "handle");
                    String tokenId = config.getAuthTokens().stream().filter(Objects::nonNull).filter(t -> GuildAdminSettings.revision(t.getId()).equals(handle)).map(AuthToken::getId).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Grant not found"));
                    config.removeAuthTokenByID(tokenId);
                } else {
                    AuthToken token = FeatureAuthUtils.findFeatureAuth(string(values, "token"));
                    if (token == null || !token.canUse()) throw new IllegalArgumentException("Token is invalid, disabled or exhausted");
                    config.addAuthToken(token);
                    return warnings;
                }
            }
            case "reaction-roles" -> { updateReaction(guild, actor, action, values); return warnings; }
            case "reports" -> {
                only(values, "enabled", "channelId", "intervalDays");
                if (!values.has("enabled") || !values.get("enabled").isJsonPrimitive() || !values.get("enabled").getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("enabled must be a boolean");
                boolean enabled = values.get("enabled").getAsBoolean();
                String channelId = nullable(values, "channelId");
                int interval = integer(values, "intervalDays");
                if (interval < 1 || interval > 90) throw new IllegalArgumentException("Report interval must be 1–90 days");
                if (enabled && channelId == null) throw new IllegalArgumentException("Choose a report channel");
                if (channelId != null) textChannel(guild, channelId);
                AnalyticsConfigService service = new AnalyticsConfigService();
                service.get(guild.getId());
                MongoCollection<Document> coll = Bot.database.getCollection("analytics_config");
                Document previous = coll.find(eq("snowflakeID", guild.getId())).first();
                if (previous == null) throw new IllegalStateException("Analytics configuration unavailable");
                Document previousView = new Document("enabled", previous.getBoolean("scheduledAnalyticsReportEnabled", false))
                    .append("channelId", previous.getString("scheduledAnalyticsReportChannelId"))
                    .append("intervalDays", previous.getInteger("scheduledAnalyticsReportIntervalDays", 7));
                if (!revision("reports", previousView).equals(string(body, "expectedRevision"))) throw new ConcurrentModificationException();
                List<Bson> filters = new ArrayList<>(List.of(eq("snowflakeID", guild.getId())));
                for (String field : List.of("scheduledAnalyticsReportEnabled", "scheduledAnalyticsReportChannelId", "scheduledAnalyticsReportIntervalDays")) filters.add(previous.containsKey(field) ? eq(field, previous.get(field)) : exists(field, false));
                if (coll.updateOne(and(filters), combine(set("scheduledAnalyticsReportEnabled", enabled), set("scheduledAnalyticsReportChannelId", channelId), set("scheduledAnalyticsReportIntervalDays", interval), set("updatedAt", java.time.Instant.now().toString()))).getMatchedCount() != 1)
                    throw new ConcurrentModificationException();
                service.refresh(guild.getId());
                return warnings;
            }
            default -> throw new IllegalArgumentException("Unsupported section");
        }
        save(config);
        return warnings;
    }

    private void updateSync(Guild guild, GuildConfig config, String action, JsonObject values) {
        if (config.syncConfig == null) config.syncConfig = new dev.coolbot.bot.managers.guild.guildsync.GuildSyncConfig();
        if (action.equals("open") || action.equals("close")) {
            String channelId = string(values, "channelId");
            if (action.equals("close")) config.syncConfig.enabledSyncChannels.remove(channelId);
            else {
                textChannel(guild, channelId);
                String password = secret(values, "password");
                if (password.length() < 8 || password.length() > 128) throw new IllegalArgumentException("Choose a shared password of 8–128 characters");
                config.syncConfig.enabledSyncChannels.put(channelId, password);
            }
        } else {
            String sourceGuildId = string(values, "sourceGuildId"), sourceChannelId = string(values, "sourceChannelId");
            String source = sourceGuildId + ":" + sourceChannelId;
            if (action.equals("unfollow")) {
                config.syncConfig.channelsSyncFrom.remove(source);
                config.syncConfig.whereToSyncChannels.remove(sourceChannelId);
            } else {
                if (sourceGuildId.equals(guild.getId())) throw new IllegalArgumentException("Choose a source in another guild");
                Guild sourceGuild = Bot.jda.getGuildById(sourceGuildId);
                if (sourceGuild == null || sourceGuild.getTextChannelById(sourceChannelId) == null) throw new IllegalArgumentException("Source is unavailable");
                GuildConfig sourceConfig = GuildsUtils.findGuildByID(sourceGuildId);
                String password = secret(values, "password");
                String actual = sourceConfig.syncConfig == null ? null : sourceConfig.syncConfig.enabledSyncChannels.get(sourceChannelId);
                if (actual == null || !java.security.MessageDigest.isEqual(actual.getBytes(java.nio.charset.StandardCharsets.UTF_8), password.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                    throw new IllegalArgumentException("Source is unavailable or the shared password is incorrect");
                TextChannel destination = textChannel(guild, string(values, "destinationChannelId"));
                if (!guild.getSelfMember().hasPermission(destination, Permission.MANAGE_WEBHOOKS)) throw new IllegalArgumentException("Bot needs Manage Webhooks in the destination");
                String webhookName = "GuildSync-" + source;
                if (destination.retrieveWebhooks().complete().stream().noneMatch(w -> webhookName.equals(w.getName()))) destination.createWebhook(webhookName).complete();
                config.syncConfig.channelsSyncFrom.put(source, password);
                config.syncConfig.whereToSyncChannels.put(sourceChannelId, destination.getId());
            }
        }
    }

    private void updateReaction(Guild guild, Member actor, String action, JsonObject values) {
        String messageId = string(values, "messageId"), channelId = string(values, "channelId");
        TextChannel channel = textChannel(guild, channelId);
        MongoCollection<Document> collection = Bot.database.getCollection("reactionroles");
        Document old = collection.find(eq("snowflakeID", messageId)).first();
        if (old != null && (!channelId.equals(old.getString("channelSnowflakeID")) || (old.containsKey("guildId") && !guild.getId().equals(old.getString("guildId")))))
            throw new IllegalArgumentException("Reaction panel does not belong to this channel");
        if (action.equals("remove")) {
            collection.deleteOne(and(eq("snowflakeID", messageId), eq("channelSnowflakeID", channelId)));
            return;
        }
        if (action.equals("remove-binding")) {
            if (old == null) throw new IllegalArgumentException("Panel no longer exists");
            String key = string(values, "emoji");
            if (key.contains(".") || key.startsWith("$")) throw new IllegalArgumentException("Unsupported emoji key");
            collection.updateOne(and(eq("snowflakeID", messageId), eq("channelSnowflakeID", channelId)), unset("rolesInMessage." + key));
            return;
        }
        if (!messageId.matches("[0-9]{17,20}")) throw new IllegalArgumentException("Enter a message ID");
        var message = channel.retrieveMessageById(messageId).complete();
        Emoji emoji = Emoji.fromFormatted(string(values, "emoji"));
        Role role = GuildAdminSettings.assignableRole(guild, string(values, "roleId"));
        if (!actor.isOwner() && !actor.canInteract(role)) throw new IllegalArgumentException("You cannot manage that role");
        message.addReaction(emoji).complete();
        String emojiKey = emoji.toString();
        if (emojiKey.contains(".") || emojiKey.startsWith("$")) throw new IllegalArgumentException("Unsupported emoji key");
        collection.updateOne(and(eq("snowflakeID", messageId), eq("channelSnowflakeID", channelId)),
            combine(set("guildId", guild.getId()), set("rolesInMessage." + emojiKey, role.getId())), new com.mongodb.client.model.UpdateOptions().upsert(true));
    }

    private Object export(Request req, Response res, Guild guild, Member member, boolean write) {
        if (!member.isOwner()) return failure(res, 403, "FORBIDDEN", "Only the Discord guild owner can export all guild data");
        var store = dev.coolbot.bot.services.guildtransfer.GuildExportJobStore.getInstance();
        var latest = store.latestFor(guild.getId(), member.getId()).orElse(null);
        if (write) {
            if (req.body() == null || req.body().length() > 4000) throw new IllegalArgumentException("Invalid export request");
            JsonElement parsed = JsonParser.parseString(req.body());
            if (!parsed.isJsonObject() || !parsed.getAsJsonObject().has("values") || !parsed.getAsJsonObject().get("values").isJsonObject()) throw new IllegalArgumentException("values must be a JSON object");
            JsonObject body = parsed.getAsJsonObject().getAsJsonObject("values");
            if (!string(body, "confirm").equals("EXPORT")) throw new IllegalArgumentException("Type EXPORT to confirm");
            String passphrase = secret(body, "passphrase");
            if (passphrase.length() < 12 || passphrase.length() > 256) throw new IllegalArgumentException("Use an encryption passphrase of 12–256 characters");
            if (latest != null && Set.of("PENDING", "RUNNING").contains(latest.status().name())) return failure(res, 409, "CONFLICT", "An export is already running");
            latest = dev.coolbot.bot.services.guildtransfer.GuildFullExportService.getInstance().startExport(guild.getId(), member.getId(), passphrase.toCharArray());
            GuildAuditService.record(guild.getId(), "guild_config", guild.getId(), "Guild export", "exported", member.getId(), "user", "dashboard_api", List.of(), Map.of("jobId", latest.jobId()));
        }
        Document settings = new Document();
        if (latest != null) settings.append("job", new Document("id", latest.jobId()).append("status", latest.status().name())
            .append("createdAt", latest.createdAt().toString()).append("error", latest.status().name().equals("FAILED") ? "Export failed. Retry or contact the bot operator." : null)
            .append("downloadable", latest.status().name().equals("COMPLETED") && !latest.downloadConsumed()));
        return ApiResponse.success(Map.of("settings", settings, "revision", "", "warnings", List.of()), ROOT, req);
    }

    private Object downloadExport(Request req, Response res) throws Exception {
        String guildId = req.params(":guildid"), actor = JwtUtils.extractDiscordUserId(req);
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null || actor == null || !actor.equals(guild.getOwnerId())) return failure(res, 403, "FORBIDDEN", "Only the guild owner can download this export");
        var store = dev.coolbot.bot.services.guildtransfer.GuildExportJobStore.getInstance();
        var job = store.find(req.params(":jobid")).orElse(null);
        if (job == null || !job.guildId().equals(guildId) || !job.requestedByUserId().equals(actor)) return failure(res, 404, "NOT_FOUND", "Export not found");
        synchronized (job) {
            if (job.downloadConsumed()) return failure(res, 410, "GONE", "Export already downloaded");
            if (!job.status().name().equals("COMPLETED") || job.encryptedFile() == null) return failure(res, 409, "CONFLICT", "Export is not ready");
            if (job.downloadTokenExpiresAt() == null || job.downloadTokenExpiresAt().isBefore(java.time.Instant.now())) return failure(res, 410, "GONE", "Export expired. Create a new export.");
            res.type("application/octet-stream");
            res.header("Content-Disposition", "attachment; filename=\"guild-" + guildId + ".coolbot-guild\"");
            res.header("Cache-Control", "no-store");
            job.markDownloadConsumed();
            java.nio.file.Files.copy(job.encryptedFile(), res.raw().getOutputStream());
            res.raw().getOutputStream().flush();
            store.cleanupJob(job);
            return null;
        }
    }

    private static TextChannel textChannel(Guild guild, String id) {
        TextChannel channel = guild.getTextChannelById(id);
        if (channel == null || !guild.getSelfMember().hasAccess(channel) || !guild.getSelfMember().hasPermission(channel, Permission.MESSAGE_SEND))
            throw new IllegalArgumentException("Choose a text channel where the bot can send messages");
        return channel;
    }
    private static void save(GuildConfig config) {
        if (!DBUtils.updateObjInDB(config)) throw new IllegalStateException("Configuration was not saved");
        DBObjectCache.remove("guilds", config.snowflakeID);
    }
    private static Document toDocument(Object value) { return Document.parse(GSON.toJson(value)); }
    private static String string(JsonObject body, String key) {
        if (!body.has(key) || body.get(key).isJsonNull() || !body.get(key).isJsonPrimitive()) throw new IllegalArgumentException(key + " is required");
        return body.get(key).getAsString().trim();
    }
    private static String nullable(JsonObject body, String key) {
        return !body.has(key) || body.get(key).isJsonNull() || body.get(key).getAsString().isBlank() ? null : body.get(key).getAsString().trim();
    }
    private static String secret(JsonObject body, String key) {
        if (!body.has(key) || body.get(key).isJsonNull() || !body.get(key).isJsonPrimitive() || !body.get(key).getAsJsonPrimitive().isString()) throw new IllegalArgumentException(key + " is required");
        return body.get(key).getAsString();
    }
    private static int integer(JsonObject body, String key) {
        if (!body.has(key) || !body.get(key).isJsonPrimitive() || !body.get(key).getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException(key + " must be an integer");
        try { return body.get(key).getAsBigDecimal().intValueExact(); }
        catch (ArithmeticException e) { throw new IllegalArgumentException(key + " must be an integer"); }
    }
    private static void only(JsonObject values, String... keys) {
        Set<String> allowed = Set.of(keys);
        for (String key : values.keySet()) if (!allowed.contains(key)) throw new IllegalArgumentException("Unknown setting: " + key);
    }
    private static Object failure(Response res, int status, String code, String message) {
        res.status(status); return ApiResponse.error(code, message, null, ROOT);
    }
}
