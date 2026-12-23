package dev.coolbot.bot.managers.workflow;

import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Resolves and enforces workflow block capability metadata.
 */
public final class WorkflowBlockCapabilities {

    private WorkflowBlockCapabilities() {}

    public static CapabilityRequirements resolve(WorkflowBlockDefinition definition, Map<String, Object> nodeData) {
        CapabilityRequirements requirements = new CapabilityRequirements();
        if (definition == null) {
            return requirements;
        }

        requirements.guildOnly = definition.isGuildOnly();
        requirements.destructive = definition.isDestructive();
        requirements.requiredUserPermissions.addAll(definition.getRequiredUserPermissions());
        requirements.requiredBotPermissions.addAll(definition.getRequiredBotPermissions());
        requirements.featureDependencies.addAll(definition.getFeatureDependencies());

        for (WorkflowBlockDefinition.BlockInput input : definition.getInputs()) {
            if (!isInputActive(input, nodeData)) {
                continue;
            }
            requirements.guildOnly = requirements.guildOnly || input.isGuildOnly();
            requirements.destructive = requirements.destructive || input.isDestructive();
            requirements.requiredUserPermissions.addAll(input.getRequiredUserPermissions());
            requirements.requiredBotPermissions.addAll(input.getRequiredBotPermissions());
            requirements.featureDependencies.addAll(input.getFeatureDependencies());
        }

        return requirements;
    }

    public static List<String> inspectWorkflow(Workflow workflow, WorkflowExecutionContext context) {
        return inspectWorkflowDetailed(workflow, context).getWarnings();
    }

    public static InspectionResult inspectWorkflowDetailed(Workflow workflow, WorkflowExecutionContext context) {
        InspectionResult result = new InspectionResult();
        List<String> warnings = new ArrayList<>();
        List<String> blockingIssues = new ArrayList<>();
        if (workflow == null || workflow.getNodes() == null) {
            result.setWarnings(warnings);
            result.setBlockingIssues(blockingIssues);
            return result;
        }

        WorkflowBlockRegistry registry = WorkflowBlockRegistry.getInstance();
        for (Workflow.WorkflowNode node : workflow.getNodes()) {
            WorkflowBlockDefinition definition = registry.getDefinition(node.getType());
            if (definition == null) {
                continue;
            }
            CapabilityRequirements requirements = resolve(definition, node.getData());
            warnings.addAll(describeCapabilityWarnings(node.getId(), definition.getLabel(), requirements, context));
            for (String issue : describeBlockingIssues(requirements, context)) {
                blockingIssues.add("Block '" + node.getId() + "' (" + definition.getLabel() + "): " + issue);
            }
        }
        result.setWarnings(warnings);
        result.setBlockingIssues(blockingIssues);
        return result;
    }

    public static void enforceForExecution(String blockType, Map<String, Object> nodeData, WorkflowExecutionContext context) {
        WorkflowBlockDefinition definition = WorkflowBlockRegistry.getInstance().getDefinition(blockType);
        CapabilityRequirements requirements = resolve(definition, nodeData);
        List<String> blockingIssues = describeBlockingIssues(requirements, context);
        if (!blockingIssues.isEmpty()) {
            throw new IllegalStateException(String.join(" ", blockingIssues));
        }
        if (context != null && context.isDryRun()) {
            for (String warning : describeCapabilityWarnings(context.getCurrentBlockId(), definition != null ? definition.getLabel() : blockType, requirements, context)) {
                context.addWarning(warning);
            }
        }
    }

    public static boolean isInputActive(WorkflowBlockDefinition.BlockInput input, Map<String, Object> nodeData) {
        if (input == null) {
            return false;
        }
        String dependsOn = input.getDependsOn();
        if (dependsOn == null || dependsOn.isBlank()) {
            return true;
        }
        String[] parts = dependsOn.split("=", 2);
        String field = parts[0].trim();
        if (field.isEmpty()) {
            return true;
        }
        Object raw = nodeData != null ? nodeData.get(field) : null;
        if (parts.length == 1) {
            return raw != null && !raw.toString().isBlank() && !"false".equalsIgnoreCase(raw.toString().trim());
        }
        String expected = parts[1].trim();
        return raw != null && expected.equalsIgnoreCase(String.valueOf(raw).trim());
    }

