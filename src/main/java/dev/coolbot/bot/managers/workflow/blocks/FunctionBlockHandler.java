package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Handler for the "function" block type.
 * Executes Liquid template expressions and returns the result.
 */
public class FunctionBlockHandler {
    
    public static void register(WorkflowBlockRegistry registry) {
        // Register handler
        registry.registerBlock("function", FunctionBlockHandler::execute);
        
        // Register definition
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "function",
            "function",
            "Function",
            "Variables",
            "Execute a Liquid template expression and return the result",
            "#8B5CF6", // Variables - Purple
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("expression", "template", "Expression", "Liquid template expression to execute", true)
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("result", "object", "Result"),
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        );
        registry.registerBlockDefinition(definition);
    }
    
    private static Map<String, Object> execute(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        
        // Get the template expression from node data
        Object templateObj = nodeData.get("expression");
        if (templateObj == null) {
            context.logError("Function block missing 'expression' field");
            return outputs;
        }
        
        String template = templateObj.toString();
        
        // Build template context
        LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
        Map<String, Object> templateContext = engine.buildContext(context);
        
        // Render the template
        String result = engine.render(template, templateContext);
        
        // Record template rendering for logging
        context.recordTemplateRendering("expression", template, result);
        
        // Store result in output
        outputs.put("result", result);
        outputs.put("flow_out", true); // Flow output for execution continuation
        
        return outputs;
    }
}

