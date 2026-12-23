package dev.coolbot.bot.managers.workflow;

import com.google.gson.Gson;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import org.bson.conversions.Bson;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.db.objects.WorkflowVersion;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import org.bson.Document;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Service class for managing workflows.
 * Handles CRUD operations and version management.
 */
public class WorkflowService {
    
    private static final String WORKFLOWS_COLLECTION = "workflows";
    private static final String VERSIONS_COLLECTION = "workflow_versions";
    private static final int MAX_VERSIONS = 20; // Increased from 5 to 20 to keep more history
    private static final Gson gson = GsonUtils.getGson();
    
    /**
     * Creates a new workflow.
     */
    public Workflow createWorkflow(Workflow workflow) {
        if (workflow == null) {
            throw new IllegalArgumentException("Workflow cannot be null");
        }
        
        Log.debug("Creating workflow: " + workflow.getName() + " for guild: " + workflow.getGuildId());
        
        // Auto-detect workflow type from start node
        inferWorkflowTypeFromStartNode(workflow);
        
        // Get existing command names from GuildManager (if available)
        Set<String> existingCommandNames = getExistingCommandNames(workflow.getGuildId());
        
        // Validate workflow (including duplicate command name check)
        WorkflowValidator validator = new WorkflowValidator();
        WorkflowValidator.ValidationResult validationResult = validator.validate(workflow, this, existingCommandNames);
        if (!validationResult.isValid()) {
            String errorMessage = String.join("; ", validationResult.getErrors());
            Log.debug("Workflow validation failed: " + errorMessage);
            throw new IllegalArgumentException(errorMessage);
        }
        
        try {
            workflow.updateSelf();
            Log.debug("Workflow saved successfully: " + workflow.getSnowflakeID());
            return workflow;
        } catch (Exception e) {
            Log.error("Failed to save workflow to database: " + workflow.getName(), e);
            throw new RuntimeException("Failed to save workflow to database: " + e.getMessage(), e);
        }
    }
    
    /**
     * Updates an existing workflow and creates a version snapshot.
     */
    public Workflow updateWorkflow(String snowflakeID, Workflow updatedWorkflow) {
        Workflow existingWorkflow = getWorkflow(snowflakeID);
        if (existingWorkflow == null) {
            throw new IllegalArgumentException("Workflow not found: " + snowflakeID);
        }
        
        // Create version snapshot before updating
        WorkflowVersion version = new WorkflowVersion(
            snowflakeID,
            existingWorkflow.version, // Use DBObject's public version field
            existingWorkflow,
            existingWorkflow.getCreatedBy()
        );
        saveVersion(version);
        
        // Clean old versions (keep only last 5)
        cleanOldVersions(snowflakeID);
        
        // Update the workflow - preserve snowflakeID and guild ID
        updatedWorkflow.setSnowflakeID(snowflakeID);
        updatedWorkflow.setGuildId(existingWorkflow.getGuildId()); // Preserve guild ID
        updatedWorkflow.incrementVersion();
        updatedWorkflow.updateTimestamp();
        
        // Auto-detect workflow type from start node
        inferWorkflowTypeFromStartNode(updatedWorkflow);
        
        // Get existing command names from GuildManager (if available)
        Set<String> existingCommandNames = getExistingCommandNames(updatedWorkflow.getGuildId());
        
        // Validate workflow (including duplicate command name check)
        WorkflowValidator validator = new WorkflowValidator();
        WorkflowValidator.ValidationResult validationResult = validator.validate(updatedWorkflow, this, existingCommandNames);
        if (!validationResult.isValid()) {
            String errorMessage = String.join("; ", validationResult.getErrors());
            throw new IllegalArgumentException(errorMessage);
        }
        
        updatedWorkflow.updateSelf();
        
        // Automatically create child workflows for components (buttons, select menus, modals)
        createChildWorkflowsForComponents(updatedWorkflow);
        
        // Update child workflow names if parent name changed
        if (existingWorkflow.getName() != null && updatedWorkflow.getName() != null 
            && !existingWorkflow.getName().equals(updatedWorkflow.getName())) {
            updateChildWorkflowNames(snowflakeID, existingWorkflow.getName(), updatedWorkflow.getName(), updatedWorkflow);
        }
        
        return updatedWorkflow;
    }
    
