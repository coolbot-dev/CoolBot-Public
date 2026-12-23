package dev.coolbot.bot.services.lifecycle;

import dev.coolbot.bot.db.objects.GuildLifecycleMember;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Metadata for built-in lifecycle stages (system stages). Custom stage slugs are any id not listed here.
 */
public final class LifecycleStageSchema {

    private LifecycleStageSchema() {}

    public static final String CATEGORY_ONBOARDING = "onboarding";
    public static final String CATEGORY_ACTIVE = "active";
    public static final String CATEGORY_INACTIVE = "inactive";
    public static final String CATEGORY_TERMINAL = "terminal";

    public static List<Map<String, Object>> toApiList() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (GuildLifecycleMember.LifecycleStage stage : GuildLifecycleMember.LifecycleStage.values()) {
            out.add(toStageMap(stage));
        }
        return out;
    }

    private static Map<String, Object> toStageMap(GuildLifecycleMember.LifecycleStage stage) {
        Map<String, Object> m = new LinkedHashMap<>();
        String id = stage.getApiValue();
        m.put("id", id);
        m.put("defaultLabel", defaultLabel(stage));
        m.put("category", category(stage));
        m.put("requiredInGraph", true);
        m.put("allowDelete", false);
        m.put("allowSlugRename", false);
        m.put("activityMonitorSink", stage == GuildLifecycleMember.LifecycleStage.INACTIVE);
        m.put("disablable", LifecycleConfig.isDisablableStageId(stage.getApiValue()));
        return m;
    }

    private static String defaultLabel(GuildLifecycleMember.LifecycleStage stage) {
        return switch (stage) {
            case NEW -> "New";
            case PENDING_REVIEW -> "Pending review";
            case PROBATION -> "Probation";
            case MEMBER -> "Member";
            case INACTIVE -> "Inactive";
            case REJECTED -> "Rejected";
            case ALUMNI -> "Alumni";
        };
    }

    private static String category(GuildLifecycleMember.LifecycleStage stage) {
        return switch (stage) {
            case NEW, PENDING_REVIEW -> CATEGORY_ONBOARDING;
            case PROBATION, MEMBER -> CATEGORY_ACTIVE;
            case INACTIVE -> CATEGORY_INACTIVE;
            case REJECTED, ALUMNI -> CATEGORY_TERMINAL;
        };
    }

    public static boolean isSystemStageId(String stageId) {
        if (stageId == null || stageId.isBlank()) {
            return false;
        }
        String id = stageId.trim().toLowerCase(Locale.ROOT);
        for (GuildLifecycleMember.LifecycleStage s : GuildLifecycleMember.LifecycleStage.values()) {
            if (s.getApiValue().equals(id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reject renaming system stage slugs (member data and automations depend on fixed ids).
     */
    public static String validateStageRenameFrom(String fromId) {
        if (fromId == null || fromId.isBlank()) {
            return null;
        }
        if (isSystemStageId(fromId)) {
            return "Cannot rename system stage: " + fromId.trim().toLowerCase(Locale.ROOT);
        }
        return null;
    }

    /**
     * Merges client stage definitions with required system stages and enforces inactive restore edges.
     * System stages keep client layout/labels/automation where provided; missing system rows come from defaults.
     */
    public static List<LifecycleConfig.StageDefinition> mergeAndNormalizeStageDefinitions(
            List<LifecycleConfig.StageDefinition> incoming) {
        List<LifecycleConfig.StageDefinition> defaults = LifecycleConfig.getDefaultStageGraph();

        Map<String, LifecycleConfig.StageDefinition> fromClient = new LinkedHashMap<>();
        if (incoming != null) {
            for (LifecycleConfig.StageDefinition d : incoming) {
                if (d == null || d.getId() == null || d.getId().isBlank()) {
                    continue;
                }
                String id = d.getId().trim().toLowerCase(Locale.ROOT);
                fromClient.put(id, d);
            }
        }

        List<LifecycleConfig.StageDefinition> result = new ArrayList<>();
        for (LifecycleConfig.StageDefinition defaultRow : defaults) {
            String id = defaultRow.getId().trim().toLowerCase(Locale.ROOT);
            LifecycleConfig.StageDefinition use = fromClient.remove(id);
            if (use == null) {
                result.add(copyStage(defaultRow));
            } else {
                result.add(mergeSystemRow(id, use, defaultRow));
            }
        }
        result.addAll(fromClient.values());
        for (LifecycleConfig.StageDefinition d : result) {
            stripLegacyStageAutomationFields(d);
        }
        return result;
    }

    /** Clears deprecated single-field automation; use {@link LifecycleConfig.StageDefinition#getAutomationRules()} only. */
    public static void stripLegacyStageAutomationFields(LifecycleConfig.StageDefinition d) {
        if (d == null) {
            return;
        }
        d.setAutoTransitionAfterDays(null);
        d.setAutoTransitionTargetStageId(null);
        d.setAutoDemoteAfterDays(null);
        d.setAutoDemoteTargetStageId(null);
    }

    private static LifecycleConfig.StageDefinition copyStage(LifecycleConfig.StageDefinition src) {
        LifecycleConfig.StageDefinition d = new LifecycleConfig.StageDefinition();
        d.setId(src.getId());
        d.setLabel(src.getLabel());
        d.setAllowedNextStageIds(new ArrayList<>(src.getAllowedNextStageIds()));
        d.setAutoTransitionAfterDays(src.getAutoTransitionAfterDays());
        d.setAutoTransitionTargetStageId(src.getAutoTransitionTargetStageId());
        d.setAutoDemoteAfterDays(src.getAutoDemoteAfterDays());
        d.setAutoDemoteTargetStageId(src.getAutoDemoteTargetStageId());
        d.setAutomationRules(new ArrayList<>(src.getAutomationRules()));
        d.setPositionX(src.getPositionX());
        d.setPositionY(src.getPositionY());
        d.setActivityMonitorInactiveSource(src.getActivityMonitorInactiveSource());
        d.setActivityMonitorInactiveCutoffDays(src.getActivityMonitorInactiveCutoffDays());
        d.setDisabled(src.getDisabled());
        return d;
    }

    private static LifecycleConfig.StageDefinition mergeSystemRow(
            String id,
            LifecycleConfig.StageDefinition client,
            LifecycleConfig.StageDefinition defaultRow) {
        LifecycleConfig.StageDefinition d = new LifecycleConfig.StageDefinition();
        d.setId(id);
        String label = client.getLabel();
        d.setLabel(label != null && !label.isBlank() ? label : defaultRow.getLabel());
        List<String> next = new ArrayList<>(client.getAllowedNextStageIds());
        if (GuildLifecycleMember.LifecycleStage.INACTIVE.getApiValue().equals(id)) {
            LinkedHashSet<String> union = new LinkedHashSet<>();
            for (String s : next) {
                if (s != null && !s.isBlank()) {
                    union.add(s.trim().toLowerCase(Locale.ROOT));
                }
            }
            for (String s : defaultRow.getAllowedNextStageIds()) {
                if (s != null && !s.isBlank()) {
                    union.add(s.trim().toLowerCase(Locale.ROOT));
                }
            }
            d.setAllowedNextStageIds(new ArrayList<>(union));
        } else {
            d.setAllowedNextStageIds(next);
        }
        d.setAutoTransitionAfterDays(client.getAutoTransitionAfterDays());
        d.setAutoTransitionTargetStageId(client.getAutoTransitionTargetStageId());
        d.setAutoDemoteAfterDays(client.getAutoDemoteAfterDays());
        d.setAutoDemoteTargetStageId(client.getAutoDemoteTargetStageId());
        d.setAutomationRules(new ArrayList<>(client.getAutomationRules()));
        d.setPositionX(client.getPositionX() != null ? client.getPositionX() : defaultRow.getPositionX());
        d.setPositionY(client.getPositionY() != null ? client.getPositionY() : defaultRow.getPositionY());
        d.setActivityMonitorInactiveSource(client.getActivityMonitorInactiveSource());
        d.setActivityMonitorInactiveCutoffDays(client.getActivityMonitorInactiveCutoffDays());
        d.setDisabled(client.getDisabled());
        return d;
    }

    /**
     * Removes edges pointing to disabled stages and strips invalid {@code disabled} flags on non-disablable ids.
     */
    public static void normalizeDisabledStagesAndEdges(List<LifecycleConfig.StageDefinition> defs) {
        if (defs == null || defs.isEmpty()) {
            return;
        }
        for (LifecycleConfig.StageDefinition d : defs) {
            if (d == null || d.getId() == null) {
                continue;
            }
            String sid = d.getId().trim().toLowerCase(Locale.ROOT);
            if (d.isDisabled() && !LifecycleConfig.isDisablableStageId(sid)) {
                d.setDisabled(false);
            }
        }
        Set<String> disabledIds = defs.stream()
                .filter(d -> d != null && d.isDisabled() && d.getId() != null)
                .map(d -> d.getId().trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (disabledIds.isEmpty()) {
            return;
        }
        for (LifecycleConfig.StageDefinition d : defs) {
            if (d == null) {
                continue;
            }
            List<String> next = d.getAllowedNextStageIds();
            if (next == null || next.isEmpty()) {
                continue;
            }
            List<String> filtered = next.stream()
                    .filter(s -> s != null && !disabledIds.contains(s.trim().toLowerCase(Locale.ROOT)))
                    .collect(Collectors.toList());
            d.setAllowedNextStageIds(filtered);
        }
    }

    /**
     * Validates {@link LifecycleConfig} after stage graph and related fields are applied.
     *
     * @return empty if valid; otherwise a human-readable error message
     */
    public static Optional<String> validateLifecycleConfig(LifecycleConfig config) {
        if (config == null) {
            return Optional.empty();
        }
        List<LifecycleConfig.StageDefinition> defs = config.getEffectiveStageDefinitions();
        Set<String> ids = stageIdSet(defs);

        for (LifecycleConfig.StageDefinition d : defs) {
            if (d == null || d.getId() == null) {
                continue;
            }
            if (d.isDisabled() && !LifecycleConfig.isDisablableStageId(d.getId())) {
                return Optional.of("Only stages new, pending_review, and rejected may be disabled (invalid: " + d.getId() + ")");
            }
        }

        String join = config.getMemberJoinStageIdEffective();
        if (!ids.contains(join)) {
            return Optional.of("memberJoinStageId must reference a stage in the graph (unknown: " + join + ")");
        }
        if (LifecycleConfig.isStageDisabled(defs, join)) {
            return Optional.of("memberJoinStageId cannot be a disabled stage: " + join);
        }
        if (LifecycleConfig.isBlockedMemberJoinTarget(join)) {
            return Optional.of("memberJoinStageId cannot be inactive, rejected, or alumni");
        }

        String approve = config.getApprovedStage().getApiValue();
        if (LifecycleConfig.isStageDisabled(defs, approve)) {
            return Optional.of("approvedStageDefault targets a disabled stage: " + approve);
        }

        for (Map.Entry<String, String> e : config.getTrackApplicationTargetByCategoryId().entrySet()) {
            if (e.getKey() == null || e.getValue() == null || e.getValue().isBlank()) {
                continue;
            }
            String tid = e.getValue().trim().toLowerCase(Locale.ROOT);
            if (LifecycleConfig.isStageDisabled(defs, tid)) {
                return Optional.of("Application track target is a disabled stage (category " + e.getKey() + " -> " + tid + ")");
            }
        }

        return Optional.empty();
    }

    /**
     * Drop role rules and role actions for unknown stage ids after normalization.
     */
    public static void pruneMapsForStages(
            LifecycleConfig config,
            Set<String> stageIdsLowercase) {
        if (stageIdsLowercase == null || stageIdsLowercase.isEmpty()) {
            return;
        }
        Map<String, LifecycleConfig.RoleActionConfig> ra = config.getRoleActions();
        ra.keySet().removeIf(k -> k == null || !stageIdsLowercase.contains(k.trim().toLowerCase(Locale.ROOT)));
        Map<String, LifecycleConfig.LifecycleRoleRule> rules = config.getStageRoleRules();
        rules.keySet().removeIf(k -> k == null || !stageIdsLowercase.contains(k.trim().toLowerCase(Locale.ROOT)));
        Map<String, List<String>> stageManaged = config.getStageManagedRoleIds();
        stageManaged.keySet().removeIf(k -> k == null || !stageIdsLowercase.contains(k.trim().toLowerCase(Locale.ROOT)));
    }

    public static Set<String> stageIdSet(List<LifecycleConfig.StageDefinition> defs) {
        return defs.stream()
                .map(LifecycleConfig.StageDefinition::getId)
                .filter(id -> id != null && !id.isBlank())
                .map(id -> id.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
