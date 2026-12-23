package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.managers.workflow.GlobalVariableService;
import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Handler for the "set_variable" block type.
 * Sets a workflow variable to a value (can be from template).
 */
public class SetVariableBlockHandler {
    
    public static void register(WorkflowBlockRegistry registry) {
        // Register handler
        registry.registerBlock("set_variable", SetVariableBlockHandler::execute);
        
        // Register definition
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "set_variable",
            "set_variable",
            "Set Variable",
            "Variables",
            "Set a workflow or global variable to a value",
            "#8B5CF6", // Variables - Purple
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("name", "string", "Variable Name", "The name of the variable to set", true),
                new WorkflowBlockDefinition.BlockInput("value", "template", "Value", "The value to set (supports Liquid templates)", true),
                new WorkflowBlockDefinition.BlockInput("scope", "string", "Scope", "Variable scope (workflow, global, or loop)", false, "workflow", Arrays.asList(
                    new WorkflowBlockDefinition.Option("Workflow", "workflow"),
                    new WorkflowBlockDefinition.Option("Global", "global"),
                    new WorkflowBlockDefinition.Option("Loop", "loop")
                ))
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("value", "object", "Value"),
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        );
        registry.registerBlockDefinition(definition);
    }
    
    private static Map<String, Object> execute(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        
        try {
            // Get variable name
            Object nameObj = nodeData.get("name");
            if (nameObj == null) {
                context.logError("Set variable block missing 'name' field");
                return outputs;
            }
            String variableName = nameObj.toString();
            
            // Get value (can be template or literal)
            Object valueObj = nodeData.get("value");
            Object value = null;
            
            if (valueObj != null) {
                String valueStr = valueObj.toString();
                
                // Check if it's a template (contains {{ or {%)
                LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
                if (engine.isTemplate(valueStr)) {
                    // Render template
                    Map<String, Object> templateContext = engine.buildContext(context);
                    String rendered = engine.render(valueStr, templateContext);
                    value = rendered;
                    context.recordTemplateRendering("value", valueStr, rendered);
                } else {
                    // Use literal value
                    value = valueObj;
                }
            }
            
            // Get scope (workflow, global, loop)
            Object scopeObj = nodeData.get("scope");
            String scope = scopeObj != null ? scopeObj.toString() : "workflow";
            
            // Set variable based on scope
            switch (scope.toLowerCase()) {
                case "global":
                    // For global variables, persist to database
                    String guildId = context.getGuildId();
                    if (guildId != null) {
                        GlobalVariableService variableService = new GlobalVariableService();
                        String userId = context.getUserId(); // Can be null for scheduled workflows
                        variableService.saveOrUpdateGlobalVariable(guildId, variableName, value, userId);
                        // Also update in-memory context for current execution
                        context.setGlobalVariable(variableName, value);
                    } else {
                        context.logError("Cannot persist global variable: Guild ID is null");
                        // Still set in memory for current execution
                        context.setGlobalVariable(variableName, value);
                    }
                    break;
                case "workflow":
                default:
                    context.setVariable(variableName, value);
                    break;
                case "loop":
                    // Loop variables are set in the current loop scope
                    context.setLoopVariable(variableName, value);
                    break;
            }
            
            outputs.put("value", value);
            outputs.put("flow_out", true);
            
        } catch (Exception e) {
            context.logError("Error in set_variable block", e);
            throw e;
        }
        
        return outputs;
    }
}

