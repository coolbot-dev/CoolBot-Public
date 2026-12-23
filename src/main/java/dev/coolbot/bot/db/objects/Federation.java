package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Cross-guild roster federation (together vs versus), invite token, linked rosters, relay targets.
 */
public class Federation extends DBObject {

    public static final int BRIDGE_WINDOW_MINUTES = 15;

    public static class RelayTarget {
        public String mode;
        public String parentChannelId;
        public String threadId;
        public String channelId;
    }

    public static class BridgeConfig {
        public String mode;
        public String sourceChannelId;
        public String sourceThreadId;
        public boolean enabled;
    }

    public static class GuildRelayBundle {
        public RelayTarget announcements;
        public BridgeConfig bridge;
    }

    public static class MemberEntry {
        public String guildId;
        public String status;
        public Long joinedAt;
        public String invitedByUserId;
    }

    private String hostGuildId;
    private String mode;
    private String status;
    private String title;
    private String createdByUserId;
    private long createdAt;
    private long updatedAt;
    private String inviteToken;
    private List<MemberEntry> memberGuilds;
    private Map<String, String> linkedRosters;
    private Map<String, Integer> maxSignupsByGuildId;
    /**
     * Versus: signup cap applied to a guild the first time it accepts an invite, if that guild has no explicit cap yet.
     */
    private Integer defaultPeerMaxSignups;
    private Map<String, GuildRelayBundle> relayByGuildId;
    /**
     * Denormalized roster ids from {@link #linkedRosters} for indexed queries (see {@link FederationUtils#findByLinkedRosterId}).
     */
    private List<String> linkedRosterIds;
    private long bridgeEndsAt;
    private long activeStartedAt;
    private long completedAt;
    private long cancelledAt;
    private boolean relayDegraded;

    public Federation() {
        super("invalid");
        this.status = "draft";
        this.mode = "together";
        this.memberGuilds = new ArrayList<>();
        this.linkedRosters = new HashMap<>();
        this.maxSignupsByGuildId = new HashMap<>();
        this.relayByGuildId = new HashMap<>();
        this.linkedRosterIds = new ArrayList<>();
        long now = System.currentTimeMillis();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public static String newFederationId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    public String getHostGuildId() {
        return hostGuildId;
    }

    public void setHostGuildId(String hostGuildId) {
        this.hostGuildId = hostGuildId;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
        this.updatedAt = System.currentTimeMillis();
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getCreatedByUserId() {
        return createdByUserId;
    }

    public void setCreatedByUserId(String createdByUserId) {
        this.createdByUserId = createdByUserId;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }

    public String getInviteToken() {
        return inviteToken;
    }

    public void setInviteToken(String inviteToken) {
        this.inviteToken = inviteToken;
        this.updatedAt = System.currentTimeMillis();
    }

    public List<MemberEntry> getMemberGuilds() {
        if (memberGuilds == null) {
            memberGuilds = new ArrayList<>();
        }
        return memberGuilds;
    }

    public void setMemberGuilds(List<MemberEntry> memberGuilds) {
        this.memberGuilds = memberGuilds == null ? new ArrayList<>() : memberGuilds;
    }

    public Map<String, String> getLinkedRosters() {
        if (linkedRosters == null) {
            linkedRosters = new HashMap<>();
        }
        return linkedRosters;
    }

    public void setLinkedRosters(Map<String, String> linkedRosters) {
        this.linkedRosters = linkedRosters == null ? new HashMap<>() : linkedRosters;
    }

    public Map<String, Integer> getMaxSignupsByGuildId() {
        if (maxSignupsByGuildId == null) {
            maxSignupsByGuildId = new HashMap<>();
        }
        return maxSignupsByGuildId;
    }

    public void setMaxSignupsByGuildId(Map<String, Integer> maxSignupsByGuildId) {
        this.maxSignupsByGuildId = maxSignupsByGuildId == null ? new HashMap<>() : maxSignupsByGuildId;
    }

    public Integer getDefaultPeerMaxSignups() {
        return defaultPeerMaxSignups;
    }

    public void setDefaultPeerMaxSignups(Integer defaultPeerMaxSignups) {
        this.defaultPeerMaxSignups = defaultPeerMaxSignups;
        this.updatedAt = System.currentTimeMillis();
    }

    public Map<String, GuildRelayBundle> getRelayByGuildId() {
        if (relayByGuildId == null) {
            relayByGuildId = new HashMap<>();
        }
        return relayByGuildId;
    }

    public void setRelayByGuildId(Map<String, GuildRelayBundle> relayByGuildId) {
        this.relayByGuildId = relayByGuildId == null ? new HashMap<>() : relayByGuildId;
    }

    public List<String> getLinkedRosterIds() {
        if (linkedRosterIds == null) {
            linkedRosterIds = new ArrayList<>();
        }
        return linkedRosterIds;
    }

    public void setLinkedRosterIds(List<String> linkedRosterIds) {
        this.linkedRosterIds = linkedRosterIds == null ? new ArrayList<>() : linkedRosterIds;
    }

    /** Rebuild {@link #linkedRosterIds} from {@link #linkedRosters} map values. Call before persisting. */
    public void syncLinkedRosterIdsFromMap() {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (String v : getLinkedRosters().values()) {
            if (v != null && !v.isBlank()) {
                ids.add(v);
            }
        }
        this.linkedRosterIds = new ArrayList<>(ids);
    }

    public long getBridgeEndsAt() {
        return bridgeEndsAt;
    }

    public void setBridgeEndsAt(long bridgeEndsAt) {
        this.bridgeEndsAt = bridgeEndsAt;
        this.updatedAt = System.currentTimeMillis();
    }

    public long getActiveStartedAt() {
        return activeStartedAt;
    }

    public void setActiveStartedAt(long activeStartedAt) {
        this.activeStartedAt = activeStartedAt;
    }

    public long getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(long completedAt) {
        this.completedAt = completedAt;
    }

    public long getCancelledAt() {
        return cancelledAt;
    }

    public void setCancelledAt(long cancelledAt) {
        this.cancelledAt = cancelledAt;
    }

    public boolean isRelayDegraded() {
        return relayDegraded;
    }

    public void setRelayDegraded(boolean relayDegraded) {
        this.relayDegraded = relayDegraded;
    }

    /** Roster delete guard: linked roster cannot be removed while not terminal. */
    public boolean rosterLinksLocked() {
        String s = status == null ? "" : status;
        return "draft".equals(s) || "inviting".equals(s) || "active".equals(s) || "read_only".equals(s);
    }

    /** API roster link/swap allowed for draft, inviting, and active (not read-only downgrade). */
    public boolean allowsRosterLinkMutations() {
        String s = status == null ? "" : status;
        return "draft".equals(s) || "inviting".equals(s) || "active".equals(s);
    }

    public boolean isHostReadOnlyMode() {
        return "read_only".equals(status);
    }

    @Override
    public int getCurrentVersion() {
        return 1;
    }
}
