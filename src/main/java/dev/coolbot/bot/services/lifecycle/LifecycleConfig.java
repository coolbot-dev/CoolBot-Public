package dev.coolbot.bot.services.lifecycle;

import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.GuildLifecycleMember;
import dev.coolbot.bot.utils.GsonUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Guild lifecycle configuration (applications, stage graph, gates, managed roles).
 * <p>Persisted inside each guild document: {@link GuildConfig#getStorage(String)} under key {@link #STORAGE_KEY}
 * (serialized JSON object), not a separate MongoDB collection.</p>
 */
public class LifecycleConfig {

    public static final String STORAGE_KEY = "lifecycle";
    private List<String> applicationCategoryIds = new ArrayList<>();
    private String approvedStageDefault = GuildLifecycleMember.LifecycleStage.PROBATION.getApiValue();
    private boolean autoCloseOnApprove = true;
    private boolean autoCloseOnReject = true;
    private boolean applicationPanelEnabled = true;
    private boolean autoCreateOnJoin = false;
    private boolean autoPromoteProbationEnabled = false;
    private int probationPromotionDays = 14;
    private boolean activityRoleDryRun = false;
    /**
     * When true, the scheduled Activity Monitor cutoff uses classic behavior: replace Discord roles with only the inactive role
     * and do <b>not</b> emit lifecycle {@code INACTIVITY_CUTOFF} from this job.
     * When false, lifecycle runs first; see {@link #isActivityMonitorDiscordIsolateOnCutoff()} for whether Discord is then
     * mass-replaced to inactive-only (recommended for permission isolation).
     */
    private boolean activityMonitorLegacyRoleStrip = true;
    /**
     * When {@link #isActivityMonitorLegacyRoleStrip()} is false: if true (default), after the lifecycle inactivity transition
     * the bot still calls {@code modifyMemberRoles(member, inactiveRole)} so the member ends up with only the inactive role
     * (+ @everyone), matching legacy Discord isolation. If false, lifecycle stage / managed-pool / role-action rules own
     * Discord roles only (old lifecycle-only behavior).
     */
    private boolean activityMonitorDiscordIsolateOnCutoff = true;
    private Double minEngagementScoreForPromotion = null;
    private Integer minRosterAttendancesForPromotion = null;
    private Map<String, RoleActionConfig> roleActions = new LinkedHashMap<>();
    /** User-defined stage graph (optional). When null/empty, default linear graph from LifecycleStage enum is used. */
    private List<StageDefinition> stageDefinitions = new ArrayList<>();
    /** Per-stage role rules (gate thresholds). Key = stage id (e.g. member, probation). When member transitions to stage, roles are only added if rule criteria are met. */
    private Map<String, LifecycleRoleRule> stageRoleRules = new LinkedHashMap<>();
    /** When an application ticket in this category is approved, transition to this stage (track application). Key = categoryId, value = targetStageId. Absent or null = join flow (use approvedStageDefault). */
    private Map<String, String> trackApplicationTargetByCategoryId = new LinkedHashMap<>();
    /**
     * Per application ticket category: panel, close-on-decide, and eligibility-based auto-create.
     * Missing keys fall back to the legacy global flags until normalized.
     */
    private Map<String, ApplicationFlowPolicy> applicationFlowPolicyByCategoryId = new LinkedHashMap<>();
    /**
     * At most one application category may auto-create a ticket on member join. Null/blank = disabled.
     */
    private String applicationAutoCreateOnJoinCategoryId;
    /**
     * When non-empty, lifecycle applies {@linkplain #getStageManagedRoleIds() per-stage subsets} of this pool on
     * transition (SET semantics within the pool: removes pool roles not selected for the target stage; adds
     * selected pool roles when entry gates pass). Legacy {@link RoleActionConfig} add/remove is ignored while the pool is set.
     */
    private List<String> lifecycleManagedRoleIds = new ArrayList<>();
    /** Per target stage id, which {@link #lifecycleManagedRoleIds pool} roles should be present after transition. Values must be subset of the pool. */
    private Map<String, List<String>> stageManagedRoleIds = new LinkedHashMap<>();
    /**
     * Initial lifecycle stage for new joins ({@link dev.coolbot.bot.services.lifecycle.LifecycleService#ensureLifecycleRecordForJoin}).
     * Null/blank → {@code new}. Must reference an enabled stage id in the merged graph.
     */
    private String memberJoinStageId;

    public static final Set<String> DISABLABLE_STAGE_IDS = Set.of(
            GuildLifecycleMember.LifecycleStage.NEW.getApiValue(),
            GuildLifecycleMember.LifecycleStage.PENDING_REVIEW.getApiValue(),
            GuildLifecycleMember.LifecycleStage.REJECTED.getApiValue()
    );

    public static class StageDefinition {
        public static final String AUTOMATION_KIND_PROMOTE_AFTER_DAYS = "promote_after_days";
        public static final String AUTOMATION_KIND_DEMOTE_ON_GATE_FAILURE = "demote_on_gate_failure";

        public static class AutomationRule {
            private String id;
            private String kind;
            private String targetStageId;
            private Integer afterDays;
            private Boolean enabled;

            public String getId() {
                return id != null && !id.isBlank() ? id.trim() : null;
            }

            public void setId(String id) {
                this.id = id;
            }

            public String getKind() {
                if (kind == null || kind.isBlank()) {
                    return null;
                }
                String normalized = kind.trim().toLowerCase(Locale.ROOT);
                if (AUTOMATION_KIND_PROMOTE_AFTER_DAYS.equals(normalized)
                        || AUTOMATION_KIND_DEMOTE_ON_GATE_FAILURE.equals(normalized)) {
                    return normalized;
                }
                return null;
            }

            public void setKind(String kind) {
                this.kind = kind;
            }

            public String getTargetStageId() {
                return targetStageId != null && !targetStageId.isBlank()
                        ? targetStageId.trim().toLowerCase(Locale.ROOT)
                        : null;
            }

            public void setTargetStageId(String targetStageId) {
                this.targetStageId = targetStageId;
            }

            public Integer getAfterDays() {
                if (afterDays == null || afterDays <= 0) {
                    return null;
                }
                return afterDays;
            }

            public void setAfterDays(Integer afterDays) {
                this.afterDays = afterDays;
            }

            public Boolean getEnabled() {
                return enabled == null || enabled;
            }

            public void setEnabled(Boolean enabled) {
                this.enabled = enabled;
            }
        }

        private String id;
        private String label;
        private List<String> allowedNextStageIds = new ArrayList<>();
        /** When set, after this many days in this stage automatically transition to autoTransitionTargetStageId if target stage gates are met. */
        private Integer autoTransitionAfterDays;
        private String autoTransitionTargetStageId;
        /** @deprecated Legacy field from time-based auto-demote. Kept for backward compatibility; gate-regression demote now keys off autoDemoteTargetStageId. */
        private Integer autoDemoteAfterDays;
        private String autoDemoteTargetStageId;
        /** Ordered conditional automation rules. First enabled matching rule applies. */
        private List<AutomationRule> automationRules = new ArrayList<>();
        /** Graph editor layout (optional). */
        private Double positionX;
        private Double positionY;
        /**
         * When non-null, whether Activity Monitor inactivity cutoff may transition from this stage to {@code inactive}.
         * When null, defaults to true only for {@code probation} and {@code member} stage ids.
         */
        private Boolean activityMonitorInactiveSource;
        /**
         * When set, Activity Monitor compares last activity against this many days for members in this stage
         * instead of the guild {@code ACTIVITYMONITOR} cutoff option.
         */
        private Integer activityMonitorInactiveCutoffDays;
        /**
         * When true, stage is hidden from new workflows (only {@link #DISABLABLE_STAGE_IDS} may be disabled).
         * Members already on this stage can transition out; transitions into this stage are blocked for others.
         */
        private Boolean disabled;

        public String getId() { return id; }
        public void setId(String id) { this.id = id != null ? id.trim().toLowerCase() : null; }
        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
        public List<String> getAllowedNextStageIds() {
            this.allowedNextStageIds = normalizeAllowedNextStageIdList(this.allowedNextStageIds);
            return allowedNextStageIds;
        }
        public void setAllowedNextStageIds(List<String> allowedNextStageIds) {
            this.allowedNextStageIds = normalizeAllowedNextStageIdList(allowedNextStageIds);
        }
        public Integer getAutoTransitionAfterDays() { return autoTransitionAfterDays; }
        public void setAutoTransitionAfterDays(Integer autoTransitionAfterDays) { this.autoTransitionAfterDays = autoTransitionAfterDays; }
        public String getAutoTransitionTargetStageId() { return autoTransitionTargetStageId != null && !autoTransitionTargetStageId.isBlank() ? autoTransitionTargetStageId.trim().toLowerCase() : null; }
        public void setAutoTransitionTargetStageId(String autoTransitionTargetStageId) { this.autoTransitionTargetStageId = autoTransitionTargetStageId; }
        public Integer getAutoDemoteAfterDays() { return autoDemoteAfterDays; }
        public void setAutoDemoteAfterDays(Integer autoDemoteAfterDays) { this.autoDemoteAfterDays = autoDemoteAfterDays; }
        public String getAutoDemoteTargetStageId() { return autoDemoteTargetStageId != null && !autoDemoteTargetStageId.isBlank() ? autoDemoteTargetStageId.trim().toLowerCase() : null; }
        public void setAutoDemoteTargetStageId(String autoDemoteTargetStageId) { this.autoDemoteTargetStageId = autoDemoteTargetStageId; }
        public List<AutomationRule> getAutomationRules() {
            if (automationRules == null) {
                automationRules = new ArrayList<>();
            }
            return automationRules;
        }
        public void setAutomationRules(List<AutomationRule> automationRules) {
            this.automationRules = automationRules != null ? new ArrayList<>(automationRules) : new ArrayList<>();
        }
        public Double getPositionX() { return positionX; }
        public void setPositionX(Double positionX) { this.positionX = positionX; }
        public Double getPositionY() { return positionY; }
        public void setPositionY(Double positionY) { this.positionY = positionY; }
        public Boolean getActivityMonitorInactiveSource() { return activityMonitorInactiveSource; }
        public void setActivityMonitorInactiveSource(Boolean activityMonitorInactiveSource) {
            this.activityMonitorInactiveSource = activityMonitorInactiveSource;
        }
        public Integer getActivityMonitorInactiveCutoffDays() { return activityMonitorInactiveCutoffDays; }
        public void setActivityMonitorInactiveCutoffDays(Integer activityMonitorInactiveCutoffDays) {
            if (activityMonitorInactiveCutoffDays == null || activityMonitorInactiveCutoffDays <= 0) {
                this.activityMonitorInactiveCutoffDays = null;
                return;
            }
            this.activityMonitorInactiveCutoffDays = Math.min(9999, activityMonitorInactiveCutoffDays);
        }

        public boolean isDisabled() {
            return Boolean.TRUE.equals(disabled);
        }

        public Boolean getDisabled() {
            return disabled;
        }

        public void setDisabled(Boolean disabled) {
            this.disabled = disabled;
        }

        /**
         * Ordered automation rules from {@link #getAutomationRules()} only (normalized).
         * Legacy per-stage fields (autoTransition*, autoDemote*) are ignored; use explicit {@link AutomationRule} rows.
         */
        public List<AutomationRule> getEffectiveAutomationRules() {
            List<AutomationRule> out = new ArrayList<>();
            Set<String> seenIds = new LinkedHashSet<>();

            for (AutomationRule raw : getAutomationRules()) {
                AutomationRule normalized = normalizeAutomationRule(raw);
                if (normalized == null) {
                    continue;
                }
                String rid = normalized.getId();
                if (rid == null) {
                    rid = normalized.getKind() + ":" + normalized.getTargetStageId() + ":" + out.size();
                    normalized.setId(rid);
                }
                if (!seenIds.add(rid)) {
                    continue;
                }
                out.add(normalized);
            }
            return out;
        }

        private static AutomationRule normalizeAutomationRule(AutomationRule raw) {
            if (raw == null) {
                return null;
            }
            String kind = raw.getKind();
            String target = raw.getTargetStageId();
            if (kind == null || target == null) {
                return null;
            }
            AutomationRule out = new AutomationRule();
            out.setId(raw.getId());
            out.setKind(kind);
            out.setTargetStageId(target);
            out.setEnabled(raw.getEnabled());
            if (AUTOMATION_KIND_PROMOTE_AFTER_DAYS.equals(kind)) {
                Integer days = raw.getAfterDays();
                if (days == null || days <= 0) {
                    return null;
                }
                out.setAfterDays(days);
            } else {
                out.setAfterDays(null);
            }
            return out;
        }
    }

    /**
     * Gate rule for a stage. Evaluated before automated stage entry (full rule) and when applying role adds after manual entry (subset - no “days in stage” thresholds).
     */
    public static class LifecycleRoleRule {
        /** @deprecated Prefer {@link #minDaysInPreviousStage}; still used as fallback for “days in stage before transition” when previous-stage field is unset. */
        @Deprecated
        private Integer minDaysInStage;
        /** Minimum whole days in the stage the member is leaving (snapshot at transition time). */
        private Integer minDaysInPreviousStage;
        private Double minEngagementScore;
        private Integer minRosterAttendances;
        private Boolean requireMainOrg;
        private Integer minAccountAgeDays;
        private Integer minDaysInGuild;
        /** When true, require a closed lifecycle application ticket closed as approved for this member. */
        private Boolean requireApplicationTicketApproved;
        /** When set, require a closed ticket in this category for this member, treated as staff approval (not a reject close). */
        private String requireStaffApprovalTicketCategoryId;

        public Integer getMinDaysInStage() { return minDaysInStage; }
        public void setMinDaysInStage(Integer minDaysInStage) { this.minDaysInStage = minDaysInStage; }
        public Integer getMinDaysInPreviousStage() { return minDaysInPreviousStage; }
        public void setMinDaysInPreviousStage(Integer minDaysInPreviousStage) { this.minDaysInPreviousStage = minDaysInPreviousStage; }
        public Double getMinEngagementScore() { return minEngagementScore; }
        public void setMinEngagementScore(Double minEngagementScore) { this.minEngagementScore = minEngagementScore; }
        public Integer getMinRosterAttendances() { return minRosterAttendances; }
        public void setMinRosterAttendances(Integer minRosterAttendances) { this.minRosterAttendances = minRosterAttendances; }
        public Boolean getRequireMainOrg() { return requireMainOrg != null && requireMainOrg; }
        public void setRequireMainOrg(Boolean requireMainOrg) { this.requireMainOrg = requireMainOrg; }
        public Integer getMinAccountAgeDays() { return minAccountAgeDays; }
        public void setMinAccountAgeDays(Integer minAccountAgeDays) { this.minAccountAgeDays = minAccountAgeDays; }
        public Integer getMinDaysInGuild() { return minDaysInGuild; }
        public void setMinDaysInGuild(Integer minDaysInGuild) { this.minDaysInGuild = minDaysInGuild; }
        public Boolean getRequireApplicationTicketApproved() {
            return requireApplicationTicketApproved != null && requireApplicationTicketApproved;
        }
        public void setRequireApplicationTicketApproved(Boolean requireApplicationTicketApproved) {
            this.requireApplicationTicketApproved = requireApplicationTicketApproved;
        }
        public String getRequireStaffApprovalTicketCategoryId() {
            return requireStaffApprovalTicketCategoryId != null && !requireStaffApprovalTicketCategoryId.isBlank()
                    ? requireStaffApprovalTicketCategoryId.trim()
                    : null;
        }
        public void setRequireStaffApprovalTicketCategoryId(String requireStaffApprovalTicketCategoryId) {
            this.requireStaffApprovalTicketCategoryId = requireStaffApprovalTicketCategoryId;
        }
    }

    /** Intake and ticket closing options for one lifecycle application ticket category. */
    public static class ApplicationFlowPolicy {
        private boolean applicationPanelEnabled = true;
        private boolean autoCloseOnApprove = true;
        private boolean autoCloseOnReject = true;
        /**
         * When true, periodic lifecycle passes create a ticket for members who pass this track’s panel gates
         * and do not already have an open ticket in this category.
         */
        private boolean autoCreateWhenEligible = false;

        public boolean isApplicationPanelEnabled() {
            return applicationPanelEnabled;
        }

        public void setApplicationPanelEnabled(boolean applicationPanelEnabled) {
            this.applicationPanelEnabled = applicationPanelEnabled;
        }

        public boolean isAutoCreateWhenEligible() {
            return autoCreateWhenEligible;
        }

        public void setAutoCreateWhenEligible(boolean autoCreateWhenEligible) {
            this.autoCreateWhenEligible = autoCreateWhenEligible;
        }

        public boolean isAutoCloseOnApprove() {
            return autoCloseOnApprove;
        }

        public void setAutoCloseOnApprove(boolean autoCloseOnApprove) {
            this.autoCloseOnApprove = autoCloseOnApprove;
        }

        public boolean isAutoCloseOnReject() {
            return autoCloseOnReject;
        }

        public void setAutoCloseOnReject(boolean autoCloseOnReject) {
            this.autoCloseOnReject = autoCloseOnReject;
        }
    }

    public static class RoleActionConfig {
        private List<String> addRoleIds = new ArrayList<>();
        private List<String> removeRoleIds = new ArrayList<>();

        public List<String> getAddRoleIds() {
            this.addRoleIds = sanitizeRoleIds(this.addRoleIds);
            return addRoleIds;
        }

        public void setAddRoleIds(List<String> addRoleIds) {
            this.addRoleIds = sanitizeRoleIds(addRoleIds);
        }

        public List<String> getRemoveRoleIds() {
            this.removeRoleIds = sanitizeRoleIds(this.removeRoleIds);
            return removeRoleIds;
        }

        public void setRemoveRoleIds(List<String> removeRoleIds) {
            this.removeRoleIds = sanitizeRoleIds(removeRoleIds);
        }
    }

    public List<String> getApplicationCategoryIds() {
        this.applicationCategoryIds = sanitizeRoleIds(this.applicationCategoryIds);
        return applicationCategoryIds;
    }

    public void setApplicationCategoryIds(List<String> applicationCategoryIds) {
        Set<String> unique = new LinkedHashSet<>();
        if (applicationCategoryIds != null) {
            for (String id : applicationCategoryIds) {
                if (id != null && !id.isBlank()) {
                    unique.add(id.trim());
                }
            }
        }
        this.applicationCategoryIds = new ArrayList<>(unique);
        normalizeApplicationFlowPolicies();
        normalizeApplicationAutoCreateOnJoinCategoryId();
    }

    public Map<String, ApplicationFlowPolicy> getApplicationFlowPolicyByCategoryId() {
        if (applicationFlowPolicyByCategoryId == null) {
            applicationFlowPolicyByCategoryId = new LinkedHashMap<>();
        }
        return applicationFlowPolicyByCategoryId;
    }

    public void setApplicationFlowPolicyByCategoryId(Map<String, ApplicationFlowPolicy> applicationFlowPolicyByCategoryId) {
        this.applicationFlowPolicyByCategoryId = applicationFlowPolicyByCategoryId != null
                ? new LinkedHashMap<>(applicationFlowPolicyByCategoryId)
                : new LinkedHashMap<>();
        normalizeApplicationFlowPolicies();
    }

    /**
     * Drops policies for removed categories and seeds missing entries from legacy global flags.
     */
    public void normalizeApplicationFlowPolicies() {
        Map<String, ApplicationFlowPolicy> pol = getApplicationFlowPolicyByCategoryId();
        Set<String> ids = new LinkedHashSet<>(getApplicationCategoryIds());
        pol.entrySet().removeIf(e -> e.getKey() == null || !applicationCategoryIdsContain(e.getKey()));
        boolean seedPanel = isApplicationPanelEnabled();
        boolean seedCloseA = isAutoCloseOnApprove();
        boolean seedCloseR = isAutoCloseOnReject();
        for (String raw : ids) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String key = raw.trim();
            pol.computeIfAbsent(key, k -> {
                ApplicationFlowPolicy p = new ApplicationFlowPolicy();
                p.setApplicationPanelEnabled(seedPanel);
                p.setAutoCloseOnApprove(seedCloseA);
                p.setAutoCloseOnReject(seedCloseR);
                p.setAutoCreateWhenEligible(false);
                return p;
            });
        }
    }

    public String getApplicationAutoCreateOnJoinCategoryId() {
        return applicationAutoCreateOnJoinCategoryId;
    }

    public void setApplicationAutoCreateOnJoinCategoryId(String applicationAutoCreateOnJoinCategoryId) {
        if (applicationAutoCreateOnJoinCategoryId == null || applicationAutoCreateOnJoinCategoryId.isBlank()) {
            this.applicationAutoCreateOnJoinCategoryId = null;
            this.autoCreateOnJoin = false;
        } else {
            this.applicationAutoCreateOnJoinCategoryId = applicationAutoCreateOnJoinCategoryId.trim();
            this.autoCreateOnJoin = true;
        }
    }

    /** Clears join auto-create if the category is no longer an application flow. */
    public void normalizeApplicationAutoCreateOnJoinCategoryId() {
        if (applicationAutoCreateOnJoinCategoryId == null || applicationAutoCreateOnJoinCategoryId.isBlank()) {
            return;
        }
        String trimmed = applicationAutoCreateOnJoinCategoryId.trim();
        if (!applicationCategoryIdsContain(trimmed)) {
            applicationAutoCreateOnJoinCategoryId = null;
            autoCreateOnJoin = false;
        } else {
            autoCreateOnJoin = true;
        }
    }

    /** True if {@code categoryId} matches a configured application category (trim-aware). */
    private boolean applicationCategoryIdsContain(String categoryId) {
        if (categoryId == null || categoryId.isBlank()) {
            return false;
        }
        String want = categoryId.trim();
        for (String id : getApplicationCategoryIds()) {
            if (id != null && id.trim().equals(want)) {
                return true;
            }
        }
        return false;
    }

    public ApplicationFlowPolicy getApplicationFlowPolicy(String categoryId) {
        if (categoryId == null || categoryId.isBlank()) {
            return null;
        }
        return getApplicationFlowPolicyByCategoryId().get(categoryId.trim());
    }

    public boolean isApplicationPanelEnabledForCategory(String categoryId) {
        ApplicationFlowPolicy p = getApplicationFlowPolicy(categoryId);
        if (p != null) {
            return p.isApplicationPanelEnabled();
        }
        return isApplicationPanelEnabled();
    }

    public boolean isAutoCreateOnJoinForCategory(String categoryId) {
        if (categoryId == null || categoryId.isBlank() || applicationAutoCreateOnJoinCategoryId == null) {
            return false;
        }
        return applicationAutoCreateOnJoinCategoryId.trim().equals(categoryId.trim());
    }

    public boolean isAutoCloseOnApproveForCategory(String categoryId) {
        ApplicationFlowPolicy p = getApplicationFlowPolicy(categoryId);
        if (p != null) {
            return p.isAutoCloseOnApprove();
        }
        return isAutoCloseOnApprove();
    }

    public boolean isAutoCloseOnRejectForCategory(String categoryId) {
        ApplicationFlowPolicy p = getApplicationFlowPolicy(categoryId);
        if (p != null) {
            return p.isAutoCloseOnReject();
        }
        return isAutoCloseOnReject();
    }

    public String getApprovedStageDefault() {
        return approvedStageDefault;
    }

    public void setApprovedStageDefault(String approvedStageDefault) {
        this.approvedStageDefault = GuildLifecycleMember.LifecycleStage.parse(
                approvedStageDefault,
                GuildLifecycleMember.LifecycleStage.PROBATION
        ).getApiValue();
    }

    public GuildLifecycleMember.LifecycleStage getApprovedStage() {
        return GuildLifecycleMember.LifecycleStage.parse(approvedStageDefault, GuildLifecycleMember.LifecycleStage.PROBATION);
    }

    public boolean isAutoCloseOnApprove() {
        return autoCloseOnApprove;
    }

    public void setAutoCloseOnApprove(boolean autoCloseOnApprove) {
        this.autoCloseOnApprove = autoCloseOnApprove;
    }

    public boolean isAutoCloseOnReject() {
        return autoCloseOnReject;
    }

    public void setAutoCloseOnReject(boolean autoCloseOnReject) {
        this.autoCloseOnReject = autoCloseOnReject;
    }

    public boolean isApplicationPanelEnabled() {
        return applicationPanelEnabled;
    }

    public void setApplicationPanelEnabled(boolean applicationPanelEnabled) {
        this.applicationPanelEnabled = applicationPanelEnabled;
    }

    public boolean isAutoCreateOnJoin() {
        return applicationAutoCreateOnJoinCategoryId != null && !applicationAutoCreateOnJoinCategoryId.isBlank();
    }

    public void setAutoCreateOnJoin(boolean autoCreateOnJoin) {
        this.autoCreateOnJoin = autoCreateOnJoin;
        if (!autoCreateOnJoin) {
            this.applicationAutoCreateOnJoinCategoryId = null;
        }
    }

    public boolean isAutoPromoteProbationEnabled() {
        return autoPromoteProbationEnabled;
    }

    public void setAutoPromoteProbationEnabled(boolean autoPromoteProbationEnabled) {
        this.autoPromoteProbationEnabled = autoPromoteProbationEnabled;
    }

    public int getProbationPromotionDays() {
        return probationPromotionDays;
    }

    public void setProbationPromotionDays(int probationPromotionDays) {
        this.probationPromotionDays = Math.max(1, probationPromotionDays);
    }

    public boolean isActivityRoleDryRun() {
        return activityRoleDryRun;
    }

    public void setActivityRoleDryRun(boolean activityRoleDryRun) {
        this.activityRoleDryRun = activityRoleDryRun;
    }

    public boolean isActivityMonitorLegacyRoleStrip() {
        return activityMonitorLegacyRoleStrip;
    }

    public void setActivityMonitorLegacyRoleStrip(boolean activityMonitorLegacyRoleStrip) {
        this.activityMonitorLegacyRoleStrip = activityMonitorLegacyRoleStrip;
    }

    public boolean isActivityMonitorDiscordIsolateOnCutoff() {
        return activityMonitorDiscordIsolateOnCutoff;
    }

    public void setActivityMonitorDiscordIsolateOnCutoff(boolean activityMonitorDiscordIsolateOnCutoff) {
        this.activityMonitorDiscordIsolateOnCutoff = activityMonitorDiscordIsolateOnCutoff;
    }

    public Double getMinEngagementScoreForPromotion() {
        return minEngagementScoreForPromotion;
    }

    public void setMinEngagementScoreForPromotion(Double minEngagementScoreForPromotion) {
        if (minEngagementScoreForPromotion == null || minEngagementScoreForPromotion <= 0) {
            this.minEngagementScoreForPromotion = null;
            return;
        }
        this.minEngagementScoreForPromotion = Math.max(0.0, minEngagementScoreForPromotion);
    }

    public Integer getMinRosterAttendancesForPromotion() {
        return minRosterAttendancesForPromotion;
    }

    public void setMinRosterAttendancesForPromotion(Integer minRosterAttendancesForPromotion) {
        if (minRosterAttendancesForPromotion == null || minRosterAttendancesForPromotion <= 0) {
            this.minRosterAttendancesForPromotion = null;
            return;
        }
        this.minRosterAttendancesForPromotion = Math.max(1, minRosterAttendancesForPromotion);
    }

    public Map<String, RoleActionConfig> getRoleActions() {
        if (roleActions == null) {
            roleActions = new LinkedHashMap<>();
        }
        return roleActions;
    }

    public void setRoleActions(Map<String, RoleActionConfig> roleActions) {
        Map<String, RoleActionConfig> normalized = new LinkedHashMap<>();
        if (roleActions != null) {
            for (Map.Entry<String, RoleActionConfig> entry : roleActions.entrySet()) {
                if (entry.getKey() == null || entry.getKey().isBlank()) {
                    continue;
                }
                RoleActionConfig config = entry.getValue() != null ? entry.getValue() : new RoleActionConfig();
                config.setAddRoleIds(config.getAddRoleIds());
                config.setRemoveRoleIds(config.getRemoveRoleIds());
                normalized.put(entry.getKey().trim().toLowerCase(), config);
            }
        }
        this.roleActions = normalized;
    }

    public RoleActionConfig getRoleAction(String actionKey) {
        if (actionKey == null || actionKey.isBlank()) {
            return null;
        }
        return getRoleActions().get(actionKey.trim().toLowerCase());
    }

    public List<StageDefinition> getStageDefinitions() {
        if (stageDefinitions == null) stageDefinitions = new ArrayList<>();
        return stageDefinitions;
    }

    public void setStageDefinitions(List<StageDefinition> stageDefinitions) {
        this.stageDefinitions = stageDefinitions != null ? new ArrayList<>(stageDefinitions) : new ArrayList<>();
    }

    public Map<String, LifecycleRoleRule> getStageRoleRules() {
        if (stageRoleRules == null) stageRoleRules = new LinkedHashMap<>();
        return stageRoleRules;
    }

    public void setStageRoleRules(Map<String, LifecycleRoleRule> stageRoleRules) {
        this.stageRoleRules = stageRoleRules != null ? new LinkedHashMap<>(stageRoleRules) : new LinkedHashMap<>();
    }

    public LifecycleRoleRule getStageRoleRule(String stageId) {
        if (stageId == null || stageId.isBlank()) return null;
        return getStageRoleRules().get(stageId.trim().toLowerCase());
    }

    /** Returns the default stage graph (enum-based linear + branching). Used when stageDefinitions is empty. */
    public static List<StageDefinition> getDefaultStageGraph() {
        List<StageDefinition> out = new ArrayList<>();
        add(out, "new", "New", List.of("pending_review"));
        add(out, "pending_review", "Pending review", List.of("probation", "rejected"));
        add(out, "probation", "Probation", List.of("member", "inactive"));
        add(out, "member", "Member", List.of("inactive"));
        add(out, "inactive", "Inactive", List.of("probation", "member")); // restore
        add(out, "rejected", "Rejected", List.of());
        return out;
    }

    private static void add(List<StageDefinition> list, String id, String label, List<String> next) {
        StageDefinition d = new StageDefinition();
        d.setId(id);
        d.setLabel(label);
        d.setAllowedNextStageIds(next);
        list.add(d);
    }

    /** Returns effective stage definitions (config or default). */
    public List<StageDefinition> getEffectiveStageDefinitions() {
        if (stageDefinitions != null && !stageDefinitions.isEmpty()) {
            return getStageDefinitions();
        }
        return getDefaultStageGraph();
    }

    public String getMemberJoinStageId() {
        return memberJoinStageId;
    }

    public void setMemberJoinStageId(String memberJoinStageId) {
        this.memberJoinStageId = memberJoinStageId != null && !memberJoinStageId.isBlank()
                ? memberJoinStageId.trim().toLowerCase(Locale.ROOT)
                : null;
    }

    /**
     * Effective initial stage id for new server joins. Blank config → {@code new}.
     */
    public String getMemberJoinStageIdEffective() {
        if (memberJoinStageId == null || memberJoinStageId.isBlank()) {
            return GuildLifecycleMember.LifecycleStage.NEW.getApiValue();
        }
        return memberJoinStageId.trim().toLowerCase(Locale.ROOT);
    }

    /** Whether {@code stageId} is one of the stock stages that may be marked {@link StageDefinition#isDisabled()}. */
    public static boolean isDisablableStageId(String stageId) {
        if (stageId == null || stageId.isBlank()) {
            return false;
        }
        return DISABLABLE_STAGE_IDS.contains(stageId.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Terminal or inactive stages that cannot be used as {@link #memberJoinStageId}.
     */
    public static boolean isBlockedMemberJoinTarget(String stageId) {
        if (stageId == null || stageId.isBlank()) {
            return true;
        }
        String id = stageId.trim().toLowerCase(Locale.ROOT);
        return GuildLifecycleMember.LifecycleStage.INACTIVE.getApiValue().equals(id)
                || GuildLifecycleMember.LifecycleStage.REJECTED.getApiValue().equals(id)
                || GuildLifecycleMember.LifecycleStage.ALUMNI.getApiValue().equals(id);
    }

    public boolean isStageDisabled(String stageId) {
        return isStageDisabled(getEffectiveStageDefinitions(), stageId);
    }

    public static boolean isStageDisabled(List<StageDefinition> defs, String stageId) {
        if (defs == null || stageId == null || stageId.isBlank()) {
            return false;
        }
        String id = stageId.trim().toLowerCase(Locale.ROOT);
        for (StageDefinition d : defs) {
            if (d == null || d.getId() == null) {
                continue;
            }
            if (id.equals(d.getId().trim().toLowerCase(Locale.ROOT))) {
                return d.isDisabled();
            }
        }
        return false;
    }

    /** Returns true if transition from fromStage to toStage is allowed by the stage graph. */
    public boolean isTransitionAllowed(GuildLifecycleMember.LifecycleStage fromStage, GuildLifecycleMember.LifecycleStage toStage) {
        if (fromStage == null || toStage == null) return false;
        return isTransitionAllowed(fromStage.getApiValue(), toStage.getApiValue());
    }

    /** Returns true if transition from fromStageId to toStageId is allowed by the stage graph. Supports custom stage ids. */
    public boolean isTransitionAllowed(String fromStageId, String toStageId) {
        if (fromStageId == null || toStageId == null || fromStageId.isBlank() || toStageId.isBlank()) return false;
        String fromId = fromStageId.trim().toLowerCase();
        String toId = toStageId.trim().toLowerCase();
        for (StageDefinition def : getEffectiveStageDefinitions()) {
            if (fromId.equals(def.getId() != null ? def.getId().trim().toLowerCase() : null)) {
                return def.getAllowedNextStageIds().stream()
                        .anyMatch(next -> next != null && next.trim().toLowerCase().equals(toId));
            }
        }
        return false;
    }

    public Map<String, String> getTrackApplicationTargetByCategoryId() {
        if (trackApplicationTargetByCategoryId == null) trackApplicationTargetByCategoryId = new LinkedHashMap<>();
        return trackApplicationTargetByCategoryId;
    }

    public void setTrackApplicationTargetByCategoryId(Map<String, String> trackApplicationTargetByCategoryId) {
        this.trackApplicationTargetByCategoryId = trackApplicationTargetByCategoryId != null ? new LinkedHashMap<>(trackApplicationTargetByCategoryId) : new LinkedHashMap<>();
    }

    public List<String> getLifecycleManagedRoleIds() {
        this.lifecycleManagedRoleIds = sanitizeRoleIds(this.lifecycleManagedRoleIds);
        return lifecycleManagedRoleIds;
    }

    public void setLifecycleManagedRoleIds(List<String> lifecycleManagedRoleIds) {
        this.lifecycleManagedRoleIds = sanitizeRoleIds(lifecycleManagedRoleIds);
    }

    public Map<String, List<String>> getStageManagedRoleIds() {
        if (stageManagedRoleIds == null) {
            stageManagedRoleIds = new LinkedHashMap<>();
        }
        return stageManagedRoleIds;
    }

    public void setStageManagedRoleIds(Map<String, List<String>> stageManagedRoleIds) {
        Map<String, List<String>> normalized = new LinkedHashMap<>();
        if (stageManagedRoleIds != null) {
            for (Map.Entry<String, List<String>> e : stageManagedRoleIds.entrySet()) {
                if (e.getKey() == null || e.getKey().isBlank()) {
                    continue;
                }
                normalized.put(e.getKey().trim().toLowerCase(), sanitizeRoleIds((Object) e.getValue()));
            }
        }
        this.stageManagedRoleIds = normalized;
    }

    /** True when {@link #getLifecycleManagedRoleIds()} is non-empty (SET mode for stage transitions). */
    public boolean usesManagedLifecycleRolePool() {
        return !getLifecycleManagedRoleIds().isEmpty();
    }

    /** Roles from the managed pool that should be present in {@code targetStageId} after transition; never null. */
    public List<String> getManagedRoleIdsForTargetStage(String targetStageId) {
        if (targetStageId == null || targetStageId.isBlank()) {
            return List.of();
        }
        List<String> raw = getStageManagedRoleIds().get(targetStageId.trim().toLowerCase(Locale.ROOT));
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Set<String> pool = new LinkedHashSet<>(getLifecycleManagedRoleIds());
        List<String> out = new ArrayList<>();
        for (String id : raw) {
            if (id != null && !id.isBlank() && pool.contains(id.trim())) {
                out.add(id.trim());
            }
        }
        return out;
    }

    /** Returns target stage id when this category is used for a track application; null for join flow. */
    public String getTargetStageForApplicationCategory(String categoryId) {
        if (categoryId == null || categoryId.isBlank()) return null;
        String v = getTrackApplicationTargetByCategoryId().get(categoryId.trim());
        return (v != null && !v.isBlank()) ? v.trim().toLowerCase() : null;
    }

    /**
     * Stage id a member moves to when an application ticket in {@code categoryId} is approved.
     * Precedence: {@link #getTrackApplicationTargetByCategoryId()} (Applications page),
     * else a stage whose {@link LifecycleRoleRule#getRequireStaffApprovalTicketCategoryId()} equals this category,
     * else {@link #getApprovedStage()}.
     */
    public String getApplicationApprovalTargetStageId(String categoryId) {
        if (categoryId == null || categoryId.isBlank()) {
            return getApprovedStage().getApiValue();
        }
        String trimmed = categoryId.trim();
        String fromMap = getTargetStageForApplicationCategory(trimmed);
        if (fromMap != null && !fromMap.isBlank()) {
            return fromMap.trim().toLowerCase(Locale.ROOT);
        }
        String fromStageRule = findStageIdForStaffApprovalTicketCategory(trimmed);
        if (fromStageRule != null && !fromStageRule.isBlank()) {
            return fromStageRule;
        }
        return getApprovedStage().getApiValue();
    }

    /**
     * Target stage from the track map / default only (no staff-approval reverse lookup). Used when syncing
     * {@code requireStaffApprovalTicketCategoryId} from application flows to avoid dependency cycles.
     */
    public String resolveApplicationTargetStageFromTrackMapOnly(String categoryId) {
        if (categoryId == null || categoryId.isBlank()) {
            return getApprovedStage().getApiValue();
        }
        String fromMap = getTargetStageForApplicationCategory(categoryId.trim());
        if (fromMap != null && !fromMap.isBlank()) {
            return fromMap.trim().toLowerCase(Locale.ROOT);
        }
        return getApprovedStage().getApiValue();
    }

    private String findStageIdForStaffApprovalTicketCategory(String categoryId) {
        if (categoryId == null || categoryId.isBlank()) {
            return null;
        }
        String want = categoryId.trim();
        for (Map.Entry<String, LifecycleRoleRule> e : getStageRoleRules().entrySet()) {
            if (e.getKey() == null || e.getValue() == null) {
                continue;
            }
            String req = e.getValue().getRequireStaffApprovalTicketCategoryId();
            if (req != null && req.trim().equals(want)) {
                return e.getKey().trim().toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    public boolean isApplicationCategory(String categoryId) {
        return categoryId != null && applicationCategoryIdsContain(categoryId);
    }

    public boolean isApplicationTicketsEnabled() {
        return !getApplicationCategoryIds().isEmpty();
    }

    /**
     * All ticket-category ids referenced by lifecycle application config, including stale keys
     * left in maps from older saves.
     */
    public List<String> getAllLifecycleApplicationCategoryIds() {
        Set<String> out = new LinkedHashSet<>();
        for (String id : getApplicationCategoryIds()) {
            if (id != null && !id.isBlank()) {
                out.add(id.trim());
            }
        }
        for (String id : getTrackApplicationTargetByCategoryId().keySet()) {
            if (id != null && !id.isBlank()) {
                out.add(id.trim());
            }
        }
        for (String id : getApplicationFlowPolicyByCategoryId().keySet()) {
            if (id != null && !id.isBlank()) {
                out.add(id.trim());
            }
        }
        if (applicationAutoCreateOnJoinCategoryId != null && !applicationAutoCreateOnJoinCategoryId.isBlank()) {
            out.add(applicationAutoCreateOnJoinCategoryId.trim());
        }
        return new ArrayList<>(out);
    }

    /**
     * When no lifecycle application categories are configured, strips ticket-derived maps and stage gates that
     * either require approved application tickets or staff-approval categories synced from application flows.
     * Prevents invisible persisted rules from blocking transitions after application tickets are turned off.
     */
    public void clearApplicationTicketDerivedStateIfDisabled() {
        if (isApplicationTicketsEnabled()) {
            return;
        }
        getTrackApplicationTargetByCategoryId().clear();
        getApplicationFlowPolicyByCategoryId().clear();
        setApplicationAutoCreateOnJoinCategoryId(null);
        for (LifecycleRoleRule rule : getStageRoleRules().values()) {
            if (rule == null) {
                continue;
            }
            rule.setRequireApplicationTicketApproved(false);
            rule.setRequireStaffApprovalTicketCategoryId(null);
        }
    }

    public static LifecycleConfig fromGuildConfig(GuildConfig guildConfig) {
        if (guildConfig == null) {
            return new LifecycleConfig();
        }
        Map<String, Object> stored = guildConfig.getStorage(STORAGE_KEY);
        if (stored == null || stored.isEmpty()) {
            return new LifecycleConfig();
        }
        try {
            LifecycleConfig config = GsonUtils.getGson().fromJson(GsonUtils.getGson().toJson(stored), LifecycleConfig.class);
            if (config == null) {
                config = new LifecycleConfig();
            }
            config.setApplicationCategoryIds(config.getApplicationCategoryIds());
            config.setApprovedStageDefault(config.getApprovedStageDefault());
            config.setAutoCloseOnApprove(config.isAutoCloseOnApprove());
            config.setAutoCloseOnReject(config.isAutoCloseOnReject());
            config.setApplicationPanelEnabled(config.isApplicationPanelEnabled());
            boolean legacyJoinFlag = config.autoCreateOnJoin;
            config.setAutoPromoteProbationEnabled(config.isAutoPromoteProbationEnabled());
            config.setProbationPromotionDays(config.getProbationPromotionDays());
            boolean hasActivityRoleDryRun = stored.containsKey("activityRoleDryRun");
            config.setActivityRoleDryRun(hasActivityRoleDryRun ? config.isActivityRoleDryRun() : true);
            boolean hasAmLegacyStrip = stored.containsKey("activityMonitorLegacyRoleStrip");
            config.setActivityMonitorLegacyRoleStrip(hasAmLegacyStrip ? config.isActivityMonitorLegacyRoleStrip() : true);
            boolean hasDiscordIsolate = stored.containsKey("activityMonitorDiscordIsolateOnCutoff");
            config.setActivityMonitorDiscordIsolateOnCutoff(hasDiscordIsolate ? config.isActivityMonitorDiscordIsolateOnCutoff() : true);
            config.setMinEngagementScoreForPromotion(config.getMinEngagementScoreForPromotion());
            config.setMinRosterAttendancesForPromotion(config.getMinRosterAttendancesForPromotion());
            config.setRoleActions(config.getRoleActions());
            config.setTrackApplicationTargetByCategoryId(config.getTrackApplicationTargetByCategoryId());
            Map<String, String> track = new LinkedHashMap<>(config.getTrackApplicationTargetByCategoryId());
            String defApprove = config.getApprovedStage().getApiValue();
            for (String catId : config.getApplicationCategoryIds()) {
                if (catId == null || catId.isBlank()) {
                    continue;
                }
                String key = catId.trim();
                String v = track.get(key);
                if (v == null || v.isBlank()) {
                    track.put(key, defApprove);
                }
            }
            config.setTrackApplicationTargetByCategoryId(track);
            config.setLifecycleManagedRoleIds(config.getLifecycleManagedRoleIds());
            config.setStageManagedRoleIds(config.getStageManagedRoleIds());
            config.normalizeApplicationFlowPolicies();
            if ((config.getApplicationAutoCreateOnJoinCategoryId() == null || config.getApplicationAutoCreateOnJoinCategoryId().isBlank())
                    && legacyJoinFlag
                    && !config.getApplicationCategoryIds().isEmpty()) {
                config.setApplicationAutoCreateOnJoinCategoryId(config.getApplicationCategoryIds().get(0));
            }
            config.normalizeApplicationAutoCreateOnJoinCategoryId();
            config.autoCreateOnJoin = config.isAutoCreateOnJoin();
            config.clearApplicationTicketDerivedStateIfDisabled();
            return config;
        } catch (Exception ignored) {
            return new LifecycleConfig();
        }
    }

    public GuildConfig persist(GuildConfig guildConfig) {
        Map<String, Object> payload = GsonUtils.getGson().fromJson(
                GsonUtils.getGson().toJson(this),
                Map.class
        );
        guildConfig.setStorage(STORAGE_KEY, payload);
        return guildConfig;
    }

    /**
     * Coerces Gson trees (e.g. {@code LinkedTreeMap} where a JSON array was expected) into a deduped list of trimmed strings.
     * Safe for role ids, application category ids, and similar snowflake lists.
     */
    public static List<String> coerceStringIdList(Object raw) {
        return sanitizeRoleIds(raw);
    }

    private static List<String> normalizeAllowedNextStageIdList(Object raw) {
        return extractStringsFromJsonLike(raw).stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .distinct()
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private static List<String> sanitizeRoleIds(Object roleIds) {
        List<String> extracted = extractStringsFromJsonLike(roleIds);
        Set<String> unique = new LinkedHashSet<>();
        for (String roleId : extracted) {
            if (roleId != null && !roleId.isBlank()) {
                unique.add(roleId.trim());
            }
        }
        return new ArrayList<>(unique);
    }

    private static List<String> extractStringsFromJsonLike(Object raw) {
        if (raw == null) {
            return new ArrayList<>();
        }
        if (raw instanceof String s) {
            return s.isBlank() ? new ArrayList<>() : new ArrayList<>(List.of(s));
        }
        if (raw instanceof List<?>) {
            List<String> out = new ArrayList<>();
            for (Object o : (List<?>) raw) {
                if (o == null) {
                    continue;
                }
                out.add(o instanceof String str ? str : String.valueOf(o));
            }
            return out;
        }
        if (raw instanceof Map<?, ?> m) {
            return stringsFromOrderedMap(m);
        }
        return new ArrayList<>(List.of(String.valueOf(raw)));
    }

    /**
     * JSON objects used instead of arrays (e.g. {@code {"0":"id"}}) deserialize as maps; preserve numeric key order when possible.
     */
    private static List<String> stringsFromOrderedMap(Map<?, ?> m) {
        if (m.isEmpty()) {
            return new ArrayList<>();
        }
        boolean numericKeys = true;
        for (Object k : m.keySet()) {
            if (k == null || !k.toString().matches("^\\d+$")) {
                numericKeys = false;
                break;
            }
        }
        List<String> out = new ArrayList<>();
        if (numericKeys) {
            List<Integer> order = new ArrayList<>();
            for (Object k : m.keySet()) {
                order.add(Integer.parseInt(k.toString()));
            }
            Collections.sort(order);
            for (Integer idx : order) {
                Object v = m.get(String.valueOf(idx));
                if (v == null) {
                    v = m.get(idx);
                }
                if (v != null) {
                    out.add(String.valueOf(v));
                }
            }
        } else {
            for (Object v : m.values()) {
                if (v != null) {
                    out.add(String.valueOf(v));
                }
            }
        }
        return out;
    }
}