    /**
     * Scans a workflow for components (buttons, select menus, modals) and creates child workflows if needed.
     */
    private void createChildWorkflowsForComponents(Workflow workflow) {
        if (workflow.getNodes() == null) {
            return;
        }
        
        for (Workflow.WorkflowNode node : workflow.getNodes()) {
            if (node.getData() == null) {
                continue;
            }
            
            // Check for buttons
            Object buttonsObj = node.getData().get("buttons");
            if (buttonsObj instanceof List) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> buttons = (List<Map<String, Object>>) buttonsObj;
                for (int i = 0; i < buttons.size(); i++) {
                    Map<String, Object> button = buttons.get(i);
                    String workflowId = (String) button.get("workflow_id");
                    // Check for placeholder markers from AI agent
                    if (workflowId != null && workflowId.startsWith("__AUTO_CREATE__")) {
                        workflowId = null; // Treat as missing
                    }
                    if (workflowId == null || workflowId.isEmpty()) {
                        // Create new child workflow for this button
                        String componentId = "button_" + node.getId() + "_" + i;
                        try {
                            Map<String, Object> componentMetadata = new HashMap<>();
                            Object labelObj = button.get("label");
                            if (labelObj != null) {
                                componentMetadata.put("label", labelObj.toString());
                            }
                            
                            // Check if AI agent stored a child workflow definition
                            Workflow childWorkflow = null;
                            if (node.getData() != null) {
                                @SuppressWarnings("unchecked")
                                Map<String, Object> childWorkflows = (Map<String, Object>) node.getData().get("_childWorkflows");
                                if (childWorkflows != null) {
                                    @SuppressWarnings("unchecked")
                                    Map<String, Object> childDef = (Map<String, Object>) childWorkflows.get("button_" + i);
                                    if (childDef != null) {
                                        // Use the stored definition to create the child workflow
                                        childWorkflow = createChildWorkflowFromDefinition(
                                            workflow.getSnowflakeID(),
                                            componentId,
                                            "button",
                                            workflow.getGuildId(),
                                            workflow.getCreatedBy(),
                                            componentMetadata,
                                            workflow.getName(),
                                            childDef
                                        );
                                    }
                                }
                            }
                            
                            // Fallback to default if no definition found
                            if (childWorkflow == null) {
                                childWorkflow = createChildWorkflow(
                                    workflow.getSnowflakeID(),
                                    componentId,
                                    "button",
                                    workflow.getGuildId(),
                                    workflow.getCreatedBy(),
                                    componentMetadata,
                                    workflow.getName()
                                );
                            }
                            button.put("workflow_id", childWorkflow.getSnowflakeID());
                            // Update the button label if not set
                            if (button.get("label") == null || ((String) button.get("label")).isEmpty()) {
                                button.put("label", "Button " + (i + 1));
                            }
                        } catch (Exception e) {
                            Log.error("Failed to create child workflow for button", e);
                        }
                    }
                }
            }
            
            // Check for select menu
            Object selectMenuObj = node.getData().get("select_menu");
            if (selectMenuObj instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> selectMenu = (Map<String, Object>) selectMenuObj;
                String workflowId = (String) selectMenu.get("workflow_id");
                if (workflowId == null || workflowId.isEmpty()) {
                    // Create new child workflow for this select menu
                    String componentId = "select_" + node.getId();
                    try {
                        Map<String, Object> componentMetadata = new HashMap<>();
                        Object placeholderObj = selectMenu.get("placeholder");
                        if (placeholderObj != null) {
                            componentMetadata.put("placeholder", placeholderObj.toString());
                        }
                        
                        // Check if AI agent stored a child workflow definition
                        Workflow childWorkflow = null;
                        if (node.getData() != null) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> childWorkflows = (Map<String, Object>) node.getData().get("_childWorkflows");
                            if (childWorkflows != null) {
                                @SuppressWarnings("unchecked")
                                Map<String, Object> childDef = (Map<String, Object>) childWorkflows.get("select_menu");
                                if (childDef != null) {
                                    childWorkflow = createChildWorkflowFromDefinition(
                                        workflow.getSnowflakeID(),
                                        componentId,
                                        "select_menu",
                                        workflow.getGuildId(),
                                        workflow.getCreatedBy(),
                                        componentMetadata,
                                        workflow.getName(),
                                        childDef
                                    );
                                }
                            }
                        }
                        
                        // Fallback to default if no definition found
                        if (childWorkflow == null) {
                            childWorkflow = createChildWorkflow(
                                workflow.getSnowflakeID(),
                                componentId,
                                "select_menu",
                                workflow.getGuildId(),
                                workflow.getCreatedBy(),
                                componentMetadata,
                                workflow.getName()
                            );
                        }
                        selectMenu.put("workflow_id", childWorkflow.getSnowflakeID());
                    } catch (Exception e) {
                        Log.error("Failed to create child workflow for select menu", e);
                    }
                }
            }
            
