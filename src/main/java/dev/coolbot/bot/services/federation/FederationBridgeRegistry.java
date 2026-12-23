package dev.coolbot.bot.services.federation;

import dev.coolbot.bot.db.dbutils.FederationUtils;
import dev.coolbot.bot.db.objects.Federation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Maps Discord channel/thread ids to active federation bridge sources.
 */
public final class FederationBridgeRegistry {

    public static final class Binding {
        public final String federationId;
        public final String sourceGuildId;

        public Binding(String federationId, String sourceGuildId) {
            this.federationId = federationId;
            this.sourceGuildId = sourceGuildId;
        }
    }

    private static final ConcurrentHashMap<String, CopyOnWriteArrayList<Binding>> BY_SOURCE = new ConcurrentHashMap<>();

    private FederationBridgeRegistry() {
    }

    public static void clear() {
        BY_SOURCE.clear();
    }

    public static void unregister(String federationId) {
        if (federationId == null) {
            return;
        }
        for (var e : new ArrayList<>(BY_SOURCE.entrySet())) {
            e.getValue().removeIf(b -> federationId.equals(b.federationId));
            if (e.getValue().isEmpty()) {
                BY_SOURCE.remove(e.getKey(), e.getValue());
            }
        }
    }

    public static void register(Federation f) {
        if (f == null || !"active".equals(f.getStatus())) {
            return;
        }
        long now = System.currentTimeMillis();
        if (f.getBridgeEndsAt() <= 0 || now >= f.getBridgeEndsAt()) {
            return;
        }
        Set<String> guilds = new LinkedHashSet<>();
        if (f.getHostGuildId() != null) {
            guilds.add(f.getHostGuildId());
        }
        for (Federation.MemberEntry m : f.getMemberGuilds()) {
            if (m.guildId != null && !"declined".equals(m.status) && !"left".equals(m.status)) {
                guilds.add(m.guildId);
            }
        }
        for (String gid : guilds) {
            Federation.GuildRelayBundle bundle = f.getRelayByGuildId().get(gid);
            if (bundle == null || bundle.bridge == null || !bundle.bridge.enabled) {
                continue;
            }
            String src = bundle.bridge.sourceThreadId != null && !bundle.bridge.sourceThreadId.isBlank()
                ? bundle.bridge.sourceThreadId
                : bundle.bridge.sourceChannelId;
            if (src == null || src.isBlank()) {
                continue;
            }
            BY_SOURCE.computeIfAbsent(src, k -> new CopyOnWriteArrayList<>())
                .add(new Binding(f.getSnowflakeID(), gid));
        }
    }

    public static List<Binding> bindingsForSource(String channelOrThreadId) {
        if (channelOrThreadId == null) {
            return List.of();
        }
        CopyOnWriteArrayList<Binding> list = BY_SOURCE.get(channelOrThreadId);
        return list == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(list));
    }

    public static void rebuildFromDatabase() {
        clear();
        for (Federation f : FederationUtils.findActiveBridging()) {
            register(f);
        }
    }
}
