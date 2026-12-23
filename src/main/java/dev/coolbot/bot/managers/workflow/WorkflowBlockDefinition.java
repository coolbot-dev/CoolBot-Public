package dev.coolbot.bot.managers.workflow;

import java.util.ArrayList;
import java.util.List;

/**
 * Metadata definition for a workflow block type.
 * Provides information for the frontend editor about inputs, outputs, and display.
 */
public class WorkflowBlockDefinition {
    private final String id;
    private final String name;
    private final String label;
    private final String category;
    private final String description;
    private final String color;
    private final List<BlockInput> inputs;
    private final List<BlockOutput> outputs;
    private boolean advanced;
    private String audience;
    private boolean guildOnly;
    private boolean destructive;
    private List<String> requiredUserPermissions;
    private List<String> requiredBotPermissions;
    private List<String> featureDependencies;
    
    public WorkflowBlockDefinition(
        String id,
        String name,
        String label,
        String category,
        String description,
        String color,
        List<BlockInput> inputs,
        List<BlockOutput> outputs
    ) {
        this.id = id;
        this.name = name;
        this.label = label;
        this.category = category;
        this.description = description;
        this.color = color;
        this.inputs = inputs != null ? new ArrayList<>(inputs) : new ArrayList<>();
        this.outputs = outputs != null ? new ArrayList<>(outputs) : new ArrayList<>();
        this.audience = "basic";
        this.requiredUserPermissions = new ArrayList<>();
        this.requiredBotPermissions = new ArrayList<>();
        this.featureDependencies = new ArrayList<>();
    }
    
    // Getters
    public String getId() { return id; }
    public String getName() { return name; }
    public String getLabel() { return label; }
    public String getCategory() { return category; }
    public String getDescription() { return description; }
    public String getColor() { return color; }
    public List<BlockInput> getInputs() { return inputs; }
    public List<BlockOutput> getOutputs() { return outputs; }
    public boolean isAdvanced() { return advanced; }
    public String getAudience() { return audience; }
    public boolean isGuildOnly() { return guildOnly; }
    public boolean isDestructive() { return destructive; }
    public List<String> getRequiredUserPermissions() { return requiredUserPermissions; }
    public List<String> getRequiredBotPermissions() { return requiredBotPermissions; }
    public List<String> getFeatureDependencies() { return featureDependencies; }

    public WorkflowBlockDefinition withAdvanced(boolean advanced) {
        this.advanced = advanced;
        if (advanced) {
            this.audience = "advanced";
        }
        return this;
    }

    public WorkflowBlockDefinition withAudience(String audience) {
        this.audience = audience != null && !audience.isBlank() ? audience : "basic";
        this.advanced = "advanced".equalsIgnoreCase(this.audience);
        return this;
    }

    public WorkflowBlockDefinition withGuildOnly(boolean guildOnly) {
        this.guildOnly = guildOnly;
        return this;
    }

    public WorkflowBlockDefinition withDestructive(boolean destructive) {
        this.destructive = destructive;
        return this;
    }

    public WorkflowBlockDefinition withRequiredUserPermissions(String... permissions) {
        this.requiredUserPermissions = permissions != null ? new ArrayList<>(List.of(permissions)) : new ArrayList<>();
        return this;
    }

    public WorkflowBlockDefinition withRequiredBotPermissions(String... permissions) {
        this.requiredBotPermissions = permissions != null ? new ArrayList<>(List.of(permissions)) : new ArrayList<>();
        return this;
    }

    public WorkflowBlockDefinition withFeatureDependencies(String... featureDependencies) {
        this.featureDependencies = featureDependencies != null ? new ArrayList<>(List.of(featureDependencies)) : new ArrayList<>();
        return this;
    }
    
    /**
     * Represents an input parameter for a block
     */
    public static class BlockInput {
        private final String name;
        private final String type;
        private final String label;
        private final String description;
        private final boolean required;
        private final boolean readOnly;
        private final Object defaultValue;
        private List<Option> options;
        private boolean advanced;
        private String audience;
        private String dependsOn;
        private boolean destructive;
        private boolean guildOnly;
        private String editorKind;
        private String resourceType;
        private boolean allowTemplate;
        private String optionSource;
        private boolean multiValue;
        private String placeholder;
        private String helpText;
        private String emptyLabel;
        private List<String> requiredUserPermissions;
        private List<String> requiredBotPermissions;
        private List<String> featureDependencies;
        
        public BlockInput(String name, String type, String label, String description, boolean required) {
            this(name, type, label, description, required, false, null, null);
        }
        
        public BlockInput(String name, String type, String label, String description, boolean required, Object defaultValue, List<Option> options) {
            this(name, type, label, description, required, false, defaultValue, options);
        }
        
