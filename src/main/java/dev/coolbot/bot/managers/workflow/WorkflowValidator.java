package dev.coolbot.bot.managers.workflow;

import com.cronutils.model.CronType;
import com.cronutils.model.definition.CronDefinitionBuilder;
import com.cronutils.parser.CronParser;
import dev.coolbot.bot.db.objects.Workflow;
import liqp.TemplateParser;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import net.dv8tion.jda.api.Permission;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Validates workflow structure, node configurations, and template syntax.
 */
public class WorkflowValidator {
    
    /**
     * Validation result containing errors and warnings.
     */
    public static class ValidationResult {
        private final boolean valid;
        private final List<String> errors;
        private final List<String> warnings;
        private final List<String> blockingIssues;
        
        public ValidationResult(boolean valid, List<String> errors, List<String> warnings) {
            this(valid, errors, warnings, new ArrayList<>());
        }

        public ValidationResult(boolean valid, List<String> errors, List<String> warnings, List<String> blockingIssues) {
            this.valid = valid;
            this.errors = errors != null ? errors : new ArrayList<>();
            this.warnings = warnings != null ? warnings : new ArrayList<>();
            this.blockingIssues = blockingIssues != null ? blockingIssues : new ArrayList<>();
        }
        
        public boolean isValid() {
            return valid && errors.isEmpty();
        }
        
        public List<String> getErrors() {
            return errors;
        }
        
        public List<String> getWarnings() {
            return warnings;
        }

        public List<String> getBlockingIssues() {
            return blockingIssues;
        }
        
        public static ValidationResult success() {
            return new ValidationResult(true, new ArrayList<>(), new ArrayList<>());
        }
        
        public static ValidationResult error(String error) {
            List<String> errors = new ArrayList<>();
            errors.add(error);
            return new ValidationResult(false, errors, new ArrayList<>());
        }
        
        public static ValidationResult errors(List<String> errors) {
            return new ValidationResult(false, errors, new ArrayList<>());
        }
    }
    
    /**
     * Validates a workflow.
     */
    public ValidationResult validate(Workflow workflow) {
        return validate(workflow, null, null, null);
    }
    
    /**
     * Validates a workflow, optionally checking for duplicate command names.
     * 
     * @param workflow The workflow to validate
     * @param workflowService Optional WorkflowService to check for duplicate command names
     * @param existingCommandNames Optional set of existing command names to check against (from regular commands, block commands, etc.)
     */
    public ValidationResult validate(Workflow workflow, WorkflowService workflowService, Set<String> existingCommandNames) {
        return validate(workflow, workflowService, existingCommandNames, null);
    }

    public ValidationResult validate(Workflow workflow, WorkflowService workflowService, Set<String> existingCommandNames, GuildManager guildManager) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<String> blockingIssues = new ArrayList<>();
        
        // Basic validation
        if (workflow == null) {
            return ValidationResult.error("Workflow cannot be null");
        }
        
        if (workflow.getName() == null || workflow.getName().trim().isEmpty()) {
            errors.add("Workflow name is required");
        }
        
        if (workflow.getGuildId() == null || workflow.getGuildId().trim().isEmpty()) {
            errors.add("Guild ID is required");
        }
        
        if (workflow.getType() == null) {
            errors.add("Workflow type is required");
        }
        
        // Validate nodes
        if (workflow.getNodes() == null || workflow.getNodes().isEmpty()) {
            errors.add("Workflow must have at least one node");
            return ValidationResult.errors(errors);
        }
        
        // Validate max nodes limit
        if (workflow.getNodes().size() > 100) {
            errors.add("Workflow exceeds maximum node count of 100. Current count: " + workflow.getNodes().size());
        }
        
        // Validate graph structure
        ValidationResult graphResult = validateGraph(workflow);
        errors.addAll(graphResult.getErrors());
        warnings.addAll(graphResult.getWarnings());
        
        // Validate at least one start node exists
        String expectedStartNodeType = getStartNodeType(workflow.getType());
        List<Workflow.WorkflowNode> startNodes = workflow.getNodes().stream()
                .filter(n -> isStartNodeType(n.getType()))
                .toList();
        
        if (startNodes.isEmpty()) {
            errors.add("Workflow must have at least one start node. Expected type: " + expectedStartNodeType);
        } else {
            // Check if the expected start node type exists
            boolean hasExpectedStartNode = startNodes.stream()
                    .anyMatch(n -> expectedStartNodeType.equals(n.getType()));
            if (!hasExpectedStartNode) {
                errors.add("Workflow must have a start node of type: " + expectedStartNodeType);
            }
            
            // For non-scheduled and non-message-content workflows, validate that there's a send_reply or reply_modal reachable from start
            if (workflow.getType() != Workflow.WorkflowType.SCHEDULED && workflow.getType() != Workflow.WorkflowType.MESSAGE_CONTENT && workflow.getType() != Workflow.WorkflowType.GUILD_MEMBER_JOIN && workflow.getType() != Workflow.WorkflowType.ROSTER_EVENT) {
                ValidationResult replyResult = validateReplyBlockReachable(workflow, startNodes);
                errors.addAll(replyResult.getErrors());
                warnings.addAll(replyResult.getWarnings());
            }
        }
        
        // Validate loop nesting (max depth of 5)
        ValidationResult loopResult = validateLoopNesting(workflow);
        errors.addAll(loopResult.getErrors());
        warnings.addAll(loopResult.getWarnings());
        
        // Validate try/catch linking
        ValidationResult tryCatchResult = validateTryCatchLinking(workflow);
        errors.addAll(tryCatchResult.getErrors());
        warnings.addAll(tryCatchResult.getWarnings());
        
        // Validate node configurations and templates
        ValidationResult nodeResult = validateNodeConfigurations(workflow);
        errors.addAll(nodeResult.getErrors());
        warnings.addAll(nodeResult.getWarnings());

        ValidationResult capabilityResult = validateBlockCapabilities(workflow, guildManager);
        errors.addAll(capabilityResult.getErrors());
        warnings.addAll(capabilityResult.getWarnings());
        blockingIssues.addAll(capabilityResult.getBlockingIssues());

        // Validate component child workflow references
        ValidationResult componentWorkflowResult = validateComponentWorkflowReferences(workflow, workflowService);
        errors.addAll(componentWorkflowResult.getErrors());
        warnings.addAll(componentWorkflowResult.getWarnings());
        
        // Validate scheduled workflow cron/timezone (for SCHEDULED type)
        if (workflow.getType() == Workflow.WorkflowType.SCHEDULED) {
            ValidationResult scheduledResult = validateScheduledWorkflow(workflow);
            errors.addAll(scheduledResult.getErrors());
            warnings.addAll(scheduledResult.getWarnings());
        }
        
        // Validate message content workflow trigger strings (for MESSAGE_CONTENT type)
        if (workflow.getType() == Workflow.WorkflowType.MESSAGE_CONTENT) {
            ValidationResult messageContentResult = validateMessageContentWorkflow(workflow);
            errors.addAll(messageContentResult.getErrors());
            warnings.addAll(messageContentResult.getWarnings());
        }
        
