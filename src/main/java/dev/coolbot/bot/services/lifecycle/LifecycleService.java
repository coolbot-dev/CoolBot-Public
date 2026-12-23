package dev.coolbot.bot.services.lifecycle;

import java.awt.Color;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBObjectCache;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.TicketCategoryUtils;
import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.objects.GuildActivity;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.GuildLifecycleMember;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.db.objects.TicketCategory;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.managers.GuildDebouncedEmbeds;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.TicketService;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.MessageUtil;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.exceptions.HierarchyException;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;
import net.dv8tion.jda.api.requests.ErrorResponse;
import org.bson.Document;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.TimeUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static com.mongodb.client.model.Filters.eq;

public class LifecycleService {

    public static final String COLLECTION = "guild_lifecycle_members";
    public static final String BLOCKER_AWAITING_STAFF_REVIEW = "awaiting_staff_review";
    public static final String BLOCKER_INACTIVITY_CUTOFF = "inactive_cutoff";
    private static final String DEFAULT_APPLICATION_CATEGORY_NAME = "Applications";
    private static final String DEFAULT_APPLICATION_CATEGORY_SLUG = "applications";
    private static final String BOOTSTRAP_ACTIVITY_EVENT = "ActivityProfileCreation";

    public static class SignalContext {
        private final Guild guild;
        private final Member member;
        private final GuildLifecycleMember lifecycle;
        private final GuildActivity activity;
        private final Ticket ticket;
        private final LifecycleConfig config;
        private final String actorUserId;
        private final String reason;
        private final String actionKey;
        private final boolean closeLinkedTicket;
        private final String closeReason;

        public SignalContext(
                Guild guild,
                Member member,
                GuildLifecycleMember lifecycle,
                GuildActivity activity,
                Ticket ticket,
                LifecycleConfig config,
                String actorUserId,
                String reason,
                String actionKey,
                boolean closeLinkedTicket,
                String closeReason
        ) {
            this.guild = guild;
            this.member = member;
            this.lifecycle = lifecycle;
            this.activity = activity;
            this.ticket = ticket;
            this.config = config;
            this.actorUserId = actorUserId;
            this.reason = reason;
            this.actionKey = actionKey;
            this.closeLinkedTicket = closeLinkedTicket;
            this.closeReason = closeReason;
        }

        public Guild getGuild() { return guild; }
        public Member getMember() { return member; }
        public GuildLifecycleMember getLifecycle() { return lifecycle; }
        public GuildActivity getActivity() { return activity; }
        public Ticket getTicket() { return ticket; }
        public LifecycleConfig getConfig() { return config; }
        public String getActorUserId() { return actorUserId; }
        public String getReason() { return reason; }
        public String getActionKey() { return actionKey; }
        public boolean isCloseLinkedTicket() { return closeLinkedTicket; }
        public String getCloseReason() { return closeReason; }
    }

    public static class TransitionRequest {
        private final GuildLifecycleMember.LifecycleStage targetStage;
        private final String actionKey;
        private final String actorUserId;
        private final String reason;
        private final boolean closeLinkedTicket;
        private final String closeReason;
        private final boolean recordAsTrackApproval;
        /** When true, target stage {@link LifecycleConfig.LifecycleRoleRule} must pass before the transition is applied (automation only; manual/API uses false). */
        private final boolean enforceTargetStageGates;
        /**
         * When non-null, canonical target stage id (may be a custom graph slug). Otherwise {@link #getTargetStage()}{@code .getApiValue()} is used.
         */
        private final String targetStageIdOverride;
        /**
         * When true, skip {@link LifecycleConfig#isTransitionAllowed(String, String)} so staff/API can move members to configured targets
         * even if the stage graph would not allow the edge (e.g. application ticket approve to a track stage).
         */
        private final boolean bypassStageGraph;

        public TransitionRequest(
                GuildLifecycleMember.LifecycleStage targetStage,
                String actionKey,
                String actorUserId,
                String reason,
                boolean closeLinkedTicket,
                String closeReason
        ) {
            this(targetStage, actionKey, actorUserId, reason, closeLinkedTicket, closeReason, false, false, null, false);
        }

        public TransitionRequest(
                GuildLifecycleMember.LifecycleStage targetStage,
                String actionKey,
                String actorUserId,
                String reason,
                boolean closeLinkedTicket,
                String closeReason,
                boolean recordAsTrackApproval
        ) {
            this(targetStage, actionKey, actorUserId, reason, closeLinkedTicket, closeReason, recordAsTrackApproval, false, null, false);
        }

        public TransitionRequest(
                GuildLifecycleMember.LifecycleStage targetStage,
                String actionKey,
                String actorUserId,
                String reason,
                boolean closeLinkedTicket,
                String closeReason,
                boolean recordAsTrackApproval,
                boolean enforceTargetStageGates
        ) {
            this(targetStage, actionKey, actorUserId, reason, closeLinkedTicket, closeReason, recordAsTrackApproval, enforceTargetStageGates, null, false);
        }

        public TransitionRequest(
                GuildLifecycleMember.LifecycleStage targetStage,
                String actionKey,
                String actorUserId,
                String reason,
                boolean closeLinkedTicket,
                String closeReason,
                boolean recordAsTrackApproval,
                boolean enforceTargetStageGates,
                String targetStageIdOverride
        ) {
            this(targetStage, actionKey, actorUserId, reason, closeLinkedTicket, closeReason, recordAsTrackApproval, enforceTargetStageGates, targetStageIdOverride, false);
        }

        public TransitionRequest(
                GuildLifecycleMember.LifecycleStage targetStage,
                String actionKey,
                String actorUserId,
                String reason,
                boolean closeLinkedTicket,
                String closeReason,
                boolean recordAsTrackApproval,
                boolean enforceTargetStageGates,
                String targetStageIdOverride,
                boolean bypassStageGraph
        ) {
            this.targetStage = targetStage;
            this.actionKey = actionKey;
            this.actorUserId = actorUserId;
            this.reason = reason;
            this.closeLinkedTicket = closeLinkedTicket;
            this.closeReason = closeReason;
            this.recordAsTrackApproval = recordAsTrackApproval;
            this.enforceTargetStageGates = enforceTargetStageGates;
            this.targetStageIdOverride = targetStageIdOverride != null && !targetStageIdOverride.isBlank()
                    ? targetStageIdOverride.trim().toLowerCase(Locale.ROOT)
                    : null;
            this.bypassStageGraph = bypassStageGraph;
        }

        /** Resolved destination stage id for the graph, roles, and persistence. */
        public String resolveTargetStageId() {
            if (targetStageIdOverride != null) {
                return targetStageIdOverride;
            }
            return targetStage != null ? targetStage.getApiValue() : null;
        }

        public GuildLifecycleMember.LifecycleStage getTargetStage() { return targetStage; }
        public String getActionKey() { return actionKey; }
        public String getActorUserId() { return actorUserId; }
        public String getReason() { return reason; }
        public boolean isCloseLinkedTicket() { return closeLinkedTicket; }
        public String getCloseReason() { return closeReason; }
        public boolean isRecordAsTrackApproval() { return recordAsTrackApproval; }
        public boolean isEnforceTargetStageGates() { return enforceTargetStageGates; }
        public boolean isBypassStageGraph() { return bypassStageGraph; }
    }

    public static class ActionCommand {
        private final String key;
        private final GuildLifecycleMember.LifecycleStage targetStage;
        private final String actorUserId;
        private final String reason;
        private final boolean closeLinkedTicket;
        private final String closeReason;
        /** When non-null, use for role pool / role actions instead of {@link #getTargetStage()}{@code .getApiValue()}. */
        private final String resolvedTargetStageId;
        /** True when staff/API explicitly bypassed entry gates for this transition. */
        private final boolean bypassEntryGates;

        public ActionCommand(
                String key,
                GuildLifecycleMember.LifecycleStage targetStage,
                String actorUserId,
                String reason,
                boolean closeLinkedTicket,
                String closeReason
        ) {
            this(key, targetStage, actorUserId, reason, closeLinkedTicket, closeReason, null, false);
        }

        public ActionCommand(
                String key,
                GuildLifecycleMember.LifecycleStage targetStage,
                String actorUserId,
                String reason,
                boolean closeLinkedTicket,
                String closeReason,
                String resolvedTargetStageId
        ) {
            this(key, targetStage, actorUserId, reason, closeLinkedTicket, closeReason, resolvedTargetStageId, false);
        }

        public ActionCommand(
                String key,
                GuildLifecycleMember.LifecycleStage targetStage,
                String actorUserId,
                String reason,
                boolean closeLinkedTicket,
                String closeReason,
                String resolvedTargetStageId,
                boolean bypassEntryGates
        ) {
            this.key = key;
            this.targetStage = targetStage;
            this.actorUserId = actorUserId;
            this.reason = reason;
            this.closeLinkedTicket = closeLinkedTicket;
            this.closeReason = closeReason;
            this.resolvedTargetStageId = resolvedTargetStageId != null && !resolvedTargetStageId.isBlank()
                    ? resolvedTargetStageId.trim().toLowerCase(Locale.ROOT)
                    : null;
            this.bypassEntryGates = bypassEntryGates;
        }

        public String getKey() { return key; }
        public GuildLifecycleMember.LifecycleStage getTargetStage() { return targetStage; }

        public String getResolvedTargetStageId() {
            if (resolvedTargetStageId != null) {
                return resolvedTargetStageId;
            }
            return targetStage != null ? targetStage.getApiValue() : null;
        }
        public String getActorUserId() { return actorUserId; }
        public String getReason() { return reason; }
        public boolean isCloseLinkedTicket() { return closeLinkedTicket; }
        public String getCloseReason() { return closeReason; }
        public boolean isBypassEntryGates() { return bypassEntryGates; }
    }

    public static class ActionContext {
        private final Guild guild;
        private final Member member;
        private final GuildLifecycleMember lifecycle;
        private final LifecycleConfig config;
        private final Ticket ticket;

        public ActionContext(Guild guild, Member member, GuildLifecycleMember lifecycle, LifecycleConfig config, Ticket ticket) {
            this.guild = guild;
            this.member = member;
            this.lifecycle = lifecycle;
            this.config = config;
            this.ticket = ticket;
        }

        public Guild getGuild() { return guild; }
        public Member getMember() { return member; }
        public GuildLifecycleMember getLifecycle() { return lifecycle; }
        public LifecycleConfig getConfig() { return config; }
        public Ticket getTicket() { return ticket; }
    }

    private final LifecycleRoleAuthorityPolicy roleAuthorityPolicy;
    private final List<LifecycleSignalProvider> signalProviders;
    private final List<LifecycleTransitionEvaluator> transitionEvaluators;
    private final List<LifecycleActionHandler> actionHandlers;

    public LifecycleService() {
        this.roleAuthorityPolicy = new CompareAwareLifecycleRoleAuthorityPolicy();
        this.signalProviders = List.of(
                new TicketLinkSignalProvider(),
                new ActivityProfileSignalProvider()
        );
        this.transitionEvaluators = List.of(
                new InactivityTransitionEvaluator()
        );
        this.actionHandlers = List.of(
                new StageRoleActionHandler(),
                new LinkedTicketActionHandler()
        );
    }

    public Optional<GuildLifecycleMember> findLifecycle(String guildId, String userId) {
        if (guildId == null || userId == null) {
            return Optional.empty();
        }
        return DBUtils.getObjInDB(COLLECTION, GuildLifecycleMember.snowflakeIdFor(guildId, userId), GuildLifecycleMember.class);
    }