        public BlockInput(String name, String type, String label, String description, boolean required, boolean readOnly, Object defaultValue, List<Option> options) {
            this.name = name;
            this.type = type;
            this.label = label;
            this.description = description;
            this.required = required;
            this.readOnly = readOnly;
            this.defaultValue = defaultValue;
            this.options = options;
            this.audience = "basic";
            this.allowTemplate = "template".equalsIgnoreCase(type);
            this.requiredUserPermissions = new ArrayList<>();
            this.requiredBotPermissions = new ArrayList<>();
            this.featureDependencies = new ArrayList<>();
        }
        
        public String getName() { return name; }
        public String getType() { return type; }
        public String getLabel() { return label; }
        public String getDescription() { return description; }
        public boolean isRequired() { return required; }
        public boolean isReadOnly() { return readOnly; }
        public Object getDefault() { return defaultValue; }
        public List<Option> getOptions() { return options; }
        public boolean isAdvanced() { return advanced; }
        public String getAudience() { return audience; }
        public String getDependsOn() { return dependsOn; }
        public boolean isDestructive() { return destructive; }
        public boolean isGuildOnly() { return guildOnly; }
        public String getEditorKind() { return editorKind; }
        public String getResourceType() { return resourceType; }
        public boolean isAllowTemplate() { return allowTemplate; }
        public String getOptionSource() { return optionSource; }
        public boolean isMultiValue() { return multiValue; }
        public String getPlaceholder() { return placeholder; }
        public String getHelpText() { return helpText; }
        public String getEmptyLabel() { return emptyLabel; }
        public List<String> getRequiredUserPermissions() { return requiredUserPermissions; }
        public List<String> getRequiredBotPermissions() { return requiredBotPermissions; }
        public List<String> getFeatureDependencies() { return featureDependencies; }

        public BlockInput withAdvanced(boolean advanced) {
            this.advanced = advanced;
            if (advanced) {
                this.audience = "advanced";
            }
            return this;
        }

        public BlockInput withAudience(String audience) {
            this.audience = audience != null && !audience.isBlank() ? audience : "basic";
            this.advanced = "advanced".equalsIgnoreCase(this.audience);
            return this;
        }

        public BlockInput withDependsOn(String dependsOn) {
            this.dependsOn = dependsOn;
            return this;
        }

        public BlockInput withDestructive(boolean destructive) {
            this.destructive = destructive;
            return this;
        }

        public BlockInput withGuildOnly(boolean guildOnly) {
            this.guildOnly = guildOnly;
            return this;
        }

        public BlockInput withEditorKind(String editorKind) {
            this.editorKind = editorKind;
            return this;
        }

        public BlockInput withResourceType(String resourceType) {
            this.resourceType = resourceType;
            return this;
        }

        public BlockInput withAllowTemplate(boolean allowTemplate) {
            this.allowTemplate = allowTemplate;
            return this;
        }

        public BlockInput withOptionSource(String optionSource) {
            this.optionSource = optionSource;
            this.options = WorkflowOptionSourceRegistry.getOptions(optionSource);
            return this;
        }

        public BlockInput withMultiValue(boolean multiValue) {
            this.multiValue = multiValue;
            return this;
        }

        public BlockInput withPlaceholder(String placeholder) {
            this.placeholder = placeholder;
            return this;
        }

        public BlockInput withHelpText(String helpText) {
            this.helpText = helpText;
            return this;
        }

        public BlockInput withEmptyLabel(String emptyLabel) {
            this.emptyLabel = emptyLabel;
            return this;
        }

        public BlockInput withRequiredUserPermissions(String... permissions) {
            this.requiredUserPermissions = permissions != null ? new ArrayList<>(List.of(permissions)) : new ArrayList<>();
            return this;
        }

        public BlockInput withRequiredBotPermissions(String... permissions) {
            this.requiredBotPermissions = permissions != null ? new ArrayList<>(List.of(permissions)) : new ArrayList<>();
            return this;
        }

        public BlockInput withFeatureDependencies(String... featureDependencies) {
            this.featureDependencies = featureDependencies != null ? new ArrayList<>(List.of(featureDependencies)) : new ArrayList<>();
            return this;
        }
    }
    
    /**
     * Represents an output port for a block
     */
    public static class BlockOutput {
        private final String name;
        private final String type;
        private final String label;
        
        public BlockOutput(String name, String type, String label) {
            this.name = name;
            this.type = type;
            this.label = label;
        }
        
        public String getName() { return name; }
        public String getType() { return type; }
        public String getLabel() { return label; }
    }
    
    /**
     * Represents an option in a select/dropdown input
     */
    public static class Option {
        private final String label;
        private final Object value;
        
        public Option(String label, Object value) {
            this.label = label;
            this.value = value;
        }
        
        public String getLabel() { return label; }
        public Object getValue() { return value; }
    }
}