            // Check for modal (reply_modal blocks have workflow_id directly on node data)
            String modalWorkflowId = (String) node.getData().get("workflow_id");
            if (modalWorkflowId == null || modalWorkflowId.isEmpty()) {
                // Check if this is a reply_modal node that needs a child workflow
                if ("reply_modal".equals(node.getType())) {
                    String componentId = "modal_" + node.getId();
                    try {
                        Map<String, Object> componentMetadata = new HashMap<>();
                        Object titleObj = node.getData().get("title");
                        if (titleObj != null) {
                            componentMetadata.put("title", titleObj.toString());
                        }
                        
                        // Check if AI agent stored a child workflow definition
                        Workflow childWorkflow = null;
                        if (node.getData() != null) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> childWorkflows = (Map<String, Object>) node.getData().get("_childWorkflows");
                            if (childWorkflows != null) {
                                @SuppressWarnings("unchecked")
                                Map<String, Object> childDef = (Map<String, Object>) childWorkflows.get("modal");
                                if (childDef != null) {
                                    childWorkflow = createChildWorkflowFromDefinition(
                                        workflow.getSnowflakeID(),
                                        componentId,
                                        "modal",
                                        workflow.getGuildId(),
                                        workflow.getCreatedBy(),
                                        componentMetadata,
                                        workflow.getName(),
                                        childDef
                                    );
                                }
                            }
                        }
                        
                        // Fallback to default if no definition found
                        if (childWorkflow == null) {
                            childWorkflow = createChildWorkflow(
                                workflow.getSnowflakeID(),
                                componentId,
                                "modal",
                                workflow.getGuildId(),
                                workflow.getCreatedBy(),
                                componentMetadata,
                                workflow.getName()
                            );
                        }
                        node.getData().put("workflow_id", childWorkflow.getSnowflakeID());
                    } catch (Exception e) {
                        Log.error("Failed to create child workflow for modal", e);
                    }
                }
            }
        }
        
        // Save the workflow again with updated component workflow IDs
        workflow.updateSelf();
    }
    
    /**
     * Updates child workflow names when parent workflow name changes.
     */
    private void updateChildWorkflowNames(String parentSnowflakeID, String oldParentName, String newParentName, Workflow parentWorkflow) {
        List<Workflow> childWorkflows = getChildWorkflows(parentSnowflakeID);
        
        for (Workflow child : childWorkflows) {
            try {
                String oldChildName = child.getName();
                String componentLabel = null;
                
                // Try to extract component label from current child name (format: "Parent Name - Component Label")
                if (oldChildName != null && oldParentName != null && oldChildName.contains(" - ")) {
                    String expectedPrefix = oldParentName + " - ";
                    if (oldChildName.startsWith(expectedPrefix)) {
                        componentLabel = oldChildName.substring(expectedPrefix.length());
                    }
                }
                
                // If we couldn't extract from name, try to get from parent workflow's component metadata
                if (componentLabel == null && parentWorkflow.getNodes() != null) {
                    componentLabel = extractComponentLabelFromParent(parentWorkflow, child.getComponentId(), child.getComponentType());
                }
                
                // Build new name with new parent name
                String newChildName;
                if (componentLabel != null && !componentLabel.isEmpty()) {
                    newChildName = newParentName + " - " + componentLabel;
                } else {
                    // Fallback: use component type if we can't determine the label
                    String componentTypeLabel = child.getComponentType() != null 
                        ? child.getComponentType().replace("_", " ") 
                        : "Component";
                    newChildName = newParentName + " - " + componentTypeLabel;
                }
                
                // Only update if the name actually changed
                if (!newChildName.equals(oldChildName)) {
                    child.setName(newChildName);
                    child.updateTimestamp();
                    child.updateSelf();
                }
            } catch (Exception e) {
                Log.error("Failed to update child workflow name: " + child.getSnowflakeID(), e);
            }
        }
    }
    
    /**
     * Extracts component label from parent workflow's component metadata.
     */
    private String extractComponentLabelFromParent(Workflow parentWorkflow, String componentId, String componentType) {
        if (parentWorkflow.getNodes() == null || componentId == null || componentType == null) {
            return null;
        }
        
        for (Workflow.WorkflowNode node : parentWorkflow.getNodes()) {
            if (node.getData() == null) {
                continue;
            }
            
            // Check buttons
            if ("button".equals(componentType)) {
                Object buttonsObj = node.getData().get("buttons");
                if (buttonsObj instanceof List) {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> buttons = (List<Map<String, Object>>) buttonsObj;
                    for (int i = 0; i < buttons.size(); i++) {
                        Map<String, Object> button = buttons.get(i);
                        String buttonComponentId = "button_" + node.getId() + "_" + i;
                        if (componentId.equals(buttonComponentId)) {
                            Object labelObj = button.get("label");
                            if (labelObj != null && !labelObj.toString().trim().isEmpty()) {
                                return labelObj.toString().trim();
                            }
                            return "Button";
                        }
                    }
                }
            }
            
            // Check select menu
            if ("select_menu".equals(componentType)) {
                Object selectMenuObj = node.getData().get("select_menu");
                if (selectMenuObj instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> selectMenu = (Map<String, Object>) selectMenuObj;
                    String selectComponentId = "select_" + node.getId();
                    if (componentId.equals(selectComponentId)) {
                        Object placeholderObj = selectMenu.get("placeholder");
                        if (placeholderObj != null && !placeholderObj.toString().trim().isEmpty()) {
                            return placeholderObj.toString().trim();
                        }
                        return "Select Menu";
                    }
                }
            }
            
            // Check modal
            if ("modal".equals(componentType)) {
                Object modalObj = node.getData().get("modal");
                if (modalObj instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> modal = (Map<String, Object>) modalObj;
                    String modalComponentId = "modal_" + node.getId();
                    if (componentId.equals(modalComponentId)) {
                        Object titleObj = modal.get("title");
                        if (titleObj != null && !titleObj.toString().trim().isEmpty()) {
                            return titleObj.toString().trim();
                        }
                        return "Modal";
                    }
                }
            }
        }
        
        return null;
    }
    
    /**
     * Deletes a workflow, its versions, and all child workflows.
     */
    public boolean deleteWorkflow(String snowflakeID) {
        Workflow workflow = getWorkflow(snowflakeID);
        if (workflow == null) {
            return false;
        }
        
        // Delete all child workflows first
        List<Workflow> childWorkflows = getChildWorkflows(snowflakeID);
        for (Workflow child : childWorkflows) {
            deleteWorkflow(child.getSnowflakeID());
        }
        
        // Delete the workflow (using snowflakeID field as used by DBUtils)
        MongoCollection<Document> workflowsCollection = Bot.database.getCollection(WORKFLOWS_COLLECTION);
        workflowsCollection.deleteOne(Filters.eq("snowflakeID", snowflakeID));
        
        // Delete all version entries
        MongoCollection<Document> versionsCollection = Bot.database.getCollection(VERSIONS_COLLECTION);
        versionsCollection.deleteMany(Filters.eq("snowflakeID", snowflakeID));
        
        return true;
    }
    
    /**
     * Gets a workflow by snowflakeID.
     */
    public Workflow getWorkflow(String snowflakeID) {
        MongoCollection<Document> collection = Bot.database.getCollection(WORKFLOWS_COLLECTION);
        // Query by snowflakeID field (as used by DBUtils.updateObjInDB)
        Document doc = collection.find(Filters.eq("snowflakeID", snowflakeID)).first();
        
        if (doc == null) {
            return null;
        }
        
        Workflow workflow = gson.fromJson(doc.toJson(), Workflow.class);
        return workflow;
    }
    
    /**
     * Returns true if the guild has at least one active MESSAGE_CONTENT workflow.
     * Use this to skip message-content evaluation when a guild has no such workflows.
     */
    public boolean hasMessageContentWorkflows(String guildId) {
        if (guildId == null || guildId.isEmpty()) {
            return false;
        }
        MongoCollection<Document> collection = Bot.database.getCollection(WORKFLOWS_COLLECTION);
        Document doc = collection.find(
                Filters.and(
                        Filters.eq("guildId", guildId),
                        Filters.eq("type", "MESSAGE_CONTENT"),
                        Filters.eq("isActive", true)
                ))
                .first();
        return doc != null;
    }
    
    /**
     * Returns true if the guild has at least one active GUILD_MEMBER_JOIN workflow.
     */
    public boolean hasGuildMemberJoinWorkflows(String guildId) {
        if (guildId == null || guildId.isEmpty()) {
            return false;
        }
        MongoCollection<Document> collection = Bot.database.getCollection(WORKFLOWS_COLLECTION);
        Document doc = collection.find(
                Filters.and(
                        Filters.eq("guildId", guildId),
                        Filters.eq("type", "GUILD_MEMBER_JOIN"),
                        Filters.eq("isActive", true)
                ))
                .first();
        return doc != null;
    }
    
    /**
     * Gets all workflows for a guild.
     */
    public List<Workflow> getWorkflowsByGuild(String guildId) {
        MongoCollection<Document> collection = Bot.database.getCollection(WORKFLOWS_COLLECTION);
        List<Document> docs = collection.find(Filters.eq("guildId", guildId))
                .into(new ArrayList<>());
        
        List<Workflow> workflows = new ArrayList<>();
        for (Document doc : docs) {
            Workflow workflow = gson.fromJson(doc.toJson(), Workflow.class);
            workflows.add(workflow);
        }
        
        return workflows;
    }
    
    /**
     * Gets version history for a workflow.
     */
    public List<WorkflowVersion> getWorkflowVersions(String snowflakeID) {
        MongoCollection<Document> collection = Bot.database.getCollection(VERSIONS_COLLECTION);
        // Query for both formats:
        // 1. New format: "snowflakeID:version" (regex match)
        // 2. Old format: just "snowflakeID" (exact match)
        // Use $or to match either format
        List<Bson> filterList = new ArrayList<>();
        filterList.add(Filters.regex("snowflakeID", "^" + java.util.regex.Pattern.quote(snowflakeID) + ":"));
        filterList.add(Filters.eq("snowflakeID", snowflakeID));
        
        List<Document> docs = collection.find(Filters.or(filterList))
                .sort(Sorts.descending("version"))
                .into(new ArrayList<>());
        
        Log.debug("Found " + docs.size() + " version documents for workflow " + snowflakeID);
        
        List<WorkflowVersion> versions = new ArrayList<>();
        for (Document doc : docs) {
            try {
                WorkflowVersion version = gson.fromJson(doc.toJson(), WorkflowVersion.class);
                // If version has old format (no colon), migrate it to new format
                if (version.getSnowflakeID() != null && !version.getSnowflakeID().contains(":") && version.getVersion() > 0) {
                    String compositeId = version.getSnowflakeID() + ":" + version.getVersion();
                    Log.debug("Migrating version " + version.getVersion() + " from old format to composite format: " + compositeId);
                    version.setSnowflakeID(compositeId);
                    version.updateSelf(); // Save the migrated format
                }
                versions.add(version);
            } catch (Exception e) {
                Log.error("Failed to parse version document: " + doc.toJson(), e);
            }
        }
        
        Log.debug("Returning " + versions.size() + " versions for workflow " + snowflakeID);
        return versions;
    }
    
    /**
     * Gets execution logs for a workflow.
     */
    public List<dev.coolbot.bot.db.objects.WorkflowExecutionLog> getExecutionLogs(String snowflakeID) {
        MongoCollection<Document> collection = Bot.database.getCollection("workflow_execution_logs");
        List<Document> docs = collection.find(Filters.eq("snowflakeID", snowflakeID))
                .sort(Sorts.descending("triggeredAt"))
                .limit(100) // Limit to most recent 100 logs
                .into(new ArrayList<>());
        
        List<dev.coolbot.bot.db.objects.WorkflowExecutionLog> logs = new ArrayList<>();
        for (Document doc : docs) {
            logs.add(gson.fromJson(doc.toJson(), dev.coolbot.bot.db.objects.WorkflowExecutionLog.class));
        }
        
        return logs;
    }
    
    /**
     * Restores a workflow to a specific version.
     */
    public Workflow restoreWorkflow(String snowflakeID, int targetVersion) {
        List<WorkflowVersion> versions = getWorkflowVersions(snowflakeID);
        Optional<WorkflowVersion> targetVersionOpt = versions.stream()
                .filter(v -> v.getVersion() == targetVersion)
                .findFirst();
        
        if (targetVersionOpt.isEmpty()) {
            throw new IllegalArgumentException("Version not found: " + targetVersion);
        }
        
        // Get the workflow data from the version
        Workflow restoredWorkflow = targetVersionOpt.get().getWorkflowData();
        
        // Create a version snapshot of the current state first
        Workflow currentWorkflow = getWorkflow(snowflakeID);
        if (currentWorkflow != null) {
            WorkflowVersion currentVersion = new WorkflowVersion(
                snowflakeID,
                currentWorkflow.version, // Use DBObject's public version field
                currentWorkflow,
                currentWorkflow.getCreatedBy()
            );
            saveVersion(currentVersion);
            cleanOldVersions(snowflakeID);
        }
        
        // Update with the restored version - preserve snowflakeID
        restoredWorkflow.setSnowflakeID(snowflakeID);
        restoredWorkflow.incrementVersion();
        restoredWorkflow.updateTimestamp();
        restoredWorkflow.updateSelf();
        
        return restoredWorkflow;
    }
    
    /**
     * Saves a version snapshot.
     */
    private void saveVersion(WorkflowVersion version) {
        version.updateSelf();
    }
    
    /**
     * Gets existing command names from GuildManager for duplicate checking.
     * Includes regular commands, block commands, and other workflows.
     */
    private Set<String> getExistingCommandNames(String guildId) {
        Set<String> commandNames = new HashSet<>();
        
        try {
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return commandNames; // Guild manager not available, return empty set
            }
            
            // Get regular slash commands (access the package-private field)
            try {
                java.lang.reflect.Field slashCommandsField = GuildManager.class.getDeclaredField("slashCommands");
                slashCommandsField.setAccessible(true);
                @SuppressWarnings("unchecked")
                List<SlashCommandData> slashCommands = (List<SlashCommandData>) slashCommandsField.get(guildManager);
                if (slashCommands != null) {
                    for (SlashCommandData cmd : slashCommands) {
                        if (cmd.getName() != null) {
                            commandNames.add(cmd.getName().toLowerCase());
                        }
                    }
                }
            } catch (Exception e) {
                Log.debug("Failed to access slashCommands field: " + e.getMessage());
            }

            
        } catch (Exception e) {
            Log.debug("Failed to get existing command names for guild " + guildId + ": " + e.getMessage());
        }
        
        return commandNames;
    }
    
    /**
     * Cleans old versions, keeping only the most recent MAX_VERSIONS.
     */
    private void cleanOldVersions(String snowflakeID) {
        MongoCollection<Document> collection = Bot.database.getCollection(VERSIONS_COLLECTION);
        
        // Query for both formats (old and new)
        List<Bson> filterList = new ArrayList<>();
        filterList.add(Filters.regex("snowflakeID", "^" + java.util.regex.Pattern.quote(snowflakeID) + ":"));
        filterList.add(Filters.eq("snowflakeID", snowflakeID));
        
        List<Document> allVersions = collection.find(Filters.or(filterList))
                .sort(Sorts.descending("version"))
                .into(new ArrayList<>());
        
        if (allVersions.size() > MAX_VERSIONS) {
            List<Document> toDelete = allVersions.subList(MAX_VERSIONS, allVersions.size());
            for (Document doc : toDelete) {
                collection.deleteOne(Filters.eq("_id", doc.get("_id")));
            }
        }
    }
    
    /**
     * Creates a child workflow for a component (button, select menu, or modal).
     * The child workflow will be automatically triggered when the component is interacted with.
     * 
     * @param parentSnowflakeID The parent workflow ID
     * @param componentId The component ID (e.g., "button_node123_0")
     * @param componentType The component type ("button", "select_menu", or "modal")
     * @param guildId The guild ID
     * @param createdBy The user ID who created it
     * @param componentMetadata Optional metadata for better naming (e.g., button label, select placeholder, modal title)
     * @param parentName The parent workflow name
     */
    public Workflow createChildWorkflow(String parentSnowflakeID, String componentId, String componentType, String guildId, String createdBy, Map<String, Object> componentMetadata, String parentName) {
        // Parent workflow may not exist yet if it's a new workflow - that's okay
        // We'll use the provided parentName instead of loading the parent
        
        // Determine workflow type based on component type
        Workflow.WorkflowType childType = switch (componentType) {
            case "button" -> Workflow.WorkflowType.BUTTON_HANDLER;
            case "select_menu" -> Workflow.WorkflowType.SELECT_HANDLER;
            case "modal" -> Workflow.WorkflowType.MODAL_HANDLER;
            default -> throw new IllegalArgumentException("Unknown component type: " + componentType);
        };
        
        // Build descriptive name based on component type and metadata
        String childName = buildChildWorkflowName(parentName != null ? parentName : "New Workflow", componentType, componentMetadata);
        
        Workflow childWorkflow = new Workflow(guildId, childName, "Auto-generated workflow for component interaction", childType, createdBy);
        childWorkflow.setParentWorkflowId(parentSnowflakeID);
        childWorkflow.setComponentId(componentId);
        childWorkflow.setComponentType(componentType);
        
        // Create start node for the child workflow
        String startNodeType = switch (componentType) {
            case "button" -> "button_start";
            case "select_menu" -> "select_start";
            case "modal" -> "modal_start";
            default -> throw new IllegalArgumentException("Unknown component type: " + componentType);
        };
        
        // Set default positions for nodes (centered on canvas)
        Map<String, Object> startPosition = new HashMap<>();
        startPosition.put("x", 250.0);
        startPosition.put("y", 250.0);
        
        Map<String, Object> replyPosition = new HashMap<>();
        replyPosition.put("x", 450.0);
        replyPosition.put("y", 250.0);
        
        Workflow.WorkflowNode startNode = new Workflow.WorkflowNode(
            "start_" + System.currentTimeMillis(),
            startNodeType,
            new HashMap<>(),
            startPosition
        );
        childWorkflow.getNodes().add(startNode);
        
        // Add default reply block after start node
        // For modal workflows, use reply_modal; for others, use send_reply
        Workflow.WorkflowNode replyNode;
        if ("modal".equals(componentType)) {
            // For modal workflows, add a reply_modal block
            replyNode = new Workflow.WorkflowNode(
                "reply_" + System.currentTimeMillis(),
                "reply_modal",
                new HashMap<String, Object>() {{
                    put("title", "Response");
                    put("fields", new ArrayList<Map<String, Object>>() {{
                        add(new HashMap<String, Object>() {{
                            put("label", "Response");
                            put("placeholder", "Enter your response...");
                            put("required", false);
                            put("style", "paragraph");
                        }});
                    }});
                }},
                replyPosition
            );
        } else {
            // For button and select menu workflows, use send_reply
            replyNode = new Workflow.WorkflowNode(
                "reply_" + System.currentTimeMillis(),
                "send_reply",
                new HashMap<String, Object>() {{
                    put("message", "Interaction received!");
                    put("ephemeral", false);
                    put("use_embed", false);
                }},
                replyPosition
            );
        }
        childWorkflow.getNodes().add(replyNode);
        
        // Connect start node to reply node
        String edgeId = "edge_" + System.currentTimeMillis();
        Workflow.WorkflowEdge edge = new Workflow.WorkflowEdge(
            edgeId,
            startNode.getId(),
            replyNode.getId(),
            "next", // sourceHandle
            "next", // targetHandle
            "flow"
        );
        childWorkflow.getEdges().add(edge);
        
        // Save child workflow
        return createWorkflow(childWorkflow);
    }
    
    /**
     * Creates a child workflow from a definition stored by the AI agent.
     * This allows the AI to specify the exact nodes and edges for the child workflow.
     */
    private Workflow createChildWorkflowFromDefinition(
        String parentSnowflakeID,
        String componentId,
        String componentType,
        String guildId,
        String createdBy,
        Map<String, Object> componentMetadata,
        String parentName,
        Map<String, Object> definition
    ) {
        // Determine workflow type based on component type
        Workflow.WorkflowType childType = switch (componentType) {
            case "button" -> Workflow.WorkflowType.BUTTON_HANDLER;
            case "select_menu" -> Workflow.WorkflowType.SELECT_HANDLER;
            case "modal" -> Workflow.WorkflowType.MODAL_HANDLER;
            default -> throw new IllegalArgumentException("Unknown component type: " + componentType);
        };
        
        // Build descriptive name
        String childName = buildChildWorkflowName(parentName != null ? parentName : "New Workflow", componentType, componentMetadata);
        
        Workflow childWorkflow = new Workflow(guildId, childName, "Auto-generated workflow for component interaction", childType, createdBy);
        childWorkflow.setParentWorkflowId(parentSnowflakeID);
        childWorkflow.setComponentId(componentId);
        childWorkflow.setComponentType(componentType);
        
        // Extract nodes and edges from definition
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> nodesList = (List<Map<String, Object>>) definition.get("nodes");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> edgesList = (List<Map<String, Object>>) definition.get("edges");
        
        if (nodesList != null) {
            for (Map<String, Object> nodeDef : nodesList) {
                String nodeId = (String) nodeDef.get("id");
                String nodeType = (String) nodeDef.get("type");
                @SuppressWarnings("unchecked")
                Map<String, Object> nodeData = (Map<String, Object>) nodeDef.get("data");
                @SuppressWarnings("unchecked")
                Map<String, Object> nodePosition = (Map<String, Object>) nodeDef.get("position");
                
                if (nodeId == null || nodeType == null) {
                    continue; // Skip invalid nodes
                }
                
                Workflow.WorkflowNode childNode = new Workflow.WorkflowNode(
                    nodeId,
                    nodeType,
                    nodeData != null ? new HashMap<>(nodeData) : new HashMap<>(),
                    nodePosition != null ? new HashMap<>(nodePosition) : new HashMap<>()
                );
                childWorkflow.getNodes().add(childNode);
            }
        }
        
        if (edgesList != null) {
            for (Map<String, Object> edgeDef : edgesList) {
                String edgeId = (String) edgeDef.get("id");
                String source = (String) edgeDef.get("source");
                String target = (String) edgeDef.get("target");
                String sourceHandle = (String) edgeDef.get("sourceHandle");
                String targetHandle = (String) edgeDef.get("targetHandle");
                
                if (source == null || target == null) {
                    continue; // Skip invalid edges
                }
                
                if (edgeId == null) {
                    edgeId = "edge_" + source + "_" + target;
                }
                
                Workflow.WorkflowEdge edge = new Workflow.WorkflowEdge(
                    edgeId,
                    source,
                    target,
                    sourceHandle,
                    targetHandle,
                    "flow"
                );
                childWorkflow.getEdges().add(edge);
            }
        }
        
        // Save child workflow
        return createWorkflow(childWorkflow);
    }
    
    /**
     * Overload without metadata and parentName for backward compatibility.
     */
    public Workflow createChildWorkflow(String parentSnowflakeID, String componentId, String componentType, String guildId, String createdBy) {
        Workflow parent = getWorkflow(parentSnowflakeID);
        String parentName = parent != null ? parent.getName() : "New Workflow";
        return createChildWorkflow(parentSnowflakeID, componentId, componentType, guildId, createdBy, null, parentName);
    }
    
    /**
     * Builds a descriptive name for a child workflow based on component type and metadata.
     */
    private String buildChildWorkflowName(String parentName, String componentType, Map<String, Object> metadata) {
        String baseName = parentName != null ? parentName : "Workflow";
        String componentLabel = "";
        
        if (metadata != null) {
            switch (componentType) {
                case "button":
                    Object labelObj = metadata.get("label");
                    if (labelObj != null && !labelObj.toString().trim().isEmpty()) {
                        componentLabel = labelObj.toString().trim();
                    } else {
                        componentLabel = "Button";
                    }
                    break;
                case "select_menu":
                    Object placeholderObj = metadata.get("placeholder");
                    if (placeholderObj != null && !placeholderObj.toString().trim().isEmpty()) {
                        componentLabel = placeholderObj.toString().trim();
                    } else {
                        componentLabel = "Select Menu";
                    }
                    break;
                case "modal":
                    Object titleObj = metadata.get("title");
                    if (titleObj != null && !titleObj.toString().trim().isEmpty()) {
                        componentLabel = titleObj.toString().trim();
                    } else {
                        componentLabel = "Modal";
                    }
                    break;
                default:
                    componentLabel = componentType.replace("_", " ");
            }
        } else {
            // Fallback to component type if no metadata
            componentLabel = componentType.replace("_", " ");
        }
        
        // Format: "Parent Name - Component Label"
        return baseName + " - " + componentLabel;
    }
    
    /**
     * Automatically infers workflow type from the start node present in the workflow.
     * If no start node is found, defaults to SLASH_COMMAND.
     */
    private void inferWorkflowTypeFromStartNode(Workflow workflow) {
        if (workflow == null || workflow.getNodes() == null || workflow.getNodes().isEmpty()) {
            // No nodes yet, keep existing type or default to SLASH_COMMAND
            if (workflow != null && workflow.getType() == null) {
                workflow.setType(Workflow.WorkflowType.SLASH_COMMAND);
            }
            return;
        }
        
        // Find the first start node
        for (Workflow.WorkflowNode node : workflow.getNodes()) {
            String nodeType = node.getType();
            if (nodeType == null) {
                continue;
            }
            
            // Map start node types to workflow types
            switch (nodeType) {
                case "command_start":
                    workflow.setType(Workflow.WorkflowType.SLASH_COMMAND);
                    return;
                case "button_start":
                    workflow.setType(Workflow.WorkflowType.BUTTON_HANDLER);
                    return;
                case "modal_start":
                    workflow.setType(Workflow.WorkflowType.MODAL_HANDLER);
                    return;
                case "select_start":
                    workflow.setType(Workflow.WorkflowType.SELECT_HANDLER);
                    return;
                case "context_menu_start":
                    workflow.setType(Workflow.WorkflowType.CONTEXT_MENU);
                    return;
                case "scheduled_start":
                    workflow.setType(Workflow.WorkflowType.SCHEDULED);
                    return;
                case "message_content_start":
                    workflow.setType(Workflow.WorkflowType.MESSAGE_CONTENT);
                    return;
                case "guild_join_start":
                    workflow.setType(Workflow.WorkflowType.GUILD_MEMBER_JOIN);
                    return;
                case "roster_event_start":
                    workflow.setType(Workflow.WorkflowType.ROSTER_EVENT);
                    return;
                case "webhook_start":
                    workflow.setType(Workflow.WorkflowType.WEBHOOK);
                    return;
            }
        }
        
        // No start node found, keep existing type or default to SLASH_COMMAND
        if (workflow.getType() == null) {
            workflow.setType(Workflow.WorkflowType.SLASH_COMMAND);
        }
    }
    
    /**
     * Gets all child workflows for a parent workflow.
     */
    public List<Workflow> getChildWorkflows(String parentSnowflakeID) {
        MongoCollection<Document> collection = Bot.database.getCollection(WORKFLOWS_COLLECTION);
        List<Document> docs = collection.find(Filters.eq("parentWorkflowId", parentSnowflakeID))
                .into(new ArrayList<>());
        
        List<Workflow> workflows = new ArrayList<>();
        for (Document doc : docs) {
            workflows.add(gson.fromJson(doc.toJson(), Workflow.class));
        }
        
        return workflows;
    }
    
}