    private static List<String> describeCapabilityWarnings(String nodeId, String label, CapabilityRequirements requirements, WorkflowExecutionContext context) {
        List<String> warnings = new ArrayList<>();
        String prefix = "Block '" + (nodeId != null ? nodeId : label) + "'";

        if (requirements.destructive) {
            warnings.add(prefix + " performs a destructive action. Review the dry-run preview before enabling it.");
        }

        if (!requirements.requiredUserPermissions.isEmpty()) {
            warnings.add(prefix + " requires user permissions: " + formatLabels(requirements.requiredUserPermissions) + ".");
        }

        if (!requirements.requiredBotPermissions.isEmpty()) {
            warnings.add(prefix + " requires bot permissions: " + formatLabels(requirements.requiredBotPermissions) + ".");
        }

        for (String featureDependency : requirements.featureDependencies) {
            if (!isFeatureEnabled(context, featureDependency)) {
                warnings.add(prefix + " depends on feature '" + featureDependency + "', which is currently disabled.");
            }
        }

        if (!shouldIgnoreMemberPermissions(context)) {
            List<String> userPermissionFailures = getMissingPermissions(context != null ? context.getMember() : null, requirements.requiredUserPermissions);
            if (!userPermissionFailures.isEmpty()) {
                warnings.add(prefix + " may fail for the current tester because they are missing: " + formatLabels(userPermissionFailures) + ".");
            }
        }

        Guild guild = context != null ? context.getGuild() : null;
        Member selfMember = guild != null ? guild.getSelfMember() : null;
        List<String> botPermissionFailures = getMissingPermissions(selfMember, requirements.requiredBotPermissions);
        if (!botPermissionFailures.isEmpty()) {
            warnings.add(prefix + " may fail because the bot is missing: " + formatLabels(botPermissionFailures) + ".");
        }

        return warnings;
    }

    public static List<String> describeBlockingIssues(CapabilityRequirements requirements, WorkflowExecutionContext context) {
        List<String> issues = new ArrayList<>();
        if (requirements.guildOnly && (context == null || context.getGuild() == null)) {
            issues.add("This block only works in a guild.");
        }

        List<String> missingFeatures = new ArrayList<>();
        for (String featureDependency : requirements.featureDependencies) {
            if (!isFeatureEnabled(context, featureDependency)) {
                missingFeatures.add(featureDependency);
            }
        }
        if (!missingFeatures.isEmpty()) {
            issues.add("This workflow depends on disabled guild features: " + String.join(", ", missingFeatures) + ".");
        }

        if (!shouldIgnoreMemberPermissions(context)) {
            List<String> missingUserPermissions = getMissingPermissions(context != null ? context.getMember() : null, requirements.requiredUserPermissions);
            if (!missingUserPermissions.isEmpty()) {
                issues.add("You are missing the required Discord permissions: " + formatLabels(missingUserPermissions) + ".");
            }
        }

        Guild guild = context != null ? context.getGuild() : null;
        Member selfMember = guild != null ? guild.getSelfMember() : null;
        List<String> missingBotPermissions = getMissingPermissions(selfMember, requirements.requiredBotPermissions);
        if (!missingBotPermissions.isEmpty()) {
            issues.add("CoolBot is missing the required Discord permissions: " + formatLabels(missingBotPermissions) + ".");
        }

        return issues;
    }

