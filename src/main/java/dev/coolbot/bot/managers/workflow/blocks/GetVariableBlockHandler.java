package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Handler for the "get_variable" block type.
 * Gets a variable value and makes it available as output.
 * 
 * Scope is automatically inferred by checking scopes in order:
 * 1. Loop scope (if currently in a loop)
 * 2. Workflow scope
 * 3. Global scope
 * 
 * No scope configuration is needed - the variable is found in the first scope that contains it.
 */
public class GetVariableBlockHandler {
    
    public static void register(WorkflowBlockRegistry registry) {
        // Register handler
        registry.registerBlock("get_variable", GetVariableBlockHandler::execute);
        
        // Register definition
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "get_variable",
            "get_variable",
            "Get Variable",
            "Variables",
            "Get a variable value and output it",
            "#8B5CF6", // Variables - Purple
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("name", "string", "Variable Name", "The name of the variable to get", true)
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
                context.logError("Get variable block missing 'name' field");
                return outputs;
            }
            String variableName = nameObj.toString();
            
            // Get variable value (checks all scopes: loop -> workflow -> global)
            Object value = context.getVariable(variableName);
            
            // If not found, use default value if provided
            if (value == null) {
                Object defaultObj = nodeData.get("default");
                if (defaultObj != null) {
                    value = defaultObj;
                }
            }
            
            outputs.put("value", value);
            outputs.put("flow_out", true);
            
        } catch (Exception e) {
            context.logError("Error in get_variable block", e);
            throw e;
        }
        
        return outputs;
    }
}

