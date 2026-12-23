package dev.coolbot.bot.managers.workflow;

import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.db.objects.WorkflowExecutionLog;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;

import java.util.*;

/**
 * Core execution engine for workflows.
 * Handles graph traversal, block execution, loops, branching, and error handling.
 */
public class WorkflowExecutor {
    
    private static final long MAX_EXECUTION_TIME_MS = 15000; // 15 seconds
    
    /**
     * Executes a workflow starting from the start node.
     */
    public void execute(Workflow workflow, WorkflowExecutionContext context) {
        long startTime = System.currentTimeMillis();
        boolean persistLog = context == null || !context.isDryRun();
        
        // Create execution log
        WorkflowExecutionLog executionLog = WorkflowExecutionLogger.createLog(
            workflow.getSnowflakeID(),
            workflow.getGuildId(),
            context.getUserId(),
            getTriggerType(workflow.getType()),
            workflow.version // Use DBObject's public version field
        );
        context.setExecutionLog(executionLog);
        if (persistLog) {
            WorkflowExecutionLogger.saveLog(executionLog);
        }
        
        try {
            List<Workflow.WorkflowNode> nodes = workflow.getNodes();
            List<Workflow.WorkflowEdge> edges = workflow.getEdges();
            
            if (nodes == null || nodes.isEmpty()) {
                context.logError("Workflow has no nodes");
                finalizeExecutionLog(executionLog, "error", "Workflow has no nodes", persistLog);
                return;
            }
            
            // Find start node (workflow_start, button_handler_start, etc.)
            Workflow.WorkflowNode startNode = findStartNode(nodes, workflow.getType());
            if (startNode == null) {
                context.logError("Workflow has no start node for type: " + workflow.getType());
                finalizeExecutionLog(executionLog, "error", "Workflow has no start node", persistLog);
                return;
            }
            
            // Build graph structure
            Map<String, List<Workflow.WorkflowEdge>> outgoingEdges = buildOutgoingEdges(edges);
            Map<String, Workflow.WorkflowNode> nodeMap = buildNodeMap(nodes);
            
            // Execute starting from the start node
            executeNode(startNode, nodeMap, outgoingEdges, context, startTime);
            
            // Check for timeout
            long executionTime = System.currentTimeMillis() - startTime;
            if (executionTime > MAX_EXECUTION_TIME_MS) {
                WorkflowErrorHandler.handleTimeout(context);
                finalizeExecutionLog(executionLog, "timeout", "Workflow execution exceeded maximum time limit", persistLog);
                return;
            }
            
            // Finalize log based on result
            if (context.hasError()) {
                finalizeExecutionLog(executionLog, "error",
                    context.getError() != null ? context.getError().getMessage() : "Unknown error", persistLog);
            } else {
                finalizeExecutionLog(executionLog, "success", null, persistLog);
            }
            
        } catch (Exception e) {
            WorkflowErrorHandler.handleError(context, e, null);
            finalizeExecutionLog(executionLog, "error", e.getMessage(), persistLog);
        } finally {
            if (persistLog) {
                WorkflowExecutionLogger.updateLog(executionLog);
            }
        }
    }

    private void finalizeExecutionLog(WorkflowExecutionLog executionLog, String status, String errorMessage, boolean persistLog) {
        if (persistLog) {
            WorkflowExecutionLogger.finalizeLog(executionLog, status, errorMessage);
            return;
        }

        long endTime = System.currentTimeMillis();
        executionLog.setExecutionTimeMs(endTime - executionLog.getTriggeredAt());
        if ("error".equals(status)) {
            executionLog.setStatus(WorkflowExecutionLog.ExecutionStatus.ERROR);
        } else if ("timeout".equals(status)) {
            executionLog.setStatus(WorkflowExecutionLog.ExecutionStatus.TIMEOUT);
        } else {
            executionLog.setStatus(WorkflowExecutionLog.ExecutionStatus.SUCCESS);
        }
        if (errorMessage != null && !errorMessage.isBlank()) {
            WorkflowExecutionLog.ErrorDetails error = new WorkflowExecutionLog.ErrorDetails();
            error.setMessage(errorMessage);
            executionLog.setError(error);
        }
    }
    
