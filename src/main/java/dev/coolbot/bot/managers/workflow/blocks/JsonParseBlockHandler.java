package dev.coolbot.bot.managers.workflow.blocks;

import com.google.gson.Gson;
import com.jayway.jsonpath.JsonPath;
import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import dev.coolbot.bot.utils.GsonUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Handler for the "json_parse" block type.
 * Parses JSON strings into objects and extracts values using JSONPath expressions.
 */
public class JsonParseBlockHandler {
    
    private static final Gson gson = GsonUtils.getGson();
    
    public static void register(WorkflowBlockRegistry registry) {
        // Register handler
        registry.registerBlock("json_parse", JsonParseBlockHandler::execute);
        
        // Definition is already registered in WorkflowBlockRegistry.registerJsonParseBlock()
        // Just need to register the handler
    }
    
    @SuppressWarnings("unchecked")
    private static Map<String, Object> execute(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        
        try {
            LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
            Map<String, Object> templateContext = engine.buildContext(context);
            
            // Get JSON string (support both 'json' and 'json_object' field names)
            Object jsonObj = nodeData.get("json");
            if (jsonObj == null) {
                jsonObj = nodeData.get("json_object");
            }
            if (jsonObj == null) {
                context.logError("JSON parse block missing 'json' or 'json_object' field");
                outputs.put("is_valid", false);
                outputs.put("error", "JSON string is required");
                return outputs;
            }
            
            // Render template if it contains Liquid syntax
            String jsonString = jsonObj.toString();
            jsonString = engine.render(jsonString, templateContext);
            
            if (jsonString == null || jsonString.trim().isEmpty()) {
                context.logError("JSON parse block: JSON string is empty");
                outputs.put("is_valid", false);
                outputs.put("error", "JSON string is empty");
                return outputs;
            }
            
            // Parse JSON using JSONPath library
            Object document = com.jayway.jsonpath.Configuration.defaultConfiguration()
                .jsonProvider().parse(jsonString);
            
            // Set is_valid to true since we successfully parsed
            outputs.put("is_valid", true);
            outputs.put("error", null);
            
            // Extract dynamic outputs based on JSONPath expressions
            Object dynamicOutputsObj = nodeData.get("dynamicOutputs");
            if (dynamicOutputsObj instanceof List) {
                List<Map<String, Object>> dynamicOutputs = (List<Map<String, Object>>) dynamicOutputsObj;
                if (dynamicOutputs != null) {
                    for (Map<String, Object> output : dynamicOutputs) {
                        String outputName = (String) output.get("name");
                        String jsonPath = (String) output.get("jsonPath");
                        String dataType = (String) output.get("dataType"); // Get dataType if specified
                        
                        if (outputName != null && jsonPath != null && !jsonPath.trim().isEmpty()) {
                            try {
                                Object result = JsonPath.read(document, jsonPath);
                                
                                // Convert result based on dataType if specified
                                Object convertedResult = null;
                                if (result != null && dataType != null) {
                                    try {
                                        switch (dataType.toLowerCase()) {
                                            case "number":
                                            case "integer":
                                                // Try to convert to number
                                                if (result instanceof Number) {
                                                    convertedResult = result;
                                                } else if (result instanceof String) {
                                                    String str = ((String) result).trim();
                                                    if (dataType.equals("integer")) {
                                                        convertedResult = Long.parseLong(str);
                                                    } else {
                                                        // Try integer first, then double
                                                        if (str.contains(".") || str.contains("e") || str.contains("E")) {
                                                            convertedResult = Double.parseDouble(str);
                                                        } else {
                                                            convertedResult = Long.parseLong(str);
                                                        }
                                                    }
                                                } else {
                                                    // Fallback: try to parse as string
                                                    String str = result.toString().trim();
                                                    if (dataType.equals("integer")) {
                                                        convertedResult = Long.parseLong(str);
                                                    } else {
                                                        if (str.contains(".") || str.contains("e") || str.contains("E")) {
                                                            convertedResult = Double.parseDouble(str);
                                                        } else {
                                                            convertedResult = Long.parseLong(str);
                                                        }
                                                    }
                                                }
                                                break;
                                            case "boolean":
                                                if (result instanceof Boolean) {
                                                    convertedResult = result;
                                                } else if (result instanceof String) {
                                                    convertedResult = Boolean.parseBoolean((String) result);
                                                } else {
                                                    convertedResult = Boolean.parseBoolean(result.toString());
                                                }
                                                break;
                                            case "string":
                                                convertedResult = result.toString();
                                                break;
                                            case "object":
                                            case "array":
                                                // Keep as-is for objects and arrays
                                                convertedResult = result;
                                                break;
                                            default:
                                                // Unknown dataType, convert to string as fallback
                                                convertedResult = result.toString();
                                                break;
                                        }
                                    } catch (NumberFormatException e) {
                                        // Conversion failed, log warning but use original value as string
                                        context.log("Warning: Failed to convert '" + outputName + "' to " + dataType + ", using as string: " + e.getMessage());
                                        convertedResult = result.toString();
                                    }
                                } else {
                                    // No dataType specified or result is null, convert to string for backward compatibility
                                    convertedResult = result != null ? result.toString() : null;
                                }
                                
                                outputs.put(outputName, convertedResult);
                                context.log("Dynamic output '" + outputName + "' = " + convertedResult + " (type: " + (convertedResult != null ? convertedResult.getClass().getSimpleName() : "null") + ")");
                            } catch (com.jayway.jsonpath.JsonPathException e) {
                                String errorMsg = e != null ? e.getMessage() : "Unknown JSONPath error";
                                context.logError("JSONPath error for '" + outputName + "': " + errorMsg);
                                outputs.put(outputName, null);
                            }
                        }
                    }
                }
            }
            
            // Also provide parsed object for backward compatibility
            Object parsed = gson.fromJson(jsonString, Object.class);
            outputs.put("parsed", parsed);
            outputs.put("flow_out", true);
            
            context.log("JSON parsed successfully");
            
        } catch (com.jayway.jsonpath.JsonPathException e) {
            String errorMsg = e != null && e.getMessage() != null ? e.getMessage() : "Unknown JSONPath error";
            context.logError("JSONPath error: " + errorMsg, e);
            outputs.put("is_valid", false);
            outputs.put("error", "Invalid JSON: " + errorMsg);
            // Don't throw - JSON parse errors are non-fatal, workflow can continue
        } catch (Exception e) {
            String errorMsg = e != null && e.getMessage() != null ? e.getMessage() : "Unknown error";
            context.logError("Error parsing JSON: " + errorMsg, e);
            outputs.put("is_valid", false);
            outputs.put("error", "Error parsing JSON: " + errorMsg);
            // Don't throw - JSON parse errors are non-fatal, workflow can continue
        }
        
        return outputs;
    }
}

