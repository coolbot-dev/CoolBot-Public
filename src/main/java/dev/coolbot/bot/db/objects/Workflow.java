package dev.coolbot.bot.db.objects;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Represents a workflow (new block command system).
 * Workflows can be slash commands, button handlers, modal handlers, select menu handlers, or context menu handlers.
 */
public class Workflow extends DBObject {
    
    public enum WorkflowType {
        SLASH_COMMAND,
        BUTTON_HANDLER,
        MODAL_HANDLER,
        SELECT_HANDLER,
        CONTEXT_MENU,
        SCHEDULED,
        MESSAGE_CONTENT,
        GUILD_MEMBER_JOIN,
        WEBHOOK,
        ROSTER_EVENT
    }
    
    private String guildId;
    private String name;
    private String description;
    private WorkflowType type;
    private List<WorkflowNode> nodes;
    private List<WorkflowEdge> edges;
    private List<String> requiredRoles; // Role IDs that can execute this workflow
    private boolean ignoreMemberPermissions; // Skip runtime member permission checks (role gate still applies)
    private String createdBy; // User ID
    private long createdAt;
    private long updatedAt;
    private boolean isActive;
    private String parentWorkflowId; // ID of parent workflow (if this is a component workflow)
    private String componentId; // ID of the component (button/select/modal) that triggers this workflow
    private String componentType; // "button", "select_menu", or "modal"
    // Version is inherited from DBObject
    
