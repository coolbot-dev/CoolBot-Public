package dev.coolbot.bot.utils;

import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class VCManagerRouteSupport {

    public static final String STORAGE_KEY = "vcman";
    public static final String STORAGE_ROUTES_KEY = "routes";
    private static final String JOIN_CHANNEL_KEY = "joinChannelId";
    private static final String CATEGORY_KEY = "categoryId";

    private VCManagerRouteSupport() {
    }

    public static List<Route> getRoutes(GuildConfig guildConfig) {
        List<Route> storedRoutes = getConfiguredRoutes(guildConfig);
        if (!storedRoutes.isEmpty()) {
            return storedRoutes;
        }

        List<Route> legacyRoutes = new ArrayList<>();
        FeatureOption categoryOption = guildConfig.getFeature(GuildFeatureType.VCMAN).getOption("category");
        FeatureOption joinChannelOption = guildConfig.getFeature(GuildFeatureType.VCMAN).getOption("voice_channel");
        String categoryId = categoryOption != null ? categoryOption.getValue() : null;
        String joinChannelId = joinChannelOption != null ? joinChannelOption.getValue() : null;
        if (isConfiguredId(joinChannelId) && isConfiguredId(categoryId)) {
            legacyRoutes.add(new Route(joinChannelId, categoryId));
        }
        return legacyRoutes;
    }

    public static List<Route> getStoredRoutes(GuildConfig guildConfig) {
        return getConfiguredRoutes(guildConfig);
    }

    public static List<Route> getConfiguredRoutes(GuildConfig guildConfig) {
        List<Route> directRoutes = sanitizeRoutes(guildConfig.getStoredVCManagerRoutes());
        if (!directRoutes.isEmpty()) {
            return directRoutes;
        }

        List<Route> migratedRoutes = getLegacyStorageRoutes(guildConfig);
        if (!migratedRoutes.isEmpty()) {
            guildConfig.setVCManagerRoutes(migratedRoutes);
            return migratedRoutes;
        }

        return new ArrayList<>();
    }

    private static List<Route> getLegacyStorageRoutes(GuildConfig guildConfig) {
        List<Route> routes = new ArrayList<>();
        Map<String, Object> storage = guildConfig.getStorage(STORAGE_KEY);
        Object rawRoutes = storage.get(STORAGE_ROUTES_KEY);
        if (!(rawRoutes instanceof List<?> rawList)) {
            return routes;
        }

        Set<Route> deduped = new LinkedHashSet<>();
        for (Object entry : rawList) {
            Route route = parseRoute(entry);
            if (route != null) {
                deduped.add(route);
            }
        }
        routes.addAll(deduped);
        return routes;
    }

    public static void saveRoutes(GuildConfig guildConfig, List<Route> routes) {
        List<Route> sanitizedRoutes = sanitizeRoutes(routes);
        guildConfig.setVCManagerRoutes(sanitizedRoutes);
    }

    public static Optional<Route> findRouteByJoinChannel(GuildConfig guildConfig, String joinChannelId) {
        if (!isConfiguredId(joinChannelId)) {
            return Optional.empty();
        }
        return getRoutes(guildConfig).stream()
            .filter(route -> route.joinChannelId().equals(joinChannelId))
            .findFirst();
    }

    public static boolean isManagedJoinChannel(GuildConfig guildConfig, String channelId) {
        return findRouteByJoinChannel(guildConfig, channelId).isPresent();
    }

    public static boolean isManagedCategory(GuildConfig guildConfig, String categoryId) {
        if (!isConfiguredId(categoryId)) {
            return false;
        }
        return getRoutes(guildConfig).stream()
            .anyMatch(route -> route.categoryId().equals(categoryId));
    }

    public static boolean hasConfiguredRoutes(GuildConfig guildConfig) {
        return !getRoutes(guildConfig).isEmpty();
    }

    public static List<String> getManagedJoinChannelIds(GuildConfig guildConfig) {
        return getRoutes(guildConfig).stream()
            .map(Route::joinChannelId)
            .distinct()
            .toList();
    }

    public static List<String> getManagedCategoryIds(GuildConfig guildConfig) {
        return getRoutes(guildConfig).stream()
            .map(Route::categoryId)
            .distinct()
            .toList();
    }

    public static boolean isConfiguredId(String value) {
        return value != null
            && !value.isBlank()
            && !"DEFAULT_VALUE".equalsIgnoreCase(value)
            && !"unknown".equalsIgnoreCase(value);
    }

    private static Route parseRoute(Object raw) {
        if (!(raw instanceof Map<?, ?> rawMap)) {
            return null;
        }
        Object joinChannelId = rawMap.get(JOIN_CHANNEL_KEY);
        Object categoryId = rawMap.get(CATEGORY_KEY);
        if (joinChannelId == null || categoryId == null) {
            return null;
        }

        String joinId = String.valueOf(joinChannelId);
        String catId = String.valueOf(categoryId);
        if (!isConfiguredId(joinId) || !isConfiguredId(catId)) {
            return null;
        }
        return new Route(joinId, catId);
    }

    private static List<Route> sanitizeRoutes(List<Route> routes) {
        List<Route> sanitizedRoutes = new ArrayList<>();
        if (routes == null) {
            return sanitizedRoutes;
        }
        LinkedHashSet<Route> deduped = new LinkedHashSet<>();
        for (Route route : routes) {
            if (route == null || !isConfiguredId(route.joinChannelId()) || !isConfiguredId(route.categoryId())) {
                continue;
            }
            deduped.add(route);
        }
        sanitizedRoutes.addAll(deduped);
        return sanitizedRoutes;
    }

    public record Route(String joinChannelId, String categoryId) {
        public Route {
            Objects.requireNonNull(joinChannelId, "joinChannelId");
            Objects.requireNonNull(categoryId, "categoryId");
        }
    }
}
