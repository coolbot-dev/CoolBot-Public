package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterShowcaseConfigUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.RosterShowcaseConfig;
import dev.coolbot.bot.db.objects.VCTimelineChannel;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import net.dv8tion.jda.api.entities.Guild;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.time.ZonedDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Public roster showcase API (read-only). Served when ROSTER feature has roster_showcase option enabled.
 * GET /api/v2/public/guilds/:guildId/rosters returns cached (12h) guild + config + card list.
 * No JWT. Cache invalidated via POST from dashboard.
 */
public class PublicRostersController {

    private static final String URL_SLUG = "/api/v2";
    private static final long CACHE_TTL_MS = 12 * 60 * 60 * 1000L; // 12 hours

    private static final class CachedResult {
        final String responseBody;
        final long expiryAt;

        CachedResult(String responseBody, long expiryAt) {
            this.responseBody = responseBody;
            this.expiryAt = expiryAt;
        }
    }

    private static final ConcurrentHashMap<String, CachedResult> CACHE = new ConcurrentHashMap<>();
    public static void invalidateCache(String guildId) {
        if (guildId != null) {
            CACHE.remove(guildId);
        }
    }

    public PublicRostersController() {
        Spark.get(path("/public/guilds/:guildId/rosters"), this::handleGetRosters);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    private Object handleGetRosters(Request req, Response res) {
        res.type("application/json");
        String guildId = req.params(":guildId");
        if (guildId == null || guildId.isEmpty()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Missing guildId", null, path("/public/guilds/:guildId/rosters"), req);
        }

        CachedResult cached = CACHE.get(guildId);
        if (cached != null && System.currentTimeMillis() < cached.expiryAt) {
            return cached.responseBody;
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Guild not found", null, path("/public/guilds/:guildId/rosters"), req);
        }

        GuildManager gm = Bot.guildManagers.get(guildId);
        if (gm == null) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Guild not found", null, path("/public/guilds/:guildId/rosters"), req);
        }

        if (!gm.getConfig().getFeature(GuildFeatureType.ROSTER).isEnabled()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Roster showcase not available", null, path("/public/guilds/:guildId/rosters"), req);
        }

        String showcaseOpt = gm.getConfig().getFeature(GuildFeatureType.ROSTER).getOption("roster_showcase").getValue();
        if (!"true".equalsIgnoreCase(showcaseOpt)) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Roster showcase not enabled", null, path("/public/guilds/:guildId/rosters"), req);
        }


        Optional<RosterShowcaseConfig> configOpt = RosterShowcaseConfigUtils.findByGuildId(guildId);
        if (configOpt.isEmpty()) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Showcase not configured", null, path("/public/guilds/:guildId/rosters"), req);
        }

        RosterShowcaseConfig config = configOpt.get();
        List<Map<String, Object>> cards = new ArrayList<>();

        for (RosterShowcaseConfig.RosterShowcaseEntry entry : config.getRosters()) {
            String rosterId = entry.getRosterId();
            if (rosterId == null || rosterId.isBlank()) continue;

            Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId).or(() -> DBUtils.findArchiveRosterByID(rosterId));
            if (rosterOpt.isEmpty()) continue;
            Roster roster = rosterOpt.get();
            if (!guildId.equals(roster.getGuildID())) continue;

            Map<String, Object> card = new HashMap<>();
            card.put("rosterId", roster.getSnowflakeID());
            card.put("name", roster.getName());
            card.put("description", snippet(roster.getDescription(), 200));
            card.put("mediaUrls", roster.getMediaUrls() != null ? roster.getMediaUrls() : Collections.emptyList());
            card.put("startTime", roster.getStartTime());
            card.put("fromArchive", roster.isArchived());

            if (entry.isShowCount()) {
                if (roster.isArchived()) {
                    card.put("count", attendedCount(roster));
                } else {
                    card.put("count", signedUpCount(roster));
                }
            }
            if (entry.isShowDuration()) {
                Long durationSeconds = durationFromVoiceTimelines(roster);
                if (durationSeconds != null) {
                    card.put("durationSeconds", durationSeconds);
                }
            }
            if (entry.isShowDate()) {
                card.put("showDate", true);
            }

            cards.add(card);
        }

        Map<String, Object> data = new HashMap<>();
        data.put("guildId", guildId);
        data.put("guildName", guild.getName());
        if (guild.getIconUrl() != null) data.put("guildIconUrl", guild.getIconUrl());
        if (config.getPageTitle() != null) data.put("pageTitle", config.getPageTitle());
        if (config.getPageDescription() != null) data.put("pageDescription", config.getPageDescription());
        if (config.getLogoUrl() != null) data.put("logoUrl", config.getLogoUrl());
        data.put("cards", cards);

        String json = ApiResponse.success(data, path("/public/guilds/:guildId/rosters"), req).toString();
        CACHE.put(guildId, new CachedResult(json, System.currentTimeMillis() + CACHE_TTL_MS));
        return json;
    }

    private static String snippet(String text, int maxLen) {
        if (text == null || text.isBlank()) return "";
        text = text.replaceAll("\\s+", " ").trim();
        if (text.length() <= maxLen) return text;
        return text.substring(0, maxLen - 3) + "...";
    }

    private static int signedUpCount(Roster roster) {
        if (roster.getVcGroups() != null && !roster.getVcGroups().isEmpty()) {
            int count = 0;
            for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
                if (vcGroup.getRoles() == null) continue;
                for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                    if (role.getMemberIDs() != null) count += role.getMemberIDs().size();
                    if (role.getSubRoles() != null) {
                        for (Roster.RosterRole sub : role.getSubRoles().values()) {
                            if (sub.getMemberIDs() != null) count += sub.getMemberIDs().size();
                        }
                    }
                }
            }
            return count;
        }
        if (roster.getRoles() != null) {
            int count = 0;
            for (Roster.RosterRole role : roster.getRoles().values()) {
                if (role.getMemberIDs() != null) count += role.getMemberIDs().size();
            }
            return count;
        }
        return 0;
    }

    private static int attendedCount(Roster roster) {
        if (roster.getVoiceTimelines() == null || roster.getVoiceTimelines().isEmpty()) return 0;
        Set<String> users = new HashSet<>();
        for (VCTimelineChannel timeline : roster.getVoiceTimelines().values()) {
            if (timeline.getEvents() != null) users.addAll(timeline.getEvents().keySet());
        }
        return users.size();
    }

    private static Long durationFromVoiceTimelines(Roster roster) {
        if (roster.getVoiceTimelines() == null || roster.getVoiceTimelines().isEmpty()) return null;
        long min = Long.MAX_VALUE;
        long max = Long.MIN_VALUE;
        for (VCTimelineChannel timeline : roster.getVoiceTimelines().values()) {
            if (timeline.getEvents() == null) continue;
            for (List<VCTimelineChannel.VCTimelineEvent> events : timeline.getEvents().values()) {
                if (events == null) continue;
                for (VCTimelineChannel.VCTimelineEvent event : events) {
                    String ts = event.getTimestamp();
                    if (ts == null || ts.isBlank()) continue;
                    try {
                        long epochMs = ZonedDateTime.parse(ts).toInstant().toEpochMilli();
                        min = Math.min(min, epochMs);
                        max = Math.max(max, epochMs);
                    } catch (Exception e) {
                        // skip unparseable
                    }
                }
            }
        }
        if (min == Long.MAX_VALUE || max == Long.MIN_VALUE) return null;
        return (max - min) / 1000;
    }
}