    public Workflow() {
        super(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.nodes = new ArrayList<>();
        this.edges = new ArrayList<>();
        this.requiredRoles = new ArrayList<>();
        this.ignoreMemberPermissions = false;
        this.createdAt = System.currentTimeMillis();
        this.updatedAt = this.createdAt;
        this.isActive = true;
        this.version = 1; // Use DBObject's version field
        this.type = WorkflowType.SLASH_COMMAND;
    }
    
    public Workflow(String guildId, String name, String description, WorkflowType type, String createdBy) {
        super(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.guildId = guildId;
        this.name = name;
        this.description = description;
        this.type = type;
        this.createdBy = createdBy;
        this.nodes = new ArrayList<>();
        this.edges = new ArrayList<>();
        this.requiredRoles = new ArrayList<>();
        this.ignoreMemberPermissions = false;
        this.createdAt = System.currentTimeMillis();
        this.updatedAt = this.createdAt;
        this.isActive = true;
        this.version = 1; // Use DBObject's version field
    }
    
    // Getters and Setters
    // Use getSnowflakeID() from DBObject instead of workflowId
    
    public String getGuildId() { return guildId; }
    public void setGuildId(String guildId) { 
        this.guildId = guildId;
    }
    
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    
    public WorkflowType getType() { return type; }
    public void setType(WorkflowType type) { this.type = type; }
    
    public List<WorkflowNode> getNodes() { return nodes; }
    public void setNodes(List<WorkflowNode> nodes) { this.nodes = nodes != null ? nodes : new ArrayList<>(); }
    
    public List<WorkflowEdge> getEdges() { return edges; }
    public void setEdges(List<WorkflowEdge> edges) { this.edges = edges != null ? edges : new ArrayList<>(); }
    
    public List<String> getRequiredRoles() { return requiredRoles; }
    public void setRequiredRoles(List<String> requiredRoles) { this.requiredRoles = requiredRoles != null ? requiredRoles : new ArrayList<>(); }

    public boolean isIgnoreMemberPermissions() { return ignoreMemberPermissions; }
    public void setIgnoreMemberPermissions(boolean ignoreMemberPermissions) { this.ignoreMemberPermissions = ignoreMemberPermissions; }
    
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    
    public boolean isActive() { return isActive; }
    public void setActive(boolean active) { isActive = active; }
    
    public String getParentWorkflowId() { return parentWorkflowId; }
    public void setParentWorkflowId(String parentWorkflowId) { this.parentWorkflowId = parentWorkflowId; }
    
    public String getComponentId() { return componentId; }
    public void setComponentId(String componentId) { this.componentId = componentId; }
    
    public String getComponentType() { return componentType; }
    public void setComponentType(String componentType) { this.componentType = componentType; }
    
    // Version getter/setter inherited from DBObject (public int version field)
    // Use this.version directly or getCurrentVersion() method from DBObject
    
    /**
     * Updates the timestamp for this workflow.
     */
    public void updateTimestamp() {
        this.updatedAt = System.currentTimeMillis();
        setLastUpdated(this.updatedAt);
    }
    
    /**
     * Increments version number and updates timestamp.
     * Called when workflow is saved.
     * Uses DBObject's version field.
     */
    public void incrementVersion() {
        this.version++; // Increment DBObject's version field
        updateTimestamp();
    }
    
    /**
     * Converts this workflow to a Discord slash command (only for SLASH_COMMAND type).
     * Returns null for other workflow types.
     */
    public SlashCommandData toSlashCommandData() {
        if (type != WorkflowType.SLASH_COMMAND) {
            return null;
        }
        
        // Find command_start node to get command name and description
        String commandName = null;
        String commandDescription = null;
        WorkflowNode workflowStartNode = findCommandStartNode();
        
        if (workflowStartNode != null && workflowStartNode.getData() != null) {
            Object nameObj = workflowStartNode.getData().get("name");
            Object descObj = workflowStartNode.getData().get("description");

            if (nameObj != null) {
                commandName = nameObj.toString();
            }
            if (descObj != null) {
                commandDescription = descObj.toString();
            }
        }
        
        // Fallback to workflow name/description if command_start node doesn't have them
        if (commandName == null || commandName.trim().isEmpty()) {
            commandName = name != null ? name : "workflow";
        }
        if (commandDescription == null || commandDescription.trim().isEmpty()) {
            commandDescription = description != null && !description.isEmpty() ? description : "Workflow command";
        }
        
        // Sanitize command name to match Discord's regex: ^[\w-]+$
        // Replace spaces and invalid characters with hyphens, keep only word characters and hyphens
        String sanitizedName = commandName.toLowerCase()
                .replaceAll("[^\\w-]", "-")  // Replace non-word, non-hyphen chars with hyphen
                .replaceAll("-+", "-")        // Replace multiple hyphens with single hyphen
                .replaceAll("^-|-$", "");     // Remove leading/trailing hyphens
        
        // Ensure name is not empty and is valid (1-32 chars)
        if (sanitizedName.isEmpty() || sanitizedName.length() > 32) {
            sanitizedName = "workflow-" + (getSnowflakeID() != null ? getSnowflakeID().substring(0, Math.min(8, getSnowflakeID().length())) : "cmd");
        }
        
        // Ensure name matches Discord requirements (1-32 chars, ^[\w-]+$)
        if (!sanitizedName.matches("^[\\w-]{1,32}$")) {
            // Fallback: use a safe default
            sanitizedName = "workflow-" + (getSnowflakeID() != null ? getSnowflakeID().substring(0, Math.min(8, getSnowflakeID().length())) : "cmd");
        }
        
        SlashCommandData commandData = Commands.slash(sanitizedName, commandDescription);
        applyDefaultMemberPermissions(commandData, workflowStartNode);
        
        // Parse options from command_start node data
        if (workflowStartNode != null && workflowStartNode.getData() != null) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> options = (List<Map<String, Object>>) workflowStartNode.getData().get("options");
            if (options != null) {
                for (Map<String, Object> optionData : options) {
                    OptionData builtOption = buildOptionData(optionData);
                    if (builtOption != null) {
                        commandData.addOptions(builtOption);
                    }
                }
            }
        }
        
        return commandData;
    }
    
    private WorkflowNode findCommandStartNode() {
        if (nodes == null) {
            return null;
        }
        return nodes.stream()
                .filter(n -> "command_start".equals(n.getType()))
                .findFirst()
                .orElse(null);
    }

    private void applyDefaultMemberPermissions(SlashCommandData commandData, WorkflowNode workflowStartNode) {
        if (workflowStartNode == null || workflowStartNode.getData() == null) {
            return;
        }
        Object rawPermissions = workflowStartNode.getData().get("default_member_permissions");
        if (!(rawPermissions instanceof List<?> permissionNames)) {
            return;
        }

        List<Permission> permissions = new ArrayList<>();
        for (Object rawPermission : permissionNames) {
            if (rawPermission == null || rawPermission.toString().isBlank()) {
                continue;
            }
            try {
                permissions.add(Permission.valueOf(rawPermission.toString().trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
                // Validation handles bad values; serialization simply skips them.
            }
        }

        if (permissions.isEmpty()) {
            commandData.setDefaultPermissions(DefaultMemberPermissions.ENABLED);
        } else {
            commandData.setDefaultPermissions(DefaultMemberPermissions.enabledFor(permissions.toArray(new Permission[0])));
        }
    }

    private OptionData buildOptionData(Map<String, Object> optionData) {
        if (optionData == null) {
            return null;
        }

        String optionName = optionData.get("name") != null ? optionData.get("name").toString() : null;
        String optionType = optionData.get("type") != null ? optionData.get("type").toString() : null;
        String optionDescription = optionData.get("description") != null ? optionData.get("description").toString() : null;
        boolean required = optionData.get("required") instanceof Boolean requiredFlag && requiredFlag;

        if (optionName == null || optionType == null || optionDescription == null) {
            return null;
        }

        OptionType jdaOptionType = parseOptionType(optionType);
        if (jdaOptionType == null) {
            return null;
        }

        OptionData builtOption = new OptionData(
                jdaOptionType,
                optionName,
                optionDescription.isEmpty() ? "default" : optionDescription,
                required
        );

        applyOptionBounds(builtOption, jdaOptionType, optionData);
        applyOptionChoices(builtOption, jdaOptionType, optionData);
        applyChannelTypes(builtOption, jdaOptionType, optionData);
        return builtOption;
    }

    private void applyOptionBounds(OptionData builtOption, OptionType optionType, Map<String, Object> optionData) {
        Object minObj = optionData.get("min");
        Object maxObj = optionData.get("max");
        if (minObj == null && maxObj == null) {
            return;
        }

        if (optionType == OptionType.STRING) {
            Long minLength = parseLong(minObj);
            Long maxLength = parseLong(maxObj);
            if (minLength != null) {
                builtOption.setMinLength(minLength.intValue());
            }
            if (maxLength != null) {
                builtOption.setMaxLength(maxLength.intValue());
            }
            return;
        }

        if (optionType == OptionType.INTEGER) {
            Long minValue = parseLong(minObj);
            Long maxValue = parseLong(maxObj);
            if (minValue != null) {
                builtOption.setMinValue(minValue);
            }
            if (maxValue != null) {
                builtOption.setMaxValue(maxValue);
            }
            return;
        }

        if (optionType == OptionType.NUMBER) {
            Double minValue = parseDouble(minObj);
            Double maxValue = parseDouble(maxObj);
            if (minValue != null) {
                builtOption.setMinValue(minValue);
            }
            if (maxValue != null) {
                builtOption.setMaxValue(maxValue);
            }
        }
    }

    private void applyOptionChoices(OptionData builtOption, OptionType optionType, Map<String, Object> optionData) {
        Object choicesObj = optionData.get("choices");
        if (!(choicesObj instanceof List<?> choices)) {
            return;
        }
        if (optionType != OptionType.STRING && optionType != OptionType.INTEGER && optionType != OptionType.NUMBER) {
            return;
        }

        for (Object rawChoice : choices) {
            Object labelObj;
            Object valueObj;
            if (rawChoice instanceof Map<?, ?> choiceMap) {
                labelObj = choiceMap.get("label");
                valueObj = choiceMap.get("value");
            } else {
                labelObj = rawChoice;
                valueObj = rawChoice;
            }

            if (labelObj == null || valueObj == null) {
                continue;
            }

            String label = labelObj.toString();
            if (optionType == OptionType.INTEGER) {
                Long parsed = parseLong(valueObj);
                if (parsed != null) {
                    builtOption.addChoice(label, parsed);
                }
            } else if (optionType == OptionType.NUMBER) {
                Double parsed = parseDouble(valueObj);
                if (parsed != null) {
                    builtOption.addChoice(label, parsed);
                }
            } else {
                builtOption.addChoice(label, valueObj.toString());
            }
        }
    }

    private void applyChannelTypes(OptionData builtOption, OptionType optionType, Map<String, Object> optionData) {
        if (optionType != OptionType.CHANNEL) {
            return;
        }
        Object channelTypesObj = optionData.get("channel_types");
        if (!(channelTypesObj instanceof List<?> rawTypes)) {
            return;
        }

        EnumSet<ChannelType> channelTypes = EnumSet.noneOf(ChannelType.class);
        for (Object rawType : rawTypes) {
            if (rawType == null) {
                continue;
            }
            channelTypes.addAll(parseChannelTypes(rawType.toString()));
        }
        if (!channelTypes.isEmpty()) {
            builtOption.setChannelTypes(channelTypes.toArray(new ChannelType[0]));
        }
    }

    private List<ChannelType> parseChannelTypes(String rawType) {
        if (rawType == null || rawType.isBlank()) {
            return List.of();
        }
        return switch (rawType.trim().toLowerCase(Locale.ROOT)) {
            case "text" -> List.of(ChannelType.TEXT, ChannelType.NEWS);
            case "voice" -> List.of(ChannelType.VOICE);
            case "category" -> List.of(ChannelType.CATEGORY);
            case "forum" -> List.of(ChannelType.FORUM);
            case "news" -> List.of(ChannelType.NEWS);
            case "stage" -> List.of(ChannelType.STAGE);
            case "thread" -> List.of(ChannelType.GUILD_PUBLIC_THREAD, ChannelType.GUILD_PRIVATE_THREAD, ChannelType.GUILD_NEWS_THREAD);
            case "public_thread" -> List.of(ChannelType.GUILD_PUBLIC_THREAD);
            case "private_thread" -> List.of(ChannelType.GUILD_PRIVATE_THREAD);
            default -> List.of();
        };
    }

    private OptionType parseOptionType(String type) {
        return switch (type.toLowerCase()) {
            case "string" -> OptionType.STRING;
            case "integer" -> OptionType.INTEGER;
            case "number" -> OptionType.NUMBER;
            case "boolean" -> OptionType.BOOLEAN;
            case "user" -> OptionType.USER;
            case "role" -> OptionType.ROLE;
            case "channel" -> OptionType.CHANNEL;
            case "mentionable" -> OptionType.MENTIONABLE;
            case "attachment" -> OptionType.ATTACHMENT;
            default -> null;
        };
    }

    private Long parseLong(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(value.toString().trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private Double parseDouble(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Double.parseDouble(value.toString().trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
    
    /**
     * Nested class representing a node in the workflow graph.
     */
    public static class WorkflowNode {
        private String id;
        private String type; // Block type (e.g., "function", "send_message", "if", "for_loop")
        private Map<String, Object> data; // Configuration data for the block
        private Map<String, Object> position; // {x: number, y: number}
        private WorkflowGraph subgraph; // Optional subgraph for loops/try-catch blocks
        
        public WorkflowNode() {
            this.data = new HashMap<>();
            this.position = new HashMap<>();
        }
        
        public WorkflowNode(String id, String type, Map<String, Object> data) {
            this.id = id;
            this.type = type;
            this.data = data != null ? new HashMap<>(data) : new HashMap<>();
            this.position = new HashMap<>();
        }
        
        public WorkflowNode(String id, String type, Map<String, Object> data, Map<String, Object> position) {
            this.id = id;
            this.type = type;
            this.data = data != null ? new HashMap<>(data) : new HashMap<>();
            this.position = position != null ? new HashMap<>(position) : new HashMap<>();
        }
        
        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        
        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
        
        public Map<String, Object> getData() { return data; }
        public void setData(Map<String, Object> data) { this.data = data != null ? data : new HashMap<>(); }
        
        public Map<String, Object> getPosition() { return position; }
        public void setPosition(Map<String, Object> position) { this.position = position != null ? position : new HashMap<>(); }
        
        public WorkflowGraph getSubgraph() { return subgraph; }
        public void setSubgraph(WorkflowGraph subgraph) { this.subgraph = subgraph; }
    }
    
    /**
     * Nested class representing an edge (connection) between nodes.
     */
    public static class WorkflowEdge {
        private String id;
        private String source; // Source node ID (matches @xyflow/svelte naming)
        private String target; // Target node ID (matches @xyflow/svelte naming)
        private String sourceHandle; // Output port name on source node
        private String targetHandle; // Input port name on target node
        private String type; // "flow" or "conditional" (for if/else branches)
        
        public WorkflowEdge() {}
        
        public WorkflowEdge(String id, String source, String target, String sourceHandle, String targetHandle, String type) {
            this.id = id;
            this.source = source;
            this.target = target;
            this.sourceHandle = sourceHandle;
            this.targetHandle = targetHandle;
            this.type = type != null ? type : "flow";
        }
        
        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        
        public String getSource() { return source; }
        public void setSource(String source) { this.source = source; }
        
        public String getTarget() { return target; }
        public void setTarget(String target) { this.target = target; }
        
        public String getSourceHandle() { return sourceHandle; }
        public void setSourceHandle(String sourceHandle) { this.sourceHandle = sourceHandle; }
        
        public String getTargetHandle() { return targetHandle; }
        public void setTargetHandle(String targetHandle) { this.targetHandle = targetHandle; }
        
        public String getType() { return type != null ? type : "flow"; }
        public void setType(String type) { this.type = type; }
    }
    
    /**
     * Nested class representing a subgraph (for loops, try/catch blocks).
     * Contains nodes and edges that execute within the parent block's context.
     */
    public static class WorkflowGraph {
        private List<WorkflowNode> nodes;
        private List<WorkflowEdge> edges;
        
        public WorkflowGraph() {
            this.nodes = new ArrayList<>();
            this.edges = new ArrayList<>();
        }
        
        public WorkflowGraph(List<WorkflowNode> nodes, List<WorkflowEdge> edges) {
            this.nodes = nodes != null ? nodes : new ArrayList<>();
            this.edges = edges != null ? edges : new ArrayList<>();
        }
        
        public List<WorkflowNode> getNodes() { return nodes; }
        public void setNodes(List<WorkflowNode> nodes) { this.nodes = nodes != null ? nodes : new ArrayList<>(); }
        
        public List<WorkflowEdge> getEdges() { return edges; }
        public void setEdges(List<WorkflowEdge> edges) { this.edges = edges != null ? edges : new ArrayList<>(); }
    }
}