    private static boolean isFeatureEnabled(WorkflowExecutionContext context, String featureName) {
        if (featureName == null || featureName.isBlank()) {
            return true;
        }
        if (context == null) {
            return true;
        }
        GuildManager guildManager = context.getGuildManager();
        if (guildManager == null || guildManager.getConfig() == null) {
            return true;
        }
        try {
            GuildFeatureType type = GuildFeatureType.valueOf(featureName.trim().toUpperCase(Locale.ROOT));
            GuildFeature feature = guildManager.getConfig().getFeature(type);
            return feature != null && feature.isEnabled();
        } catch (IllegalArgumentException ignored) {
            return true;
        }
    }

    private static List<String> getMissingPermissions(Member member, Collection<String> permissionNames) {
        List<String> missing = new ArrayList<>();
        if (permissionNames == null || permissionNames.isEmpty()) {
            return missing;
        }
        if (member == null) {
            missing.addAll(permissionNames);
            return missing;
        }
        for (String permissionName : permissionNames) {
            Permission permission = parsePermission(permissionName);
            if (permission != null && !member.hasPermission(permission)) {
                missing.add(permissionName);
            }
        }
        return missing;
    }

    private static boolean shouldIgnoreMemberPermissions(WorkflowExecutionContext context) {
        if (context == null || context.getWorkflow() == null) {
            return false;
        }
        Workflow workflow = context.getWorkflow();
        return workflow.isIgnoreMemberPermissions() && isInteractionWorkflowType(workflow.getType());
    }

    private static boolean isInteractionWorkflowType(Workflow.WorkflowType workflowType) {
        if (workflowType == null) {
            return false;
        }
        return workflowType == Workflow.WorkflowType.SLASH_COMMAND
                || workflowType == Workflow.WorkflowType.BUTTON_HANDLER
                || workflowType == Workflow.WorkflowType.MODAL_HANDLER
                || workflowType == Workflow.WorkflowType.SELECT_HANDLER
                || workflowType == Workflow.WorkflowType.CONTEXT_MENU;
    }

    public static Permission parsePermission(String permissionName) {
        if (permissionName == null || permissionName.isBlank()) {
            return null;
        }
        try {
            return Permission.valueOf(permissionName.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static String formatLabels(Collection<String> rawValues) {
        List<String> labels = new ArrayList<>();
        if (rawValues == null) {
            return "";
        }
        for (String rawValue : rawValues) {
            if (rawValue == null || rawValue.isBlank()) {
                continue;
            }
            String[] words = rawValue.toLowerCase(Locale.ROOT).split("_");
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < words.length; i++) {
                if (words[i].isBlank()) {
                    continue;
                }
                if (builder.length() > 0) {
                    builder.append(' ');
                }
                builder.append(Character.toUpperCase(words[i].charAt(0))).append(words[i].substring(1));
            }
            labels.add(builder.toString());
        }
        return String.join(", ", labels);
    }

    public static class CapabilityRequirements {
        private boolean guildOnly;
        private boolean destructive;
        private final Set<String> requiredUserPermissions = new LinkedHashSet<>();
        private final Set<String> requiredBotPermissions = new LinkedHashSet<>();
        private final Set<String> featureDependencies = new LinkedHashSet<>();

        public boolean isGuildOnly() {
            return guildOnly;
        }

        public boolean isDestructive() {
            return destructive;
        }

        public List<String> getRequiredUserPermissions() {
            return new ArrayList<>(requiredUserPermissions);
        }

        public List<String> getRequiredBotPermissions() {
            return new ArrayList<>(requiredBotPermissions);
        }

        public List<String> getFeatureDependencies() {
            return new ArrayList<>(featureDependencies);
        }
    }

    public static class InspectionResult {
        private List<String> warnings = new ArrayList<>();
        private List<String> blockingIssues = new ArrayList<>();

        public List<String> getWarnings() {
            return warnings;
        }

        public void setWarnings(List<String> warnings) {
            this.warnings = warnings != null ? warnings : new ArrayList<>();
        }

        public List<String> getBlockingIssues() {
            return blockingIssues;
        }

        public void setBlockingIssues(List<String> blockingIssues) {
            this.blockingIssues = blockingIssues != null ? blockingIssues : new ArrayList<>();
        }
    }
}
