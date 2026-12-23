package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v2.dto.TrackrSummaryDTO;
import dev.coolbot.bot.api.v2.dto.VictimSummaryDTO;
import dev.coolbot.bot.db.dbutils.TrackrUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.TrackrKill;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.LocalizationService;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class TrackrControllerV2 {
    private static final String URL_SLUG = "/api/v2";
    
    // In-memory cache for killers and victims with TTL
    private static final long CACHE_TTL_MS = 300_000; // 5 minutes
    private static final ConcurrentHashMap<String, CacheEntry<?>> cache = new ConcurrentHashMap<>();
    
    private static class CacheEntry<T> {
        private final T data;
        private final long expiryTime;
        
        public CacheEntry(T data) {
            this.data = data;
            this.expiryTime = System.currentTimeMillis() + CACHE_TTL_MS;
        }
        
        public boolean isExpired() {
            return System.currentTimeMillis() > expiryTime;
        }
        
        public T getData() {
            return data;
        }
    }
    
    /**
     * Checks if a member can view trackr data
     */
    private boolean canViewTrackr(Request req, Member member, Guild guild) {
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return false;
        }
        GuildConfig guildConfig = guildManager.getConfig();
        
        // Check if trackr feature is enabled
        return guildConfig.getFeature(GuildFeatureType.TRACKR).isEnabled();
    }
    
    public TrackrControllerV2() {
        Spark.get(path("/trackr/:guildid/killers"), this::handleGetKillers);
        Spark.get(path("/trackr/:guildid/victims"), this::handleGetVictims);
        Spark.get(path("/trackr/user/:userid/kills"), this::handleGetUserKills);
        Spark.get(path("/trackr/victim/:victimname/deaths"), this::handleGetVictimDeaths);
        Spark.get(path("/trackr/:guildid/feed"), this::handleGetFeed);
    }
    
    private Object handleGetKillers(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/trackr/:guildid/killers", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/trackr/:guildid/killers", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/trackr/:guildid/killers", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/trackr/:guildid/killers", req);
            }
            
            // Check view permission
            if (!canViewTrackr(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Trackr feature not enabled for this guild", "trackr", "/trackr/:guildid/killers", req);
            }
            
            // Parse query parameters
            int page = ParamValidator.getInt(req, "page", 1, 1, Integer.MAX_VALUE);
            int pageSize = ParamValidator.getInt(req, "pageSize", 50, 1, 200);
            String sortBy = req.queryParamOrDefault("sortBy", "totalKillsPU");
            String sortOrder = req.queryParamOrDefault("sortOrder", "desc");
            
            // Build cache key
            String cacheKey = String.format("killers:%s:%s:%s", guildId, sortBy, sortOrder);
            
            // Check cache
            @SuppressWarnings("unchecked")
            List<TrackrSummaryDTO> cachedData = (List<TrackrSummaryDTO>) getFromCache(cacheKey);
            if (cachedData != null) {
                // Apply pagination to cached data
                List<TrackrSummaryDTO> paginated = cachedData.stream()
                    .skip((page - 1) * pageSize)
                    .limit(pageSize)
                    .collect(Collectors.toList());
                
                Map<String, Object> envelope = Map.of(
                    "items", paginated,
                    "page", page,
                    "pageSize", pageSize,
                    "total", cachedData.size(),
                    "hasMore", (page * pageSize) < cachedData.size()
                );
                return ApiResponse.success(envelope, "/trackr/:guildid/killers", req);
            }
            
            // Get all guild member IDs
            List<String> memberIds = guild.getMembers().stream()
                .map(Member::getId)
                .collect(Collectors.toList());
            
            if (memberIds.isEmpty()) {
                Map<String, Object> envelope = Map.of(
                    "items", new ArrayList<>(),
                    "page", page,
                    "pageSize", pageSize,
                    "total", 0,
                    "hasMore", false
                );
                return ApiResponse.success(envelope, "/trackr/:guildid/killers", req);
            }
            
            // Batch query all kills for guild members
            List<TrackrKill> allKills = TrackrUtils.findKillsByUserIds(memberIds, 1, Integer.MAX_VALUE, null, null);
            
            // Group kills by userID and calculate stats
            Map<String, List<TrackrKill>> killsByUser = allKills.stream()
                .collect(Collectors.groupingBy(TrackrKill::getUserID));
            
            // Convert to DTOs
            List<TrackrSummaryDTO> summaries = new ArrayList<>();
            for (Map.Entry<String, List<TrackrKill>> entry : killsByUser.entrySet()) {
                String userId = entry.getKey();
                Member userMember = guild.getMemberById(userId);
                if (userMember != null) {
                    summaries.add(new TrackrSummaryDTO(
                        userId,
                        userMember.getEffectiveName(),
                        userMember.getEffectiveAvatarUrl(),
                        entry.getValue()
                    ));
                }
            }
            
            // Sort
            summaries.sort(getComparator(sortBy, sortOrder));
            
            // Cache result
            putToCache(cacheKey, summaries);
            
            // Apply pagination
            List<TrackrSummaryDTO> paginated = summaries.stream()
                .skip((page - 1) * pageSize)
                .limit(pageSize)
                .collect(Collectors.toList());
            
            Map<String, Object> envelope = Map.of(
                "items", paginated,
                "page", page,
                "pageSize", pageSize,
                "total", summaries.size(),
                "hasMore", (page * pageSize) < summaries.size()
            );
            return ApiResponse.success(envelope, "/trackr/:guildid/killers", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve killers", null, "/trackr/:guildid/killers", req);
        }
    }
    
    private Object handleGetVictims(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/trackr/:guildid/victims", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/trackr/:guildid/victims", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/trackr/:guildid/victims", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/trackr/:guildid/victims", req);
            }
            
            // Check view permission
            if (!canViewTrackr(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Trackr feature not enabled for this guild", "trackr", "/trackr/:guildid/victims", req);
            }
            
            // Parse query parameters
            int page = ParamValidator.getInt(req, "page", 1, 1, Integer.MAX_VALUE);
            int pageSize = ParamValidator.getInt(req, "pageSize", 50, 1, 200);
            String sortBy = req.queryParamOrDefault("sortBy", "totalDeathsPU");
            String sortOrder = req.queryParamOrDefault("sortOrder", "desc");
            
            // Build cache key
            String cacheKey = String.format("victims:%s:%s:%s", guildId, sortBy, sortOrder);
            
            // Check cache
            @SuppressWarnings("unchecked")
            List<VictimSummaryDTO> cachedData = (List<VictimSummaryDTO>) getFromCache(cacheKey);
            if (cachedData != null) {
                List<VictimSummaryDTO> paginated = cachedData.stream()
                    .skip((page - 1) * pageSize)
                    .limit(pageSize)
                    .collect(Collectors.toList());
                
                Map<String, Object> envelope = Map.of(
                    "items", paginated,
                    "page", page,
                    "pageSize", pageSize,
                    "total", cachedData.size(),
                    "hasMore", (page * pageSize) < cachedData.size()
                );
                return ApiResponse.success(envelope, "/trackr/:guildid/victims", req);
            }
            
            // Get all guild member IDs
            List<String> memberIds = guild.getMembers().stream()
                .map(Member::getId)
                .collect(Collectors.toList());
            
            if (memberIds.isEmpty()) {
                Map<String, Object> envelope = Map.of(
                    "items", new ArrayList<>(),
                    "page", page,
                    "pageSize", pageSize,
                    "total", 0,
                    "hasMore", false
                );
                return ApiResponse.success(envelope, "/trackr/:guildid/victims", req);
            }
            
            // Batch query all kills for guild members
            List<TrackrKill> allKills = TrackrUtils.findKillsByUserIds(memberIds, 1, Integer.MAX_VALUE, null, null);
            
            // Group kills by victim name
            Map<String, List<TrackrKill>> deathsByVictim = allKills.stream()
                .filter(kill -> kill.getVictim() != null && !kill.getVictim().isEmpty())
                .collect(Collectors.groupingBy(TrackrKill::getVictim));
            
            // Convert to DTOs
            List<VictimSummaryDTO> summaries = new ArrayList<>();
            for (Map.Entry<String, List<TrackrKill>> entry : deathsByVictim.entrySet()) {
                // Sort deaths by time descending to get most recent profile info first
                List<TrackrKill> sortedDeaths = entry.getValue().stream()
                    .sorted((k1, k2) -> {
                        try {
                            long time1 = Long.parseLong(k1.getTime());
                            long time2 = Long.parseLong(k2.getTime());
                            return Long.compare(time2, time1); // Descending order (newest first)
                        } catch (NumberFormatException e) {
                            return 0; // Keep original order if time parsing fails
                        }
                    })
                    .collect(Collectors.toList());
                summaries.add(new VictimSummaryDTO(entry.getKey(), sortedDeaths));
            }
            
            // Sort
            summaries.sort(getVictimComparator(sortBy, sortOrder));
            
            // Cache result
            putToCache(cacheKey, summaries);
            
            // Apply pagination
            List<VictimSummaryDTO> paginated = summaries.stream()
                .skip((page - 1) * pageSize)
                .limit(pageSize)
                .collect(Collectors.toList());
            
            Map<String, Object> envelope = Map.of(
                "items", paginated,
                "page", page,
                "pageSize", pageSize,
                "total", summaries.size(),
                "hasMore", (page * pageSize) < summaries.size()
            );
            return ApiResponse.success(envelope, "/trackr/:guildid/victims", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve victims", null, "/trackr/:guildid/victims", req);
        }
    }
    
    private Object handleGetUserKills(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String userId = req.params(":userid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/trackr/user/:userid/kills", req);
            }
            
            ParamValidationResult targetCheck = ParamValidator.requireSnowflake(userId, "Target User ID");
            if (!targetCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", targetCheck.getError(), "userid", "/trackr/user/:userid/kills", req);
            }

            // Parse query parameters
            int page = ParamValidator.getInt(req, "page", 1, 1, Integer.MAX_VALUE);
            int pageSize = ParamValidator.getInt(req, "pageSize", 50, 1, 200);
            
            Long startTime = null;
            String startTimeStr = req.queryParams("startTime");
            if (startTimeStr != null && !startTimeStr.isEmpty()) {
                try {
                    startTime = Long.parseLong(startTimeStr);
                } catch (NumberFormatException e) {
                    return ApiResponse.error("VALIDATION_ERROR", "Invalid startTime format", "startTime", "/trackr/user/:userid/kills", req);
                }
            }
            
            Long endTime = null;
            String endTimeStr = req.queryParams("endTime");
            if (endTimeStr != null && !endTimeStr.isEmpty()) {
                try {
                    endTime = Long.parseLong(endTimeStr);
                } catch (NumberFormatException e) {
                    return ApiResponse.error("VALIDATION_ERROR", "Invalid endTime format", "endTime", "/trackr/user/:userid/kills", req);
                }
            }
            
            // Fetch kills
            List<TrackrKill> kills = TrackrUtils.findKillsByUserId(userId, page, pageSize, startTime, endTime);
            List<TrackrKill> localizedKills = localizeKills(kills); // Localize before sending
            long total = TrackrUtils.countKillsByUserId(userId, startTime, endTime);
            
            Map<String, Object> envelope = Map.of(
                "items", localizedKills,
                "page", page,
                "pageSize", pageSize,
                "total", total,
                "hasMore", (page * pageSize) < total
            );
            return ApiResponse.success(envelope, "/trackr/user/:userid/kills", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve kills", null, "/trackr/user/:userid/kills", req);
        }
    }
    
    private Object handleGetVictimDeaths(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String victimName = req.params(":victimname");
            
            // URL decode victim name in case it has special characters
            if (victimName != null) {
                try {
                    victimName = URLDecoder.decode(victimName, StandardCharsets.UTF_8);
                } catch (Exception e) {
                    // If decode fails, use original value
                }
            }
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/trackr/victim/:victimname/deaths", req);
            }
            
            if (victimName == null || victimName.isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Victim name is required", "victimname", "/trackr/victim/:victimname/deaths", req);
            }
            
            // Parse query parameters
            int page = ParamValidator.getInt(req, "page", 1, 1, Integer.MAX_VALUE);
            int pageSize = ParamValidator.getInt(req, "pageSize", 50, 1, 200);
            
            Long startTime = null;
            String startTimeStr = req.queryParams("startTime");
            if (startTimeStr != null && !startTimeStr.isEmpty()) {
                try {
                    startTime = Long.parseLong(startTimeStr);
                } catch (NumberFormatException e) {
                    return ApiResponse.error("VALIDATION_ERROR", "Invalid startTime format", "startTime", "/trackr/victim/:victimname/deaths", req);
                }
            }
            
            Long endTime = null;
            String endTimeStr = req.queryParams("endTime");
            if (endTimeStr != null && !endTimeStr.isEmpty()) {
                try {
                    endTime = Long.parseLong(endTimeStr);
                } catch (NumberFormatException e) {
                    return ApiResponse.error("VALIDATION_ERROR", "Invalid endTime format", "endTime", "/trackr/victim/:victimname/deaths", req);
                }
            }
            
            // Fetch deaths
            List<TrackrKill> deaths = TrackrUtils.findKillsByVictim(victimName, page, pageSize, startTime, endTime);
            List<TrackrKill> localizedDeaths = localizeKills(deaths); // Localize before sending
            long total = TrackrUtils.countKillsByVictim(victimName, startTime, endTime);
            
            Map<String, Object> envelope = Map.of(
                "items", localizedDeaths,
                "page", page,
                "pageSize", pageSize,
                "total", total,
                "hasMore", (page * pageSize) < total
            );
            return ApiResponse.success(envelope, "/trackr/victim/:victimname/deaths", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve deaths", null, "/trackr/victim/:victimname/deaths", req);
        }
    }
    
    private Object handleGetFeed(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/trackr/:guildid/feed", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/trackr/:guildid/feed", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/trackr/:guildid/feed", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/trackr/:guildid/feed", req);
            }
            
            // Check view permission
            if (!canViewTrackr(req, member, guild)) {
                return ApiResponse.error("FORBIDDEN", "Trackr feature not enabled for this guild", "trackr", "/trackr/:guildid/feed", req);
            }
            
            // Parse limit
            int limit = ParamValidator.getInt(req, "limit", 50, 1, 100);
            
            // Get all guild member IDs
            List<String> memberIds = guild.getMembers().stream()
                .map(Member::getId)
                .collect(Collectors.toList());
            
            if (memberIds.isEmpty()) {
                return ApiResponse.success(new ArrayList<>(), "/trackr/:guildid/feed", req);
            }
            
            // Fetch recent kills
            List<TrackrKill> recentKills = TrackrUtils.findRecentKillsByUserIds(memberIds, limit);
            List<TrackrKill> localizedKills = localizeKills(recentKills); // Localize before sending
            
            return ApiResponse.success(localizedKills, "/trackr/:guildid/feed", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve feed", null, "/trackr/:guildid/feed", req);
        }
    }
    
    // Comparator for sorting killers
    private Comparator<TrackrSummaryDTO> getComparator(String sortBy, String sortOrder) {
        Comparator<TrackrSummaryDTO> comparator;
        switch (sortBy) {
            case "totalKillsPU":
                comparator = Comparator.comparingInt(TrackrSummaryDTO::getTotalKillsPU);
                break;
            case "totalKillsMonthPU":
                comparator = Comparator.comparingInt(TrackrSummaryDTO::getTotalKillsMonthPU);
                break;
            case "totalKillsAC":
                comparator = Comparator.comparingInt(TrackrSummaryDTO::getTotalKillsAC);
                break;
            case "totalKillsMonthAC":
                comparator = Comparator.comparingInt(TrackrSummaryDTO::getTotalKillsMonthAC);
                break;
            case "mostKilledCount":
                comparator = Comparator.comparing(
                    TrackrSummaryDTO::getMostKilledCount,
                    Comparator.nullsLast(Comparator.naturalOrder())
                );
                break;
            case "mostKilledOrgCount":
                comparator = Comparator.comparing(
                    TrackrSummaryDTO::getMostKilledOrgCount,
                    Comparator.nullsLast(Comparator.naturalOrder())
                );
                break;
            default:
                comparator = Comparator.comparingInt(TrackrSummaryDTO::getTotalKillsPU);
        }
        
        return sortOrder.equalsIgnoreCase("asc") ? comparator : comparator.reversed();
    }
    
    // Comparator for sorting victims
    private Comparator<VictimSummaryDTO> getVictimComparator(String sortBy, String sortOrder) {
        Comparator<VictimSummaryDTO> comparator;
        switch (sortBy) {
            case "totalDeathsPU":
                comparator = Comparator.comparingInt(VictimSummaryDTO::getTotalDeathsPU);
                break;
            case "totalDeathsMonthPU":
                comparator = Comparator.comparingInt(VictimSummaryDTO::getTotalDeathsMonthPU);
                break;
            case "totalDeathsAC":
                comparator = Comparator.comparingInt(VictimSummaryDTO::getTotalDeathsAC);
                break;
            case "totalDeathsMonthAC":
                comparator = Comparator.comparingInt(VictimSummaryDTO::getTotalDeathsMonthAC);
                break;
            case "mostKilledByCount":
                comparator = Comparator.comparing(
                    VictimSummaryDTO::getMostKilledByCount,
                    Comparator.nullsLast(Comparator.naturalOrder())
                );
                break;
            default:
                comparator = Comparator.comparingInt(VictimSummaryDTO::getTotalDeathsPU);
        }
        
        return sortOrder.equalsIgnoreCase("asc") ? comparator : comparator.reversed();
    }
    
    // Cache helpers
    private <T> void putToCache(String key, T data) {
        cache.put(key, new CacheEntry<>(data));
    }
    
    private <T> T getFromCache(String key) {
        CacheEntry<?> entry = cache.get(key);
        if (entry == null || entry.isExpired()) {
            cache.remove(key);
            return null;
        }
        @SuppressWarnings("unchecked")
        T result = (T) entry.getData();
        return result;
    }
    
    private String path(String endpoint) {
        return URL_SLUG + endpoint;
    }
    
    /**
     * Localizes weapon and vehicle names in a TrackrKill object.
     * Modifies the kill object in place with localized values.
     */
    private TrackrKill localizeKill(TrackrKill kill) {
        if (kill == null) {
            return null;
        }
        
        try {
            // Localize weapon
            if (kill.getWeapon() != null) {
                String localizedWeapon = LocalizationService.getWeaponName(kill.getWeapon());
                kill.setWeapon(localizedWeapon);
            }
            
            // Localize victim ship
            if (kill.getVictim_ship() != null) {
                String localizedVictimShip = LocalizationService.getVehicleName(kill.getVictim_ship());
                kill.setVictim_ship(localizedVictimShip);
            }
            
            // Localize loadout ship
            if (kill.getLoadout_ship() != null) {
                String localizedLoadoutShip = LocalizationService.getVehicleName(kill.getLoadout_ship());
                kill.setLoadout_ship(localizedLoadoutShip);
            }
        } catch (Exception e) {
            Log.error("Error localizing kill: " + e.getMessage());
        }
        
        return kill;
    }
    
    /**
     * Localizes a list of TrackrKill objects
     */
    private List<TrackrKill> localizeKills(List<TrackrKill> kills) {
        if (kills == null || kills.isEmpty()) {
            return kills;
        }
        
        return kills.stream()
            .map(this::localizeKill)
            .collect(Collectors.toList());
    }
}