    public List<GuildLifecycleMember> listByGuild(String guildId) {
        if (guildId == null || guildId.isBlank()) {
            return List.of();
        }
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION);
        List<GuildLifecycleMember> result = new ArrayList<>();
        for (Document document : collection.find(eq("guildId", guildId))) {
            GuildLifecycleMember lifecycle = GsonUtils.getGson().fromJson(document.toJson(), GuildLifecycleMember.class);
            DBObjectCache.put(COLLECTION, lifecycle);
            result.add(lifecycle);
        }
        return result;
    }

    public GuildLifecycleMember ensureLifecycleRecord(Guild guild, Member member) {
        return ensureLifecycleRecord(guild, member, false);
    }

    public GuildLifecycleMember ensureLifecycleRecordForJoin(Guild guild, Member member) {
        return ensureLifecycleRecord(guild, member, true);
    }

    private GuildLifecycleMember ensureLifecycleRecord(Guild guild, Member member, boolean joinedNow) {
        Optional<GuildLifecycleMember> existing = findLifecycle(guild.getId(), member.getId());
        if (existing.isPresent()) {
            GuildLifecycleMember lifecycle = existing.get();
            boolean dirty = false;
            if (lifecycle.getGuildId() == null || lifecycle.getGuildId().isBlank()) {
                lifecycle.setGuildId(guild.getId());
                dirty = true;
            }
            if (lifecycle.getUserId() == null || lifecycle.getUserId().isBlank()) {
                lifecycle.setUserId(member.getId());
                dirty = true;
            }
            if (lifecycle.getActivityProfileId() == null || lifecycle.getActivityProfileId().isBlank()) {
                lifecycle.setActivityProfileId(guild.getId() + ":" + member.getId());
                dirty = true;
            }
            if (dirty) {
                lifecycle.updateSelf();
            }
            return lifecycle;
        }

        GuildActivity activity = findOrCreateActivity(guild, member);
        LifecycleConfig bootstrapConfig = getConfig(guild);
        GuildLifecycleMember.LifecycleStage initialStage;
        String joinStageApiValue;
        if (joinedNow) {
            String joinId = bootstrapConfig.getMemberJoinStageIdEffective();
            GuildLifecycleMember.LifecycleStage parsedJoin = GuildLifecycleMember.LifecycleStage.parse(joinId, null);
            joinStageApiValue = parsedJoin != null ? parsedJoin.getApiValue() : joinId.trim().toLowerCase(Locale.ROOT);
            initialStage = parsedJoin != null ? parsedJoin : GuildLifecycleMember.LifecycleStage.MEMBER;
        } else {
            initialStage = determineGrandfatheredStage(guild, activity);
            joinStageApiValue = initialStage.getApiValue();
        }
        GuildLifecycleMember lifecycle = new GuildLifecycleMember(guild.getId(), member.getId());
        if (joinedNow) {
            lifecycle.setStageValue(joinStageApiValue);
        } else {
            lifecycle.setStage(initialStage);
        }
        GuildLifecycleMember.LifecycleStage previousEnum = GuildLifecycleMember.LifecycleStage.parse(joinStageApiValue, GuildLifecycleMember.LifecycleStage.MEMBER);
        lifecycle
                .setPreviousActiveStage(isInactivityManagedStage(bootstrapConfig, joinStageApiValue) ? previousEnum : GuildLifecycleMember.LifecycleStage.MEMBER)
                .setEnteredStageAt(System.currentTimeMillis())
                .setActivityProfileId(guild.getId() + ":" + member.getId());
        if (lifecycle.getStage() == GuildLifecycleMember.LifecycleStage.INACTIVE) {
            lifecycle.addBlocker(BLOCKER_INACTIVITY_CUTOFF);
        }
        lifecycle.addHistoryEntry(new GuildLifecycleMember.HistoryEntry(
                System.currentTimeMillis(),
                null,
                joinedNow ? lifecycle.getStage() : initialStage,
                "system",
                joinedNow ? "Member joined server" : "Lifecycle bootstrap",
                null,
                joinedNow ? "member_joined" : "bootstrap"
        ));
        lifecycle.updateSelf();
        return lifecycle;
    }

    public List<GuildLifecycleMember> ensureAllMembers(Guild guild) {
        List<GuildLifecycleMember> members = new ArrayList<>();
        for (Member member : guild.getMembers()) {
            if (member.getUser().isBot()) {
                continue;
            }
            members.add(ensureLifecycleRecord(guild, member));
        }
        return members;
    }

    public Map<GuildLifecycleMember.LifecycleStage, Long> summarize(Collection<GuildLifecycleMember> members) {
        Map<GuildLifecycleMember.LifecycleStage, Long> counts = new EnumMap<>(GuildLifecycleMember.LifecycleStage.class);
        for (GuildLifecycleMember.LifecycleStage stage : GuildLifecycleMember.LifecycleStage.values()) {
            counts.put(stage, 0L);
        }
        if (members == null) {
            return counts;
        }
        for (GuildLifecycleMember member : members) {
            counts.put(member.getStage(), counts.getOrDefault(member.getStage(), 0L) + 1);
        }
        return counts;
    }

    public GuildActivity findOrCreateActivity(Guild guild, Member member) {
        return DBUtils.findGuildActvityByID(guild.getId() + ":" + member.getId())
                .orElseGet(() -> (GuildActivity) new GuildActivity(guild.getId() + ":" + member.getId()).updateSelf());
    }

    public GuildLifecycleMember handleMemberJoined(Guild guild, Member member) {
        GuildLifecycleMember lifecycle = ensureLifecycleRecordForJoin(guild, member);
        emitSignal(LifecycleSignal.MEMBER_JOINED, new SignalContext(
                guild,
                member,
                lifecycle,
                findOrCreateActivity(guild, member),
                null,
                getConfig(guild),
                "system",
                "Member joined server",
                "member_joined",
                false,
                null
        ));
        return lifecycle;
    }

    public void deleteLifecycleRecord(String guildId, String userId) {
        if (guildId == null || guildId.isBlank() || userId == null || userId.isBlank()) {
            return;
        }
        DBUtils.deleteObject(COLLECTION, GuildLifecycleMember.snowflakeIdFor(guildId, userId));
    }

    public GuildLifecycleMember handleLifecycleTicketCreated(Guild guild, Ticket ticket) {
        if (guild == null || ticket == null || ticket.getInitatiorID() == null || ticket.getInitatiorID().isBlank()) {
            return null;
        }
        Member member = guild.getMemberById(ticket.getInitatiorID());
        if (member == null || member.getUser().isBot()) {
            return null;
        }
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
        emitSignal(LifecycleSignal.TICKET_CREATED, new SignalContext(
                guild,
                member,
                lifecycle,
                findOrCreateActivity(guild, member),
                ticket,
                getConfig(guild),
                ticket.getInitatiorID(),
                "Lifecycle application ticket created",
                "ticket_created",
                false,
                null
        ));
        return lifecycle;
    }

    public GuildLifecycleMember handleLifecycleTicketUpdated(Guild guild, Ticket ticket, String actorUserId) {
        if (guild == null || ticket == null || ticket.getInitatiorID() == null || ticket.getInitatiorID().isBlank()) {
            return null;
        }
        Member member = guild.getMemberById(ticket.getInitatiorID());
        if (member == null || member.getUser().isBot()) {
            return null;
        }
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
        emitSignal(LifecycleSignal.TICKET_UPDATED, new SignalContext(
                guild,
                member,
                lifecycle,
                findOrCreateActivity(guild, member),
                ticket,
                getConfig(guild),
                actorUserId,
                "Lifecycle ticket updated",
                "ticket_updated",
                false,
                null
        ));
        return lifecycle;
    }

    public GuildLifecycleMember handleMemberMarkedInactive(Guild guild, Member member, GuildActivity activity) {
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
        emitSignal(LifecycleSignal.INACTIVITY_CUTOFF, new SignalContext(
                guild,
                member,
                lifecycle,
                activity,
                getLinkedTicket(lifecycle),
                getConfig(guild),
                "system",
                "Activity monitor marked member inactive",
                "inactivity_cutoff",
                false,
                null
        ));
        return lifecycle;
    }

    public GuildLifecycleMember handleMemberReactivated(Guild guild, Member member, GuildActivity activity) {
        return handleMemberReactivated(guild, member, activity, null, null);
    }

    /**
     * @param restoreActorUserId lifecycle signal actor when restoring from {@code inactive}; {@code null} → {@code "system"}
     * @param restoreReason      lifecycle signal reason; {@code null} or blank → {@code "Activity resumed"}
     */
    public GuildLifecycleMember handleMemberReactivated(
            Guild guild,
            Member member,
            GuildActivity activity,
            String restoreActorUserId,
            String restoreReason
    ) {
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
        String actor = restoreActorUserId != null && !restoreActorUserId.isBlank() ? restoreActorUserId.trim() : "system";
        String reason = restoreReason != null && !restoreReason.isBlank() ? restoreReason.trim() : "Activity resumed";
        emitSignal(LifecycleSignal.INACTIVITY_RESTORED, new SignalContext(
                guild,
                member,
                lifecycle,
                activity,
                getLinkedTicket(lifecycle),
                getConfig(guild),
                actor,
                reason,
                "restore",
                false,
                null
        ));
        return lifecycle;
    }

    /**
     * Activity Monitor: if the member has the configured inactive role (and is not ignored), re-add stored roles and
     * then {@link #handleMemberReactivated} (lifecycle restore from {@code inactive}) when not using legacy strip mode.
     * Shared by Discord activity listeners and dashboard &quot;mark active&quot;.
     */
    public void maybeReactivateFromActivityMonitor(Guild guild, GuildActivity activity) {
        maybeReactivateFromActivityMonitor(guild, activity, null, null);
    }

    /**
     * @param inactivityRestoreActorUserId passed to {@link #handleMemberReactivated} on success (e.g. staff id for dashboard mark-active)
     * @param inactivityRestoreReason        passed to {@link #handleMemberReactivated} on success
     */
    public void maybeReactivateFromActivityMonitor(
            Guild guild,
            GuildActivity activity,
            String inactivityRestoreActorUserId,
            String inactivityRestoreReason
    ) {
        if (!Bot.isReady || guild == null || activity == null) {
            return;
        }
        GuildConfig config = GuildsUtils.findGuildByID(guild.getId());
        if (config == null) {
            return;
        }
        GuildFeature activityMonitor = config.getFeature(GuildFeatureType.ACTIVITYMONITOR);
        if (!activityMonitor.isEnabled()) {
            return;
        }
        String logChannelID = activityMonitor.getOption("log_channel").getValue();
        boolean dryRun = getConfig(guild).isActivityRoleDryRun();
        boolean legacyRoleStrip = getConfig(guild).isActivityMonitorLegacyRoleStrip();
        String userID = activity.getSnowflakeID().split(":")[1];
        Member member = guild.getMemberById(userID);
        if (member == null) {
            return;
        }
        boolean canManage = true;
        boolean hasInactiveRole = false;
        Set<String> ignoredRoleIds = new HashSet<>(activityMonitor.getOption("ignored_roles").getValues());
        for (Role role : member.getRoles()) {
            if (ignoredRoleIds.contains(role.getId())) {
                canManage = false;
            }
            if (role.getId().equals(activityMonitor.getOption("inactive_role").getValue())) {
                hasInactiveRole = true;
            }
        }
        canManage = canManage && hasInactiveRole;
        if (!canManage) {
            return;
        }
        List<Role> rolesToAdd = new ArrayList<>();
        for (String roleID : activity.getRoleIDs()) {
            Role roleById = guild.getRoleById(roleID);
            if (roleById == null) {
                continue;
            }
            rolesToAdd.add(roleById);
        }
        // Legacy strip mode should restore exactly what Activity Monitor stored, including RSI Compare-managed roles.
        // Compare authority filtering applies only to lifecycle (non-legacy) restore flow.
        List<Role> eligibleRolesToAdd = legacyRoleStrip ? new ArrayList<>(rolesToAdd) : filterRolesForRestore(guild, member, rolesToAdd);
        if (!legacyRoleStrip) {
            LifecycleConfig restoreConfig = getConfig(guild);
            if (restoreConfig != null && restoreConfig.usesManagedLifecycleRolePool()) {
                GuildLifecycleMember lifecycleForRestore = ensureLifecycleRecord(guild, member);
                if (lifecycleForRestore.getStage() == GuildLifecycleMember.LifecycleStage.INACTIVE) {
                    Optional<String> restoreTargetStage = previewInactivityRestoreTargetStageId(
                            guild,
                            member,
                            lifecycleForRestore,
                            restoreConfig,
                            activity
                    );
                    String managedTargetStage = restoreTargetStage.orElse(GuildLifecycleMember.LifecycleStage.INACTIVE.getApiValue());
                    eligibleRolesToAdd = filterRestoreRolesForLifecycleManagedPool(
                            guild,
                            eligibleRolesToAdd,
                            managedTargetStage
                    );
                }
            }
        }
        final List<Role> eligibleRolesToAddFinal = eligibleRolesToAdd;
        String storedRoleIdsForLog = activity.getRoleIDs() != null
                ? activity.getRoleIDs().stream().collect(Collectors.joining(","))
                : "null";
        String eligibleRoleIdsForLog = eligibleRolesToAddFinal.stream().map(Role::getId).collect(Collectors.joining(","));
        Log.info("Activity Monitor: restore role set prepared | " + Log.memberContext(member)
                + " storedRoleCount=" + (activity.getRoleIDs() != null ? activity.getRoleIDs().size() : 0)
                + " eligibleRoleCount=" + eligibleRolesToAddFinal.size()
                + " storedRoleIds=[" + storedRoleIdsForLog + "]"
                + " eligibleRoleIds=[" + eligibleRoleIdsForLog + "]");
        if (dryRun) {
            Log.info("Activity Monitor: Dry-run restore | " + Log.memberContext(member));
            StringBuilder desc = new StringBuilder();
            desc.append(member.getAsMention()).append(" performed an activity, ").append(activity.getLastEvent())
                    .append(", and Cool Bot would re-add these roles:\n");
            if (eligibleRolesToAddFinal.isEmpty()) {
                desc.append("None\n");
            } else {
                for (Role role : eligibleRolesToAddFinal) {
                    desc.append(role.getAsMention()).append("\n");
                }
            }
            EmbedBuilder eb = EmbedUtils.getBuilder().setColor(Color.ORANGE).setTitle("ActivityMonitor - Dry Run Adding Roles")
                    .setDescription(desc).setFooter("Activity Monitor - Cool Bot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion())
                    .setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());
            GuildDebouncedEmbeds.enqueue(guild, logChannelID, eb.build());
            return;
        }
        if (eligibleRolesToAddFinal.isEmpty()) {
            Log.info("Activity Monitor: No eligible stored roles to re-add; proceeding with activity restore without role mutation | "
                    + Log.memberContext(member));
            activity.setActive(true).updateSelf();
            if (!legacyRoleStrip) {
                handleMemberReactivated(
                        guild,
                        member,
                        activity,
                        inactivityRestoreActorUserId,
                        inactivityRestoreReason
                );
            }
            StringBuilder desc = new StringBuilder();
            desc.append(member.getAsMention()).append(" has performed an activity, ").append(activity.getLastEvent())
                    .append(" but no eligible stored roles were found to re-add.\n")
                    .append("Stored roles (from activity profile):\n");
            if (activity.getRoleIDs() == null || activity.getRoleIDs().isEmpty()) {
                desc.append("None\n");
            } else {
                for (String roleId : activity.getRoleIDs()) {
                    desc.append("<@&").append(roleId).append(">\n");
                }
            }
            EmbedBuilder eb = EmbedUtils.getBuilder()
                    .setColor(Color.ORANGE)
                    .setTitle("ActivityMonitor - No Eligible Roles")
                    .setDescription(desc)
                    .setFooter("Activity Monitor - Cool Bot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion())
                    .setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());
            GuildDebouncedEmbeds.enqueue(guild, logChannelID, eb.build());
            return;
        }
        try {
            guild.modifyMemberRoles(member, eligibleRolesToAddFinal).reason("Adding roles due to activity resume - Activity Monitor")
                    .queue(success -> {
                        activity.setActive(true).updateSelf();
                        if (!legacyRoleStrip) {
                            handleMemberReactivated(
                                    guild,
                                    member,
                                    activity,
                                    inactivityRestoreActorUserId,
                                    inactivityRestoreReason
                            );
                        }
                        Log.info("Activity Monitor: Re-added roles | " + Log.memberContext(member)
                                + " eligibleRoleCount=" + eligibleRolesToAddFinal.size());
                        StringBuilder desc = new StringBuilder();
                        desc.append(member.getAsMention()).append(" has performed an activity, ").append(activity.getLastEvent())
                                .append(" and their roles have been re-added\n");
                        for (Role role : eligibleRolesToAddFinal) {
                            desc.append(role.getAsMention()).append("\n");
                        }
                        EmbedBuilder eb = EmbedUtils.getBuilder().setColor(Color.GREEN).setTitle("ActivityMonitor - Adding Roles")
                                .setDescription(desc).setFooter("Activity Monitor - Cool Bot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion())
                                .setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());
                        GuildDebouncedEmbeds.enqueue(guild, logChannelID, eb.build());
                        Set<String> currentRoleIds = member.getRoles().stream().map(Role::getId).collect(Collectors.toSet());
                        List<String> missingEligibleRoleIds = eligibleRolesToAddFinal.stream()
                                .map(Role::getId)
                                .filter(roleId -> !currentRoleIds.contains(roleId))
                                .collect(Collectors.toList());
                        if (!missingEligibleRoleIds.isEmpty()) {
                            Log.warn("Activity Monitor: Discord role mutation callback succeeded but some eligible roles are still missing | "
                                    + Log.memberContext(member)
                                    + " missingEligibleRoleIds=[" + String.join(",", missingEligibleRoleIds) + "]");
                        }
                    }, failure -> {
                        Log.info("Activity Monitor: Failed to re-add roles | " + Log.memberContext(member)
                                + " error=" + failure.getMessage());
                        StringBuilder desc = new StringBuilder();
                        desc.append(member.getAsMention()).append(" has performed an activity, ").append(activity.getLastEvent())
                                .append(" and Cool Bot encountered an error:  ")
                                .append(failure.getCause()).append(" when attempting to re-add roles.\nPrevious role list:\n");
                        for (String roleID : activity.getRoleIDs()) {
                            desc.append("<@&").append(roleID).append(">\n");
                        }
                        desc.append("\nEligible role list (post-filter) attempted:\n");
                        if (eligibleRolesToAddFinal.isEmpty()) {
                            desc.append("None\n");
                        } else {
                            for (Role role : eligibleRolesToAddFinal) {
                                desc.append(role.getAsMention()).append("\n");
                            }
                        }
                        EmbedBuilder eb = EmbedUtils.getBuilder().setColor(Color.RED).setTitle("ActivityMonitor - Failure Adding Roles")
                                .setDescription(desc).setFooter("Activity Monitor - Cool Bot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion())
                                .setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());
                        GuildDebouncedEmbeds.enqueue(guild, logChannelID, eb.build());
                    });
        } catch (Exception e) {
            if (e instanceof HierarchyException) {
                Log.info("Activity Monitor: Hierarchy Exception when attempting to re-add roles | "
                        + Log.memberContext(member) + " error=" + e.getMessage());
                if (Boolean.parseBoolean(activityMonitor.getOption("showhierarchyerrors").getValue())) {
                    StringBuilder desc = new StringBuilder();
                    desc.append(member.getAsMention()).append(" has performed an activity, ").append(activity.getLastEvent())
                            .append(" and Cool Bot encountered an error:  ")
                            .append(e.getCause()).append(" when attempting to re-add roles.\nPrevious role list:\n");
                    for (String roleID : activity.getRoleIDs()) {
                        desc.append("<@&").append(roleID).append(">\n");
                    }
                    EmbedBuilder eb = EmbedUtils.getBuilder().setColor(Color.RED).setTitle("ActivityMonitor - Failure Adding Roles")
                            .setDescription(desc).setFooter("Activity Monitor - Cool Bot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion())
                            .setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());
                    GuildDebouncedEmbeds.enqueue(guild, logChannelID, eb.build());
                }
            }
            if (e instanceof InsufficientPermissionException) {
                Log.info("Activity Monitor: Insufficient Permission Exception when attempting to re-add roles | "
                        + Log.memberContext(member) + " error=" + e.getMessage());
                MessageUtil.sendMessage(guild, logChannelID, guild.getOwner().getAsMention() + " Cool Bot does not have the required permissions to manage member roles!", null);
            }
        }
    }

    public GuildLifecycleMember handleActivityRecorded(Guild guild, Member member, GuildActivity activity) {
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
        emitSignal(LifecycleSignal.ACTIVITY_RECORDED, new SignalContext(
                guild,
                member,
                lifecycle,
                activity,
                getLinkedTicket(lifecycle),
                getConfig(guild),
                member.getId(),
                "Activity recorded",
                "activity_recorded",
                false,
                null
        ));
        return lifecycle;
    }

    /** Event name stored on {@link GuildActivity} when staff marks a member active from the dashboard. */
    public static final String DASHBOARD_MARK_ACTIVE_EVENT = "DashboardMarkActive";

    /**
     * Staff/dashboard: sets {@link GuildActivity} to active now with a recorded qualifying activity event,
     * emits {@link LifecycleSignal#ACTIVITY_RECORDED} (actor = staff user id), then runs the same Activity Monitor
     * reactivation path as Discord activity (re-add stored roles and lifecycle restore from {@code inactive} when applicable).
     */
    public GuildLifecycleMember recordStaffMarkedActive(Guild guild, Member target, String actorUserId, String reason) {
        if (guild == null || target == null || target.getUser().isBot()) {
            throw new IllegalArgumentException("Invalid member");
        }
        GuildActivity activity = findOrCreateActivity(guild, target);
        activity.recordActivity(ZonedDateTime.now(), DASHBOARD_MARK_ACTIVE_EVENT).updateSelf();
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, target);
        String actor = actorUserId != null && !actorUserId.isBlank() ? actorUserId.trim() : "system";
        String signalReason = reason != null && !reason.isBlank()
                ? reason.trim()
                : "Staff marked member active (dashboard)";
        emitSignal(LifecycleSignal.ACTIVITY_RECORDED, new SignalContext(
                guild,
                target,
                lifecycle,
                activity,
                getLinkedTicket(lifecycle),
                getConfig(guild),
                actor,
                signalReason,
                "dashboard_mark_active",
                false,
                null
        ));
        maybeReactivateFromActivityMonitor(guild, activity, actor, signalReason);
        return lifecycle;
    }

    public boolean isAutomationSuppressed(Guild guild, Member member) {
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
        return lifecycle.isAutomationPaused() || lifecycle.isProtectedFromInactivity();
    }

    public GuildLifecycleMember setAutomationPaused(Guild guild, Member member, boolean paused, String actorUserId, String reason) {
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
        lifecycle.setAutomationPaused(paused);
        lifecycle.addHistoryEntry(new GuildLifecycleMember.HistoryEntry(
                System.currentTimeMillis(),
                lifecycle.getStage(),
                lifecycle.getStage(),
                actorUserId != null ? actorUserId : "system",
                reason != null ? reason : (paused ? "Lifecycle automation paused" : "Lifecycle automation resumed"),
                lifecycle.getCurrentTicketId(),
                paused ? "pause_automation" : "resume_automation"
        ));
        lifecycle.updateSelf();
        return lifecycle;
    }

    public GuildLifecycleMember setProtectedFromInactivity(Guild guild, Member member, boolean protectedFromInactivity, String actorUserId, String reason) {
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
        lifecycle.setProtectedFromInactivity(protectedFromInactivity);
        lifecycle.addHistoryEntry(new GuildLifecycleMember.HistoryEntry(
                System.currentTimeMillis(),
                lifecycle.getStage(),
                lifecycle.getStage(),
                actorUserId != null ? actorUserId : "system",
                reason != null ? reason : (protectedFromInactivity ? "Member protected from inactivity" : "Member inactivity protection removed"),
                lifecycle.getCurrentTicketId(),
                protectedFromInactivity ? "protect_from_inactivity" : "unprotect_from_inactivity"
        ));
        lifecycle.updateSelf();
        return lifecycle;
    }

    /**
     * Applies a manual lifecycle action (e.g. approve, reject, restore, promote_to_member).
     * <p>
     * <b>Idempotency:</b> The "restore" action transitions the member from INACTIVE to
     * previousActiveStage and runs the stage role handler (add/remove roles for that stage).
     * Applying restore again when the member is already in that stage is effectively a no-op:
     * the stage is unchanged and the role set is already applied, so the operation is
     * naturally idempotent.
     */
    public GuildLifecycleMember applyManualAction(
            Guild guild,
            Member member,
            String actionKey,
            String actorUserId,
            String reason,
            boolean closeLinkedTicket,
            String closeReason
    ) {
        return applyManualAction(guild, member, actionKey, actorUserId, reason, closeLinkedTicket, closeReason, null);
    }

    /**
     * Same as {@link #applyManualAction(Guild, Member, String, String, String, boolean, String)} but when
     * actionKey is "approve" and applicationCategoryId is set, if the category is configured as a track application
     * (target stage set), transitions to that stage instead of the default approved stage.
     */
    public GuildLifecycleMember applyManualAction(
            Guild guild,
            Member member,
            String actionKey,
            String actorUserId,
            String reason,
            boolean closeLinkedTicket,
            String closeReason,
            String applicationCategoryId
    ) {
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
        LifecycleConfig config = getConfig(guild);
        String normAction = normalizeActionKey(actionKey);
        GuildLifecycleMember.LifecycleStage targetStage;
        String targetStageIdOverride = null;

        if ("approve".equals(normAction)) {
            String tid;
            if (applicationCategoryId != null && !applicationCategoryId.isBlank()) {
                tid = config.getApplicationApprovalTargetStageId(applicationCategoryId.trim());
            } else {
                tid = config.getApprovedStage().getApiValue();
            }
            GuildLifecycleMember.LifecycleStage parsed = GuildLifecycleMember.LifecycleStage.parse(tid, null);
            if (parsed != null) {
                targetStage = parsed;
            } else if (tid != null && !tid.isBlank()) {
                targetStage = GuildLifecycleMember.LifecycleStage.MEMBER;
                targetStageIdOverride = tid.trim().toLowerCase(Locale.ROOT);
            } else {
                targetStage = config.getApprovedStage();
            }
        } else {
            targetStage = resolveManualActionTarget(lifecycle, config, actionKey);
        }

        if (targetStage == null) {
            throw new IllegalArgumentException("Unsupported lifecycle action: " + actionKey);
        }
        String effectiveTargetId = targetStageIdOverride != null ? targetStageIdOverride : targetStage.getApiValue();
        if (LifecycleConfig.isStageDisabled(config.getEffectiveStageDefinitions(), effectiveTargetId)
                && !effectiveTargetId.equals(lifecycle.getStageValue())) {
            throw new IllegalArgumentException("Target stage is disabled: " + effectiveTargetId);
        }
        boolean ticketApplicationDecision = applicationCategoryId != null && !applicationCategoryId.isBlank()
                && ("approve".equals(normAction) || "reject".equals(normAction));
        if (!ticketApplicationDecision && !config.isTransitionAllowed(lifecycle.getStageValue(), effectiveTargetId)) {
            throw new IllegalArgumentException("Transition from " + lifecycle.getStageValue() + " to " + effectiveTargetId + " is not allowed by the stage graph.");
        }
        boolean recordAsTrackApproval = applicationCategoryId != null && !applicationCategoryId.isBlank()
                && "approve".equals(normAction);
        TransitionRequest request = new TransitionRequest(
                targetStage,
                normAction,
                actorUserId != null ? actorUserId : "system",
                reason,
                closeLinkedTicket,
                closeReason,
                recordAsTrackApproval,
                false,
                targetStageIdOverride,
                ticketApplicationDecision
        );
        transition(guild, member, lifecycle, config, getLinkedTicket(lifecycle), request);
        return lifecycle;
    }

    /**
     * Manual stage move (dashboard). Optionally replaces {@linkplain GuildLifecycleMember#getApprovedTrackStageIds() approved track ids}
     * and/or records staff review only after a successful transition.
     *
     * @param replaceApprovedTrackStageIds when non-null, replaces the member’s approved-track list after the transition succeeds (empty list clears it)
     */
    public GuildLifecycleMember applyStageTransition(
            Guild guild,
            Member member,
            String targetStageIdRaw,
            String actorUserId,
            String reason,
            boolean closeLinkedTicket,
            String closeReason,
            boolean enforceTargetStageGates,
            List<String> replaceApprovedTrackStageIds,
            boolean recordReview,
            boolean bypassStageGraph
    ) {
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
        LifecycleConfig config = getConfig(guild);
        if (targetStageIdRaw == null || targetStageIdRaw.isBlank()) {
            throw new IllegalArgumentException("targetStageId is required");
        }
        String tid = targetStageIdRaw.trim().toLowerCase(Locale.ROOT);
        GuildLifecycleMember.LifecycleStage parsed = GuildLifecycleMember.LifecycleStage.parse(tid, null);
        GuildLifecycleMember.LifecycleStage targetStage;
        String targetStageIdOverride = null;
        if (parsed != null) {
            targetStage = parsed;
        } else {
            targetStage = GuildLifecycleMember.LifecycleStage.MEMBER;
            targetStageIdOverride = tid;
        }
        String effectiveTargetId = targetStageIdOverride != null ? targetStageIdOverride : targetStage.getApiValue();
        if (LifecycleConfig.isStageDisabled(config.getEffectiveStageDefinitions(), effectiveTargetId)
                && !effectiveTargetId.equals(lifecycle.getStageValue())) {
            throw new IllegalArgumentException("Target stage is disabled: " + effectiveTargetId);
        }
        if (!bypassStageGraph && !config.isTransitionAllowed(lifecycle.getStageValue(), effectiveTargetId)) {
            throw new IllegalArgumentException("Transition from " + lifecycle.getStageValue() + " to " + effectiveTargetId + " is not allowed by the stage graph.");
        }
        TransitionRequest request = new TransitionRequest(
                targetStage,
                "transition",
                actorUserId != null ? actorUserId : "system",
                reason,
                closeLinkedTicket,
                closeReason,
                false,
                enforceTargetStageGates,
                targetStageIdOverride,
                bypassStageGraph
        );
        boolean applied = transition(guild, member, lifecycle, config, getLinkedTicket(lifecycle), request);
        if (enforceTargetStageGates && !applied) {
            throw new IllegalArgumentException(
                    "Target stage requirements are not met for this member (e.g. time in stage, tickets, or engagement). "
                            + "Enable \"Bypass stage graph & entry gates\" in the dashboard to override.");
        }
        if (applied) {
            if (replaceApprovedTrackStageIds != null) {
                List<String> norm = replaceApprovedTrackStageIds.stream()
                        .filter(Objects::nonNull)
                        .map(s -> s.trim().toLowerCase(Locale.ROOT))
                        .filter(s -> !s.isBlank())
                        .distinct()
                        .collect(Collectors.toList());
                lifecycle.setApprovedTrackStageIds(norm);
                lifecycle.updateSelf();
            }
            if (recordReview) {
                lifecycle.setLastReviewAt(System.currentTimeMillis());
                lifecycle.updateSelf();
            }
        }
        return lifecycle;
    }

    /**
     * Renames a stage for all lifecycle members in the guild (e.g. when slug is changed in the dashboard).
     * Call this before saving config that uses the new stage id.
     * @return number of members updated
     */
    public int renameStage(String guildId, String fromId, String toId) {
        if (guildId == null || fromId == null || toId == null || fromId.isBlank() || toId.isBlank()) {
            return 0;
        }
        String from = fromId.trim().toLowerCase();
        String to = toId.trim().toLowerCase();
        if (from.equals(to)) return 0;
        int count = 0;
        for (GuildLifecycleMember lifecycle : listByGuild(guildId)) {
            if (from.equals(lifecycle.getStageValue())) {
                lifecycle.setStageValue(to);
                lifecycle.updateSelf();
                count++;
            }
        }
        return count;
    }

    public LifecycleConfig getConfig(Guild guild) {
        return LifecycleConfig.fromGuildConfig(GuildsUtils.findGuildByID(guild.getId()));
    }

    /**
     * Days without tracked activity before Activity Monitor may treat the member as inactive for this check.
     * When the member has a lifecycle row and their current stage defines {@link LifecycleConfig.StageDefinition#getActivityMonitorInactiveCutoffDays()},
     * that value wins; otherwise {@code globalCutoffDays} from the ACTIVITYMONITOR feature is used.
     */
    public int resolveActivityMonitorInactiveCutoffDays(Guild guild, Member member, int globalCutoffDays) {
        int safeGlobal = Math.max(1, globalCutoffDays);
        if (guild == null || member == null) {
            return safeGlobal;
        }
        Optional<GuildLifecycleMember> row = findLifecycle(guild.getId(), member.getId());
        if (row.isEmpty()) {
            return safeGlobal;
        }
        String stageId = row.get().getStageValue();
        if (stageId == null || stageId.isBlank()) {
            return safeGlobal;
        }
        String idNorm = stageId.trim().toLowerCase();
        LifecycleConfig config = getConfig(guild);
        for (LifecycleConfig.StageDefinition def : config.getEffectiveStageDefinitions()) {
            if (def.getId() == null || def.getId().isBlank()) {
                continue;
            }
            if (!def.getId().trim().toLowerCase().equals(idNorm)) {
                continue;
            }
            Integer override = def.getActivityMonitorInactiveCutoffDays();
            if (override != null && override > 0) {
                return override;
            }
            break;
        }
        return safeGlobal;
    }

    public LifecycleConfig updateConfig(Guild guild, LifecycleConfig config) {
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        config.clearApplicationTicketDerivedStateIfDisabled();
        config.persist(guildConfig).updateSelf();
        return LifecycleConfig.fromGuildConfig(guildConfig);
    }

    /**
     * For each lifecycle application category, sets {@link LifecycleConfig.LifecycleRoleRule#setRequireStaffApprovalTicketCategoryId(String)}
     * on that flow’s target stage (first category wins when several flows share a target). Lets staff configure the application once under
     * Lifecycle → Applications without re-picking the category on the stage graph.
     */
    public void syncStaffApprovalTicketCategoriesFromApplicationFlows(LifecycleConfig config) {
        if (config == null) {
            return;
        }
        Map<String, String> firstCategoryByTarget = new LinkedHashMap<>();
        for (String catId : config.getApplicationCategoryIds()) {
            if (catId == null || catId.isBlank()) {
                continue;
            }
            String trimmedCat = catId.trim();
            String target = config.resolveApplicationTargetStageFromTrackMapOnly(trimmedCat);
            firstCategoryByTarget.putIfAbsent(target, trimmedCat);
        }
        Map<String, LifecycleConfig.LifecycleRoleRule> rules = config.getStageRoleRules();
        for (Map.Entry<String, String> e : firstCategoryByTarget.entrySet()) {
            String stageKey = e.getKey().trim().toLowerCase(Locale.ROOT);
            String categoryForGate = e.getValue();
            LifecycleConfig.LifecycleRoleRule rule = rules.computeIfAbsent(stageKey, k -> new LifecycleConfig.LifecycleRoleRule());
            rule.setRequireStaffApprovalTicketCategoryId(categoryForGate);
        }
    }

    /**
     * If non-empty, the member should not open an application ticket from the panel (or auto-create on join).
     * Uses the same numeric / org gates as entering the approval target stage, but skips ticket-derived requirements
     * ({@code requireStaffApprovalTicketCategoryId}, {@code requireApplicationTicketApproved}).
     */
    public Optional<String> explainApplicationPanelGateBlocker(Guild guild, Member member, String ticketCategoryId) {
        if (guild == null || member == null || ticketCategoryId == null || ticketCategoryId.isBlank()) {
            return Optional.empty();
        }
        LifecycleConfig config = getConfig(guild);
        if (!config.isApplicationCategory(ticketCategoryId.trim())) {
            return Optional.empty();
        }
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
        String targetStageId = config.getApplicationApprovalTargetStageId(ticketCategoryId.trim());
        LifecycleConfig.LifecycleRoleRule rule = config.getStageRoleRule(targetStageId);
        return explainApplicationPanelTargetGates(rule, guild, member, config, lifecycle.getEnteredStageAt(), targetStageId);
    }

    public LifecycleConfig setApplicationTicketsEnabled(Guild guild, boolean enabled, LifecycleConfig config) {
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        LifecycleConfig effectiveConfig = config != null ? config : LifecycleConfig.fromGuildConfig(guildConfig);

        if (!enabled) {
            List<String> existingCategories = effectiveConfig.getAllLifecycleApplicationCategoryIds();
            effectiveConfig.setApplicationCategoryIds(List.of());
            effectiveConfig.clearApplicationTicketDerivedStateIfDisabled();
            deleteLifecycleApplicationCategories(guild, existingCategories);
            effectiveConfig.persist(guildConfig).updateSelf();
            return LifecycleConfig.fromGuildConfig(guildConfig);
        }

        GuildFeature ticketsFeature = guildConfig.getFeature(GuildFeatureType.TICKETS);
        if (!ticketsFeature.isEnabled()) {
            ticketsFeature.enabled = true;
            guildConfig.updateFeature(ticketsFeature, false);
        }

        TicketCategory category = ensureLifecycleApplicationCategory(guild, ticketsFeature, effectiveConfig);
        effectiveConfig.setApplicationCategoryIds(List.of(category.getSnowflakeID()));
        syncStaffApprovalTicketCategoriesFromApplicationFlows(effectiveConfig);
        effectiveConfig.persist(guildConfig).updateSelf();
        return LifecycleConfig.fromGuildConfig(guildConfig);
    }

    /**
     * Removes lifecycle application ticket-category configs when the lifecycle application feature is disabled.
     * Scoped to this guild; silently skips missing or foreign categories.
     */
    private void deleteLifecycleApplicationCategories(Guild guild, List<String> categoryIds) {
        if (guild == null || categoryIds == null || categoryIds.isEmpty()) {
            return;
        }
        for (String raw : categoryIds) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String categoryId = raw.trim();
            try {
                Optional<TicketCategory> categoryOpt = TicketCategoryUtils.findById(categoryId);
                if (categoryOpt.isEmpty()) {
                    continue;
                }
                TicketCategory category = categoryOpt.get();
                if (!guild.getId().equals(category.getGuildId())) {
                    continue;
                }
                boolean deleted = TicketCategoryUtils.delete(categoryId);
                if (!deleted) {
                    Log.warn("Lifecycle application category cleanup did not delete category | guildId="
                            + guild.getId() + " | categoryId=" + categoryId);
                }
            } catch (Exception ex) {
                Log.warn("Lifecycle application category cleanup failed | guildId="
                        + guild.getId() + " | categoryId=" + categoryId + " | error=" + ex.getMessage());
            }
        }
    }

    public void maybeAutoCreateApplicationTicketOnJoin(Guild guild, Member member) {
        if (guild == null || member == null || member.getUser().isBot()) {
            return;
        }
        LifecycleConfig config = getConfig(guild);
        if (config.isActivityRoleDryRun()) {
            Log.info("Lifecycle automation dry-run enabled; skipping auto-create-on-join application tickets for guild " + guild.getId());
            return;
        }
        if (!config.isApplicationTicketsEnabled() || !config.isAutoCreateOnJoin()) {
            return;
        }
        String joinCategoryId = config.getApplicationAutoCreateOnJoinCategoryId();
        if (joinCategoryId == null || joinCategoryId.isBlank()) {
            return;
        }
        tryAutoCreateApplicationTicketForMember(guild, member, joinCategoryId.trim(), "Application");
    }

    /**
     * For each track with {@link LifecycleConfig.ApplicationFlowPolicy#isAutoCreateWhenEligible()}, creates a ticket when
     * the member passes that track’s panel gates and has no open ticket in that category. Runs on a schedule (see {@code ActivityMonitorRunnable}).
     */
    public void maybeAutoCreateEligibleApplicationTickets(Guild guild) {
        if (guild == null || !TicketService.isTicketsFeatureEnabled(guild)) {
            return;
        }
        LifecycleConfig config = getConfig(guild);
        if (config.isActivityRoleDryRun()) {
            Log.info("Lifecycle automation dry-run enabled; skipping scheduled auto-created application tickets for guild " + guild.getId());
            return;
        }
        if (!config.isApplicationTicketsEnabled()) {
            return;
        }
        boolean any = false;
        for (String catId : config.getApplicationCategoryIds()) {
            LifecycleConfig.ApplicationFlowPolicy p = config.getApplicationFlowPolicy(catId);
            if (p != null && p.isAutoCreateWhenEligible()) {
                any = true;
                break;
            }
        }
        if (!any) {
            return;
        }
        for (Member member : guild.getMembers()) {
            if (member.getUser().isBot()) {
                continue;
            }
            if (isAutomationSuppressed(guild, member)) {
                continue;
            }
            for (String categoryId : config.getApplicationCategoryIds()) {
                if (categoryId == null || categoryId.isBlank()) {
                    continue;
                }
                LifecycleConfig.ApplicationFlowPolicy p = config.getApplicationFlowPolicy(categoryId);
                if (p == null || !p.isAutoCreateWhenEligible()) {
                    continue;
                }
                tryAutoCreateApplicationTicketForMember(guild, member, categoryId.trim(), "Application");
            }
        }
    }

    private void tryAutoCreateApplicationTicketForMember(Guild guild, Member member, String categoryId, String subject) {
        Optional<TicketCategory> categoryOpt = TicketCategoryUtils.findById(categoryId);
        if (categoryOpt.isEmpty() || !guild.getId().equals(categoryOpt.get().getGuildId())) {
            return;
        }
        TicketCategory category = categoryOpt.get();
        boolean hasExistingActive = TicketsUtils.findActiveByGuildId(guild.getId()).stream().anyMatch(ticket ->
                member.getId().equals(ticket.getInitatiorID()) && category.getSnowflakeID().equals(ticket.getCategoryId()));
        if (hasExistingActive) {
            return;
        }
        Optional<String> panelGate = explainApplicationPanelGateBlocker(guild, member, category.getSnowflakeID());
        if (panelGate.isPresent()) {
            return;
        }
        try {
            TicketService.createForCategory(
                    guild,
                    category,
                    new TicketService.TicketCreateRequest()
                            .setRequesterUserId(member.getId())
                            .setRequesterDisplayName(member.getEffectiveName())
                            .setSubject(subject != null && !subject.isBlank() ? subject : "Application")
            );
        } catch (Exception ignored) {
            // Best-effort auto-create. If ticket config is incomplete, lifecycle still works manually.
        }
    }

    /**
     * Applies per-stage automation from explicit {@link LifecycleConfig.StageDefinition#getAutomationRules()} only
     * ({@code promote_after_days}, {@code demote_on_gate_failure}).
     */
    public void maybeAutoPromoteProbationMembers(Guild guild) {
        if (guild == null) return;
        LifecycleConfig config = getConfig(guild);
        if (config.isActivityRoleDryRun()) {
            Log.info("Lifecycle automation dry-run enabled; skipping automated stage transitions for guild " + guild.getId());
            return;
        }
        if (config.isActivityMonitorLegacyRoleStrip()) {
            Log.debug("Lifecycle legacy role-strip enabled; skipping stage automation for guild " + guild.getId());
            return;
        }
        long now = System.currentTimeMillis();
        boolean anyStageAutomationRules = config.getEffectiveStageDefinitions().stream()
                .anyMatch(def -> !def.getEffectiveAutomationRules().isEmpty());

        if (anyStageAutomationRules) {
            for (LifecycleConfig.StageDefinition stageDef : config.getEffectiveStageDefinitions()) {
                if (stageDef.getId() == null || stageDef.getId().isBlank()) continue;
                String fromId = stageDef.getId().trim().toLowerCase(Locale.ROOT);
                List<LifecycleConfig.StageDefinition.AutomationRule> rules = stageDef.getEffectiveAutomationRules();
                if (rules.isEmpty()) {
                    continue;
                }
                for (Member member : guild.getMembers()) {
                    if (member.getUser().isBot()) continue;
                    GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
                    if (lifecycle.isAutomationPaused() || !lifecycle.getStageValue().equals(fromId)) continue;
                    for (LifecycleConfig.StageDefinition.AutomationRule rule : rules) {
                        String precheckBlock = precheckAutomationRule(stageDef, rule, guild, member, lifecycle, config, now, true);
                        if (precheckBlock != null) {
                            continue;
                        }
                        TransitionRequest request = automatedTransitionRequestForRule(stageDef, rule);
                        if (request == null) {
                            break;
                        }
                        transition(guild, member, lifecycle, config, getLinkedTicket(lifecycle), request);
                        // Deterministic first-match behavior: one rule attempt per member per pass.
                        break;
                    }
                }
            }
            return;
        }
    }

    private static final int AUTOMATION_PREVIEW_CAP = 200;

    public static class AutomationPreviewOptions {
        private Boolean activityMonitorEnabled;
        private Integer cutoffDays;
        private String inactiveRoleId;
        private Set<String> ignoredRoleIds;

        public Boolean getActivityMonitorEnabled() { return activityMonitorEnabled; }
        public void setActivityMonitorEnabled(Boolean activityMonitorEnabled) { this.activityMonitorEnabled = activityMonitorEnabled; }
        public Integer getCutoffDays() { return cutoffDays; }
        public void setCutoffDays(Integer cutoffDays) { this.cutoffDays = cutoffDays; }
        public String getInactiveRoleId() { return inactiveRoleId; }
        public void setInactiveRoleId(String inactiveRoleId) { this.inactiveRoleId = inactiveRoleId; }
        public Set<String> getIgnoredRoleIds() { return ignoredRoleIds; }
        public void setIgnoredRoleIds(Set<String> ignoredRoleIds) { this.ignoredRoleIds = ignoredRoleIds; }
    }

    /**
     * Read-only report of what scheduled lifecycle automation would do next (inactivity path, auto stage changes, auto application tickets).
     * Does not mutate Discord or the database.
     */
    public Map<String, Object> buildAutomationPreview(Guild guild) {
        return buildAutomationPreview(guild, null, null);
    }

    public Map<String, Object> buildAutomationPreview(Guild guild, LifecycleConfig configOverride) {
        return buildAutomationPreview(guild, configOverride, null);
    }

    public Map<String, Object> buildAutomationPreview(
            Guild guild,
            LifecycleConfig configOverride,
            AutomationPreviewOptions previewOptions
    ) {
        long previewStartedAt = System.currentTimeMillis();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("generatedAt", Instant.now().toString());
        out.put("guildId", guild.getId());
        List<String> issues = new ArrayList<>();
        out.put("issues", issues);
        Log.info("Lifecycle automation preview start | guildId=" + guild.getId()
                + " | draft=" + (configOverride != null)
                + " | members=" + guild.getMembers().size());

        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        GuildFeature activityMonitor = guildConfig != null ? guildConfig.getFeature(GuildFeatureType.ACTIVITYMONITOR) : null;
        boolean amEnabled = activityMonitor != null && activityMonitor.isEnabled();
        if (previewOptions != null && previewOptions.getActivityMonitorEnabled() != null) {
            amEnabled = previewOptions.getActivityMonitorEnabled();
        }
        out.put("activityMonitorEnabled", amEnabled);

        LifecycleConfig config = configOverride != null ? configOverride : getConfig(guild);
        out.put("activityRoleDryRun", config.isActivityRoleDryRun());
        out.put("activityMonitorLegacyRoleStrip", config.isActivityMonitorLegacyRoleStrip());
        out.put("activityMonitorDiscordIsolateOnCutoff", config.isActivityMonitorDiscordIsolateOnCutoff());

        List<Map<String, Object>> inactivityRows = new ArrayList<>();
        long inactivityStartedAt = System.currentTimeMillis();
        try {
            if (amEnabled) {
                String inactiveRoleId = activityMonitor != null ? activityMonitor.getOption("inactive_role").getValue() : null;
                if (previewOptions != null && previewOptions.getInactiveRoleId() != null) {
                    inactiveRoleId = previewOptions.getInactiveRoleId();
                }
                Role inactiveRole = inactiveRoleId != null ? guild.getRoleById(inactiveRoleId) : null;
                if (inactiveRole == null) {
                    issues.add("inactive_role_missing");
                } else {
                    ZonedDateTime now = ZonedDateTime.now();
                    int globalCutoff = activityMonitor != null ? activityMonitor.getOption("cutoff").getValueAsInt() : 14;
                    if (previewOptions != null && previewOptions.getCutoffDays() != null && previewOptions.getCutoffDays() > 0) {
                        globalCutoff = previewOptions.getCutoffDays();
                    }
                    Set<String> ignoredRoleIds = activityMonitor != null
                            ? new HashSet<>(activityMonitor.getOption("ignored_roles").getValues())
                            : new HashSet<>();
                    if (previewOptions != null && previewOptions.getIgnoredRoleIds() != null) {
                        ignoredRoleIds = new HashSet<>(previewOptions.getIgnoredRoleIds());
                    }
                    boolean legacyRoleStrip = config.isActivityMonitorLegacyRoleStrip();
                    boolean discordIsolate = config.isActivityMonitorDiscordIsolateOnCutoff();
                    for (Member member : guild.getMembers()) {
                        try {
                            if (member.getUser().isBot()) {
                                continue;
                            }
                            boolean canManage = true;
                            for (Role mRole : member.getRoles()) {
                                if (ignoredRoleIds.contains(mRole.getId())) {
                                    canManage = false;
                                    break;
                                }
                            }
                            if (!canManage) {
                                continue;
                            }
                            if (isAutomationSuppressed(guild, member)) {
                                continue;
                            }
                            String memberId = member.getId();
                            String guildId = guild.getId();
                            GuildActivity activity = DBUtils.findGuildActvityByID(guildId + ":" + memberId)
                                    .orElseGet(() -> (GuildActivity) new GuildActivity(guildId + ":" + memberId).updateSelf());
                            int cutoff = resolveActivityMonitorInactiveCutoffDays(guild, member, globalCutoff);
                            if (!activity.getLastActive().isBefore(now.minusDays(cutoff))) {
                                continue;
                            }
                            if (member.getRoles().contains(inactiveRole)) {
                                continue;
                            }
                            Map<String, Object> row = new LinkedHashMap<>();
                            row.put("userId", memberId);
                            row.put("displayName", member.getEffectiveName());
                            row.put("avatarUrl", member.getEffectiveAvatarUrl());
                            row.put("cutoffDays", cutoff);
                            row.put("lastActiveAt", activity.getLastActive().toOffsetDateTime().toString());
                            row.put("inactiveRoleId", inactiveRole.getId());
                            String mode;
                            if (legacyRoleStrip) {
                                mode = "legacy_role_strip";
                            } else if (discordIsolate) {
                                mode = "lifecycle_plus_discord_isolate";
                            } else {
                                mode = "lifecycle_only";
                            }
                            row.put("mode", mode);
                            inactivityRows.add(row);
                        } catch (Exception rowEx) {
                            Log.warn("Lifecycle automation preview inactivity row failed | guildId=" + guild.getId()
                                    + " | memberId=" + member.getId()
                                    + " | error=" + rowEx.getMessage());
                        }
                    }
                }
            }
        } catch (Exception ex) {
            issues.add("preview_inactivity_error");
            Log.error("Lifecycle automation preview inactivity section failed | guildId=" + guild.getId(), ex);
        }
        Log.info("Lifecycle automation preview section complete | guildId=" + guild.getId()
                + " | section=inactivity"
                + " | rows=" + inactivityRows.size()
                + " | ms=" + (System.currentTimeMillis() - inactivityStartedAt));
        out.put("inactivity", cappedPreviewSection(inactivityRows));

        List<Map<String, Object>> stageRows = new ArrayList<>();
        List<Map<String, Object>> stageSkipRows = new ArrayList<>();
        Map<String, Integer> stageSkipReasonCounts = new LinkedHashMap<>();
        long nowMs = System.currentTimeMillis();
        boolean legacyRoleStrip = config.isActivityMonitorLegacyRoleStrip();
        out.put("stageAutomationEnabled", !legacyRoleStrip);
        boolean anyStageAutomationRules = config.getEffectiveStageDefinitions().stream()
                .anyMatch(def -> !def.getEffectiveAutomationRules().isEmpty());
        long stageStartedAt = System.currentTimeMillis();
        try {
            if (!legacyRoleStrip && anyStageAutomationRules) {
                for (LifecycleConfig.StageDefinition stageDef : config.getEffectiveStageDefinitions()) {
                    if (stageDef.getId() == null || stageDef.getId().isBlank()) {
                        continue;
                    }
                    String fromId = stageDef.getId().trim().toLowerCase(Locale.ROOT);
                    List<LifecycleConfig.StageDefinition.AutomationRule> rules = stageDef.getEffectiveAutomationRules();
                    if (rules.isEmpty()) {
                        continue;
                    }
                    for (Member member : guild.getMembers()) {
                        try {
                            if (member.getUser().isBot()) {
                                continue;
                            }
                            GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
                            if (lifecycle.isAutomationPaused() || !lifecycle.getStageValue().equals(fromId)) {
                                continue;
                            }
                            for (LifecycleConfig.StageDefinition.AutomationRule rule : rules) {
                                String precheckBlock = precheckAutomationRule(stageDef, rule, guild, member, lifecycle, config, nowMs, false);
                                if (precheckBlock != null) {
                                    Map<String, Object> skip = new LinkedHashMap<>();
                                    skip.put("userId", member.getId());
                                    skip.put("displayName", member.getEffectiveName());
                                    skip.put("avatarUrl", member.getEffectiveAvatarUrl());
                                    skip.put("fromStageId", fromId);
                                    skip.put("ruleId", rule.getId());
                                    skip.put("ruleKind", rule.getKind());
                                    skip.put("targetStageId", rule.getTargetStageId());
                                    skip.put("reason", precheckBlock);
                                    enrichPreviewAutomationSkip(skip, precheckBlock);
                                    stageSkipRows.add(skip);
                                    stageSkipReasonCounts.put(precheckBlock, (stageSkipReasonCounts.getOrDefault(precheckBlock, 0) + 1));
                                    continue;
                                }
                                TransitionRequest req = automatedTransitionRequestForRule(stageDef, rule);
                                Map<String, Object> row = new LinkedHashMap<>();
                                row.put("userId", member.getId());
                                row.put("displayName", member.getEffectiveName());
                                row.put("avatarUrl", member.getEffectiveAvatarUrl());
                                row.put("actionKey", req != null ? req.getActionKey() : "auto_transition");
                                row.put("fromStageId", fromId);
                                row.put("targetStageId", req != null ? req.resolveTargetStageId() : null);
                                row.put("reason", req != null ? req.getReason() : null);
                                row.put("ruleId", rule.getId());
                                row.put("ruleKind", rule.getKind());
                                if (req == null) {
                                    row.put("outcome", "invalid_target");
                                    enrichPreviewAutomationRow(row, "invalid_target", fromId, null);
                                } else {
                                    String block = previewEvaluateAutomatedTransition(guild, member, lifecycle, config, req);
                                    row.put("outcome", block == null ? "would_apply" : block);
                                    if (block == null
                                            && LifecycleConfig.StageDefinition.AUTOMATION_KIND_DEMOTE_ON_GATE_FAILURE.equals(rule.getKind())) {
                                        LifecycleConfig.LifecycleRoleRule currentStageRule = config.getStageRoleRule(fromId);
                                        List<Map<String, Object>> gateDetails = collectRuleGateFailureDetails(
                                                currentStageRule, guild, member, config);
                                        if (!gateDetails.isEmpty()) {
                                            row.put("failedGateDetails", gateDetails);
                                            row.put("failedGates", gateDetails.stream().map(m -> (String) m.get("key")).toList());
                                            row.put("failedGatesRuleStageId", fromId);
                                        }
                                    }
                                    if ("gates".equals(block)) {
                                        if (LifecycleConfig.StageDefinition.AUTOMATION_KIND_DEMOTE_ON_GATE_FAILURE.equals(rule.getKind())) {
                                            LifecycleConfig.LifecycleRoleRule triggerRule = config.getStageRoleRule(fromId);
                                            List<Map<String, Object>> triggerDetails = collectRuleGateFailureDetails(
                                                    triggerRule, guild, member, config);
                                            if (!triggerDetails.isEmpty()) {
                                                row.put("demoteTriggerGateDetails", triggerDetails);
                                                row.put("demoteTriggerRuleStageId", fromId);
                                            }
                                        }
                                        LifecycleConfig.LifecycleRoleRule gateRule = config.getStageRoleRule(req.resolveTargetStageId());
                                        String targetId = req.resolveTargetStageId();
                                        List<Map<String, Object>> gateDetails = collectTargetTransitionGateFailureDetails(
                                                gateRule,
                                                guild,
                                                member,
                                                config,
                                                targetId
                                        );
                                        if (!gateDetails.isEmpty()) {
                                            row.put("failedGateDetails", gateDetails);
                                            row.put("failedGates", gateDetails.stream().map(m -> (String) m.get("key")).toList());
                                            row.put("failedGatesRuleStageId", targetId);
                                        }
                                    }
                                    enrichPreviewAutomationRow(row, block, fromId, req != null ? req.resolveTargetStageId() : null);
                                }
                                row.put("productionSkipsUnmappedTarget", false);
                                stageRows.add(row);
                                // Deterministic first-match behavior: one rule attempt per member per pass.
                                break;
                            }
                        } catch (Exception rowEx) {
                            Log.warn("Lifecycle automation preview stage row failed | guildId=" + guild.getId()
                                    + " | stage=" + fromId
                                    + " | memberId=" + member.getId()
                                    + " | error=" + rowEx.getMessage());
                        }
                    }
                }
            } else if (legacyRoleStrip) {
                issues.add("stage_automation_disabled_legacy_role_strip");
            }
        } catch (Exception ex) {
            issues.add("preview_stage_automation_error");
            Log.error("Lifecycle automation preview stage section failed | guildId=" + guild.getId(), ex);
        }
        Log.info("Lifecycle automation preview section complete | guildId=" + guild.getId()
                + " | section=stage"
                + " | rows=" + stageRows.size()
                + " | skips=" + stageSkipRows.size()
                + " | ms=" + (System.currentTimeMillis() - stageStartedAt));
        out.put("autoStageChanges", cappedPreviewSection(stageRows));
        out.put("autoStageSkips", cappedPreviewSection(stageSkipRows));
        out.put("autoStageSkipReasonCounts", stageSkipReasonCounts);

        List<Map<String, Object>> ticketRows = new ArrayList<>();
        long ticketsStartedAt = System.currentTimeMillis();
        try {
            if (TicketService.isTicketsFeatureEnabled(guild) && config.isApplicationTicketsEnabled()) {
                boolean anyAuto = false;
                for (String catId : config.getApplicationCategoryIds()) {
                    LifecycleConfig.ApplicationFlowPolicy p = config.getApplicationFlowPolicy(catId);
                    if (p != null && p.isAutoCreateWhenEligible()) {
                        anyAuto = true;
                        break;
                    }
                }
                if (anyAuto) {
                    for (Member member : guild.getMembers()) {
                        try {
                            if (member.getUser().isBot()) {
                                continue;
                            }
                            if (isAutomationSuppressed(guild, member)) {
                                continue;
                            }
                            for (String categoryId : config.getApplicationCategoryIds()) {
                                if (categoryId == null || categoryId.isBlank()) {
                                    continue;
                                }
                                LifecycleConfig.ApplicationFlowPolicy p = config.getApplicationFlowPolicy(categoryId);
                                if (p == null || !p.isAutoCreateWhenEligible()) {
                                    continue;
                                }
                                String trimmed = categoryId.trim();
                                Optional<TicketCategory> categoryOpt = TicketCategoryUtils.findById(trimmed);
                                if (categoryOpt.isEmpty() || !guild.getId().equals(categoryOpt.get().getGuildId())) {
                                    continue;
                                }
                                TicketCategory category = categoryOpt.get();
                                boolean hasExistingActive = TicketsUtils.findActiveByGuildId(guild.getId()).stream().anyMatch(ticket ->
                                        member.getId().equals(ticket.getInitatiorID()) && category.getSnowflakeID().equals(ticket.getCategoryId()));
                                if (hasExistingActive) {
                                    continue;
                                }
                                Optional<String> panelGate = explainApplicationPanelGateBlocker(guild, member, category.getSnowflakeID());
                                if (panelGate.isPresent()) {
                                    continue;
                                }
                                Map<String, Object> row = new LinkedHashMap<>();
                                row.put("userId", member.getId());
                                row.put("displayName", member.getEffectiveName());
                                row.put("avatarUrl", member.getEffectiveAvatarUrl());
                                row.put("categoryId", category.getSnowflakeID());
                                row.put("categoryName", category.getName());
                                ticketRows.add(row);
                            }
                        } catch (Exception rowEx) {
                            Log.warn("Lifecycle automation preview ticket row failed | guildId=" + guild.getId()
                                    + " | memberId=" + member.getId()
                                    + " | error=" + rowEx.getMessage());
                        }
                    }
                }
            }
        } catch (Exception ex) {
            issues.add("preview_ticket_automation_error");
            Log.error("Lifecycle automation preview ticket section failed | guildId=" + guild.getId(), ex);
        }
        Log.info("Lifecycle automation preview section complete | guildId=" + guild.getId()
                + " | section=tickets"
                + " | rows=" + ticketRows.size()
                + " | ms=" + (System.currentTimeMillis() - ticketsStartedAt));
        out.put("autoApplicationTickets", cappedPreviewSection(ticketRows));
        Log.info("Lifecycle automation preview complete | guildId=" + guild.getId()
                + " | totalMs=" + (System.currentTimeMillis() - previewStartedAt)
                + " | inactivityRows=" + inactivityRows.size()
                + " | stageRows=" + stageRows.size()
                + " | stageSkips=" + stageSkipRows.size()
                + " | ticketRows=" + ticketRows.size()
                + " | issues=" + issues);

        return out;
    }

    private static Map<String, Object> cappedPreviewSection(List<Map<String, Object>> all) {
        Map<String, Object> m = new LinkedHashMap<>();
        boolean truncated = all.size() > AUTOMATION_PREVIEW_CAP;
        List<Map<String, Object>> items = truncated ? new ArrayList<>(all.subList(0, AUTOMATION_PREVIEW_CAP)) : all;
        m.put("items", items);
        m.put("totalCount", all.size());
        m.put("truncated", truncated);
        return m;
    }

    private TransitionRequest automatedTransitionRequestForTarget(String targetStageIdRaw, String actionKey, String reason) {
        return automatedTransitionRequestForTarget(targetStageIdRaw, actionKey, reason, true, false);
    }

    private TransitionRequest automatedTransitionRequestForTarget(
            String targetStageIdRaw,
            String actionKey,
            String reason,
            boolean enforceTargetStageGates,
            boolean bypassStageGraph
    ) {
        GuildLifecycleMember.LifecycleStage parsed = GuildLifecycleMember.LifecycleStage.parse(targetStageIdRaw, null);
        if (parsed != null) {
            return new TransitionRequest(
                    parsed,
                    actionKey,
                    "system",
                    reason,
                    false,
                    null,
                    false,
                    enforceTargetStageGates,
                    null,
                    bypassStageGraph
            );
        }
        String tid = targetStageIdRaw.trim().toLowerCase(Locale.ROOT);
        return new TransitionRequest(
                GuildLifecycleMember.LifecycleStage.MEMBER,
                actionKey,
                "system",
                reason,
                false,
                null,
                false,
                enforceTargetStageGates,
                tid,
                bypassStageGraph
        );
    }

    private TransitionRequest automatedTransitionRequestForRule(
            LifecycleConfig.StageDefinition stageDef,
            LifecycleConfig.StageDefinition.AutomationRule rule
    ) {
        if (stageDef == null || rule == null) {
            return null;
        }
        String targetStageId = rule.getTargetStageId();
        if (targetStageId == null || targetStageId.isBlank()) {
            return null;
        }
        String kind = rule.getKind();
        if (LifecycleConfig.StageDefinition.AUTOMATION_KIND_PROMOTE_AFTER_DAYS.equals(kind)) {
            Integer afterDays = rule.getAfterDays();
            return automatedTransitionRequestForTarget(
                    targetStageId,
                    "auto_promote_member",
                    "Promote after " + afterDays + "d in " + stageDef.getId(),
                    true,
                    false
            );
        }
        if (LifecycleConfig.StageDefinition.AUTOMATION_KIND_DEMOTE_ON_GATE_FAILURE.equals(kind)) {
            String from = stageDef.getId() != null ? stageDef.getId().trim().toLowerCase(Locale.ROOT) : "?";
            String to = targetStageId.trim().toLowerCase(Locale.ROOT);
            return automatedTransitionRequestForTarget(
                    targetStageId,
                    "auto_demote",
                    "No longer meets " + from + " rules → " + to,
                    false,
                    true
            );
        }
        return null;
    }

    /**
     * @return null when rule should be attempted; otherwise short machine reason.
     */
    private String precheckAutomationRule(
            LifecycleConfig.StageDefinition stageDef,
            LifecycleConfig.StageDefinition.AutomationRule rule,
            Guild guild,
            Member member,
            GuildLifecycleMember lifecycle,
            LifecycleConfig config,
            long nowMs,
            boolean runtimeMode
    ) {
        if (stageDef == null || rule == null || guild == null || member == null || lifecycle == null || config == null) {
            return "invalid_rule";
        }
        if (!Boolean.TRUE.equals(rule.getEnabled())) {
            return "disabled";
        }
        String fromId = stageDef.getId() != null ? stageDef.getId().trim().toLowerCase(Locale.ROOT) : null;
        if (fromId == null || !fromId.equals(lifecycle.getStageValue())) {
            return "from_stage_mismatch";
        }
        String target = rule.getTargetStageId();
        if (target == null || target.isBlank()) {
            return "invalid_target";
        }
        boolean bypassGraph = LifecycleConfig.StageDefinition.AUTOMATION_KIND_DEMOTE_ON_GATE_FAILURE.equals(rule.getKind());
        if (!bypassGraph && !config.isTransitionAllowed(fromId, target)) {
            return "graph_disallowed";
        }
        if (LifecycleConfig.StageDefinition.AUTOMATION_KIND_PROMOTE_AFTER_DAYS.equals(rule.getKind())) {
            Integer afterDays = rule.getAfterDays();
            if (afterDays == null || afterDays <= 0) {
                return "invalid_rule";
            }
            long thresholdMillis = TimeUnit.DAYS.toMillis(afterDays);
            if (nowMs - lifecycle.getEnteredStageAt() < thresholdMillis) {
                return "before_threshold";
            }
            return null;
        }
        if (LifecycleConfig.StageDefinition.AUTOMATION_KIND_DEMOTE_ON_GATE_FAILURE.equals(rule.getKind())) {
            LifecycleConfig.LifecycleRoleRule currentStageRule = config.getStageRoleRule(fromId);
            if (passesCurrentStageRetentionGates(currentStageRule, guild, member, config)) {
                return runtimeMode ? "current_stage_gates_still_pass" : "current_stage_gates_still_pass";
            }
            return null;
        }
        return "invalid_rule";
    }

    private static boolean isAutomationActionKey(String actionKey) {
        if (actionKey == null || actionKey.isBlank()) {
            return false;
        }
        String key = actionKey.trim().toLowerCase(Locale.ROOT);
        return key.startsWith("auto_");
    }

    /**
     * @return {@code null} if automation would apply the transition; otherwise a short machine reason (graph_disallowed, gates, invalid_target).
     */
    private String previewEvaluateAutomatedTransition(
            Guild guild,
            Member member,
            GuildLifecycleMember lifecycle,
            LifecycleConfig config,
            TransitionRequest request
    ) {
        GuildLifecycleMember.LifecycleStage targetStage = request.getTargetStage();
        if (targetStage == null) {
            return "invalid_target";
        }
        String currentStageValue = lifecycle.getStageValue();
        String resolvedTargetStageId = request.resolveTargetStageId();
        if (resolvedTargetStageId == null || resolvedTargetStageId.isBlank()) {
            return "invalid_target";
        }
        if (!request.isBypassStageGraph() && !config.isTransitionAllowed(currentStageValue, resolvedTargetStageId)) {
            return "graph_disallowed";
        }
        long enteredStageAtBefore = lifecycle.getEnteredStageAt();
        LifecycleConfig.LifecycleRoleRule gateRule = config.getStageRoleRule(resolvedTargetStageId);
        if (!passesTargetStageTransitionGates(gateRule, guild, member, config, enteredStageAtBefore, resolvedTargetStageId)) {
            return "gates";
        }
        return null;
    }

    /**
     * Preview UX: distinguish graph edges from entry-gate failures (users often confuse the two).
     */
    private static void enrichPreviewAutomationRow(
            Map<String, Object> row,
            String blockOutcome,
            String fromStageId,
            String resolvedTargetStageId
    ) {
        if (blockOutcome == null || "would_apply".equals(blockOutcome)) {
            return;
        }
        switch (blockOutcome) {
            case "graph_disallowed" -> {
                row.put("blockKind", "graph");
                row.put("outcomeDetail",
                        "No edge "
                                + (fromStageId != null ? fromStageId : "?")
                                + " → "
                                + (resolvedTargetStageId != null ? resolvedTargetStageId : "?")
                                + ". Gates not evaluated.");
            }
            case "gates" -> {
                row.put("blockKind", "gates");
                row.put("outcomeDetail", "Entry gates not met.");
            }
            case "invalid_target" -> row.put("blockKind", "invalid_target");
            default -> {
            }
        }
    }

    private static void enrichPreviewAutomationSkip(Map<String, Object> skip, String reason) {
        if (reason == null) {
            return;
        }
        if ("graph_disallowed".equals(reason)) {
            skip.put("blockKind", "graph");
            skip.put("outcomeDetail", "No graph edge; gates not evaluated.");
        }
    }

    public Ticket getLinkedTicket(GuildLifecycleMember lifecycle) {
        if (lifecycle == null || lifecycle.getCurrentTicketId() == null || lifecycle.getCurrentTicketId().isBlank()) {
            return null;
        }
        return TicketsUtils.findTicketByIdOptional(lifecycle.getCurrentTicketId()).orElse(null);
    }

    public List<Role> filterRolesForRestore(Guild guild, Member member, Collection<Role> candidates) {
        return roleAuthorityPolicy.filterRolesForRestore(guild, member, candidates);
    }

    /**
     * Emits COMPARE_APPLIED lifecycle signal for analytics when RSI Compare applies a role change.
     * Call from the compare flow after successfully applying a role; rescued on failure (log and continue).
     */
    public void emitCompareAppliedSignal(Guild guild, Member member, String roleId, String action, String actorUserId) {
        if (guild == null || member == null) return;
        try {
            GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, member);
            LifecycleConfig config = getConfig(guild);
            SignalContext context = new SignalContext(
                    guild,
                    member,
                    lifecycle,
                    findOrCreateActivity(guild, member),
                    null,
                    config,
                    actorUserId != null ? actorUserId : "system",
                    "Compare applied " + (action != null ? action : "") + " role",
                    "compare_applied",
                    false,
                    null
            );
            emitSignal(LifecycleSignal.COMPARE_APPLIED, context);
        } catch (Exception e) {
            Log.warn("Lifecycle compare_applied signal failed: " + e.getMessage());
        }
    }

    public boolean isCompareAuthorityEnabled(Guild guild) {
        return roleAuthorityPolicy.isCompareAuthorityEnabled(guild);
    }

    public boolean isApplicationTicket(Guild guild, Ticket ticket) {
        if (guild == null || ticket == null || ticket.getCategoryId() == null || ticket.getCategoryId().isBlank()) {
            return false;
        }
        return getConfig(guild).isApplicationCategory(ticket.getCategoryId());
    }

    /**
     * Whether approve/reject from an open application ticket is allowed for this applicant (graph allows transition).
     * Does not require {@link GuildLifecycleMember.LifecycleStage#PENDING_REVIEW}.
     */
    public boolean canDecideLifecycleApplicationTicket(Guild guild, Member applicant, Ticket ticket, String action) {
        if (guild == null || applicant == null || ticket == null) {
            return false;
        }
        if (!isApplicationTicket(guild, ticket)) {
            return false;
        }
        if (ticket.getStatus() == Ticket.TicketStatus.CLOSED) {
            return false;
        }
        if (ticket.getInitatiorID() == null || !ticket.getInitatiorID().equals(applicant.getId())) {
            return false;
        }
        LifecycleConfig config = getConfig(guild);
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, applicant);
        String norm = normalizeActionKey(action);
        if (!"approve".equals(norm) && !"reject".equals(norm)) {
            return false;
        }
        return true;
    }

    public Map<String, Object> buildApplicationTicketSetup(Guild guild, LifecycleConfig config) {
        Map<String, Object> setup = new LinkedHashMap<>();
        LifecycleConfig effectiveConfig = config != null ? config : getConfig(guild);
        boolean enabled = effectiveConfig.isApplicationTicketsEnabled();
        setup.put("enabled", enabled);
        setup.put("panelEnabled", effectiveConfig.isApplicationPanelEnabled());
        setup.put("autoCreateOnJoin", effectiveConfig.isAutoCreateOnJoin());
        setup.put("applicationAutoCreateOnJoinCategoryId", effectiveConfig.getApplicationAutoCreateOnJoinCategoryId());
        if (!enabled) {
            setup.put("needsAttention", false);
            setup.put("issues", List.of());
            setup.put("tracks", List.of());
            return setup;
        }

        List<String> issues = new ArrayList<>();
        List<Map<String, Object>> tracks = new ArrayList<>();
        for (String catIdRaw : effectiveConfig.getApplicationCategoryIds()) {
            if (catIdRaw == null || catIdRaw.isBlank()) {
                continue;
            }
            String catId = catIdRaw.trim();
            TicketCategory category = TicketCategoryUtils.findById(catId).orElse(null);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("categoryId", catId);
            if (category == null || !guild.getId().equals(category.getGuildId())) {
                issues.add("Application ticket category is missing or invalid: " + catId + ".");
                tracks.add(row);
                continue;
            }
            row.put("categoryName", category.getName());
            row.put("managerRoleId", category.getManagerRoleId());
            row.put("discordCategoryId", category.getDiscordCategoryId());
            row.put("panelChannelId", category.getCreationMessageChannelId());
            row.put("panelMessageId", category.getCreationMessageId());
            row.put("applicationPanelEnabled", effectiveConfig.isApplicationPanelEnabledForCategory(catId));
            LifecycleConfig.ApplicationFlowPolicy flowPol = effectiveConfig.getApplicationFlowPolicy(catId);
            row.put("autoCreateWhenEligible", flowPol != null && flowPol.isAutoCreateWhenEligible());
            tracks.add(row);

            String label = category.getName() != null && !category.getName().isBlank() ? category.getName() : catId;
            if (category.getDiscordCategoryId() == null || category.getDiscordCategoryId().isBlank()
                    || guild.getCategoryById(category.getDiscordCategoryId()) == null) {
                issues.add(label + ": set a valid Discord parent category for tickets.");
            }
            String managerRoleId = TicketService.resolveManagerRoleId(guild, category);
            if (managerRoleId == null || managerRoleId.isBlank() || guild.getRoleById(managerRoleId) == null) {
                issues.add(label + ": set a reviewer (manager) role on the ticket category.");
            }
            if (effectiveConfig.isApplicationPanelEnabledForCategory(catId)
                    && (category.getCreationMessageChannelId() == null || category.getCreationMessageChannelId().isBlank()
                    || category.getCreationMessageId() == null || category.getCreationMessageId().isBlank())) {
                issues.add(label + ": post the ticket panel (button) in the category editor.");
            }
        }
        if (tracks.isEmpty()) {
            issues.add("Add at least one application ticket category.");
        }

        TicketCategory primary = resolvePrimaryApplicationCategory(guild.getId(), effectiveConfig);
        if (primary != null) {
            setup.put("categoryId", primary.getSnowflakeID());
            setup.put("categoryName", primary.getName());
            setup.put("managerRoleId", primary.getManagerRoleId());
            setup.put("discordCategoryId", primary.getDiscordCategoryId());
            setup.put("panelChannelId", primary.getCreationMessageChannelId());
            setup.put("panelMessageId", primary.getCreationMessageId());
        }

        setup.put("tracks", tracks);
        setup.put("needsAttention", !issues.isEmpty());
        setup.put("issues", issues);
        return setup;
    }

    public boolean isProtectedApplicationCategory(String guildId, String categoryId) {
        if (guildId == null || guildId.isBlank() || categoryId == null || categoryId.isBlank()) {
            return false;
        }
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
        LifecycleConfig config = LifecycleConfig.fromGuildConfig(guildConfig);
        return config.isApplicationTicketsEnabled() && config.isApplicationCategory(categoryId);
    }

    private void emitSignal(LifecycleSignal signal, SignalContext context) {
        for (LifecycleSignalProvider signalProvider : signalProviders) {
            signalProvider.onSignal(signal, context);
        }
        for (LifecycleTransitionEvaluator transitionEvaluator : transitionEvaluators) {
            Optional<TransitionRequest> transition = transitionEvaluator.evaluate(signal, context);
            if (transition.isPresent()) {
                transition(context.getGuild(), context.getMember(), context.getLifecycle(), context.getConfig(), context.getTicket(), transition.get());
                break;
            }
        }
    }

    /**
     * @return {@code true} if the member's stage was updated and persisted; {@code false} if the transition was skipped
     *         (invalid target, or target stage gates not met when {@link TransitionRequest#isEnforceTargetStageGates()} is true).
     * @throws IllegalArgumentException when the stage graph forbids the edge and the request does not bypass the graph.
     */
    private boolean transition(
            Guild guild,
            Member member,
            GuildLifecycleMember lifecycle,
            LifecycleConfig config,
            Ticket linkedTicket,
            TransitionRequest request
    ) {
        String currentStageValue = lifecycle.getStageValue();
        GuildLifecycleMember.LifecycleStage targetStage = request.getTargetStage();
        if (targetStage == null) {
            return false;
        }
        String resolvedTargetStageId = request.resolveTargetStageId();
        if (resolvedTargetStageId == null || resolvedTargetStageId.isBlank()) {
            return false;
        }
        if (!request.isBypassStageGraph() && !config.isTransitionAllowed(currentStageValue, resolvedTargetStageId)) {
            throw new IllegalArgumentException("Transition from " + currentStageValue + " to " + resolvedTargetStageId + " is not allowed by the stage graph.");
        }

        long enteredStageAtBefore = lifecycle.getEnteredStageAt();
        if (request.isEnforceTargetStageGates()) {
            LifecycleConfig.LifecycleRoleRule gateRule = config.getStageRoleRule(resolvedTargetStageId);
            if (!passesTargetStageTransitionGates(gateRule, guild, member, config, enteredStageAtBefore, resolvedTargetStageId)) {
                Log.info(String.format(
                        "[lifecycle] Target stage gates blocked transition guildId=%s userId=%s target=%s action=%s",
                        guild.getId(), member.getId(), resolvedTargetStageId, request.getActionKey()));
                return false;
            }
        }

        GuildLifecycleMember.LifecycleStage currentStageEnum = lifecycle.getStage();
        if (GuildLifecycleMember.LifecycleStage.INACTIVE.getApiValue().equals(resolvedTargetStageId) && isInactivityManagedStage(config, currentStageValue)) {
            lifecycle.setPreviousActiveStage(currentStageEnum);
        } else if (isInactivityManagedStage(config, resolvedTargetStageId)) {
            GuildLifecycleMember.LifecycleStage asEnum = GuildLifecycleMember.LifecycleStage.parse(resolvedTargetStageId, GuildLifecycleMember.LifecycleStage.MEMBER);
            lifecycle.setPreviousActiveStage(asEnum);
        }

        lifecycle.setStageValue(resolvedTargetStageId);
        lifecycle.setEnteredStageAt(System.currentTimeMillis());
        if (linkedTicket != null && linkedTicket.getSnowflakeID() != null && !linkedTicket.getSnowflakeID().isBlank()) {
            lifecycle.setCurrentTicketId(linkedTicket.getSnowflakeID());
        }
        if (isReviewDecisionAction(request.getActionKey())) {
            lifecycle.setLastReviewAt(System.currentTimeMillis());
        }

        syncBlockersForStageId(lifecycle, resolvedTargetStageId);
        if (request.isRecordAsTrackApproval()) {
            lifecycle.addApprovedTrackStageId(resolvedTargetStageId);
        }
        GuildLifecycleMember.LifecycleStage historyToStage = GuildLifecycleMember.LifecycleStage.parse(resolvedTargetStageId, targetStage);
        lifecycle.addHistoryEntry(new GuildLifecycleMember.HistoryEntry(
                System.currentTimeMillis(),
                currentStageEnum,
                historyToStage,
                request.getActorUserId() != null ? request.getActorUserId() : "system",
                request.getReason(),
                linkedTicket != null ? linkedTicket.getSnowflakeID() : lifecycle.getCurrentTicketId(),
                request.getActionKey()
        ));

        ActionCommand command = new ActionCommand(
                request.getActionKey(),
                targetStage,
                request.getActorUserId(),
                request.getReason(),
                request.isCloseLinkedTicket(),
                request.getCloseReason(),
                resolvedTargetStageId,
                !request.isEnforceTargetStageGates()
        );
        ActionContext actionContext = new ActionContext(guild, member, lifecycle, config, linkedTicket);
        for (LifecycleActionHandler handler : actionHandlers) {
            if (handler.supports(command)) {
                handler.execute(command, actionContext);
            }
        }
        lifecycle.updateSelf();
        return true;
    }

    private void syncBlockersForStageId(GuildLifecycleMember lifecycle, String stageId) {
        lifecycle.removeBlocker(BLOCKER_AWAITING_STAFF_REVIEW);
        lifecycle.removeBlocker(BLOCKER_INACTIVITY_CUTOFF);
        if (stageId == null || stageId.isBlank()) {
            return;
        }
        GuildLifecycleMember.LifecycleStage parsed = GuildLifecycleMember.LifecycleStage.parse(stageId, null);
        if (parsed == GuildLifecycleMember.LifecycleStage.PENDING_REVIEW) {
            lifecycle.addBlocker(BLOCKER_AWAITING_STAFF_REVIEW);
        }
        if (parsed == GuildLifecycleMember.LifecycleStage.INACTIVE) {
            lifecycle.addBlocker(BLOCKER_INACTIVITY_CUTOFF);
        }
    }

    private boolean isReviewDecisionAction(String actionKey) {
        String normalized = normalizeActionKey(actionKey);
        return "approve".equals(normalized)
                || "reject".equals(normalized)
                || "promote_to_member".equals(normalized)
                || "promote_member".equals(normalized)
                || "set_alumni".equals(normalized)
                || "restore".equals(normalized);
    }

    /**
     * Decides initial lifecycle stage for existing members during bootstrap.
     * Uses the guild's inactivity cutoff and activity.lastActive so that members with
     * activity within the configured window are bootstrapped as MEMBER, not INACTIVE.
     * The stored isActive flag is not used here because it may be stale from a previous run.
     */
    private GuildLifecycleMember.LifecycleStage determineGrandfatheredStage(Guild guild, GuildActivity activity) {
        if (activity == null) {
            return GuildLifecycleMember.LifecycleStage.MEMBER;
        }
        int cutoffDays = 14; // default if feature not configured
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        if (guildConfig != null) {
            GuildFeature feature = guildConfig.getFeature(GuildFeatureType.ACTIVITYMONITOR);
            if (feature != null && feature.getOption("cutoff") != null) {
                try {
                    cutoffDays = feature.getOption("cutoff").getValueAsInt();
                    cutoffDays = Math.max(1, Math.min(9999, cutoffDays));
                } catch (Exception ignored) {
                    // keep default
                }
            }
        }
        try {
            ZonedDateTime lastActive = activity.getLastActive();
            if (lastActive != null && !lastActive.isBefore(ZonedDateTime.now().minusDays(cutoffDays))) {
                return GuildLifecycleMember.LifecycleStage.MEMBER;
            }
        } catch (Exception ignored) {
            // fall back to stored flag if lastActive missing or unparseable
        }
        return activity.isActive() ? GuildLifecycleMember.LifecycleStage.MEMBER : GuildLifecycleMember.LifecycleStage.INACTIVE;
    }

    /**
     * Stages from which Activity Monitor may demote to {@code inactive}, and stages that count as "active"
     * for previous-active tracking when entering them from inactive restore.
     * When {@link LifecycleConfig.StageDefinition#getActivityMonitorInactiveSource()} is set on a definition, that value wins;
     * otherwise {@code probation} and {@code member} default to true.
     */
    private boolean isInactivityManagedStage(LifecycleConfig config, String stageValue) {
        if (config == null || stageValue == null || stageValue.isBlank()) {
            return false;
        }
        String id = stageValue.trim().toLowerCase(Locale.ROOT);
        if (GuildLifecycleMember.LifecycleStage.INACTIVE.getApiValue().equals(id)) {
            return false;
        }
        for (LifecycleConfig.StageDefinition def : config.getEffectiveStageDefinitions()) {
            String did = def.getId();
            if (did == null || did.isBlank()) {
                continue;
            }
            if (id.equals(did.trim().toLowerCase(Locale.ROOT))) {
                Boolean b = def.getActivityMonitorInactiveSource();
                if (b != null) {
                    return b;
                }
                return GuildLifecycleMember.LifecycleStage.PROBATION.getApiValue().equals(id)
                        || GuildLifecycleMember.LifecycleStage.MEMBER.getApiValue().equals(id);
            }
        }
        return GuildLifecycleMember.LifecycleStage.PROBATION.getApiValue().equals(id)
                || GuildLifecycleMember.LifecycleStage.MEMBER.getApiValue().equals(id);
    }

    /**
     * Full rule check before automated stage entry (includes time spent in the stage being left).
     */
    private boolean passesTargetStageTransitionGates(
            LifecycleConfig.LifecycleRoleRule rule,
            Guild guild,
            Member member,
            LifecycleConfig config,
            long enteredStageAtMillisBeforeTransition,
            String targetStageId
    ) {
        if (rule == null) {
            return passesLegacyProbationPromotionGlobals(guild, member, config, targetStageId, null);
        }
        if (!passesAccountAgeAndGuildTenure(rule, member)) {
            return false;
        }
        if (rule.getMinEngagementScore() != null && rule.getMinEngagementScore() > 0) {
            if (getEngagementScore(guild, member.getId()) < rule.getMinEngagementScore()) {
                return false;
            }
        }
        if (rule.getMinRosterAttendances() != null && rule.getMinRosterAttendances() > 0) {
            if (getRosterAttendanceCount(guild, member.getId()) < rule.getMinRosterAttendances()) {
                return false;
            }
        }
        if (rule.getRequireMainOrg() && !isMainOrgMember(guild.getId(), member)) {
            return false;
        }
        if (rule.getRequireApplicationTicketApproved()
                && !hasClosedApprovedLifecycleApplicationTicket(guild.getId(), member.getId(), config)) {
            return false;
        }
        String staffCat = rule.getRequireStaffApprovalTicketCategoryId();
        if (staffCat != null && !hasClosedStaffApprovalTicket(guild.getId(), member.getId(), staffCat)) {
            return false;
        }
        return passesLegacyProbationPromotionGlobals(guild, member, config, targetStageId, rule);
    }

    /**
     * Gates for adding Discord roles after a transition (skips “days in stage” thresholds - member just entered the stage).
     */
    private boolean passesRoleAddGates(
            LifecycleConfig.LifecycleRoleRule rule,
            Guild guild,
            Member member,
            LifecycleConfig config,
            String targetStageId
    ) {
        if (rule == null) {
            return passesLegacyProbationPromotionGlobals(guild, member, config, targetStageId, null);
        }
        if (!passesAccountAgeAndGuildTenure(rule, member)) {
            return false;
        }
        if (rule.getMinEngagementScore() != null && rule.getMinEngagementScore() > 0) {
            if (getEngagementScore(guild, member.getId()) < rule.getMinEngagementScore()) {
                return false;
            }
        }
        if (rule.getMinRosterAttendances() != null && rule.getMinRosterAttendances() > 0) {
            if (getRosterAttendanceCount(guild, member.getId()) < rule.getMinRosterAttendances()) {
                return false;
            }
        }
        if (rule.getRequireMainOrg() && !isMainOrgMember(guild.getId(), member)) {
            return false;
        }
        if (rule.getRequireApplicationTicketApproved()
                && !hasClosedApprovedLifecycleApplicationTicket(guild.getId(), member.getId(), config)) {
            return false;
        }
        String staffCat = rule.getRequireStaffApprovalTicketCategoryId();
        if (staffCat != null && !hasClosedStaffApprovalTicket(guild.getId(), member.getId(), staffCat)) {
            return false;
        }
        return passesLegacyProbationPromotionGlobals(guild, member, config, targetStageId, rule);
    }

    /**
     * Ongoing eligibility check for keeping a member in their current stage.
     * <p>
     * Unlike transition gates, this intentionally skips days-in-stage checks and legacy probation promotion globals.
     * Used by gate-regression auto-demote.
     * </p>
     */
    private boolean passesCurrentStageRetentionGates(
            LifecycleConfig.LifecycleRoleRule rule,
            Guild guild,
            Member member,
            LifecycleConfig config
    ) {
        if (rule == null) {
            return true;
        }
        if (!passesAccountAgeAndGuildTenure(rule, member)) {
            return false;
        }
        if (rule.getMinEngagementScore() != null && rule.getMinEngagementScore() > 0) {
            if (getEngagementScore(guild, member.getId()) < rule.getMinEngagementScore()) {
                return false;
            }
        }
        if (rule.getMinRosterAttendances() != null && rule.getMinRosterAttendances() > 0) {
            if (getRosterAttendanceCount(guild, member.getId()) < rule.getMinRosterAttendances()) {
                return false;
            }
        }
        if (rule.getRequireMainOrg() && !isMainOrgMember(guild.getId(), member)) {
            return false;
        }
        if (rule.getRequireApplicationTicketApproved()
                && !hasClosedApprovedLifecycleApplicationTicket(guild.getId(), member.getId(), config)) {
            return false;
        }
        String staffCat = rule.getRequireStaffApprovalTicketCategoryId();
        return staffCat == null || hasClosedStaffApprovalTicket(guild.getId(), member.getId(), staffCat);
    }

    private static Map<String, Object> previewGateDetail(String key, String detail) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("detail", detail);
        return m;
    }

    /**
     * Human-readable gate failures for a stage {@link LifecycleConfig.LifecycleRoleRule} (retention or target entry).
     * Keys stay stable for API clients; {@code detail} is staff-facing copy with numbers where applicable.
     */
    private List<Map<String, Object>> collectRuleGateFailureDetails(
            LifecycleConfig.LifecycleRoleRule rule,
            Guild guild,
            Member member,
            LifecycleConfig config
    ) {
        List<Map<String, Object>> failures = new ArrayList<>();
        if (rule == null) {
            return failures;
        }
        if (rule.getMinAccountAgeDays() != null && rule.getMinAccountAgeDays() > 0) {
            long days = ChronoUnit.DAYS.between(member.getUser().getTimeCreated(), OffsetDateTime.now());
            if (days < rule.getMinAccountAgeDays()) {
                failures.add(previewGateDetail(
                        "min_account_age_days",
                        String.format(Locale.ROOT, "Account age %d d; rule requires ≥%d d.", days, rule.getMinAccountAgeDays())));
            }
        }
        if (rule.getMinDaysInGuild() != null && rule.getMinDaysInGuild() > 0) {
            if (member.getTimeJoined() == null) {
                failures.add(previewGateDetail(
                        "min_days_in_guild",
                        String.format(Locale.ROOT, "Join date missing; rule requires ≥%d d in this server.", rule.getMinDaysInGuild())));
            } else {
                long days = ChronoUnit.DAYS.between(member.getTimeJoined(), OffsetDateTime.now());
                if (days < rule.getMinDaysInGuild()) {
                    failures.add(previewGateDetail(
                            "min_days_in_guild",
                            String.format(Locale.ROOT, "Time in server %d d; rule requires ≥%d d.", days, rule.getMinDaysInGuild())));
                }
            }
        }
        if (rule.getMinEngagementScore() != null && rule.getMinEngagementScore() > 0) {
            double score = getEngagementScore(guild, member.getId());
            if (score < rule.getMinEngagementScore()) {
                failures.add(previewGateDetail(
                        "min_engagement_score",
                        String.format(Locale.ROOT, "Engagement %.1f; rule requires ≥%.1f.", score, rule.getMinEngagementScore())));
            }
        }
        if (rule.getMinRosterAttendances() != null && rule.getMinRosterAttendances() > 0) {
            int count = getRosterAttendanceCount(guild, member.getId());
            if (count < rule.getMinRosterAttendances()) {
                failures.add(previewGateDetail(
                        "min_roster_attendances",
                        String.format(Locale.ROOT, "Roster attendances %d; rule requires ≥%d.", count, rule.getMinRosterAttendances())));
            }
        }
        if (rule.getRequireMainOrg()) {
            MainOrgMatchResult mainOrg = evaluateMainOrgMembership(guild.getId(), member);
            if (!mainOrg.matched()) {
                failures.add(previewGateDetail(
                        "require_main_org",
                        String.format(Locale.ROOT, "Main-org requirement not met (match=%s; %s).", mainOrg.method(), mainOrg.detail())));
            }
        }
        if (rule.getRequireApplicationTicketApproved()
                && !hasClosedApprovedLifecycleApplicationTicket(guild.getId(), member.getId(), config)) {
            failures.add(previewGateDetail(
                    "require_application_ticket_approved",
                    "No closed approved lifecycle application ticket for this member."));
        }
        String staffCat = rule.getRequireStaffApprovalTicketCategoryId();
        if (staffCat != null && !staffCat.isBlank()
                && !hasClosedStaffApprovalTicket(guild.getId(), member.getId(), staffCat)) {
            failures.add(previewGateDetail(
                    "require_staff_approval_ticket",
                    String.format(Locale.ROOT, "No closed approved ticket in staff-approval category `%s`.", staffCat.trim())));
        }
        return failures;
    }

    private List<Map<String, Object>> collectTargetTransitionGateFailureDetails(
            LifecycleConfig.LifecycleRoleRule rule,
            Guild guild,
            Member member,
            LifecycleConfig config,
            String targetStageId
    ) {
        List<Map<String, Object>> failures = new ArrayList<>(collectRuleGateFailureDetails(rule, guild, member, config));
        if (!GuildLifecycleMember.LifecycleStage.MEMBER.getApiValue().equalsIgnoreCase(targetStageId)) {
            return failures;
        }
        if (!passesLegacyProbationPromotionGlobals(guild, member, config, targetStageId, rule)) {
            boolean engagementInRule = rule != null && rule.getMinEngagementScore() != null && rule.getMinEngagementScore() > 0;
            if (!engagementInRule) {
                Double minEngagementScore = config.getMinEngagementScoreForPromotion();
                if (minEngagementScore != null && minEngagementScore > 0) {
                    double score = getEngagementScore(guild, member.getId());
                    if (score < minEngagementScore) {
                        failures.add(previewGateDetail(
                                "global_min_engagement_score_for_promotion",
                                String.format(
                                        Locale.ROOT,
                                        "Engagement %.1f; org-wide promotion minimum %.1f (member target; not set on this stage rule).",
                                        score,
                                        minEngagementScore)));
                    }
                }
            }
            boolean rosterInRule = rule != null && rule.getMinRosterAttendances() != null && rule.getMinRosterAttendances() > 0;
            if (!rosterInRule) {
                Integer minRosterAttendances = config.getMinRosterAttendancesForPromotion();
                if (minRosterAttendances != null && minRosterAttendances > 0) {
                    int count = getRosterAttendanceCount(guild, member.getId());
                    if (count < minRosterAttendances) {
                        failures.add(previewGateDetail(
                                "global_min_roster_attendances_for_promotion",
                                String.format(
                                        Locale.ROOT,
                                        "Roster attendances %d; org-wide promotion minimum %d (member target; not set on this stage rule).",
                                        count,
                                        minRosterAttendances)));
                    }
                }
            }
        }
        return failures;
    }

    private List<String> failedGateKeysForCurrentStageRetention(
            LifecycleConfig.LifecycleRoleRule rule,
            Guild guild,
            Member member,
            LifecycleConfig config
    ) {
        return collectRuleGateFailureDetails(rule, guild, member, config).stream()
                .map(m -> (String) m.get("key"))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private List<String> failedGateKeysForTargetTransition(
            LifecycleConfig.LifecycleRoleRule rule,
            Guild guild,
            Member member,
            LifecycleConfig config,
            String targetStageId
    ) {
        return collectTargetTransitionGateFailureDetails(rule, guild, member, config, targetStageId).stream()
                .map(m -> (String) m.get("key"))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private static boolean passesAccountAgeAndGuildTenure(LifecycleConfig.LifecycleRoleRule rule, Member member) {
        if (rule.getMinAccountAgeDays() != null && rule.getMinAccountAgeDays() > 0) {
            long days = ChronoUnit.DAYS.between(member.getUser().getTimeCreated(), OffsetDateTime.now());
            if (days < rule.getMinAccountAgeDays()) {
                return false;
            }
        }
        if (rule.getMinDaysInGuild() != null && rule.getMinDaysInGuild() > 0) {
            if (member.getTimeJoined() == null) {
                return false;
            }
            long days = ChronoUnit.DAYS.between(member.getTimeJoined(), OffsetDateTime.now());
            if (days < rule.getMinDaysInGuild()) {
                return false;
            }
        }
        return true;
    }

    private boolean passesLegacyProbationPromotionGlobals(
            Guild guild,
            Member member,
            LifecycleConfig config,
            String targetStageId,
            LifecycleConfig.LifecycleRoleRule rule
    ) {
        if (!GuildLifecycleMember.LifecycleStage.MEMBER.getApiValue().equalsIgnoreCase(targetStageId)) {
            return true;
        }
        boolean engagementInRule = rule != null && rule.getMinEngagementScore() != null && rule.getMinEngagementScore() > 0;
        if (!engagementInRule) {
            Double minEngagementScore = config.getMinEngagementScoreForPromotion();
            if (minEngagementScore != null && minEngagementScore > 0) {
                if (getEngagementScore(guild, member.getId()) < minEngagementScore) {
                    return false;
                }
            }
        }
        boolean rosterInRule = rule != null && rule.getMinRosterAttendances() != null && rule.getMinRosterAttendances() > 0;
        if (!rosterInRule) {
            Integer minRosterAttendances = config.getMinRosterAttendancesForPromotion();
            if (minRosterAttendances != null && minRosterAttendances > 0) {
                if (getRosterAttendanceCount(guild, member.getId()) < minRosterAttendances) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Panel-time gate check: same thresholds as {@link #passesTargetStageTransitionGates} except ticket prerequisites are skipped.
     */
    private Optional<String> explainApplicationPanelTargetGates(
            LifecycleConfig.LifecycleRoleRule rule,
            Guild guild,
            Member member,
            LifecycleConfig config,
            long enteredStageAtMillis,
            String targetStageId
    ) {
        if (rule == null) {
            return explainLegacyProbationPromotionGlobalsFailure(guild, member, config, targetStageId, null);
        }
        Optional<String> tenure = explainAccountAgeAndGuildTenureFailure(rule, member);
        if (tenure.isPresent()) {
            return tenure;
        }
        if (rule.getMinEngagementScore() != null && rule.getMinEngagementScore() > 0) {
            double score = getEngagementScore(guild, member.getId());
            if (score < rule.getMinEngagementScore()) {
                return Optional.of(String.format(
                        "Your engagement score must be at least %.1f to open this application (yours is %.1f).",
                        rule.getMinEngagementScore(),
                        score
                ));
            }
        }
        if (rule.getMinRosterAttendances() != null && rule.getMinRosterAttendances() > 0) {
            int count = getRosterAttendanceCount(guild, member.getId());
            if (count < rule.getMinRosterAttendances()) {
                return Optional.of(String.format(
                        "You need at least %d roster attendance(s) to open this application (you have %d).",
                        rule.getMinRosterAttendances(),
                        count
                ));
            }
        }
        if (rule.getRequireMainOrg() && !isMainOrgMember(guild.getId(), member)) {
            return Optional.of("This application requires verified main-org membership.");
        }
        return explainLegacyProbationPromotionGlobalsFailure(guild, member, config, targetStageId, rule);
    }

    private static Optional<String> explainAccountAgeAndGuildTenureFailure(LifecycleConfig.LifecycleRoleRule rule, Member member) {
        if (rule.getMinAccountAgeDays() != null && rule.getMinAccountAgeDays() > 0) {
            long days = ChronoUnit.DAYS.between(member.getUser().getTimeCreated(), OffsetDateTime.now());
            if (days < rule.getMinAccountAgeDays()) {
                return Optional.of(String.format(
                        "Your Discord account must be at least %d days old (currently %d).",
                        rule.getMinAccountAgeDays(),
                        days
                ));
            }
        }
        if (rule.getMinDaysInGuild() != null && rule.getMinDaysInGuild() > 0) {
            if (member.getTimeJoined() == null) {
                return Optional.of("We could not verify when you joined this server; try again later or contact staff.");
            }
            long days = ChronoUnit.DAYS.between(member.getTimeJoined(), OffsetDateTime.now());
            if (days < rule.getMinDaysInGuild()) {
                return Optional.of(String.format(
                        "You must be in this server for at least %d days before opening this application (currently %d).",
                        rule.getMinDaysInGuild(),
                        days
                ));
            }
        }
        return Optional.empty();
    }

    private Optional<String> explainLegacyProbationPromotionGlobalsFailure(
            Guild guild,
            Member member,
            LifecycleConfig config,
            String targetStageId,
            LifecycleConfig.LifecycleRoleRule rule
    ) {
        if (!GuildLifecycleMember.LifecycleStage.MEMBER.getApiValue().equalsIgnoreCase(targetStageId)) {
            return Optional.empty();
        }
        boolean engagementInRule = rule != null && rule.getMinEngagementScore() != null && rule.getMinEngagementScore() > 0;
        if (!engagementInRule) {
            Double minEngagementScore = config.getMinEngagementScoreForPromotion();
            if (minEngagementScore != null && minEngagementScore > 0) {
                double score = getEngagementScore(guild, member.getId());
                if (score < minEngagementScore) {
                    return Optional.of(String.format(
                            "Your engagement score must be at least %.1f for this path (yours is %.1f).",
                            minEngagementScore,
                            score
                    ));
                }
            }
        }
        boolean rosterInRule = rule != null && rule.getMinRosterAttendances() != null && rule.getMinRosterAttendances() > 0;
        if (!rosterInRule) {
            Integer minRosterAttendances = config.getMinRosterAttendancesForPromotion();
            if (minRosterAttendances != null && minRosterAttendances > 0) {
                int count = getRosterAttendanceCount(guild, member.getId());
                if (count < minRosterAttendances) {
                    return Optional.of(String.format(
                            "You need at least %d roster attendance(s) for this path (you have %d).",
                            minRosterAttendances,
                            count
                    ));
                }
            }
        }
        return Optional.empty();
    }

    private static boolean closeReasonLooksApproved(String closeReason) {
        if (closeReason == null || closeReason.isBlank()) {
            return false;
        }
        String low = closeReason.toLowerCase(Locale.ROOT);
        if (low.contains("reject")) {
            return false;
        }
        return low.contains("approve");
    }

    private boolean hasClosedApprovedLifecycleApplicationTicket(String guildId, String userId, LifecycleConfig config) {
        if (config.getApplicationCategoryIds().isEmpty()) {
            return false;
        }
        for (Ticket t : TicketsUtils.findByGuildId(guildId)) {
            if (!userId.equals(t.getInitatiorID())) {
                continue;
            }
            if (t.getStatus() != Ticket.TicketStatus.CLOSED) {
                continue;
            }
            if (!config.isApplicationCategory(t.getCategoryId())) {
                continue;
            }
            if (closeReasonLooksApproved(t.getCloseReason())) {
                return true;
            }
        }
        return false;
    }

    private boolean hasClosedStaffApprovalTicket(String guildId, String userId, String categoryId) {
        if (categoryId == null || categoryId.isBlank()) {
            return true;
        }
        for (Ticket t : TicketsUtils.findByGuildId(guildId)) {
            if (!userId.equals(t.getInitatiorID())) {
                continue;
            }
            if (t.getStatus() != Ticket.TicketStatus.CLOSED) {
                continue;
            }
            if (t.getCategoryId() == null || !t.getCategoryId().equals(categoryId.trim())) {
                continue;
            }
            if (closeReasonLooksApproved(t.getCloseReason())) {
                return true;
            }
        }
        return false;
    }

    private double getEngagementScore(Guild guild, String userId) {
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null || userId == null || userId.isBlank()) {
            return 0.0;
        }
        UserAnalytics analytics = guildManager.getUserAnalytics(userId);
        return analytics != null ? Math.max(0.0, analytics.getEngagementScore()) : 0.0;
    }

    private int getRosterAttendanceCount(Guild guild, String userId) {
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null || userId == null || userId.isBlank()) {
            return 0;
        }
        UserAnalytics analytics = guildManager.getUserAnalytics(userId);
        if (analytics == null || analytics.getAttendedRosters() == null) {
            return 0;
        }
        return analytics.getAttendedRosters().size();
    }

    private static String normalizeActionKey(String actionKey) {
        return actionKey != null ? actionKey.trim().toLowerCase() : "";
    }

    private GuildLifecycleMember.LifecycleStage resolveManualActionTarget(
            GuildLifecycleMember lifecycle,
            LifecycleConfig config,
            String actionKey
    ) {
        String normalized = normalizeActionKey(actionKey);
        return switch (normalized) {
            case "approve" -> config.getApprovedStage();
            case "reject" -> GuildLifecycleMember.LifecycleStage.REJECTED;
            case "promote_to_member", "promote_member" -> GuildLifecycleMember.LifecycleStage.MEMBER;
            case "set_alumni", "alumni" -> GuildLifecycleMember.LifecycleStage.ALUMNI;
            case "restore" -> lifecycle.getPreviousActiveStage(); // Idempotent: already in that stage => no-op
            default -> GuildLifecycleMember.LifecycleStage.parse(normalized, null);
        };
    }

    public Map<String, Object> toApiMap(Guild guild, Member member, GuildLifecycleMember lifecycle) {
        return toApiMap(guild, member, lifecycle, null, true);
    }

    /**
     * @param activeTicketsByInitiator from {@link TicketsUtils#groupActiveTicketsByInitiator(String)} for list endpoints; null loads tickets for this member only.
     */
    public Map<String, Object> toApiMap(
            Guild guild,
            Member member,
            GuildLifecycleMember lifecycle,
            Map<String, List<Ticket>> activeTicketsByInitiator
    ) {
        return toApiMap(guild, member, lifecycle, activeTicketsByInitiator, false);
    }

    /**
     * @param includeStaffNotes when false, omits staff notes from the payload (lighter list views).
     */
    public Map<String, Object> toApiMap(
            Guild guild,
            Member member,
            GuildLifecycleMember lifecycle,
            Map<String, List<Ticket>> activeTicketsByInitiator,
            boolean includeStaffNotes
    ) {
        GuildActivity activity = findOrCreateActivity(guild, member);
        List<Ticket> linkedTickets = activeTicketsByInitiator != null
                ? activeTicketsByInitiator.getOrDefault(member.getId(), List.of())
                : TicketsUtils.findActiveByGuildIdAndInitiator(guild.getId(), member.getId());
        Ticket linkedTicket = pickPrimaryLinkedTicket(lifecycle, linkedTickets);
        Map<String, Object> data = new LinkedHashMap<>();
        String activityStatus = resolveActivityStatus(activity);
        String lastActiveDisplayAt = resolveLastActiveDisplayAt(activity);
        String activityDisplayReason = resolveActivityDisplayReason(activity, activityStatus);
        data.put("userId", member.getId());
        data.put("object_id", member.getId());
        data.put("user_name", member.getEffectiveName());
        data.put("global_name", member.getUser().getGlobalName());
        data.put("avatar_url", member.getEffectiveAvatarUrl());
        data.put("stage", lifecycle.getStageValue());
        data.put("previousActiveStage", lifecycle.getPreviousActiveStage().getApiValue());
        data.put("enteredStageAt", lifecycle.getEnteredStageAt());
        data.put("currentTicketId", lifecycle.getCurrentTicketId());
        data.put("blockers", lifecycle.getBlockers());
        data.put("automationPaused", lifecycle.isAutomationPaused());
        data.put("protectedFromInactivity", lifecycle.isProtectedFromInactivity());
        data.put("history", lifecycle.getHistory());
        data.put("activityProfileId", lifecycle.getActivityProfileId());
        data.put("lastReviewAt", lifecycle.getLastReviewAt());
        data.put("approvedTrackStageIds", lifecycle.getApprovedTrackStageIds());
        data.put("activity", activity);
        data.put("activityStatus", activityStatus);
        data.put("lastActiveDisplayAt", lastActiveDisplayAt);
        data.put("activityDisplayReason", activityDisplayReason);
        data.put("roleIds", member.getRoles().stream().map(Role::getId).toList());
        data.put("compareAuthorityEnabled", roleAuthorityPolicy.isCompareAuthorityEnabled(guild));
        data.put("risk", computeRisk(activity, GuildsUtils.findGuildByID(guild.getId())));
        List<Map<String, Object>> linkedTicketMaps = new ArrayList<>();
        for (Ticket t : linkedTickets) {
            linkedTicketMaps.add(TicketService.toTicketMap(t));
        }
        data.put("linkedTickets", linkedTicketMaps);
        if (linkedTicket != null) {
            data.put("linkedTicket", TicketService.toTicketMap(linkedTicket));
        }
        if (includeStaffNotes) {
            data.put("staffNotes", lifecycle.getStaffNotes());
        }
        return data;
    }

    /**
     * Adds a staff-only CRM note for a lifecycle member. Persists {@code lifecycle}.
     */
    public GuildLifecycleMember addStaffNote(Guild guild, Member target, String authorUserId, String body) {
        if (guild == null || target == null || authorUserId == null || authorUserId.isBlank()) {
            throw new IllegalArgumentException("guild, target, and author are required");
        }
        if (body == null || body.isBlank()) {
            throw new IllegalArgumentException("Note body is required");
        }
        String trimmed = body.trim();
        if (trimmed.length() > GuildLifecycleMember.STAFF_NOTE_BODY_MAX) {
            trimmed = trimmed.substring(0, GuildLifecycleMember.STAFF_NOTE_BODY_MAX);
        }
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, target);
        String id = java.util.UUID.randomUUID().toString().replace("-", "");
        lifecycle.addStaffNote(new GuildLifecycleMember.StaffNote(id, trimmed, authorUserId, System.currentTimeMillis()));
        lifecycle.updateSelf();
        return lifecycle;
    }

    public boolean deleteStaffNote(Guild guild, Member target, String noteId) {
        if (guild == null || target == null || noteId == null || noteId.isBlank()) {
            return false;
        }
        GuildLifecycleMember lifecycle = ensureLifecycleRecord(guild, target);
        boolean removed = lifecycle.removeStaffNoteById(noteId);
        if (removed) {
            lifecycle.updateSelf();
        }
        return removed;
    }

    private static Ticket pickPrimaryLinkedTicket(GuildLifecycleMember lifecycle, List<Ticket> openForMember) {
        if (openForMember == null || openForMember.isEmpty()) {
            return null;
        }
        String cur = lifecycle.getCurrentTicketId();
        if (cur != null && !cur.isBlank()) {
            for (Ticket t : openForMember) {
                if (cur.equals(t.getSnowflakeID())) {
                    return t;
                }
            }
        }
        return openForMember.get(0);
    }

    private String computeRisk(GuildActivity activity, GuildConfig guildConfig) {
        if (activity == null) {
            return "unknown";
        }
        if (!activity.isActive()) {
            return "inactive";
        }
        try {
            int cutoff = guildConfig.getFeature(dev.coolbot.bot.managers.guild.features.GuildFeatureType.ACTIVITYMONITOR)
                    .getOption("cutoff")
                    .getValueAsInt();
            long cutoffMillis = cutoff * 24L * 60L * 60L * 1000L;
            long elapsed = System.currentTimeMillis() - activity.getLastActive().toInstant().toEpochMilli();
            if (elapsed >= cutoffMillis) {
                return "inactive";
            }
            if (elapsed >= cutoffMillis - (2L * 24L * 60L * 60L * 1000L)) {
                return "warning";
            }
        } catch (Exception ignored) {
            return "unknown";
        }
        return "healthy";
    }

    private TicketCategory ensureLifecycleApplicationCategory(Guild guild, GuildFeature ticketsFeature, LifecycleConfig config) {
        TicketCategory existingConfigured = resolvePrimaryApplicationCategory(guild.getId(), config);
        if (existingConfigured != null) {
            return existingConfigured;
        }

        for (TicketCategory category : TicketCategoryUtils.findByGuildId(guild.getId())) {
            if (DEFAULT_APPLICATION_CATEGORY_SLUG.equalsIgnoreCase(category.getSlug())
                    || DEFAULT_APPLICATION_CATEGORY_NAME.equalsIgnoreCase(category.getName())
                    || "Lifecycle Review".equalsIgnoreCase(category.getName())) {
                return category;
            }
        }

        TicketCategory category = new TicketCategory(guild.getId(), DEFAULT_APPLICATION_CATEGORY_NAME, DEFAULT_APPLICATION_CATEGORY_SLUG);
        String managerRoleId = ticketsFeature.getOption("manager_role").getValue();
        if (managerRoleId != null && !managerRoleId.isBlank()) {
            category.setManagerRoleId(managerRoleId);
        }
        category.setButtonLabel("Apply");
        TicketCategoryUtils.save(category);
        return category;
    }

    private TicketCategory resolvePrimaryApplicationCategory(String guildId, LifecycleConfig config) {
        if (guildId == null || guildId.isBlank() || config == null) {
            return null;
        }
        for (String categoryId : config.getApplicationCategoryIds()) {
            TicketCategory category = TicketCategoryUtils.findById(categoryId).orElse(null);
            if (category != null && guildId.equals(category.getGuildId())) {
                return category;
            }
        }
        return null;
    }

    private String resolveActivityStatus(GuildActivity activity) {
        return isDisplayActivityRecorded(activity) ? "recorded" : "unknown";
    }

    private String resolveLastActiveDisplayAt(GuildActivity activity) {
        if (!isDisplayActivityRecorded(activity)) {
            return null;
        }
        try {
            return activity.getLastActive().toInstant().toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    private boolean hasRecordedActivity(GuildActivity activity) {
        if (activity == null) {
            return false;
        }
        return activity.hasRecordedActivity();
    }

    private boolean isDisplayActivityRecorded(GuildActivity activity) {
        if (activity == null) {
            return false;
        }
        if (activity.hasRecordedActivity()) {
            return true;
        }
        String lastEvent = activity.getLastEvent();
        if (lastEvent != null && !lastEvent.isBlank() && !BOOTSTRAP_ACTIVITY_EVENT.equalsIgnoreCase(lastEvent)) {
            return true;
        }
        try {
            ZonedDateTime lastActive = activity.getLastActive();
            return lastActive != null && lastActive.isAfter(ZonedDateTime.now().minusDays(3));
        } catch (Exception ignored) {
            return false;
        }
    }

    private String resolveActivityDisplayReason(GuildActivity activity, String activityStatus) {
        if (activity == null) {
            return "missing_profile";
        }
        if (!"recorded".equals(activityStatus)) {
            return "bootstrap";
        }
        if (activity.hasRecordedActivity()) {
            return "recorded_flag";
        }
        String lastEvent = activity.getLastEvent();
        if (lastEvent != null && !lastEvent.isBlank() && !BOOTSTRAP_ACTIVITY_EVENT.equalsIgnoreCase(lastEvent)) {
            return "non_bootstrap_event";
        }
        return "recent_timestamp_fallback";
    }

    private class TicketLinkSignalProvider implements LifecycleSignalProvider {
        @Override
        public String getId() {
            return "ticket_link_provider";
        }

        @Override
        public void onSignal(LifecycleSignal signal, SignalContext context) {
            if ((signal == LifecycleSignal.TICKET_CREATED || signal == LifecycleSignal.TICKET_UPDATED) && context.getTicket() != null) {
                context.getLifecycle().setCurrentTicketId(context.getTicket().getSnowflakeID());
            }
        }
    }

    private class ActivityProfileSignalProvider implements LifecycleSignalProvider {
        @Override
        public String getId() {
            return "activity_profile_provider";
        }

        @Override
        public void onSignal(LifecycleSignal signal, SignalContext context) {
            if (context.getLifecycle().getActivityProfileId() == null || context.getLifecycle().getActivityProfileId().isBlank()) {
                context.getLifecycle().setActivityProfileId(context.getGuild().getId() + ":" + context.getMember().getId());
            }
        }
    }

    /**
     * Preview-only: same destination stage id {@link #resolveInactivityRestoreTransitionRequest} would choose after
     * {@link LifecycleSignal#INACTIVITY_RESTORED}. Empty when lifecycle is not {@link GuildLifecycleMember.LifecycleStage#INACTIVE}.
     */
    private Optional<String> previewInactivityRestoreTargetStageId(
            Guild guild,
            Member member,
            GuildLifecycleMember lifecycle,
            LifecycleConfig config,
            GuildActivity activity
    ) {
        if (guild == null || member == null || lifecycle == null || config == null || activity == null) {
            return Optional.empty();
        }
        if (lifecycle.getStage() != GuildLifecycleMember.LifecycleStage.INACTIVE) {
            return Optional.empty();
        }
        SignalContext ctx = new SignalContext(
                guild,
                member,
                lifecycle,
                activity,
                getLinkedTicket(lifecycle),
                config,
                "system",
                "Activity monitor restore preview",
                "restore_preview",
                false,
                null
        );
        return resolveInactivityRestoreTransitionRequest(ctx).map(TransitionRequest::resolveTargetStageId);
    }

    /**
     * Activity Monitor restore: roles in {@link LifecycleConfig#getLifecycleManagedRoleIds()} are only re-applied when
     * listed for the resolved restore target stage (plus Activity Monitor inactive role when target is {@code inactive}),
     * matching {@link #applyManagedLifecycleRoleSet}. Roles outside the managed pool pass through unchanged.
     */
    private List<Role> filterRestoreRolesForLifecycleManagedPool(
            Guild guild,
            List<Role> compareFiltered,
            String targetStageIdForManaged
    ) {
        LifecycleConfig config = getConfig(guild);
        if (guild == null || compareFiltered == null || config == null || !config.usesManagedLifecycleRolePool()) {
            return compareFiltered != null ? compareFiltered : List.of();
        }
        Set<String> pool = new LinkedHashSet<>();
        for (String id : config.getLifecycleManagedRoleIds()) {
            if (id != null && !id.isBlank()) {
                pool.add(id.trim());
            }
        }
        if (pool.isEmpty()) {
            return compareFiltered;
        }
        String target = targetStageIdForManaged != null && !targetStageIdForManaged.isBlank()
                ? targetStageIdForManaged.trim().toLowerCase(Locale.ROOT)
                : GuildLifecycleMember.LifecycleStage.INACTIVE.getApiValue();
        Set<String> desired = new LinkedHashSet<>(config.getManagedRoleIdsForTargetStage(target));
        String inactiveApi = GuildLifecycleMember.LifecycleStage.INACTIVE.getApiValue();
        if (inactiveApi.equals(target)) {
            String amInactive = resolveActivityMonitorInactiveRoleId(guild);
            if (amInactive != null && !amInactive.isBlank()) {
                desired.add(amInactive.trim());
            }
        }
        List<Role> out = new ArrayList<>();
        for (Role role : compareFiltered) {
            if (role == null) {
                continue;
            }
            if (!pool.contains(role.getId())) {
                out.add(role);
            } else if (desired.contains(role.getId())) {
                out.add(role);
            }
        }
        return out;
    }

    /**
     * Activity resume from {@code inactive}: walk the inactive stage’s {@code allowedNextStageIds} in list order and use the
     * first target allowed by the graph whose entry gates pass (using time spent in inactive). If none qualify, fall back to
     * {@link GuildLifecycleMember#getPreviousActiveStage()} when that edge is allowed and gates pass; otherwise no automatic
     * transition (member stays inactive).
     */
    private Optional<TransitionRequest> resolveInactivityRestoreTransitionRequest(SignalContext context) {
        Guild guild = context.getGuild();
        Member member = context.getMember();
        GuildLifecycleMember lifecycle = context.getLifecycle();
        LifecycleConfig config = context.getConfig();
        String inactiveId = GuildLifecycleMember.LifecycleStage.INACTIVE.getApiValue();
        long enteredInactiveAt = lifecycle.getEnteredStageAt();

        List<String> restoreOrder = List.of();
        for (LifecycleConfig.StageDefinition def : config.getEffectiveStageDefinitions()) {
            if (def.getId() != null && inactiveId.equals(def.getId().trim().toLowerCase(Locale.ROOT))) {
                restoreOrder = def.getAllowedNextStageIds();
                break;
            }
        }

        for (String targetId : restoreOrder) {
            if (targetId == null || targetId.isBlank()) {
                continue;
            }
            String tid = targetId.trim().toLowerCase(Locale.ROOT);
            if (!config.isTransitionAllowed(inactiveId, tid)) {
                continue;
            }
            LifecycleConfig.LifecycleRoleRule gateRule = config.getStageRoleRule(tid);
            if (!passesTargetStageTransitionGates(gateRule, guild, member, config, enteredInactiveAt, tid)) {
                Log.info(String.format(
                        "[lifecycle] Restore skipped (gates) guildId=%s userId=%s target=%s",
                        guild.getId(), member.getId(), tid));
                continue;
            }
            return Optional.of(buildRestoreTransitionRequest(context, tid));
        }

        GuildLifecycleMember.LifecycleStage prev = lifecycle.getPreviousActiveStage();
        if (prev != null && prev != GuildLifecycleMember.LifecycleStage.INACTIVE) {
            String prevId = prev.getApiValue();
            if (config.isTransitionAllowed(inactiveId, prevId)) {
                LifecycleConfig.LifecycleRoleRule gateRule = config.getStageRoleRule(prevId);
                if (passesTargetStageTransitionGates(gateRule, guild, member, config, enteredInactiveAt, prevId)) {
                    return Optional.of(buildRestoreTransitionRequest(context, prevId));
                }
            }
        }
        Log.info(String.format(
                "[lifecycle] Restore deferred (no eligible target) guildId=%s userId=%s",
                guild.getId(), member.getId()));
        return Optional.empty();
    }

    private static TransitionRequest buildRestoreTransitionRequest(SignalContext context, String targetStageId) {
        String tid = targetStageId.trim().toLowerCase(Locale.ROOT);
        GuildLifecycleMember.LifecycleStage parsed = GuildLifecycleMember.LifecycleStage.parse(tid, null);
        if (parsed != null) {
            return new TransitionRequest(
                    parsed,
                    "restore",
                    context.getActorUserId(),
                    context.getReason(),
                    false,
                    null,
                    false,
                    true
            );
        }
        return new TransitionRequest(
                GuildLifecycleMember.LifecycleStage.MEMBER,
                "restore",
                context.getActorUserId(),
                context.getReason(),
                false,
                null,
                false,
                true,
                tid,
                false
        );
    }

    private class InactivityTransitionEvaluator implements LifecycleTransitionEvaluator {
        @Override
        public String getId() {
            return "inactivity_transition";
        }

        @Override
        public Optional<TransitionRequest> evaluate(LifecycleSignal signal, SignalContext context) {
            if (signal == LifecycleSignal.INACTIVITY_CUTOFF) {
                if (context.getLifecycle().isAutomationPaused() || context.getLifecycle().isProtectedFromInactivity()) {
                    return Optional.empty();
                }
                if (!isInactivityManagedStage(context.getConfig(), context.getLifecycle().getStageValue())) {
                    return Optional.empty();
                }
                return Optional.of(new TransitionRequest(
                        GuildLifecycleMember.LifecycleStage.INACTIVE,
                        "inactivity_cutoff",
                        context.getActorUserId(),
                        context.getReason(),
                        false,
                        null,
                        false,
                        true
                ));
            }
            if (signal == LifecycleSignal.INACTIVITY_RESTORED) {
                if (context.getLifecycle().getStage() != GuildLifecycleMember.LifecycleStage.INACTIVE) {
                    return Optional.empty();
                }
                return resolveInactivityRestoreTransitionRequest(context);
            }
            return Optional.empty();
        }
    }

    private static final int ROLE_OP_RETRY_DELAY_MS = 2000;

    /**
     * Applies a single role add with completion handling. On Discord API failure, logs structured
     * (guildId, userId, action, errorType) and throws LifecycleRoleOpException for 403/404/503.
     * Timeout and rate limit are retried once after a short delay before failing.
     */
    private void applyRoleAddWithRescue(Guild guild, Member member, Role role, String actionKey) {
        if (guild == null || member == null || role == null || member.getRoles().contains(role)) {
            return;
        }
        String guildId = guild.getId();
        String userId = member.getId();
        try {
            guild.addRoleToMember(member, role).complete();
        } catch (Exception e) {
            LifecycleRoleOpException.Kind kind = mapDiscordExceptionToKind(e);
            if (kind == LifecycleRoleOpException.Kind.RATE_LIMIT || kind == LifecycleRoleOpException.Kind.TIMEOUT) {
                try {
                    Thread.sleep(ROLE_OP_RETRY_DELAY_MS);
                    guild.addRoleToMember(member, role).complete();
                    return;
                } catch (Exception retryEx) {
                    kind = mapDiscordExceptionToKind(retryEx);
                    Log.warn(String.format("Lifecycle role op failed after retry: guildId=%s userId=%s action=%s op=add roleId=%s errorType=%s",
                            guildId, userId, actionKey, role.getId(), kind));
                    throw new LifecycleRoleOpException(kind, userVisibleMessage(kind), retryEx);
                }
            }
            Log.warn(String.format("Lifecycle role op failed: guildId=%s userId=%s action=%s op=add roleId=%s errorType=%s message=%s",
                    guildId, userId, actionKey, role.getId(), kind, e.getMessage()));
            throw new LifecycleRoleOpException(kind, userVisibleMessage(kind), e);
        }
    }

    /**
     * Applies a single role remove with completion handling. On Discord API failure, logs structured
     * (guildId, userId, action, errorType) and throws LifecycleRoleOpException for 403/404/503.
     * Timeout and rate limit are retried once after a short delay before failing.
     */
    private void applyRoleRemoveWithRescue(Guild guild, Member member, Role role, String actionKey) {
        if (guild == null || member == null || role == null || !member.getRoles().contains(role)) {
            return;
        }
        String guildId = guild.getId();
        String userId = member.getId();
        try {
            guild.removeRoleFromMember(member, role).complete();
        } catch (Exception e) {
            LifecycleRoleOpException.Kind kind = mapDiscordExceptionToKind(e);
            if (kind == LifecycleRoleOpException.Kind.RATE_LIMIT || kind == LifecycleRoleOpException.Kind.TIMEOUT) {
                try {
                    Thread.sleep(ROLE_OP_RETRY_DELAY_MS);
                    guild.removeRoleFromMember(member, role).complete();
                    return;
                } catch (Exception retryEx) {
                    kind = mapDiscordExceptionToKind(retryEx);
                    Log.warn(String.format("Lifecycle role op failed after retry: guildId=%s userId=%s action=%s op=remove roleId=%s errorType=%s",
                            guildId, userId, actionKey, role.getId(), kind));
                    throw new LifecycleRoleOpException(kind, userVisibleMessage(kind), retryEx);
                }
            }
            Log.warn(String.format("Lifecycle role op failed: guildId=%s userId=%s action=%s op=remove roleId=%s errorType=%s message=%s",
                    guildId, userId, actionKey, role.getId(), kind, e.getMessage()));
            throw new LifecycleRoleOpException(kind, userVisibleMessage(kind), e);
        }
    }

    private static LifecycleRoleOpException.Kind mapDiscordExceptionToKind(Throwable e) {
        if (e instanceof ErrorResponseException ex) {
            ErrorResponse err = ex.getErrorResponse();
            if (err == ErrorResponse.MISSING_ACCESS || err == ErrorResponse.MISSING_PERMISSIONS) {
                return LifecycleRoleOpException.Kind.FORBIDDEN;
            }
            if (err == ErrorResponse.UNKNOWN_MEMBER || err == ErrorResponse.UNKNOWN_USER || err == ErrorResponse.UNKNOWN_ROLE) {
                return LifecycleRoleOpException.Kind.NOT_FOUND;
            }
        }
        Throwable cause = e.getCause();
        if (cause != null && (cause.getClass().getName().contains("Timeout") || cause.getClass().getName().contains("SocketTimeout"))) {
            return LifecycleRoleOpException.Kind.TIMEOUT;
        }
        if (e.getClass().getSimpleName().contains("RateLimit")) {
            return LifecycleRoleOpException.Kind.RATE_LIMIT;
        }
        return LifecycleRoleOpException.Kind.UNKNOWN;
    }

    private static String userVisibleMessage(LifecycleRoleOpException.Kind kind) {
        return switch (kind) {
            case FORBIDDEN -> "Permission denied";
            case NOT_FOUND -> "Member not in server";
            case RATE_LIMIT, TIMEOUT -> "Temporarily unavailable";
            case UNKNOWN -> "Role change failed";
        };
    }

    /**
     * Activity Monitor inactive role id when configured; null if unset or placeholder.
     * Used so managed pool mode does not strip the inactive role on transition to {@code inactive}.
     */
    private String resolveActivityMonitorInactiveRoleId(Guild guild) {
        if (guild == null) {
            return null;
        }
        try {
            GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
            if (guildConfig == null) {
                return null;
            }
            GuildFeature activityMonitor = guildConfig.getFeature(GuildFeatureType.ACTIVITYMONITOR);
            String v = activityMonitor.getOption("inactive_role").getValue();
            if (v == null || v.isBlank() || "DEFAULT_VALUE".equals(v) || "unknown".equalsIgnoreCase(v)) {
                return null;
            }
            return v.trim();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * When {@link LifecycleConfig#usesManagedLifecycleRolePool()} is true, enforces Discord roles for the transition
     * target stage: every pool role not selected for that stage is removed; selected roles are added if entry gates pass.
     * <p>
     * For target stage {@code inactive}, the Activity Monitor {@code inactive_role} is always treated as desired so it is
     * never removed just because the inactive stage’s managed-role checkboxes omit it.
     */
    private void applyManagedLifecycleRoleSet(
            Guild guild,
            Member member,
            LifecycleConfig config,
            String targetStageApiValue,
                String actionKey,
                boolean enforceRoleAddGates
    ) {
        if (guild == null || member == null || config == null || targetStageApiValue == null || targetStageApiValue.isBlank()) {
            return;
        }
        List<String> pool = config.getLifecycleManagedRoleIds();
        if (pool == null || pool.isEmpty()) {
            return;
        }
        Set<String> poolSet = new LinkedHashSet<>();
        for (String id : pool) {
            if (id != null && !id.isBlank()) {
                poolSet.add(id.trim());
            }
        }
        if (poolSet.isEmpty()) {
            return;
        }
        List<String> desiredList = config.getManagedRoleIdsForTargetStage(targetStageApiValue);
        Set<String> desiredSet = new LinkedHashSet<>(desiredList);
        String inactiveTarget = GuildLifecycleMember.LifecycleStage.INACTIVE.getApiValue();
        if (inactiveTarget.equals(targetStageApiValue.trim().toLowerCase(Locale.ROOT))) {
            String amInactive = resolveActivityMonitorInactiveRoleId(guild);
            if (amInactive != null && !amInactive.isBlank()) {
                desiredSet.add(amInactive);
            }
        }

        for (String roleId : poolSet) {
            if (desiredSet.contains(roleId)) {
                continue;
            }
            Role role = guild.getRoleById(roleId);
            if (role == null || !member.getRoles().contains(role)) {
                continue;
            }
            List<Role> removable = roleAuthorityPolicy.filterRolesForStageRemovals(
                    guild,
                    member,
                    Collections.singletonList(role)
            );
            for (Role r : removable) {
                applyRoleRemoveWithRescue(guild, member, r, actionKey);
            }
        }

        LifecycleConfig.LifecycleRoleRule stageRule = config.getStageRoleRule(targetStageApiValue);
        boolean allowAdds = !enforceRoleAddGates || passesRoleAddGates(stageRule, guild, member, config, targetStageApiValue);
        if (!allowAdds) {
            return;
        }
        for (String roleId : desiredSet) {
            Role role = guild.getRoleById(roleId);
            if (role == null || member.getRoles().contains(role)) {
                continue;
            }
            List<Role> addable = roleAuthorityPolicy.filterRolesForStageAdds(
                    guild,
                    member,
                    Collections.singletonList(role)
            );
            for (Role r : addable) {
                applyRoleAddWithRescue(guild, member, r, actionKey);
            }
        }
    }

    private class StageRoleActionHandler implements LifecycleActionHandler {
        @Override
        public String getId() {
            return "stage_role_handler";
        }

        @Override
        public boolean supports(ActionCommand action) {
            return action.getTargetStage() != null;
        }

        @Override
        public void execute(ActionCommand action, ActionContext context) {
            LifecycleConfig config = context.getConfig();
            String targetStageId = action.getResolvedTargetStageId();
            if (targetStageId == null || targetStageId.isBlank()) {
                return;
            }
            if (action.getTargetStage() != null && config.usesManagedLifecycleRolePool()) {
                boolean enforceRoleAddGates = isAutomationActionKey(action.getKey()) && !action.isBypassEntryGates();
                applyManagedLifecycleRoleSet(
                        context.getGuild(),
                        context.getMember(),
                        config,
                        targetStageId,
                        action.getKey(),
                        enforceRoleAddGates
                );
                return;
            }
            LifecycleConfig.RoleActionConfig roleAction = context.getConfig().getRoleAction(action.getKey());
            if (roleAction == null && targetStageId != null) {
                roleAction = context.getConfig().getRoleAction(targetStageId);
            }
            if (roleAction == null) {
                return;
            }
            List<Role> removeRoles = roleAuthorityPolicy.filterRolesForStageRemovals(
                    context.getGuild(),
                    context.getMember(),
                    resolveRoles(context.getGuild(), roleAction.getRemoveRoleIds())
            );
            String actionKey = action.getKey();
            for (Role role : removeRoles) {
                if (context.getMember().getRoles().contains(role)) {
                    applyRoleRemoveWithRescue(context.getGuild(), context.getMember(), role, actionKey);
                }
            }

            LifecycleConfig.LifecycleRoleRule stageRule = targetStageId != null
                    ? context.getConfig().getStageRoleRule(targetStageId)
                    : null;
            boolean enforceRoleAddGates = isAutomationActionKey(actionKey) && !action.isBypassEntryGates();
            boolean allowAdds = !enforceRoleAddGates || passesRoleAddGates(
                    stageRule,
                    context.getGuild(),
                    context.getMember(),
                    context.getConfig(),
                    targetStageId
            );
            if (!allowAdds) {
                return;
            }
            List<Role> addRoles = roleAuthorityPolicy.filterRolesForStageAdds(
                    context.getGuild(),
                    context.getMember(),
                    resolveRoles(context.getGuild(), roleAction.getAddRoleIds())
            );
            for (Role role : addRoles) {
                if (!context.getMember().getRoles().contains(role)) {
                    applyRoleAddWithRescue(context.getGuild(), context.getMember(), role, actionKey);
                }
            }
        }
    }

    private record MainOrgMatchResult(boolean matched, String method, String detail) {}

    private boolean isMainOrgMember(String guildId, Member member) {
        return evaluateMainOrgMembership(guildId, member).matched();
    }

    private MainOrgMatchResult evaluateMainOrgMembership(String guildId, Member member) {
        if (guildId == null || guildId.isBlank() || member == null) {
            return new MainOrgMatchResult(false, "invalid_input", "missing guild/member");
        }
        dev.coolbot.bot.services.rsi.RsiCompareConfigService configService = new dev.coolbot.bot.services.rsi.RsiCompareConfigService();
        dev.coolbot.bot.db.objects.RsiCompareConfig config = configService.get(guildId);
        java.util.List<dev.coolbot.bot.services.rsi.RsiMember> roster = config != null ? config.getStoredRoster() : null;
        if (roster == null || roster.isEmpty()) {
            return new MainOrgMatchResult(false, "no_roster", "stored roster empty");
        }

        // 1) Verified-handle exact match (preferred).
        dev.coolbot.bot.services.rsi.RsiLinkRepository linkRepo = new dev.coolbot.bot.services.rsi.RsiLinkRepository();
        java.util.Optional<dev.coolbot.bot.db.objects.RsiLink> linkOpt = linkRepo.getByGuildAndUser(guildId, member.getId());
        boolean hasVerifiedHandle = linkOpt.isPresent() && linkOpt.get().isVerified()
                && linkOpt.get().getRsiHandle() != null && !linkOpt.get().getRsiHandle().isBlank();
        if (hasVerifiedHandle) {
            String sanitized = dev.coolbot.bot.services.rsi.RsiProfileScraper.sanitizeHandle(linkOpt.get().getRsiHandle());
            if (sanitized != null) {
                String verifiedHandle = sanitized.toLowerCase(Locale.ROOT);
                for (dev.coolbot.bot.services.rsi.RsiMember r : roster) {
                    if (r == null || r.isSyntheticHandle() || r.getHandle() == null || r.getHandle().isBlank()) {
                        continue;
                    }
                    if (r.getHandle().trim().toLowerCase(Locale.ROOT).equals(verifiedHandle)) {
                        boolean main = "main".equalsIgnoreCase(r.getOrgStatus());
                        return new MainOrgMatchResult(main, "verified_handle", "verified RSI handle exact match");
                    }
                }
            }
        }

        // 2) Compare-style unverified fallback from stored roster:
        // exact display/global match first; then fuzzy match with threshold and ambiguity guard.
        String displayLower = member.getEffectiveName() != null ? member.getEffectiveName().trim().toLowerCase(Locale.ROOT) : "";
        String globalLower = member.getUser() != null && member.getUser().getGlobalName() != null
                ? member.getUser().getGlobalName().trim().toLowerCase(Locale.ROOT)
                : "";

        for (dev.coolbot.bot.services.rsi.RsiMember r : roster) {
            if (r == null || r.isSyntheticHandle() || r.getHandle() == null || r.getHandle().isBlank()) {
                continue;
            }
            String handleLower = r.getHandle().trim().toLowerCase(Locale.ROOT);
            if (displayLower.equals(handleLower) || (!globalLower.isBlank() && globalLower.equals(handleLower))) {
                boolean main = "main".equalsIgnoreCase(r.getOrgStatus());
                return new MainOrgMatchResult(main, "exact_name", "exact display/global name match");
            }
        }

        int threshold = config != null ? config.getMatchingThresholdPercent() : 65;
        double thresholdDec = threshold / 100.0;
        String normDisplay = normalizeRsiNameForMatching(displayLower);
        String normGlobal = normalizeRsiNameForMatching(globalLower);
        java.util.List<dev.coolbot.bot.services.rsi.RsiMember> fuzzyMatches = new ArrayList<>();
        for (dev.coolbot.bot.services.rsi.RsiMember r : roster) {
            if (r == null || r.isSyntheticHandle() || r.getHandle() == null || r.getHandle().isBlank()) {
                continue;
            }
            String handleLower = r.getHandle().trim().toLowerCase(Locale.ROOT);
            String normHandle = normalizeRsiNameForMatching(handleLower);
            if (normHandle.isEmpty()) {
                continue;
            }
            boolean match =
                    (!normDisplay.isEmpty() && normDisplay.equals(normHandle))
                            || (!normGlobal.isEmpty() && normGlobal.equals(normHandle))
                            || (!displayLower.isEmpty() && (displayLower.contains(handleLower) || handleLower.contains(displayLower)))
                            || (!globalLower.isEmpty() && (globalLower.contains(handleLower) || handleLower.contains(globalLower)))
                            || areRsiNamesSimilar(normDisplay, normHandle, thresholdDec)
                            || areRsiNamesSimilar(normGlobal, normHandle, thresholdDec);
            if (match) {
                fuzzyMatches.add(r);
            }
        }
        if (fuzzyMatches.size() == 1) {
            boolean main = "main".equalsIgnoreCase(fuzzyMatches.get(0).getOrgStatus());
            return new MainOrgMatchResult(main, "fuzzy_name", String.format(Locale.ROOT, "single fuzzy match (threshold=%d%%)", threshold));
        }
        if (fuzzyMatches.size() > 1) {
            return new MainOrgMatchResult(false, "ambiguous_fuzzy", String.format(Locale.ROOT, "multiple fuzzy matches (%d)", fuzzyMatches.size()));
        }
        if (hasVerifiedHandle) {
            return new MainOrgMatchResult(false, "verified_handle_not_found", "verified handle not present in stored roster");
        }
        return new MainOrgMatchResult(false, "no_match", String.format(Locale.ROOT, "no exact/fuzzy match (threshold=%d%%)", threshold));
    }

    private static String normalizeRsiNameForMatching(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "").replaceAll("(.)\\1+", "$1");
    }

    private static int levenshteinDistance(String a, String b) {
        if (a == null || a.isEmpty()) return b != null ? b.length() : 0;
        if (b == null || b.isEmpty()) return a.length();
        int[][] m = new int[b.length() + 1][a.length() + 1];
        for (int i = 0; i <= b.length(); i++) m[i][0] = i;
        for (int j = 0; j <= a.length(); j++) m[0][j] = j;
        for (int i = 1; i <= b.length(); i++) {
            for (int j = 1; j <= a.length(); j++) {
                int cost = b.charAt(i - 1) == a.charAt(j - 1) ? 0 : 1;
                m[i][j] = Math.min(Math.min(m[i - 1][j] + 1, m[i][j - 1] + 1), m[i - 1][j - 1] + cost);
            }
        }
        return m[b.length()][a.length()];
    }

    private static boolean areRsiNamesSimilar(String a, String b, double threshold) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return false;
        int dist = levenshteinDistance(a, b);
        int maxLen = Math.max(a.length(), b.length());
        return (1.0 - (double) dist / maxLen) >= threshold;
    }

    private class LinkedTicketActionHandler implements LifecycleActionHandler {
        @Override
        public String getId() {
            return "linked_ticket_handler";
        }

        @Override
        public boolean supports(ActionCommand action) {
            return action.isCloseLinkedTicket();
        }

        @Override
        public void execute(ActionCommand action, ActionContext context) {
            if (context.getTicket() == null || context.getTicket().getStatus() == Ticket.TicketStatus.CLOSED) {
                return;
            }
            String transcriptChannelId = TicketService.resolveTranscriptChannelId(context.getTicket(), context.getGuild());
            TicketService.close(
                    context.getTicket(),
                    context.getGuild(),
                    transcriptChannelId,
                    action.getCloseReason() != null ? action.getCloseReason() : "Lifecycle action completed",
                    null,
                    action.getActorUserId(),
                    Ticket.TicketActivitySide.STAFF
            );
        }
    }

    private List<Role> resolveRoles(Guild guild, List<String> roleIds) {
        if (guild == null || roleIds == null || roleIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<Role> roles = new ArrayList<>();
        for (String roleId : roleIds) {
            if (roleId == null || roleId.isBlank()) {
                continue;
            }
            Role role = guild.getRoleById(roleId);
            if (role != null) {
                roles.add(role);
            }
        }
        return roles;
    }
}