    /**
     * Gets the trigger type string for a workflow type.
     */
    private String getTriggerType(Workflow.WorkflowType type) {
        if (type == null) {
            return "unknown";
        }
        return switch (type) {
            case SLASH_COMMAND -> "slash_command";
            case BUTTON_HANDLER -> "button_click";
            case MODAL_HANDLER -> "modal_submit";
            case SELECT_HANDLER -> "select_menu";
            case CONTEXT_MENU -> "context_menu";
            case SCHEDULED -> "scheduled";
            case MESSAGE_CONTENT -> "message_content";
            case GUILD_MEMBER_JOIN -> "guild_member_join";
            case WEBHOOK -> "webhook_trigger";
            case ROSTER_EVENT -> "roster_event";
        };
    }
    
    /**
     * Finds the start node based on workflow type.
     */
    private Workflow.WorkflowNode findStartNode(List<Workflow.WorkflowNode> nodes, Workflow.WorkflowType type) {
        String startNodeType = switch (type) {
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
        
        return nodes.stream()
                .filter(n -> startNodeType.equals(n.getType()))
                .findFirst()
                .orElse(null);
    }
    
    /**
     * Checks if a node type is a start node (entry point).
     */
    private boolean isStartNode(String nodeType) {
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
     * Builds a map of node ID to outgoing edges for efficient traversal.
     */
    private Map<String, List<Workflow.WorkflowEdge>> buildOutgoingEdges(List<Workflow.WorkflowEdge> edges) {
        Map<String, List<Workflow.WorkflowEdge>> map = new HashMap<>();
        if (edges != null) {
            for (Workflow.WorkflowEdge edge : edges) {
                map.computeIfAbsent(edge.getSource(), k -> new ArrayList<>()).add(edge);
            }
        }
        return map;
    }
    
    /**
     * Builds a map of node ID to node for efficient lookup.
     */
    private Map<String, Workflow.WorkflowNode> buildNodeMap(List<Workflow.WorkflowNode> nodes) {
        Map<String, Workflow.WorkflowNode> map = new HashMap<>();
        for (Workflow.WorkflowNode node : nodes) {
            map.put(node.getId(), node);
        }
        return map;
    }
    
    /**
     * Executes a node and follows flow edges to next nodes.
     */
    private void executeNode(Workflow.WorkflowNode node, Map<String, Workflow.WorkflowNode> nodeMap,
                            Map<String, List<Workflow.WorkflowEdge>> outgoingEdges,
                            WorkflowExecutionContext context, long startTime) {
        
        if (context.isStopped() || context.hasError()) {
            return;
        }
        
        // Check timeout
        if (System.currentTimeMillis() - startTime > MAX_EXECUTION_TIME_MS) {
            context.logError("Workflow execution timed out");
            context.stopExecution("Workflow execution timed out after " + MAX_EXECUTION_TIME_MS + "ms");
            return;
        }
        
        context.setCurrentNodeId(node.getId());
        String nodeType = node.getType();
        
        try {
            // Check if this is a start node - these are entry points that don't need execution
            if (isStartNode(nodeType)) {
                // Start nodes are entry points - just log and continue to next nodes
                context.log("Starting workflow from: " + nodeType);
                
                // Handle deferred reply for command_start
                if ("command_start".equals(nodeType)) {
                    handleCommandStartDeferredReply(node, context);
                }
                
                // Start nodes provide context data but don't execute handlers
                // They just pass through to the next nodes
            } else if ("for_loop".equals(nodeType)) {
                executeForLoop(node, nodeMap, outgoingEdges, context, startTime);
                // For loops continue to next nodes via default flow following
            } else if ("while".equals(nodeType)) {
                executeWhileLoop(node, nodeMap, outgoingEdges, context, startTime);
                return; // While loops handle their own flow control
            } else if ("if".equals(nodeType)) {
                executeIf(node, nodeMap, outgoingEdges, context, startTime);
                return; // If blocks handle their own flow control
            } else if ("try".equals(nodeType)) {
                executeTry(node, nodeMap, outgoingEdges, context, startTime);
                return; // Try blocks handle their own flow control
            } else if ("catch".equals(nodeType)) {
                // Catch blocks are executed via try block
                context.logError("Catch block should not be executed directly");
                return;
            } else {
                // Regular block execution
                executeBlock(node, context);
            }
            
            // Follow flow edges to next nodes (only for regular blocks)
            if (!context.isStopped() && !context.hasError()) {
                List<Workflow.WorkflowEdge> edges = outgoingEdges.getOrDefault(node.getId(), Collections.emptyList());
                for (Workflow.WorkflowEdge edge : edges) {
                    // Only follow flow edges
                    if ("flow".equals(edge.getType()) || edge.getType() == null) {
                        Workflow.WorkflowNode nextNode = nodeMap.get(edge.getTarget());
                        if (nextNode != null) {
                            executeNode(nextNode, nodeMap, outgoingEdges, context, startTime);
                        }
                    }
                }
            }
            
        } catch (Exception e) {
            context.logError("Error executing node: " + nodeType, e);
            context.setError(node.getId(), e);
        }
    }
    
    /**
     * Executes a for_loop block by iterating over its subgraph.
     */
    private void executeForLoop(Workflow.WorkflowNode loopNode, Map<String, Workflow.WorkflowNode> nodeMap,
                               Map<String, List<Workflow.WorkflowEdge>> outgoingEdges,
                               WorkflowExecutionContext context, long startTime) {
        
        Workflow.WorkflowGraph subgraph = loopNode.getSubgraph();
        if (subgraph == null || subgraph.getNodes() == null || subgraph.getNodes().isEmpty()) {
            context.logError("For loop has no subgraph");
            return;
        }
        
        // Get iteration data from node configuration
        // The "collection" input should contain the data to iterate over
        Map<String, Object> nodeData = loopNode.getData();
        Object collection = nodeData != null ? nodeData.get("collection") : null;
        
        if (collection == null) {
            context.logError("For loop has no collection to iterate over");
            return;
        }
        
        // Convert collection to iterable
        List<Object> items = convertToIterable(collection);
        if (items == null || items.isEmpty()) {
            // Empty collection - skip loop
            return;
        }
        
        int maxIterations = 1000; // Limit to prevent infinite loops
        if (items.size() > maxIterations) {
            context.logError("For loop collection exceeds maximum iterations: " + items.size());
            items = items.subList(0, maxIterations);
        }
        
        // Push loop scope
        context.pushLoopScope();
        
        try {
            // Build subgraph edges
            Map<String, List<Workflow.WorkflowEdge>> subgraphOutgoingEdges = buildOutgoingEdges(subgraph.getEdges());
            Map<String, Workflow.WorkflowNode> subgraphNodeMap = buildNodeMap(subgraph.getNodes());
            
            // Find start node in subgraph (should be the first node or a designated start)
            Workflow.WorkflowNode subgraphStart = subgraph.getNodes().get(0);
            
            // Iterate over items
            for (int i = 0; i < items.size(); i++) {
                if (context.isStopped() || context.hasError()) {
                    break;
                }
                
                Object item = items.get(i);
                WorkflowExecutionContext.LoopIterationState loopState = 
                    new WorkflowExecutionContext.LoopIterationState(item, i, items.size());
                context.setCurrentLoopState(loopState);
                
                // Execute subgraph for this iteration
                executeNode(subgraphStart, subgraphNodeMap, subgraphOutgoingEdges, context, startTime);
            }
            
        } finally {
            // Pop loop scope
            context.popLoopScope();
            context.setCurrentLoopState(null);
        }
    }
    
    /**
     * Executes a while loop block by repeatedly executing its subgraph while condition is true.
     */
    private void executeWhileLoop(Workflow.WorkflowNode whileNode, Map<String, Workflow.WorkflowNode> nodeMap,
                                 Map<String, List<Workflow.WorkflowEdge>> outgoingEdges,
                                 WorkflowExecutionContext context, long startTime) {
        
        Workflow.WorkflowGraph subgraph = whileNode.getSubgraph();
        if (subgraph == null || subgraph.getNodes() == null || subgraph.getNodes().isEmpty()) {
            context.logError("While loop has no subgraph");
            // Continue to next node if no subgraph
            followNextNodes(whileNode, nodeMap, outgoingEdges, context, startTime, "next");
            return;
        }
        
        // Get condition from node configuration
        Map<String, Object> nodeData = whileNode.getData();
        Object condition = nodeData != null ? nodeData.get("condition") : null;
        
        if (condition == null) {
            context.logError("While loop has no condition");
            // Continue to next node if no condition
            followNextNodes(whileNode, nodeMap, outgoingEdges, context, startTime, "next");
            return;
        }
        
        int maxIterations = 1000; // Limit to prevent infinite loops
        int iterationCount = 0;
        
        // Push loop scope
        context.pushLoopScope();
        
        try {
            // Build subgraph edges
            Map<String, List<Workflow.WorkflowEdge>> subgraphOutgoingEdges = buildOutgoingEdges(subgraph.getEdges());
            Map<String, Workflow.WorkflowNode> subgraphNodeMap = buildNodeMap(subgraph.getNodes());
            
            // Find start node in subgraph (should be the first node or a designated start)
            Workflow.WorkflowNode subgraphStart = subgraph.getNodes().get(0);
            
            // Loop while condition is true
            while (iterationCount < maxIterations) {
                // Check for timeout or errors
                if (context.isStopped() || context.hasError()) {
                    break;
                }
                
                // Check for execution timeout
                long currentTime = System.currentTimeMillis();
                if (currentTime - startTime > MAX_EXECUTION_TIME_MS) {
                    context.logError("While loop execution exceeded maximum time limit");
                    break;
                }
                
                // Evaluate condition
                boolean conditionResult = evaluateCondition(condition, context);
                
                if (!conditionResult) {
                    // Condition is false, exit loop
                    context.log("While loop condition is false, exiting loop (iterations: " + iterationCount + ")");
                    break;
                }
                
                // Condition is true, execute subgraph
                iterationCount++;
                context.log("While loop iteration " + iterationCount);
                
                WorkflowExecutionContext.LoopIterationState loopState = 
                    new WorkflowExecutionContext.LoopIterationState(null, iterationCount - 1, -1); // No item for while loops
                context.setCurrentLoopState(loopState);
                
                // Execute subgraph for this iteration
                executeNode(subgraphStart, subgraphNodeMap, subgraphOutgoingEdges, context, startTime);
                
                // Check if subgraph execution caused an error or stop
                if (context.hasError() || context.isStopped()) {
                    break;
                }
            }
            
            if (iterationCount >= maxIterations) {
                context.logError("While loop exceeded maximum iterations: " + maxIterations);
            }
            
        } finally {
            // Pop loop scope
            context.popLoopScope();
            context.setCurrentLoopState(null);
        }
        
        // After loop exits, continue to next node
        followNextNodes(whileNode, nodeMap, outgoingEdges, context, startTime, "next");
    }
    
    /**
     * Helper method to follow next nodes from a given node based on source handle.
     */
    private void followNextNodes(Workflow.WorkflowNode node, Map<String, Workflow.WorkflowNode> nodeMap,
                                Map<String, List<Workflow.WorkflowEdge>> outgoingEdges,
                                WorkflowExecutionContext context, long startTime, String sourceHandle) {
        List<Workflow.WorkflowEdge> edges = outgoingEdges.getOrDefault(node.getId(), Collections.emptyList());
        for (Workflow.WorkflowEdge edge : edges) {
            if ("flow".equals(edge.getType()) || edge.getType() == null) {
                if (sourceHandle.equals(edge.getSourceHandle())) {
                    Workflow.WorkflowNode nextNode = nodeMap.get(edge.getTarget());
                    if (nextNode != null) {
                        executeNode(nextNode, nodeMap, outgoingEdges, context, startTime);
                    }
                    break;
                }
            }
        }
    }
    
    /**
     * Executes an if block with conditional branching.
     */
    private void executeIf(Workflow.WorkflowNode ifNode, Map<String, Workflow.WorkflowNode> nodeMap,
                          Map<String, List<Workflow.WorkflowEdge>> outgoingEdges,
                          WorkflowExecutionContext context, long startTime) {
        
        // Get condition from node configuration
        Map<String, Object> nodeData = ifNode.getData();
        Object condition = nodeData != null ? nodeData.get("condition") : null;
        
        // Evaluate condition (should be a Liquid template that evaluates to boolean)
        boolean result = evaluateCondition(condition, context);
        
        // Find outgoing edge for true or false branch
        List<Workflow.WorkflowEdge> edges = outgoingEdges.getOrDefault(ifNode.getId(), Collections.emptyList());
        String targetNodeId = null;
        
        for (Workflow.WorkflowEdge edge : edges) {
            if ("flow".equals(edge.getType()) || edge.getType() == null) {
                String sourceHandle = edge.getSourceHandle();
                if (result && "true".equals(sourceHandle)) {
                    targetNodeId = edge.getTarget();
                    break;
                } else if (!result && "false".equals(sourceHandle)) {
                    targetNodeId = edge.getTarget();
                    break;
                }
            }
        }
        
        // Execute the appropriate branch
        if (targetNodeId != null) {
            Workflow.WorkflowNode nextNode = nodeMap.get(targetNodeId);
            if (nextNode != null) {
                executeNode(nextNode, nodeMap, outgoingEdges, context, startTime);
            }
        }
    }
    
    /**
     * Executes a try block with error handling.
     */
    private void executeTry(Workflow.WorkflowNode tryNode, Map<String, Workflow.WorkflowNode> nodeMap,
                           Map<String, List<Workflow.WorkflowEdge>> outgoingEdges,
                           WorkflowExecutionContext context, long startTime) {
        
        Workflow.WorkflowGraph subgraph = tryNode.getSubgraph();
        if (subgraph == null || subgraph.getNodes() == null || subgraph.getNodes().isEmpty()) {
            context.logError("Try block has no subgraph");
            return;
        }
        
        // Save error state
        boolean hadError = context.hasError();
        Throwable previousError = context.getError();
        
        // Clear error state for try block
        context.clearError();
        
        try {
            // Build subgraph edges
            Map<String, List<Workflow.WorkflowEdge>> subgraphOutgoingEdges = buildOutgoingEdges(subgraph.getEdges());
            Map<String, Workflow.WorkflowNode> subgraphNodeMap = buildNodeMap(subgraph.getNodes());
            
            // Find start node in subgraph
            Workflow.WorkflowNode subgraphStart = subgraph.getNodes().get(0);
            
            // Execute subgraph
            executeNode(subgraphStart, subgraphNodeMap, subgraphOutgoingEdges, context, startTime);
            
        } catch (Exception e) {
            context.setError(tryNode.getId(), e);
        }
        
        // If error occurred, find and execute catch block
        if (context.hasError()) {
            // Find catch block connected to this try block
            List<Workflow.WorkflowEdge> edges = outgoingEdges.getOrDefault(tryNode.getId(), Collections.emptyList());
            for (Workflow.WorkflowEdge edge : edges) {
                if ("flow".equals(edge.getType()) && "catch".equals(edge.getSourceHandle())) {
                    Workflow.WorkflowNode catchNode = nodeMap.get(edge.getTarget());
                    if (catchNode != null && "catch".equals(catchNode.getType())) {
                        // Execute catch block with error context
                        executeCatch(catchNode, nodeMap, outgoingEdges, context, startTime);
                        return;
                    }
                }
            }
        } else {
            // No error - restore previous error state if any
            if (hadError) {
                context.setError(previousError);
            }
        }
    }
    
    /**
     * Executes a catch block with error handling.
     */
    private void executeCatch(Workflow.WorkflowNode catchNode, Map<String, Workflow.WorkflowNode> nodeMap,
                             Map<String, List<Workflow.WorkflowEdge>> outgoingEdges,
                             WorkflowExecutionContext context, long startTime) {
        
        // Error variable is already set in context
        // Execute catch block's subgraph if it has one
        Workflow.WorkflowGraph subgraph = catchNode.getSubgraph();
        if (subgraph != null && subgraph.getNodes() != null && !subgraph.getNodes().isEmpty()) {
            // Build subgraph edges
            Map<String, List<Workflow.WorkflowEdge>> subgraphOutgoingEdges = buildOutgoingEdges(subgraph.getEdges());
            Map<String, Workflow.WorkflowNode> subgraphNodeMap = buildNodeMap(subgraph.getNodes());
            
            // Find start node in subgraph
            Workflow.WorkflowNode subgraphStart = subgraph.getNodes().get(0);
            
            // Execute subgraph
            executeNode(subgraphStart, subgraphNodeMap, subgraphOutgoingEdges, context, startTime);
        }
        
        // Clear error after catch block executes
        context.clearError();
    }
    
    /**
     * Handles deferred reply for command_start nodes.
     * Checks the node config for deferredReply and defers the interaction if needed.
     */
    private void handleCommandStartDeferredReply(Workflow.WorkflowNode node, WorkflowExecutionContext context) {
        if (context.getEvent() instanceof SlashCommandInteractionEvent slashEvent) {
            // Check if already acknowledged
            if (slashEvent.isAcknowledged()) {
                return;
            }
            
            // Check node config for deferredReply
            Map<String, Object> nodeData = node.getData();
            if (nodeData != null) {
                Object deferredReplyObj = nodeData.get("deferredReply");
                boolean shouldDefer = false;
                
                if (deferredReplyObj instanceof Boolean) {
                    shouldDefer = (Boolean) deferredReplyObj;
                } else if (deferredReplyObj instanceof String) {
                    shouldDefer = Boolean.parseBoolean((String) deferredReplyObj);
                }
                
                if (shouldDefer) {
                    context.log("Deferring reply for command_start");
                    slashEvent.deferReply().queue(hook -> {
                        context.setHook(hook);
                        context.setDeferredReply(true);
                    });
                }
            }
        }
    }
    
    /**
     * Executes a regular block (non-control-flow).
     * Delegates to WorkflowBlockRegistry for actual execution.
     */
    private void executeBlock(Workflow.WorkflowNode node, WorkflowExecutionContext context) {
        String blockType = node.getType();
        Map<String, Object> nodeData = node.getData() != null ? node.getData() : new HashMap<>();
        
        long blockStartTime = System.currentTimeMillis();
        context.log("Executing block: " + blockType + " (id: " + node.getId() + ")");
        
        // Get handler from registry
        WorkflowBlockRegistry registry = WorkflowBlockRegistry.getInstance();
        WorkflowBlockRegistry.BlockHandler handler = registry.getHandler(blockType);
        
        if (handler == null) {
            String errorMsg = "No handler found for block type: " + blockType;
            IllegalArgumentException exception = new IllegalArgumentException(errorMsg);
            context.log("Error: " + errorMsg);
            WorkflowErrorHandler.handleError(context, exception, node.getId());
            return;
        }
        
        try {
            // Set current block ID in context for error reporting
            context.setCurrentBlockId(node.getId());
            WorkflowBlockCapabilities.enforceForExecution(blockType, nodeData, context);
            
            // Execute the block handler
            Map<String, Object> outputs = handler.execute(nodeData, context);
            
            // Store outputs in context for edge connections
            if (outputs != null) {
                for (Map.Entry<String, Object> entry : outputs.entrySet()) {
                    context.setNodeOutput(node.getId(), entry.getKey(), entry.getValue());
                }
            }
            
            // Extract template renderings from context if available
            Map<String, WorkflowExecutionLog.TemplateRendering> templateRenderings = context.getTemplateRenderings();
            
            // Log successful block execution
            long blockEndTime = System.currentTimeMillis();
            context.logBlockExecution(node.getId(), blockType, nodeData, outputs, templateRenderings, blockStartTime, blockEndTime, "success", null);
            
            // Clear template renderings after logging
            context.clearTemplateRenderings();
            
        } catch (Exception e) {
            // Extract template renderings even on error
            Map<String, WorkflowExecutionLog.TemplateRendering> templateRenderings = context.getTemplateRenderings();
            
            long blockEndTime = System.currentTimeMillis();
            context.logBlockExecution(node.getId(), blockType, nodeData, null, templateRenderings, blockStartTime, blockEndTime, "error", e.getMessage());
            
            // Clear template renderings after logging
            context.clearTemplateRenderings();
            
            WorkflowErrorHandler.handleError(context, e, node.getId());
        }
    }
    
    /**
     * Converts an object to an iterable list.
     */
    private List<Object> convertToIterable(Object collection) {
        if (collection == null) {
            return Collections.emptyList();
        }
        
        if (collection instanceof List<?>) {
            @SuppressWarnings("unchecked")
            List<Object> result = (List<Object>) collection;
            return result;
        }
        
        if (collection instanceof Collection) {
            return new ArrayList<>((Collection<?>) collection);
        }
        
        if (collection instanceof Object[]) {
            return Arrays.asList((Object[]) collection);
        }
        
        // For other types, wrap in a single-item list
        return Collections.singletonList(collection);
    }
    
    /**
     * Evaluates a condition (Liquid template) to a boolean.
     */
    private boolean evaluateCondition(Object condition, WorkflowExecutionContext context) {
        if (condition == null) {
            return false;
        }
        
        if (condition instanceof Boolean) {
            return (Boolean) condition;
        }
        
        if (condition instanceof String) {
            String conditionStr = ((String) condition).trim();
            if (conditionStr.isEmpty()) {
                return false;
            }
            
            // Evaluate using Liquid template engine
            try {
                LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
                Map<String, Object> templateContext = engine.buildContext(context);
                String rendered = engine.render(conditionStr, templateContext);
                
                // Parse the rendered result as boolean
                // Liquid templates should output "true" or "false" as strings, or boolean values
                String renderedTrimmed = rendered.trim().toLowerCase();
                if ("true".equals(renderedTrimmed) || "1".equals(renderedTrimmed)) {
                    return true;
                } else if ("false".equals(renderedTrimmed) || "0".equals(renderedTrimmed) || renderedTrimmed.isEmpty()) {
                    return false;
                }
                
                // If it's not a clear boolean, check if it's non-empty (truthy)
                return !renderedTrimmed.isEmpty();
            } catch (Exception e) {
                context.logError("Error evaluating condition: " + conditionStr, e);
                return false;
            }
        }
        
        // For other types, convert to boolean
        return condition != null;
    }
}