        // Validate command name uniqueness (only for SLASH_COMMAND type)
        if (workflow.getType() == Workflow.WorkflowType.SLASH_COMMAND) {
            ValidationResult duplicateResult = validateCommandNameUniqueness(workflow, workflowService, existingCommandNames);
            errors.addAll(duplicateResult.getErrors());
            warnings.addAll(duplicateResult.getWarnings());
        }
        
        return new ValidationResult(errors.isEmpty(), errors, warnings, blockingIssues);
    }
    
    /**
     * Validates message content workflow trigger configuration.
     */
    private ValidationResult validateMessageContentWorkflow(Workflow workflow) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        if (workflow.getNodes() == null) {
            return new ValidationResult(false, errors, warnings);
        }
        Workflow.WorkflowNode startNode = workflow.getNodes().stream()
                .filter(n -> "message_content_start".equals(n.getType()))
                .findFirst()
                .orElse(null);
        if (startNode == null || startNode.getData() == null) {
            return new ValidationResult(errors.isEmpty(), errors, warnings);
        }
        String triggerMode = String.valueOf(startNode.getData().getOrDefault("trigger_mode", "contains_any"));
        if (!"contains_any".equalsIgnoreCase(triggerMode)) {
            return new ValidationResult(errors.isEmpty(), errors, warnings);
        }
        Object triggerStringsObj = startNode.getData().get("trigger_strings");
        if (!(triggerStringsObj instanceof List)) {
            errors.add("Message content workflow must have at least one trigger string in the message_content_start node");
            return new ValidationResult(false, errors, warnings);
        }
        @SuppressWarnings("unchecked")
        List<?> triggerStrings = (List<?>) triggerStringsObj;
        boolean hasNonEmpty = triggerStrings.stream()
                .filter(s -> s != null && s instanceof String)
                .map(String.class::cast)
                .anyMatch(s -> !s.trim().isEmpty());
        if (!hasNonEmpty) {
            errors.add("Message content workflow must have at least one non-empty trigger string");
        }
        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }
    
    /**
     * Validates the graph structure (edges reference valid nodes, no cycles except in loops).
     */
    private ValidationResult validateGraph(Workflow workflow) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        
        List<Workflow.WorkflowNode> nodes = workflow.getNodes();
        List<Workflow.WorkflowEdge> edges = workflow.getEdges() != null ? workflow.getEdges() : new ArrayList<>();
        
        // Build node ID set
        Set<String> nodeIds = new java.util.HashSet<>();
        for (Workflow.WorkflowNode node : nodes) {
            if (node.getId() == null || node.getId().trim().isEmpty()) {
                errors.add("Node has null or empty ID");
                continue;
            }
            if (nodeIds.contains(node.getId())) {
                errors.add("Duplicate node ID: " + node.getId());
            }
            nodeIds.add(node.getId());
        }
        
        // Validate edges
        for (Workflow.WorkflowEdge edge : edges) {
            if (edge.getSource() == null || !nodeIds.contains(edge.getSource())) {
                errors.add("Edge references invalid source node: " + edge.getSource());
            }
            if (edge.getTarget() == null || !nodeIds.contains(edge.getTarget())) {
                errors.add("Edge references invalid target node: " + edge.getTarget());
            }
            if (edge.getType() == null || (!edge.getType().equals("flow") && !edge.getType().equals("conditional"))) {
                errors.add("Edge type must be 'flow' or 'conditional': " + edge.getType());
            }
        }
        
        // Check for cycles (basic check - excludes loops which are allowed to have cycles)
        Map<String, List<String>> adjacency = new HashMap<>();
        Map<String, Integer> incomingCounts = new HashMap<>();
        for (String nodeId : nodeIds) {
            adjacency.put(nodeId, new ArrayList<>());
            incomingCounts.put(nodeId, 0);
        }
        for (Workflow.WorkflowEdge edge : edges) {
            if (edge.getSource() != null && edge.getTarget() != null && nodeIds.contains(edge.getSource()) && nodeIds.contains(edge.getTarget())) {
                adjacency.computeIfAbsent(edge.getSource(), key -> new ArrayList<>()).add(edge.getTarget());
                incomingCounts.put(edge.getTarget(), incomingCounts.getOrDefault(edge.getTarget(), 0) + 1);
            }
        }
        detectCycles(adjacency, errors);

        Set<String> reachable = new HashSet<>();
        List<String> startNodeIds = nodes.stream()
                .filter(node -> isStartNodeType(node.getType()))
                .map(Workflow.WorkflowNode::getId)
                .toList();
        for (String startNodeId : startNodeIds) {
            collectReachable(startNodeId, adjacency, reachable);
        }
        for (Workflow.WorkflowNode node : nodes) {
            if (!reachable.contains(node.getId()) && !isStartNodeType(node.getType())) {
                warnings.add("Node '" + node.getId() + "' (" + node.getType() + ") is unreachable from the workflow start node");
            }
        }
        
        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }
    
    /**
     * Validates loop nesting depth (max 5 levels).
     */
    private ValidationResult validateLoopNesting(Workflow workflow) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        
        int maxDepth = checkLoopDepth(workflow.getNodes(), 0);
        if (maxDepth > 5) {
            errors.add("Loop nesting exceeds maximum depth of 5. Current depth: " + maxDepth);
        }
        
        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }
    
    /**
     * Recursively checks the maximum loop nesting depth in nodes and their subgraphs.
     */
    private int checkLoopDepth(List<Workflow.WorkflowNode> nodes, int currentDepth) {
        int maxDepth = currentDepth;
        
        for (Workflow.WorkflowNode node : nodes) {
            if ("for_loop".equals(node.getType()) || "while".equals(node.getType())) {
                int loopDepth = currentDepth + 1;
                maxDepth = Math.max(maxDepth, loopDepth);
                
                // Check subgraph
                if (node.getSubgraph() != null && node.getSubgraph().getNodes() != null) {
                    int subgraphDepth = checkLoopDepth(node.getSubgraph().getNodes(), loopDepth);
                    maxDepth = Math.max(maxDepth, subgraphDepth);
                }
            } else if (node.getSubgraph() != null && node.getSubgraph().getNodes() != null) {
                // Check subgraphs in other nodes (try/catch, etc.)
                int subgraphDepth = checkLoopDepth(node.getSubgraph().getNodes(), currentDepth);
                maxDepth = Math.max(maxDepth, subgraphDepth);
            }
        }
        
        return maxDepth;
    }
    
    /**
     * Gets the expected start node type for a workflow type.
     */
    private String getStartNodeType(Workflow.WorkflowType type) {
        if (type == null) {
            return "workflow_start";
        }
        
        return switch (type) {
            case SLASH_COMMAND -> "command_start";
            case BUTTON_HANDLER -> "button_start";
            case MODAL_HANDLER -> "modal_start";
            case SELECT_HANDLER -> "select_start";
            case CONTEXT_MENU -> "context_menu_start";
            case SCHEDULED -> "scheduled_start";
            case MESSAGE_CONTENT -> "message_content_start";
            case GUILD_MEMBER_JOIN -> "guild_join_start";
            case WEBHOOK -> "webhook_start";
            case ROSTER_EVENT -> "roster_event_start";
        };
    }
    
    /**
     * Checks if a node type is a start node type.
     */
    private boolean isStartNodeType(String nodeType) {
        return "command_start".equals(nodeType) ||
               "button_start".equals(nodeType) ||
               "modal_start".equals(nodeType) ||
               "select_start".equals(nodeType) ||
               "context_menu_start".equals(nodeType) ||
               "scheduled_start".equals(nodeType) ||
               "message_content_start".equals(nodeType) ||
             "guild_join_start".equals(nodeType) ||
             "webhook_start".equals(nodeType) ||
               "roster_event_start".equals(nodeType);
    }
    
    /**
     * Validates that at least one interaction response block is reachable from any start node.
     * For non-scheduled workflows, we need to respond to the interaction.
     */
    private ValidationResult validateReplyBlockReachable(Workflow workflow, List<Workflow.WorkflowNode> startNodes) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        
        // Build node map and edge map for traversal
        Map<String, Workflow.WorkflowNode> nodeMap = new HashMap<>();
        for (Workflow.WorkflowNode node : workflow.getNodes()) {
            nodeMap.put(node.getId(), node);
        }
        
        Map<String, List<Workflow.WorkflowEdge>> outgoingEdges = new HashMap<>();
        if (workflow.getEdges() != null) {
            for (Workflow.WorkflowEdge edge : workflow.getEdges()) {
                outgoingEdges.computeIfAbsent(edge.getSource(), k -> new ArrayList<>()).add(edge);
            }
        }
        
        // Check if any start node can reach a reply block
        boolean foundReplyBlock = false;
        for (Workflow.WorkflowNode startNode : startNodes) {
            Set<String> visited = new HashSet<>();
            if (canReachReplyBlock(startNode.getId(), nodeMap, outgoingEdges, visited)) {
                foundReplyBlock = true;
                break;
            }
        }
        
        if (!foundReplyBlock) {
            errors.add("Workflow must have at least one interaction response block reachable from the start node(s), such as 'send_reply', 'reply_modal', or 'message_delivery' in current context mode");
        }
        
        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }
    
    /**
     * Recursively checks if a node can reach an interaction response block.
     */
    private boolean canReachReplyBlock(String nodeId, Map<String, Workflow.WorkflowNode> nodeMap, 
                                       Map<String, List<Workflow.WorkflowEdge>> outgoingEdges, Set<String> visited) {
        if (visited.contains(nodeId)) {
            return false; // Cycle detected, stop traversal
        }
        visited.add(nodeId);
        
        Workflow.WorkflowNode node = nodeMap.get(nodeId);
        if (node == null) {
            return false;
        }
        
        // Check if this node is a reply block
        String nodeType = node.getType();
        if ("send_reply".equals(nodeType) || "reply_modal".equals(nodeType)) {
            return true;
        }
        if ("message_delivery".equals(nodeType)) {
            Object modeObj = node.getData() != null ? node.getData().get("mode") : null;
            String mode = modeObj != null ? String.valueOf(modeObj).trim() : "current_context";
            if (mode.isEmpty() || "current_context".equals(mode)) {
                return true;
            }
        }
        
        // Check subgraphs (for loops, try/catch, etc.)
        if (node.getSubgraph() != null && node.getSubgraph().getNodes() != null) {
            Map<String, Workflow.WorkflowNode> subgraphNodeMap = new HashMap<>();
            for (Workflow.WorkflowNode subNode : node.getSubgraph().getNodes()) {
                subgraphNodeMap.put(subNode.getId(), subNode);
            }
            
            Map<String, List<Workflow.WorkflowEdge>> subgraphEdges = new HashMap<>();
            if (node.getSubgraph().getEdges() != null) {
                for (Workflow.WorkflowEdge edge : node.getSubgraph().getEdges()) {
                    subgraphEdges.computeIfAbsent(edge.getSource(), k -> new ArrayList<>()).add(edge);
                }
            }
            
            // Find start nodes in subgraph (usually the first node or nodes with no incoming edges)
            for (Workflow.WorkflowNode subNode : node.getSubgraph().getNodes()) {
                Set<String> subgraphVisited = new HashSet<>();
                if (canReachReplyBlock(subNode.getId(), subgraphNodeMap, subgraphEdges, subgraphVisited)) {
                    return true;
                }
            }
        }
        
        // Check outgoing edges
        List<Workflow.WorkflowEdge> edges = outgoingEdges.get(nodeId);
        if (edges != null) {
            for (Workflow.WorkflowEdge edge : edges) {
                Set<String> newVisited = new HashSet<>(visited);
                if (canReachReplyBlock(edge.getTarget(), nodeMap, outgoingEdges, newVisited)) {
                    return true;
                }
            }
        }
        
        return false;
    }
    
    /**
     * Validates node configurations and templates.
     */
    private ValidationResult validateNodeConfigurations(Workflow workflow) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        
            for (Workflow.WorkflowNode node : workflow.getNodes()) {
                if (node.getData() == null) {
                    continue;
                }
                
                java.util.Map<String, Object> nodeData = node.getData();
            String nodeType = node.getType();
            
            // Validate templates in node data
            for (java.util.Map.Entry<String, Object> entry : nodeData.entrySet()) {
                Object value = entry.getValue();
                if (value instanceof String) {
                    String strValue = (String) value;
                    // Check if it looks like a template (contains {{ or {%)
                    if (strValue.contains("{{") || strValue.contains("{%")) {
                        if (!validateTemplate(strValue)) {
                            errors.add("Node '" + node.getId() + "' (" + nodeType + 
                                ") has invalid template in field '" + entry.getKey() + "'");
                        }
                    }
                }
            }
            
            // Validate required fields based on node type
            if ("function".equals(nodeType)) {
                Object exprObj = nodeData.get("expression");
                if (exprObj == null || exprObj.toString().trim().isEmpty()) {
                    errors.add("Function block '" + node.getId() + "' missing required field 'expression'");
                }
            } else if ("send_message".equals(nodeType)) {
                Object msgObj = nodeData.get("message");
                if (msgObj == null || msgObj.toString().trim().isEmpty()) {
                    warnings.add("Send message block '" + node.getId() + "' has no message content");
                }
            } else if ("add_role".equals(nodeType) || "remove_role".equals(nodeType)) {
                Object roleIdObj = nodeData.get("role_id");
                if (roleIdObj == null || roleIdObj.toString().trim().isEmpty()) {
                    errors.add(nodeType + " block '" + node.getId() + "' missing required field 'role_id'");
                }
            } else if ("set_variable".equals(nodeType)) {
                Object nameObj = nodeData.get("name");
                if (nameObj == null || nameObj.toString().trim().isEmpty()) {
                    errors.add("Set variable block '" + node.getId() + "' missing required field 'name'");
                }
            } else if ("get_variable".equals(nodeType)) {
                Object nameObj = nodeData.get("name");
                if (nameObj == null || nameObj.toString().trim().isEmpty()) {
                    errors.add("Get variable block '" + node.getId() + "' missing required field 'name'");
                }
            } else if ("if".equals(nodeType)) {
                Object condObj = nodeData.get("condition");
                if (condObj == null || condObj.toString().trim().isEmpty()) {
                    errors.add("If block '" + node.getId() + "' missing required field 'condition'");
                }
            } else if ("for_loop".equals(nodeType)) {
                Object collObj = nodeData.get("collection");
                if (collObj == null || collObj.toString().trim().isEmpty()) {
                    errors.add("For loop block '" + node.getId() + "' missing required field 'collection'");
                }
            } else if ("while".equals(nodeType)) {
                Object condObj = nodeData.get("condition");
                if (condObj == null || condObj.toString().trim().isEmpty()) {
                    errors.add("While loop block '" + node.getId() + "' missing required field 'condition'");
                }
            } else if ("roster_event_start".equals(nodeType)) {
                Object event = nodeData.get("event");
                if (!dev.coolbot.bot.services.workflow.RosterWorkflowService.EVENTS.contains(java.util.Objects.toString(event, ""))) errors.add("Choose a valid roster event.");
                Object lead = nodeData.getOrDefault("minutesBefore", 30);
                if (!(lead instanceof Number) || ((Number) lead).doubleValue() < 0 || ((Number) lead).doubleValue() > 10080 || ((Number) lead).doubleValue() != ((Number) lead).intValue()) errors.add("Roster lead time must be a whole number from 0 to 10080 minutes.");
            } else if ("api_request".equals(nodeType)) {
                Object urlObj = nodeData.get("url");
                if (urlObj == null || urlObj.toString().trim().isEmpty()) {
                    errors.add("API request block '" + node.getId() + "' missing required field 'url'");
                }
            } else if ("json_parse".equals(nodeType)) {
                Object jsonObj = nodeData.get("json");
                if (jsonObj == null || jsonObj.toString().trim().isEmpty()) {
                    errors.add("JSON parse block '" + node.getId() + "' missing required field 'json'");
                }
            } else if ("send_reply".equals(nodeType)) {
                // Validate that send_reply cannot be used in scheduled workflows
                if (workflow.getType() == Workflow.WorkflowType.SCHEDULED || workflow.getType() == Workflow.WorkflowType.ROSTER_EVENT) {
                    errors.add("Send reply block '" + node.getId() + "' cannot be used in scheduled workflows. Scheduled workflows run automatically and cannot reply to user interactions. Use 'send_message' instead to send messages to channels.");
                }
            } else if ("message_delivery".equals(nodeType)) {
                String mode = String.valueOf(nodeData.getOrDefault("mode", "current_context"));
                if ("channel".equals(mode)) {
                    Object channelIdObj = nodeData.get("channel_id");
                    if (channelIdObj == null || channelIdObj.toString().trim().isEmpty()) {
                        errors.add("Send message block '" + node.getId() + "' missing required field 'channel_id' for channel mode");
                    }
                } else if ("dm".equals(mode)) {
                    Object userIdObj = nodeData.get("user_id");
                    if (userIdObj == null || userIdObj.toString().trim().isEmpty()) {
                        errors.add("Send message block '" + node.getId() + "' missing required field 'user_id' for DM mode");
                    }
                } else if (workflow.getType() == Workflow.WorkflowType.SCHEDULED || workflow.getType() == Workflow.WorkflowType.ROSTER_EVENT) {
                    errors.add("Send message block '" + node.getId() + "' cannot use current context mode in scheduled workflows. Scheduled workflows run automatically and cannot reply to user interactions. Use channel or DM mode instead.");
                }
            } else if ("reply_modal".equals(nodeType)) {
                // modal_id is optional (will be auto-generated if not provided)
                Object titleObj = nodeData.get("title");
                if (titleObj == null || titleObj.toString().trim().isEmpty()) {
                    errors.add("Reply modal block '" + node.getId() + "' missing required field 'title'");
                }
                Object fieldsObj = nodeData.get("fields");
                if (fieldsObj == null) {
                    errors.add("Reply modal block '" + node.getId() + "' missing required field 'fields'");
                } else if (!(fieldsObj instanceof List)) {
                    errors.add("Reply modal block '" + node.getId() + "' field 'fields' must be an array");
                } else {
                    List<?> fields = (List<?>) fieldsObj;
                    if (fields.isEmpty()) {
                        errors.add("Reply modal block '" + node.getId() + "' must have at least one field");
                    } else if (fields.size() > 5) {
                        errors.add("Reply modal block '" + node.getId() + "' cannot have more than 5 fields (has " + fields.size() + ")");
                    }
                }
                
                // Validate that reply_modal cannot be used in scheduled workflows
                if (workflow.getType() == Workflow.WorkflowType.SCHEDULED) {
                    errors.add("Reply modal block '" + node.getId() + "' cannot be used in scheduled workflows. Scheduled workflows run automatically and cannot reply to user interactions with modals.");
                } else {
                    // Validate that reply_modal can only be used in workflows that start with command, button, or select menu
                    List<Workflow.WorkflowNode> startNodes = workflow.getNodes().stream()
                            .filter(n -> isStartNodeType(n.getType()))
                            .toList();
                    
                    boolean hasValidStartNode = false;
                    for (Workflow.WorkflowNode startNode : startNodes) {
                        String startType = startNode.getType();
                        if ("command_start".equals(startType) || 
                            "button_start".equals(startType) || 
                            "select_start".equals(startType)) {
                            hasValidStartNode = true;
                            break;
                        }
                    }
                    
                    if (!hasValidStartNode) {
                        errors.add("Reply modal block '" + node.getId() + "' can only be used in workflows that start with a command, button, or select menu interaction");
                    }
                }
            } else if ("send_message".equals(nodeType)) {
                Object channelIdObj = nodeData.get("channel_id");
                if (channelIdObj == null || channelIdObj.toString().trim().isEmpty()) {
                    errors.add("Send message block '" + node.getId() + "' missing required field 'channel_id'");
                }
            } else if ("member_action".equals(nodeType)) {
                String mode = String.valueOf(nodeData.getOrDefault("mode", "add_role"));
                Object memberIdObj = nodeData.get("member_id");
                if (memberIdObj == null || memberIdObj.toString().trim().isEmpty()) {
                    errors.add("Member action block '" + node.getId() + "' missing required field 'member_id'");
                }
                if ("add_role".equals(mode) || "remove_role".equals(mode)) {
                    Object roleIdObj = nodeData.get("role_id");
                    if (roleIdObj == null || roleIdObj.toString().trim().isEmpty()) {
                        errors.add("Member action block '" + node.getId() + "' missing required field 'role_id' for mode '" + mode + "'");
                    }
                } else if ("timeout".equals(mode)) {
                    Object durationObj = nodeData.get("duration_minutes");
                    if (durationObj == null || durationObj.toString().trim().isEmpty()) {
                        errors.add("Member action block '" + node.getId() + "' missing required field 'duration_minutes' for timeout mode");
                    }
                }
            } else if ("create_ticket".equals(nodeType)) {
                Object categoryIdObj = nodeData.get("categoryId");
                if (categoryIdObj == null || categoryIdObj.toString().trim().isEmpty()) {
                    errors.add("Create ticket block '" + node.getId() + "' missing required field 'categoryId'");
                }
                Object requesterObj = nodeData.get("requesterUserId");
                if (requesterObj == null || requesterObj.toString().trim().isEmpty()) {
                    errors.add("Create ticket block '" + node.getId() + "' missing required field 'requesterUserId'");
                }
            } else if ("command_start".equals(nodeType)) {
                Object nameObj = nodeData.get("name");
                if (nameObj == null || nameObj.toString().trim().isEmpty()) {
                    errors.add("Command start block '" + node.getId() + "' missing required field 'name'");
                }
                Object descObj = nodeData.get("description");
                if (descObj == null || descObj.toString().trim().isEmpty()) {
                    errors.add("Command start block '" + node.getId() + "' missing required field 'description'");
                }
                
                // Validate command options don't conflict with reserved property names
                Object optionsObj = nodeData.get("options");
                if (optionsObj instanceof List) {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> options = (List<Map<String, Object>>) optionsObj;
                    ValidationResult optionsResult = validateCommandOptions(options, node.getId());
                    errors.addAll(optionsResult.getErrors());
                    warnings.addAll(optionsResult.getWarnings());
                }

                ValidationResult permissionsResult = validateDefaultMemberPermissions(nodeData.get("default_member_permissions"), node.getId());
                errors.addAll(permissionsResult.getErrors());
                warnings.addAll(permissionsResult.getWarnings());
            }
        }
        
        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }

    private ValidationResult validateBlockCapabilities(Workflow workflow, GuildManager guildManager) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<String> blockingIssues = new ArrayList<>();

        if (workflow == null || workflow.getNodes() == null) {
            return new ValidationResult(errors.isEmpty(), errors, warnings, blockingIssues);
        }

        WorkflowBlockRegistry registry = WorkflowBlockRegistry.getInstance();

        for (Workflow.WorkflowNode node : workflow.getNodes()) {
            WorkflowBlockDefinition definition = registry.getDefinition(node.getType());
            if (definition == null) {
                continue;
            }

            Map<String, Object> nodeData = node.getData() != null ? node.getData() : new HashMap<>();
            for (WorkflowBlockDefinition.BlockInput input : definition.getInputs()) {
                if (!WorkflowBlockCapabilities.isInputActive(input, nodeData)) {
                    continue;
                }
                Object value = nodeData.containsKey(input.getName()) ? nodeData.get(input.getName()) : input.getDefault();
                if (input.isRequired() && isMissingValue(value, input.getType())) {
                    errors.add("Block '" + node.getId() + "' (" + node.getType() + ") is missing required field '" + input.getName() + "'");
                }
            }

            WorkflowBlockCapabilities.CapabilityRequirements requirements = WorkflowBlockCapabilities.resolve(definition, nodeData);
            if (requirements.isDestructive()) {
                warnings.add("Block '" + node.getId() + "' (" + node.getType() + ") performs a destructive action.");
            }

            for (String featureDependency : requirements.getFeatureDependencies()) {
                if (!isFeatureEnabled(guildManager, featureDependency)) {
                    blockingIssues.add("Block '" + node.getId() + "' (" + node.getType() + ") depends on feature '" + featureDependency + "', which is disabled.");
                }
            }
        }

        if (workflow.getType() == Workflow.WorkflowType.SLASH_COMMAND && workflow.getRequiredRoles() != null && !workflow.getRequiredRoles().isEmpty()) {
            Workflow.WorkflowNode commandStartNode = workflow.getNodes().stream()
                    .filter(n -> "command_start".equals(n.getType()))
                    .findFirst()
                    .orElse(null);
            Object defaultPermsObj = commandStartNode != null && commandStartNode.getData() != null
                    ? commandStartNode.getData().get("default_member_permissions")
                    : null;
            if (!(defaultPermsObj instanceof List<?> permsList) || permsList.isEmpty()) {
                warnings.add("This slash workflow has required roles but no default member permissions. Users may see the command and then be denied at runtime.");
            }
        }

        if (isInteractionWorkflowType(workflow.getType())
                && workflow.isIgnoreMemberPermissions()
                && (workflow.getRequiredRoles() == null || workflow.getRequiredRoles().isEmpty())) {
            errors.add("Skip permission checks requires at least one runtime required role.");
        }

        return new ValidationResult(errors.isEmpty(), errors, warnings, blockingIssues);
    }
    
    /**
     * Validates try/catch block linking.
     * Every try block must have a catch block connected via an edge with sourceHandle="catch".
     */
    private ValidationResult validateTryCatchLinking(Workflow workflow) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        
        List<Workflow.WorkflowNode> nodes = workflow.getNodes();
        List<Workflow.WorkflowEdge> edges = workflow.getEdges() != null ? workflow.getEdges() : new ArrayList<>();
        
        // Build node map
        Map<String, Workflow.WorkflowNode> nodeMap = new HashMap<>();
        for (Workflow.WorkflowNode node : nodes) {
            nodeMap.put(node.getId(), node);
        }
        
        // Build outgoing edges map
        Map<String, List<Workflow.WorkflowEdge>> outgoingEdges = new HashMap<>();
        for (Workflow.WorkflowEdge edge : edges) {
            outgoingEdges.computeIfAbsent(edge.getSource(), k -> new ArrayList<>()).add(edge);
        }
        
        // Check each try block
        for (Workflow.WorkflowNode node : nodes) {
            if ("try".equals(node.getType())) {
                // Check if try block has a catch block connected
                List<Workflow.WorkflowEdge> tryEdges = outgoingEdges.getOrDefault(node.getId(), new ArrayList<>());
                boolean hasCatchBlock = false;
                
                for (Workflow.WorkflowEdge edge : tryEdges) {
                    if ("flow".equals(edge.getType()) && "catch".equals(edge.getSourceHandle())) {
                        Workflow.WorkflowNode targetNode = nodeMap.get(edge.getTarget());
                        if (targetNode != null && "catch".equals(targetNode.getType())) {
                            hasCatchBlock = true;
                            break;
                        }
                    }
                }
                
                if (!hasCatchBlock) {
                    errors.add("Try block '" + node.getId() + "' must have a catch block connected via an edge with sourceHandle='catch'");
                }
            }
        }
        
        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }

    private boolean isInteractionWorkflowType(Workflow.WorkflowType workflowType) {
        if (workflowType == null) {
            return false;
        }
        return workflowType == Workflow.WorkflowType.SLASH_COMMAND
                || workflowType == Workflow.WorkflowType.BUTTON_HANDLER
                || workflowType == Workflow.WorkflowType.MODAL_HANDLER
                || workflowType == Workflow.WorkflowType.SELECT_HANDLER
                || workflowType == Workflow.WorkflowType.CONTEXT_MENU;
    }
    
    /**
     * Validates scheduled workflow configuration (cron expression and timezone).
     */
    private ValidationResult validateScheduledWorkflow(Workflow workflow) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        
        // Find scheduled_start node
        Workflow.WorkflowNode startNode = workflow.getNodes().stream()
                .filter(n -> "scheduled_start".equals(n.getType()))
                .findFirst()
                .orElse(null);
        
        if (startNode == null) {
            // This is already validated by start node validation, so we can skip
            return ValidationResult.success();
        }
        
        Map<String, Object> nodeData = startNode.getData();
        if (nodeData == null) {
            // This is already validated elsewhere, skip
            return ValidationResult.success();
        }
        
        // Validate cron_expression
        Object cronExprObj = nodeData.get("cron_expression");
        if (cronExprObj == null || cronExprObj.toString().trim().isEmpty()) {
            errors.add("Scheduled workflow start node '" + startNode.getId() + "' missing required field 'cron_expression'");
            return new ValidationResult(errors.isEmpty(), errors, warnings);
        }
        
        String cronExpression = cronExprObj.toString().trim();
        
        // Validate cron expression format using cron-utils
        try {
            CronParser cronParser = new CronParser(
                CronDefinitionBuilder.instanceDefinitionFor(CronType.UNIX)
            );
            cronParser.parse(cronExpression);
        } catch (Exception e) {
            errors.add("Scheduled workflow start node '" + startNode.getId() + "' has invalid cron expression '" + cronExpression + "': " + e.getMessage());
        }
        
        // Validate timezone (if provided)
        Object timezoneObj = nodeData.get("timezone");
        if (timezoneObj != null && !timezoneObj.toString().trim().isEmpty()) {
            String timezoneStr = timezoneObj.toString().trim();
            try {
                ZoneId.of(timezoneStr);
            } catch (Exception e) {
                errors.add("Scheduled workflow start node '" + startNode.getId() + "' has invalid timezone '" + timezoneStr + "': " + e.getMessage());
            }
        }
        
        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }
    
    /**
     * Validates a Liquid template string using liqp parse.
     * Empty/null is valid; otherwise parses with liqp and returns false on syntax error.
     */
    public boolean validateTemplate(String template) {
        if (template == null || template.trim().isEmpty()) {
            return true; // Empty template is valid
        }
        try {
            TemplateParser.DEFAULT.parse(template);
            return true;
        } catch (Exception e) {
            return false; // Syntax error or invalid Liquid
        }
    }
    
    /**
     * Validates that the command name is unique within the guild.
     * Checks against other workflows and existing commands.
     */
    private ValidationResult validateCommandNameUniqueness(Workflow workflow, WorkflowService workflowService, Set<String> existingCommandNames) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        
        // Get the sanitized command name (same logic as toSlashCommandData)
        String commandName = getSanitizedCommandName(workflow);
        
        if (commandName == null || commandName.isEmpty()) {
            // Command name will be generated, skip uniqueness check
            return ValidationResult.success();
        }
        
        // Check against existing command names (regular commands, block commands, etc.)
        if (existingCommandNames != null && existingCommandNames.contains(commandName)) {
            errors.add("Command name '" + commandName + "' is already in use by another command");
            return new ValidationResult(false, errors, warnings);
        }
        
        // Check against other workflows if workflowService is provided
        if (workflowService != null) {
            List<Workflow> existingWorkflows = workflowService.getWorkflowsByGuild(workflow.getGuildId());
            
            // Check for duplicate command names in other workflows
            for (Workflow existingWorkflow : existingWorkflows) {
                // Skip the current workflow (for updates)
                if (workflow.getSnowflakeID() != null && workflow.getSnowflakeID().equals(existingWorkflow.getSnowflakeID())) {
                    continue;
                }
                
                // Only check active SLASH_COMMAND workflows
                if (existingWorkflow.isActive() && existingWorkflow.getType() == Workflow.WorkflowType.SLASH_COMMAND) {
                    String existingCommandName = getSanitizedCommandName(existingWorkflow);
                    if (commandName.equals(existingCommandName)) {
                        errors.add("Command name '" + commandName + "' is already in use by another workflow: " + existingWorkflow.getName());
                        break; // Only report first duplicate
                    }
                }
            }
        }
        
        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }
    
    /**
     * Gets the sanitized command name from a workflow (same logic as toSlashCommandData).
     * Returns null if the workflow doesn't have a valid command_start node.
     */
    private String getSanitizedCommandName(Workflow workflow) {
        if (workflow.getType() != Workflow.WorkflowType.SLASH_COMMAND) {
            return null;
        }
        
        // Find command_start node to get command name
        String commandName = null;
        
        if (workflow.getNodes() != null) {
            Workflow.WorkflowNode workflowStartNode = workflow.getNodes().stream()
                    .filter(n -> "command_start".equals(n.getType()))
                    .findFirst().orElse(null);
            
            if (workflowStartNode != null && workflowStartNode.getData() != null) {
                Object nameObj = workflowStartNode.getData().get("name");
                if (nameObj != null) {
                    commandName = nameObj.toString();
                }
            }
        }
        
        // Fallback to workflow name if command_start node doesn't have name
        if (commandName == null || commandName.trim().isEmpty()) {
            commandName = workflow.getName();
        }
        
        if (commandName == null || commandName.trim().isEmpty()) {
            return null;
        }
        
        // Sanitize command name to match Discord's regex: ^[\w-]+$
        String sanitizedName = commandName.toLowerCase()
                .replaceAll("[^\\w-]", "-")  // Replace non-word, non-hyphen chars with hyphen
                .replaceAll("-+", "-")        // Replace multiple hyphens with single hyphen
                .replaceAll("^-|-$", "");     // Remove leading/trailing hyphens
        
        // Ensure name is not empty and is valid (1-32 chars)
        if (sanitizedName.isEmpty() || sanitizedName.length() > 32) {
            return null; // Will be generated, can't check uniqueness
        }
        
        // Ensure name matches Discord requirements (1-32 chars, ^[\w-]+$)
        if (!sanitizedName.matches("^[\\w-]{1,32}$")) {
            return null; // Will be generated, can't check uniqueness
        }
        
        return sanitizedName;
    }
    
    /**
     * Validates command options to ensure they don't conflict with reserved property names.
     * Reserved names are: name, description, guild, user, channel, deferredReply, options
     */
    private ValidationResult validateCommandOptions(List<Map<String, Object>> options, String nodeId) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        
        if (options == null || options.isEmpty()) {
            return ValidationResult.success();
        }
        
        // Reserved property names that conflict with built-in command_start template variables
        Set<String> reservedNames = new HashSet<>();
        reservedNames.add("name");
        reservedNames.add("description");
        reservedNames.add("guild");
        reservedNames.add("user");
        reservedNames.add("channel");
        reservedNames.add("deferredReply");
        reservedNames.add("options");
        
        Set<String> seenOptionNames = new HashSet<>();
        
        for (int i = 0; i < options.size(); i++) {
            Map<String, Object> option = options.get(i);
            if (option == null) {
                continue;
            }
            
            Object nameObj = option.get("name");
            if (nameObj == null || nameObj.toString().trim().isEmpty()) {
                continue; // Empty names are handled by required field validation
            }
            
            String optionName = nameObj.toString().trim().toLowerCase();
            
            // Check against reserved names
            if (reservedNames.contains(optionName)) {
                errors.add("Command start block '" + nodeId + "' option #" + (i + 1) + 
                    " has reserved name '" + nameObj.toString() + "'. This conflicts with built-in template variable 'command_start." + optionName + 
                    "'. Please use a different option name.");
            }
            
            // Check for duplicates
            if (seenOptionNames.contains(optionName)) {
                errors.add("Command start block '" + nodeId + "' has duplicate option name '" + nameObj.toString() + "'");
            } else {
                seenOptionNames.add(optionName);
            }

            Object typeObj = option.get("type");
            if (typeObj == null || typeObj.toString().trim().isEmpty()) {
                errors.add("Command start block '" + nodeId + "' option #" + (i + 1) + " is missing required field 'type'");
                continue;
            }

            String optionType = typeObj.toString().trim().toLowerCase(Locale.ROOT);
            if (!isSupportedWorkflowOptionType(optionType)) {
                errors.add("Command start block '" + nodeId + "' option '" + nameObj + "' uses unsupported type '" + typeObj + "'");
                continue;
            }

            Object descriptionObj = option.get("description");
            if (descriptionObj == null || descriptionObj.toString().trim().isEmpty()) {
                errors.add("Command start block '" + nodeId + "' option '" + nameObj + "' is missing required field 'description'");
            }

            ValidationResult choiceResult = validateOptionChoices(option, nodeId, i, optionName, optionType);
            errors.addAll(choiceResult.getErrors());
            warnings.addAll(choiceResult.getWarnings());

            ValidationResult rangeResult = validateOptionRange(option, nodeId, i, optionName, optionType);
            errors.addAll(rangeResult.getErrors());
            warnings.addAll(rangeResult.getWarnings());

            ValidationResult channelTypeResult = validateOptionChannelTypes(option, nodeId, i, optionName, optionType);
            errors.addAll(channelTypeResult.getErrors());
            warnings.addAll(channelTypeResult.getWarnings());
        }
        
        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }

    private ValidationResult validateDefaultMemberPermissions(Object permissionsObj, String nodeId) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (permissionsObj == null) {
            return new ValidationResult(true, errors, warnings);
        }

        if (!(permissionsObj instanceof List<?> permissions)) {
            errors.add("Command start block '" + nodeId + "' field 'default_member_permissions' must be an array of Discord permission names");
            return new ValidationResult(false, errors, warnings);
        }

        Set<String> seenPermissions = new HashSet<>();
        for (Object permissionObj : permissions) {
            if (permissionObj == null || permissionObj.toString().trim().isEmpty()) {
                continue;
            }
            String permissionName = permissionObj.toString().trim().toUpperCase(Locale.ROOT);
            if (!seenPermissions.add(permissionName)) {
                warnings.add("Command start block '" + nodeId + "' has duplicate default member permission '" + permissionName + "'");
                continue;
            }
            if (WorkflowBlockCapabilities.parsePermission(permissionName) == null) {
                errors.add("Command start block '" + nodeId + "' has invalid default member permission '" + permissionObj + "'");
            }
        }

        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }

    private ValidationResult validateOptionChoices(Map<String, Object> option, String nodeId, int optionIndex, String optionName, String optionType) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Object choicesObj = option.get("choices");
        if (choicesObj == null) {
            return new ValidationResult(true, errors, warnings);
        }

        if (!List.of("string", "integer", "number").contains(optionType)) {
            errors.add("Command start block '" + nodeId + "' option '" + optionName + "' can only use choices with string, integer, or number types");
            return new ValidationResult(false, errors, warnings);
        }

        if (!(choicesObj instanceof List<?> choices)) {
            errors.add("Command start block '" + nodeId + "' option '" + optionName + "' field 'choices' must be an array");
            return new ValidationResult(false, errors, warnings);
        }

        if (choices.size() > 25) {
            errors.add("Command start block '" + nodeId + "' option '" + optionName + "' cannot have more than 25 choices");
        }

        for (int i = 0; i < choices.size(); i++) {
            Object choiceObj = choices.get(i);
            Object labelObj;
            Object valueObj;

            if (choiceObj instanceof Map<?, ?> choiceMap) {
                labelObj = choiceMap.get("label");
                valueObj = choiceMap.get("value");
            } else {
                labelObj = choiceObj;
                valueObj = choiceObj;
            }

            if (labelObj == null || labelObj.toString().trim().isEmpty()) {
                errors.add("Command start block '" + nodeId + "' option '" + optionName + "' choice #" + (i + 1) + " is missing a label");
            }
            if (valueObj == null || valueObj.toString().trim().isEmpty()) {
                errors.add("Command start block '" + nodeId + "' option '" + optionName + "' choice #" + (i + 1) + " is missing a value");
                continue;
            }

            if ("integer".equals(optionType) && parseLong(valueObj) == null) {
                errors.add("Command start block '" + nodeId + "' option '" + optionName + "' choice #" + (i + 1) + " must use an integer value");
            } else if ("number".equals(optionType) && parseDouble(valueObj) == null) {
                errors.add("Command start block '" + nodeId + "' option '" + optionName + "' choice #" + (i + 1) + " must use a numeric value");
            }
        }

        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }

    private ValidationResult validateOptionRange(Map<String, Object> option, String nodeId, int optionIndex, String optionName, String optionType) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        Object minObj = option.get("min");
        Object maxObj = option.get("max");
        if (minObj == null && maxObj == null) {
            return new ValidationResult(true, errors, warnings);
        }

        if (!List.of("string", "integer", "number").contains(optionType)) {
            warnings.add("Command start block '" + nodeId + "' option '" + optionName + "' ignores min/max because type '" + optionType + "' does not support range limits");
            return new ValidationResult(true, errors, warnings);
        }

        if ("string".equals(optionType)) {
            Long min = minObj != null ? parseLong(minObj) : null;
            Long max = maxObj != null ? parseLong(maxObj) : null;
            if (minObj != null && min == null) {
                errors.add("Command start block '" + nodeId + "' option '" + optionName + "' has invalid min length");
            }
            if (maxObj != null && max == null) {
                errors.add("Command start block '" + nodeId + "' option '" + optionName + "' has invalid max length");
            }
            if (min != null && min < 0) {
                errors.add("Command start block '" + nodeId + "' option '" + optionName + "' min length cannot be negative");
            }
            if (max != null && max < 1) {
                errors.add("Command start block '" + nodeId + "' option '" + optionName + "' max length must be at least 1");
            }
            if (min != null && max != null && min > max) {
                errors.add("Command start block '" + nodeId + "' option '" + optionName + "' min length cannot be greater than max length");
            }
        } else {
            Double min = minObj != null ? parseDouble(minObj) : null;
            Double max = maxObj != null ? parseDouble(maxObj) : null;
            if (minObj != null && min == null) {
                errors.add("Command start block '" + nodeId + "' option '" + optionName + "' has invalid min value");
            }
            if (maxObj != null && max == null) {
                errors.add("Command start block '" + nodeId + "' option '" + optionName + "' has invalid max value");
            }
            if (min != null && max != null && min > max) {
                errors.add("Command start block '" + nodeId + "' option '" + optionName + "' min value cannot be greater than max value");
            }
        }

        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }

    private ValidationResult validateOptionChannelTypes(Map<String, Object> option, String nodeId, int optionIndex, String optionName, String optionType) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Object channelTypesObj = option.get("channel_types");
        if (channelTypesObj == null) {
            return new ValidationResult(true, errors, warnings);
        }

        if (!"channel".equals(optionType)) {
            errors.add("Command start block '" + nodeId + "' option '" + optionName + "' can only use channel type filters with channel options");
            return new ValidationResult(false, errors, warnings);
        }

        if (!(channelTypesObj instanceof List<?> channelTypes)) {
            errors.add("Command start block '" + nodeId + "' option '" + optionName + "' field 'channel_types' must be an array");
            return new ValidationResult(false, errors, warnings);
        }

        List<String> supported = List.of("text", "voice", "category", "forum", "news", "stage", "thread", "public_thread", "private_thread");
        for (Object channelTypeObj : channelTypes) {
            if (channelTypeObj == null || channelTypeObj.toString().trim().isEmpty()) {
                continue;
            }
            String channelType = channelTypeObj.toString().trim().toLowerCase(Locale.ROOT);
            if (!supported.contains(channelType)) {
                errors.add("Command start block '" + nodeId + "' option '" + optionName + "' has unsupported channel type '" + channelTypeObj + "'");
            }
        }

        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }

    private boolean isSupportedWorkflowOptionType(String optionType) {
        return List.of("string", "integer", "number", "boolean", "user", "role", "channel", "mentionable", "attachment")
                .contains(optionType);
    }

    private boolean isMissingValue(Object value, String type) {
        if (value == null) {
            return true;
        }
        if (value instanceof String stringValue) {
            return stringValue.trim().isEmpty();
        }
        if ("array".equals(type) && value instanceof List<?> listValue) {
            return listValue.isEmpty();
        }
        return false;
    }

    private boolean isFeatureEnabled(GuildManager guildManager, String featureName) {
        if (guildManager == null || guildManager.getConfig() == null || featureName == null || featureName.isBlank()) {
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
     * Helper method to count occurrences of a substring.
     */
    private int countOccurrences(String str, String substr) {
        int count = 0;
        int idx = 0;
        while ((idx = str.indexOf(substr, idx)) != -1) {
            count++;
            idx += substr.length();
        }
        return count;
    }

    private void detectCycles(Map<String, List<String>> adjacency, List<String> errors) {
        Set<String> visiting = new HashSet<>();
        Set<String> visited = new HashSet<>();
        for (String nodeId : adjacency.keySet()) {
            if (!visited.contains(nodeId)) {
                detectCyclesDfs(nodeId, adjacency, visiting, visited, errors, new ArrayList<>());
            }
        }
    }

    private void detectCyclesDfs(
            String nodeId,
            Map<String, List<String>> adjacency,
            Set<String> visiting,
            Set<String> visited,
            List<String> errors,
            List<String> path
    ) {
        visiting.add(nodeId);
        visited.add(nodeId);
        path.add(nodeId);
        for (String next : adjacency.getOrDefault(nodeId, List.of())) {
            if (visiting.contains(next)) {
                errors.add("Workflow contains a cycle involving nodes: " + String.join(" -> ", path) + " -> " + next);
                continue;
            }
            if (!visited.contains(next)) {
                detectCyclesDfs(next, adjacency, visiting, visited, errors, new ArrayList<>(path));
            }
        }
        visiting.remove(nodeId);
    }

    private void collectReachable(String nodeId, Map<String, List<String>> adjacency, Set<String> reachable) {
        if (!reachable.add(nodeId)) {
            return;
        }
        for (String next : adjacency.getOrDefault(nodeId, List.of())) {
            collectReachable(next, adjacency, reachable);
        }
    }

    private ValidationResult validateComponentWorkflowReferences(Workflow workflow, WorkflowService workflowService) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        if (workflow.getNodes() == null || workflow.getNodes().isEmpty()) {
            return new ValidationResult(errors.isEmpty(), errors, warnings);
        }

        for (Workflow.WorkflowNode node : workflow.getNodes()) {
            Map<String, Object> data = node.getData();
            if (data == null) {
                continue;
            }

            Object buttonsObj = data.get("buttons");
            if (buttonsObj instanceof List<?> buttons) {
                for (int i = 0; i < buttons.size(); i++) {
                    Object rawButton = buttons.get(i);
                    if (!(rawButton instanceof Map<?, ?> rawMap)) {
                        continue;
                    }
                    Object workflowIdObj = rawMap.get("workflow_id");
                    validateChildWorkflowReference(workflowService, errors, warnings, node, "button[" + i + "]", workflowIdObj, Workflow.WorkflowType.BUTTON_HANDLER);
                }
            }

            Object selectMenuObj = data.get("select_menu");
            if (selectMenuObj instanceof Map<?, ?> selectMenu) {
                validateChildWorkflowReference(workflowService, errors, warnings, node, "select_menu", selectMenu.get("workflow_id"), Workflow.WorkflowType.SELECT_HANDLER);
            }

            if ("reply_modal".equals(node.getType())) {
                validateChildWorkflowReference(workflowService, errors, warnings, node, "workflow_id", data.get("workflow_id"), Workflow.WorkflowType.MODAL_HANDLER);
            }
        }

        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }

    private void validateChildWorkflowReference(
            WorkflowService workflowService,
            List<String> errors,
            List<String> warnings,
            Workflow.WorkflowNode parentNode,
            String fieldName,
            Object workflowIdObj,
            Workflow.WorkflowType expectedType
    ) {
        if (workflowIdObj == null || workflowIdObj.toString().trim().isEmpty()) {
            warnings.add("Node '" + parentNode.getId() + "' is missing a child workflow for " + fieldName + ". It will be auto-created only if the editor stored a child workflow definition.");
            return;
        }
        if (workflowService == null) {
            return;
        }
        Workflow childWorkflow = workflowService.getWorkflow(workflowIdObj.toString());
        if (childWorkflow == null) {
            errors.add("Node '" + parentNode.getId() + "' references a missing child workflow '" + workflowIdObj + "' for " + fieldName);
            return;
        }
        if (childWorkflow.getType() != expectedType) {
            errors.add("Node '" + parentNode.getId() + "' references child workflow '" + workflowIdObj + "' with type " + childWorkflow.getType() + " but expected " + expectedType);
        }
    }
}
