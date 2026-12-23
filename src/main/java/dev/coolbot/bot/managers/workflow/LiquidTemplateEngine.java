package dev.coolbot.bot.managers.workflow;

import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.managers.workflow.data.LazyRosterMap;
import dev.coolbot.bot.managers.workflow.data.WorkflowDataAccessService;
import dev.coolbot.bot.utils.Log;
import liqp.Template;
import liqp.TemplateParser;
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent;
import net.dv8tion.jda.api.interactions.modals.ModalMapping;

import java.util.*;
import java.util.stream.Collectors;


/**
 * Liquid template engine wrapper for workflow templating.
 * Uses liqp library (nl.big-o:liqp:0.9.1.3) for Liquid template rendering.
 */
public class LiquidTemplateEngine {
    
    private static LiquidTemplateEngine instance;
    
    private LiquidTemplateEngine() {
        // Liqp is initialized lazily when templates are created
    }
    
    public static synchronized LiquidTemplateEngine getInstance() {
        if (instance == null) {
            instance = new LiquidTemplateEngine();
        }
        return instance;
    }
    
    /**
     * Renders a Liquid template with the given context.
     * 
     * @param template The Liquid template string
     * @param context The template context (variables, objects, etc.)
     * @return The rendered string
     * @throws RuntimeException if template rendering fails
     */
    public String render(String template, Map<String, Object> context) {
        return render(template, context, null, null);
    }
    
    /**
     * Renders a Liquid template with the given context, including block/field context for better error messages.
     * 
     * @param template The Liquid template string
     * @param context The template context (variables, objects, etc.)
     * @param blockId Optional block ID for error context
     * @param fieldName Optional field name for error context
     * @return The rendered string
     * @throws RuntimeException if template rendering fails (wrapped with context)
     */
    public String render(String template, Map<String, Object> context, String blockId, String fieldName) {
        if (template == null || template.trim().isEmpty()) {
            return "";
        }
        
        if (context == null) {
            context = new HashMap<>();
        }
        
        try {
            // Convert context to JSON-compatible format for liqp
            Map<String, Object> jsonContext = convertToJsonCompatible(context);
            
            // Parse and render template using liqp
            TemplateParser parser = TemplateParser.DEFAULT;
            Template liqpTemplate = parser.parse(template);
            String rendered = liqpTemplate.render(jsonContext);
            
            return rendered != null ? rendered : "";
        } catch (ClassCastException e) {
            // Handle ClassCastException (e.g., Double cannot be cast to String)
            // This can happen when liqp tries to access nested values incorrectly
            if (e.getMessage() != null && e.getMessage().contains("cannot be cast")) {
                // Try converting all Number values to strings in the context
                Map<String, Object> stringContext = convertNumbersToStrings(context);
                Map<String, Object> jsonContext = convertToJsonCompatible(stringContext);
                
                try {
                    TemplateParser parser = TemplateParser.DEFAULT;
                    Template liqpTemplate = parser.parse(template);
                    String rendered = liqpTemplate.render(jsonContext);
                    if (rendered != null) {
                        Log.debug("Template rendering succeeded after converting numbers to strings");
                        return rendered;
                    }
                } catch (Exception retryException) {
                    // Fall through to error reporting
                    Log.debug("Retry with string conversion failed: " + retryException.getMessage());
                }
            }
            // Re-throw as RuntimeException with context
            String errorContext = "";
            if (blockId != null && fieldName != null) {
                errorContext = String.format(" in block '%s', field '%s'", blockId, fieldName);
            }
            String detailedMsg = String.format(
                "Template rendering error%s: %s. Template: %s",
                errorContext, 
                e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName(),
                template.length() > 100 ? template.substring(0, 100) + "..." : template
            );
            Log.error("Error rendering Liquid template" + errorContext + ": " + e.getMessage(), e);
            throw new RuntimeException(detailedMsg, e);
        } catch (Exception e) {
            String errorMessage = e.getMessage();
            
            // Try automatic type conversion for conversion errors
            if (errorMessage != null && errorMessage.contains("Conversion")) {
                try {
                    // Attempt to auto-convert string values that look like numbers/booleans
                    Map<String, Object> convertedContext = attemptAutoTypeConversion(context);
                    
                    // Retry with converted context
                    Map<String, Object> jsonContext = convertToJsonCompatible(convertedContext);
                    TemplateParser parser = TemplateParser.DEFAULT;
                    Template liqpTemplate = parser.parse(template);
                    String rendered = liqpTemplate.render(jsonContext);
                    
                    if (rendered != null) {
                        Log.debug("Template rendering succeeded after automatic type conversion");
                        return rendered;
                    }
                } catch (Exception retryException) {
                    // Auto-conversion failed, fall through to error reporting
                    Log.debug("Automatic type conversion retry failed: " + retryException.getMessage());
                }
            }
            
            // Build detailed error message with context
            String errorContext = "";
            if (blockId != null && fieldName != null) {
                errorContext = String.format(" in block '%s', field '%s'", blockId, fieldName);
            } else if (blockId != null) {
                errorContext = String.format(" in block '%s'", blockId);
            }
            
            if (errorMessage != null && errorMessage.contains("Conversion")) {
                String detailedMsg = String.format(
                    "Template rendering error%s: Unable to convert a value. This usually means a variable is null or the wrong type " +
                    "(e.g., trying to use a filter like 'round' on a null or non-numeric value). " +
                    "Check your template expressions and ensure values exist before applying filters.",
                    errorContext
                );
                Log.error("Error rendering Liquid template" + errorContext + ": " + errorMessage, e);
                throw new RuntimeException(detailedMsg, e);
            }
            
            // Generic template error
            String detailedMsg = String.format(
                "Template rendering error%s: %s. Template: %s",
                errorContext, 
                errorMessage != null ? errorMessage : e.getClass().getSimpleName(),
                template.length() > 100 ? template.substring(0, 100) + "..." : template
            );
            Log.error("Error rendering Liquid template" + errorContext, e);
            throw new RuntimeException(detailedMsg, e);
        }
    }
    
    /**
     * Checks if a string contains Liquid template syntax.
     * 
     * @param value The string to check
     * @return true if the string contains {{ or {% syntax
     */
    public boolean isTemplate(String value) {
        if (value == null || value.trim().isEmpty()) {
            return false;
        }
        return value.contains("{{") || value.contains("{%");
    }
    
    /**
     * Extracts the problematic variable name from the template and error message.
     * Tries to identify which variable in the template is causing the conversion error.
     * Looks for variables that use numeric filters (like round) but have non-numeric values.
     */
    private String extractProblematicVariable(String template, String errorMessage, Map<String, Object> context) {
        // Look for variables in the template that use numeric filters
        // Pattern: {{variable_name | round: 2}} or {{variable_name | round}}
        java.util.regex.Pattern varPattern = java.util.regex.Pattern.compile("\\{\\{([^|}\\s]+)\\s*\\|\\s*(round|abs|ceil|floor|plus|minus|times|divided_by|modulo)");
        java.util.regex.Matcher matcher = varPattern.matcher(template);
        
        // First, check variables that use numeric filters
        while (matcher.find()) {
            String varPath = matcher.group(1).trim();
            Object value = getNestedValue(context, varPath);
            
            if (value == null) {
                // Null value with numeric filter - definitely the problem
                return varPath;
            } else if (value instanceof String) {
                String strValue = ((String) value).trim();
                // If it's a string (even if it looks numeric), it might be the problem
                // But only if it's not empty and not already a valid number format
                if (!strValue.isEmpty() && !strValue.matches("^-?\\d+(\\.\\d+)?([eE][+-]?\\d+)?$")) {
                    // String that doesn't look numeric - likely the problem
                    return varPath;
                } else if (strValue.matches("^-?\\d+(\\.\\d+)?([eE][+-]?\\d+)?$")) {
                    // String that looks numeric - might still be the problem (type mismatch)
                    return varPath;
                }
            } else if (!(value instanceof Number)) {
                // Non-numeric, non-string value with numeric filter
                return varPath;
            }
        }
        
        // If no numeric filter variables found, check all variables for string values that should be numbers
        varPattern = java.util.regex.Pattern.compile("\\{\\{([^|}\\s]+)");
        matcher = varPattern.matcher(template);
        
        while (matcher.find()) {
            String varPath = matcher.group(1).trim();
            Object value = getNestedValue(context, varPath);
            if (value instanceof String) {
                String strValue = ((String) value).trim();
                // If it's a string that looks numeric, it might be causing type issues
                if (strValue.matches("^-?\\d+(\\.\\d+)?([eE][+-]?\\d+)?$")) {
                    return varPath;
                }
            } else if (value == null) {
                return varPath;
            }
        }
        
        return null;
    }
    
    /**
     * Extracts a value from error message patterns like "Conversion = 'value'"
     */
    private String extractValueFromErrorMessage(String errorMessage) {
        if (errorMessage == null) return null;
        
        // Pattern: Conversion = 'value' or Conversion = "value"
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("Conversion\\s*=\\s*['\"]([^'\"]*)['\"]");
        java.util.regex.Matcher matcher = pattern.matcher(errorMessage);
        if (matcher.find()) {
            return matcher.group(1);
        }
        
        // Pattern: Conversion = value (without quotes)
        pattern = java.util.regex.Pattern.compile("Conversion\\s*=\\s*(\\S+)");
        matcher = pattern.matcher(errorMessage);
        if (matcher.find()) {
            return matcher.group(1);
        }
        
        return null;
    }
    
    /**
     * Extracts a relevant snippet of the template showing the problematic variable.
     */
    private String extractRelevantTemplateSnippet(String template, String varName) {
        if (varName == null || template == null) {
            return template != null && template.length() > 100 ? template.substring(0, 100) + "..." : template;
        }
        
        // Find the position of the variable in the template
        int varIndex = template.indexOf(varName);
        if (varIndex >= 0) {
            // Extract 50 chars before and 100 chars after
            int start = Math.max(0, varIndex - 50);
            int end = Math.min(template.length(), varIndex + varName.length() + 100);
            String snippet = template.substring(start, end);
            if (start > 0) snippet = "..." + snippet;
            if (end < template.length()) snippet = snippet + "...";
            return snippet;
        }
        
        return template.length() > 150 ? template.substring(0, 150) + "..." : template;
    }
    
    /**
     * Gets a nested value from a map using dot notation (e.g., "command_start.symbol")
     */
    private Object getNestedValue(Map<String, Object> context, String path) {
        if (path == null || path.isEmpty()) return null;
        
        String[] parts = path.split("\\.");
        Object current = context;
        
        for (String part : parts) {
            if (current instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> map = (Map<String, Object>) current;
                current = map.get(part);
                if (current == null) return null;
            } else {
                return null;
            }
        }
        
        return current;
    }
    
    /**
     * Attempts to automatically convert string values in the context to appropriate types.
     * This helps handle cases where values come in as strings but need to be numbers/booleans.
     * 
     * @param context The original context
     * @return A new context with auto-converted values
     */
    private Map<String, Object> attemptAutoTypeConversion(Map<String, Object> context) {
        Map<String, Object> converted = new HashMap<>();
        for (Map.Entry<String, Object> entry : context.entrySet()) {
            Object value = entry.getValue();
            String key = entry.getKey();
            
            if (value instanceof Map) {
                // Recursively convert nested maps
                @SuppressWarnings("unchecked")
                Map<String, Object> nestedMap = (Map<String, Object>) value;
                converted.put(key, attemptAutoTypeConversion(nestedMap));
            } else if (value instanceof String) {
                // Try to convert string values that look like numbers or booleans
                String str = (String) value;
                str = str.trim();
                
                if (str.isEmpty()) {
                    converted.put(key, value);
                } else if (str.equalsIgnoreCase("true") || str.equalsIgnoreCase("false")) {
                    // Convert boolean strings
                    converted.put(key, Boolean.parseBoolean(str));
                } else {
                    // Try to parse as number
                    try {
                        // Check if it looks like a number (contains digits and optionally decimal point, minus sign)
                        if (str.matches("^-?\\d+(\\.\\d+)?([eE][+-]?\\d+)?$")) {
                            if (str.contains(".") || str.contains("e") || str.contains("E")) {
                                // Try double first
                                converted.put(key, Double.parseDouble(str));
                            } else {
                                // Try long (integer)
                                converted.put(key, Long.parseLong(str));
                            }
                        } else {
                            // Doesn't look like a number, keep as string
                            converted.put(key, value);
                        }
                    } catch (NumberFormatException ex) {
                        // Not a valid number, keep as string
                        converted.put(key, value);
                    }
                }
            } else {
                // Already the right type, keep as-is
                converted.put(key, value);
            }
        }
        return converted;
    }
    
    /**
     * Converts all Number values in the context to strings.
     * Used as a fallback when liqp has casting issues with numeric types.
     */
    private Map<String, Object> convertNumbersToStrings(Map<String, Object> context) {
        Map<String, Object> result = new HashMap<>();
        for (Map.Entry<String, Object> entry : context.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> nestedMap = (Map<String, Object>) value;
                result.put(entry.getKey(), convertNumbersToStrings(nestedMap));
            } else if (value instanceof Number) {
                // Convert numbers to strings
                result.put(entry.getKey(), value.toString());
            } else if (value instanceof List) {
                @SuppressWarnings("unchecked")
                List<Object> list = (List<Object>) value;
                List<Object> convertedList = new ArrayList<>();
                for (Object item : list) {
                    if (item instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> nestedMap = (Map<String, Object>) item;
                        convertedList.add(convertNumbersToStrings(nestedMap));
                    } else if (item instanceof Number) {
                        convertedList.add(item.toString());
                    } else {
                        convertedList.add(item);
                    }
                }
                result.put(entry.getKey(), convertedList);
            } else {
                result.put(entry.getKey(), value);
            }
        }
        return result;
    }
    
    /**
     * Converts a context map to JSON-compatible format for liqp.
     * Handles nested maps and ensures all values are JSON-serializable.
     * Converts Number types to strings to avoid ClassCastException when liqp tries to output them.
     * This allows numeric filters (like round) to still work by parsing the string back to a number.
     */
    private Map<String, Object> convertToJsonCompatible(Map<String, Object> context) {
        Map<String, Object> result = new HashMap<>();
        for (Map.Entry<String, Object> entry : context.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof Map) {
                // Recursively convert nested maps
                @SuppressWarnings("unchecked")
                Map<String, Object> nestedMap = (Map<String, Object>) value;
                result.put(entry.getKey(), convertToJsonCompatible(nestedMap));
            } else if (value instanceof Number) {
                // Convert Number types to strings to avoid ClassCastException
                // liqp can parse string numbers for numeric operations (like round filter)
                // This prevents "Double cannot be cast to String" errors
                result.put(entry.getKey(), value.toString());
            } else if (value instanceof List) {
                // Recursively convert lists
                @SuppressWarnings("unchecked")
                List<Object> list = (List<Object>) value;
                List<Object> convertedList = new ArrayList<>();
                for (Object item : list) {
                    if (item instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> nestedMap = (Map<String, Object>) item;
                        convertedList.add(convertToJsonCompatible(nestedMap));
                    } else if (item instanceof Number) {
                        // Convert numbers in lists to strings
                        convertedList.add(item.toString());
                    } else {
                        convertedList.add(item);
                    }
                }
                result.put(entry.getKey(), convertedList);
            } else {
                // Primitives, strings, booleans are fine as-is
                result.put(entry.getKey(), value);
            }
        }
        return result;
    }
    
    /**
     * Fallback render method for when liqp fails.
     * Provides basic variable substitution.
     */
    private String fallbackRender(String template, Map<String, Object> context) {
        String result = template;
        for (Map.Entry<String, Object> entry : context.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            result = result.replace("{{ " + key + " }}", String.valueOf(value));
            result = result.replace("{{" + key + "}}", String.valueOf(value));
        }
        return result;
    }
    
    /**
     * Validates a Liquid template syntax.
     * 
     * @param template The Liquid template string
     * @return true if template is valid, false otherwise
     */
    public boolean validate(String template) {
        if (template == null || template.trim().isEmpty()) {
            return true; // Empty template is valid
        }
        
        try {
            // Try to parse the template using liqp
            TemplateParser parser = TemplateParser.DEFAULT;
            parser.parse(template);
            return true;
        } catch (Exception e) {
            Log.debug("Template validation failed: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Builds a template context from the workflow execution context.
     * Registers all available data: user, guild, channel, analytics, config, roster, economy, vars, global, loop.
     * 
     * @param workflowContext The workflow execution context
     * @return A map suitable for Liquid template rendering
     */
    public Map<String, Object> buildContext(WorkflowExecutionContext workflowContext) {
        Map<String, Object> context = new HashMap<>();
        
        // Discord context
        if (workflowContext.getUser() != null) {
            Map<String, Object> user = new HashMap<>();
            user.put("id", workflowContext.getUserId());
            user.put("name", workflowContext.getUser().getName());
            user.put("mention", workflowContext.getUser().getAsMention());
            context.put("user", user);
        }
        
        if (workflowContext.getGuild() != null) {
            Map<String, Object> guild = new HashMap<>();
            guild.put("id", workflowContext.getGuildId());
            guild.put("name", workflowContext.getGuild().getName());
            context.put("guild", guild);
        }
        
        if (workflowContext.getChannel() != null) {
            Map<String, Object> channel = new HashMap<>();
            channel.put("id", workflowContext.getChannelId());
            channel.put("name", workflowContext.getChannel().getName());
            // Add mention string for channels
            if (workflowContext.getChannel() instanceof net.dv8tion.jda.api.entities.channel.middleman.GuildChannel) {
                channel.put("mention", ((net.dv8tion.jda.api.entities.channel.middleman.GuildChannel) workflowContext.getChannel()).getAsMention());
            } else {
                channel.put("mention", "<#" + workflowContext.getChannelId() + ">");
            }
            context.put("channel", channel);
        }
        
        // Variables (workflow scope - includes loop variables if in loop)
        // Variables are accessed via vars.name in templates
        Map<String, Object> vars = new HashMap<>(workflowContext.getWorkflowVariables());
        context.put("vars", vars);
        
        // Global variables (already loaded in context)
        Map<String, Object> global = new HashMap<>(workflowContext.getGlobalVariables());
        context.put("global", global);
        
        // Data access services
        WorkflowDataAccessService dataService = new WorkflowDataAccessService();
        
        // Analytics data
        Map<String, Object> analytics = dataService.buildAnalyticsContext(
            workflowContext.getGuildId(), workflowContext.getUserId(), workflowContext.getGuildManager());
        context.put("analytics", analytics);
        
        // Server config
        Map<String, Object> serverConfig = dataService.buildServerConfigContext(
            workflowContext.getGuildId());
        context.put("server_config", serverConfig);
        
        // Roster data - accessed by ID in templates like {{ roster[roster_id].name }}
        // Uses lazy-loading map that fetches rosters on-demand
        // Also supports nested access like {{ roster[global.sys_next_scheduled_roster_id].name }}
        LazyRosterMap rosterMap = new LazyRosterMap(workflowContext.getGuildId(), dataService);
        context.put("roster", rosterMap);
        
        // Roster arrays for iteration (templates, drafts, linked rosters)
        Map<String, List<Map<String, Object>>> rosterArrays = dataService.buildRosterArrays(workflowContext.getGuildId());
        context.put("rosters", rosterArrays);
        
        // Economy data
        Map<String, Object> economy = dataService.buildEconomyContext(
            workflowContext.getGuildId(), workflowContext.getUserId());
        context.put("economy", economy);
        
        // Loop variables (if in loop)
        if (workflowContext.getCurrentLoopState() != null) {
            WorkflowExecutionContext.LoopIterationState loopState = workflowContext.getCurrentLoopState();
            Map<String, Object> loop = new HashMap<>();
            loop.put("item", loopState.getItem());
            loop.put("index", loopState.getIndex());
            loop.put("index0", loopState.getIndex0());
            loop.put("first", loopState.isFirst());
            loop.put("last", loopState.isLast());
            loop.put("length", loopState.getLength());
            context.put("loop", loop);
        }
        
        // Add node outputs and start node data to context using template IDs
        // This allows templates like {{command_start.user}} or {{api_request_2.response}}
        // 
        // IMPORTANT: ALL outputs from ALL previously executed blocks are available in the template context.
        // This means if you have a "get_var" block feeding a "function" block, then a "send_message" block,
        // you can use outputs from BOTH the get_var and send_message blocks in subsequent blocks.
        // Outputs are available via template IDs like {{get_variable.value}} or {{send_message.message_id}}
        Workflow workflow = workflowContext.getWorkflow();
        if (workflow != null && workflow.getNodes() != null) {
            // Generate template ID mapping (nodeId -> templateId like "command_start", "api_request_2")
            Map<String, String> nodeIdToTemplateId = generateTemplateIdMapping(workflow.getNodes());
            
            // Add all node outputs from ALL previously executed blocks using template IDs
            // This includes outputs from blocks that may not be directly connected via edges
            Map<String, Map<String, Object>> allNodeOutputs = workflowContext.getAllNodeOutputs();
            for (Map.Entry<String, Map<String, Object>> nodeOutputs : allNodeOutputs.entrySet()) {
                String nodeId = nodeOutputs.getKey();
                String templateId = nodeIdToTemplateId.get(nodeId);
                if (templateId != null) {
                    context.put(templateId, nodeOutputs.getValue());
                }
            }
            
            // Add start node data using template IDs
            for (Workflow.WorkflowNode node : workflow.getNodes()) {
                String nodeType = node.getType();
                String templateId = nodeIdToTemplateId.get(node.getId());
                
                // Check if this is a start node
                if (templateId != null && ("command_start".equals(nodeType) || 
                    "button_start".equals(nodeType) || 
                    "select_start".equals(nodeType) || 
                    "modal_start".equals(nodeType) ||
                    "context_menu_start".equals(nodeType) ||
                    "scheduled_start".equals(nodeType) ||
                    "message_content_start".equals(nodeType) ||
                    "guild_join_start".equals(nodeType))) {
                    
                    Map<String, Object> startNodeData = new HashMap<>();
                    
                    // Add basic node data
                    if (node.getData() != null) {
                        startNodeData.putAll(node.getData());
                    }
                    
                    // Add interaction-specific data
                    GenericInteractionCreateEvent event = workflowContext.getEvent();
                    if (event != null) {
                        if ("button_start".equals(nodeType) && event instanceof net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent) {
                            net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent buttonEvent = 
                                (net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent) event;
                            startNodeData.put("button_id", buttonEvent.getComponentId());
                            startNodeData.put("button_label", buttonEvent.getButton().getLabel());
                        } else if ("select_start".equals(nodeType) && event instanceof net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent) {
                            net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent selectEvent = 
                                (net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent) event;
                            startNodeData.put("select_id", selectEvent.getComponentId());
                            startNodeData.put("selected_values", selectEvent.getValues());
                            if (selectEvent.getValues().size() == 1) {
                                startNodeData.put("selected_value", selectEvent.getValues().get(0));
                            }
                            
                            // Get parent workflow config to expose select menu options
                            if (workflow.getParentWorkflowId() != null) {
                                try {
                                    dev.coolbot.bot.managers.workflow.WorkflowService workflowService = 
                                        new dev.coolbot.bot.managers.workflow.WorkflowService();
                                    Workflow parentWorkflow = workflowService.getWorkflow(workflow.getParentWorkflowId());
                                    if (parentWorkflow != null && parentWorkflow.getNodes() != null) {
                                        // Find the node in parent workflow that has this select menu
                                        for (Workflow.WorkflowNode parentNode : parentWorkflow.getNodes()) {
                                            if (parentNode.getData() != null) {
                                                // Check for select_menu config
                                                Object selectMenuObj = parentNode.getData().get("select_menu");
                                                if (selectMenuObj instanceof Map) {
                                                    @SuppressWarnings("unchecked")
                                                    Map<String, Object> selectMenuConfig = (Map<String, Object>) selectMenuObj;
                                                    String selectWorkflowId = (String) selectMenuConfig.get("workflow_id");
                                                    if (workflow.getSnowflakeID().equals(selectWorkflowId)) {
                                                        // Found the parent node with this select menu
                                                        startNodeData.put("select_placeholder", selectMenuConfig.get("placeholder"));
                                                        startNodeData.put("select_options", selectMenuConfig.get("options"));
                                                        startNodeData.put("select_type", selectMenuConfig.get("selectType"));
                                                        break;
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } catch (Exception e) {
                                    // Log but don't fail - parent workflow lookup is optional
                                    dev.coolbot.bot.utils.Log.warn("Failed to load parent workflow config for select menu: " + e.getMessage());
                                }
                            }
                        } else if ("modal_start".equals(nodeType) && event instanceof net.dv8tion.jda.api.events.interaction.ModalInteractionEvent) {
                            net.dv8tion.jda.api.events.interaction.ModalInteractionEvent modalEvent = 
                                (net.dv8tion.jda.api.events.interaction.ModalInteractionEvent) event;
                            startNodeData.put("modal_id", modalEvent.getModalId());
                            
                            // Extract modal field values (field_0, field_1, etc.)
                            for (int i = 0; i < 5; i++) { // Discord modals have max 5 fields
                                String fieldId = "field_" + i;
                                ModalMapping field = modalEvent.getValue(fieldId);
                                if (field != null) {
                                    startNodeData.put(fieldId, field.getAsString());
                                }
                            }
                            
                            // Get parent workflow config to expose field definitions
                            if (workflow.getParentWorkflowId() != null) {
                                try {
                                    dev.coolbot.bot.managers.workflow.WorkflowService workflowService = 
                                        new dev.coolbot.bot.managers.workflow.WorkflowService();
                                    Workflow parentWorkflow = workflowService.getWorkflow(workflow.getParentWorkflowId());
                                    if (parentWorkflow != null && parentWorkflow.getNodes() != null) {
                                        // Find the node in parent workflow that has this modal
                                        for (Workflow.WorkflowNode parentNode : parentWorkflow.getNodes()) {
                                            if (parentNode.getData() != null) {
                                                // Check for modal config
                                                Object modalObj = parentNode.getData().get("modal");
                                                if (modalObj instanceof Map) {
                                                    @SuppressWarnings("unchecked")
                                                    Map<String, Object> modalConfig = (Map<String, Object>) modalObj;
                                                    String modalWorkflowId = (String) modalConfig.get("workflow_id");
                                                    if (workflow.getSnowflakeID().equals(modalWorkflowId)) {
                                                        // Found the parent node with this modal
                                                        startNodeData.put("modal_title", modalConfig.get("title"));
                                                        startNodeData.put("modal_fields", modalConfig.get("fields"));
                                                        break;
                                                    }
                                                }
                                                // Also check for reply_modal block
                                                if (parentNode.getType() != null && parentNode.getType().equals("reply_modal")) {
                                                    String modalWorkflowId = (String) parentNode.getData().get("workflow_id");
                                                    if (workflow.getSnowflakeID().equals(modalWorkflowId)) {
                                                        startNodeData.put("modal_title", parentNode.getData().get("title"));
                                                        startNodeData.put("modal_fields", parentNode.getData().get("fields"));
                                                        break;
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } catch (Exception e) {
                                    // Log but don't fail - parent workflow lookup is optional
                                    dev.coolbot.bot.utils.Log.warn("Failed to load parent workflow config for modal: " + e.getMessage());
                                }
                            }
                        } else if ("command_start".equals(nodeType) && event instanceof net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent) {
                            net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent slashEvent = 
                                (net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent) event;
                            // Add command options as individual properties
                            for (net.dv8tion.jda.api.interactions.commands.OptionMapping option : slashEvent.getOptions()) {
                                Object value = extractOptionValue(option);
                                startNodeData.put(option.getName(), value);
                            }
                        }
                        
                        // Add common interaction data
                        startNodeData.put("guild", context.get("guild"));
                        startNodeData.put("user", context.get("user"));
                        startNodeData.put("channel", context.get("channel"));
                    } else if ("message_content_start".equals(nodeType)) {
                        // Message-triggered workflow: content and message_id from context variables
                        startNodeData.put("content", workflowContext.getVariable("content"));
                        startNodeData.put("message_id", workflowContext.getVariable("message_id"));
                    } else if ("guild_join_start".equals(nodeType)) {
                        // Guild member join: expose user, member, and guild for templates
                        startNodeData.put("user", context.get("user"));
                        startNodeData.put("guild", context.get("guild"));
                        net.dv8tion.jda.api.entities.Member member = workflowContext.getMember();
                        if (member != null) {
                            Map<String, Object> memberMap = new HashMap<>();
                            memberMap.put("id", member.getId());
                            memberMap.put("name", member.getUser().getName());
                            memberMap.put("effectiveName", member.getEffectiveName());
                            memberMap.put("mention", member.getAsMention());
                            startNodeData.put("member", memberMap);
                        }
                    }
                    
                    // Add to context with template ID as key (e.g., command_start)
                    context.put(templateId, startNodeData);
                }
            }
        }
        
        return context;
    }
    
    /**
     * Generates a mapping from node IDs to template IDs.
     * Examples: "command_start", "api_request", "api_request_2", etc.
     */
    private Map<String, String> generateTemplateIdMapping(List<Workflow.WorkflowNode> nodes) {
        Map<String, String> mapping = new HashMap<>();
        
        // Group nodes by type
        Map<String, List<Workflow.WorkflowNode>> nodesByType = nodes.stream()
            .collect(Collectors.groupingBy(Workflow.WorkflowNode::getType));
        
        for (Map.Entry<String, List<Workflow.WorkflowNode>> entry : nodesByType.entrySet()) {
            String nodeType = entry.getKey();
            List<Workflow.WorkflowNode> nodesOfType = entry.getValue();
            
            // Sort nodes by position (y coordinate) for consistent ordering
            nodesOfType.sort((a, b) -> {
                // Compare by position if available, otherwise by ID
                Map<String, Object> aPos = a.getPosition();
                Map<String, Object> bPos = b.getPosition();
                if (aPos != null && bPos != null) {
                    Object aY = aPos.get("y");
                    Object bY = bPos.get("y");
                    if (aY instanceof Number && bY instanceof Number) {
                        double aYVal = ((Number) aY).doubleValue();
                        double bYVal = ((Number) bY).doubleValue();
                        int yCompare = Double.compare(aYVal, bYVal);
                        if (yCompare != 0) return yCompare;
                    }
                }
                return a.getId().compareTo(b.getId());
            });
            
            // Assign template IDs
            for (int i = 0; i < nodesOfType.size(); i++) {
                Workflow.WorkflowNode node = nodesOfType.get(i);
                String templateId = (i == 0) ? nodeType : nodeType + "_" + (i + 1);
                mapping.put(node.getId(), templateId);
            }
        }
        
        return mapping;
    }
    
    /**
     * Extracts the value from an OptionMapping based on its type.
     */
    private Object extractOptionValue(net.dv8tion.jda.api.interactions.commands.OptionMapping option) {
        switch (option.getType()) {
            case STRING:
                return option.getAsString();
            case INTEGER:
                return option.getAsLong();
            case NUMBER:
                return option.getAsDouble();
            case BOOLEAN:
                return option.getAsBoolean();
            case USER:
                return option.getAsUser().getId();
            case CHANNEL:
                return option.getAsChannel().getId();
            case ROLE:
                return option.getAsRole().getId();
            case MENTIONABLE:
                return option.getAsMentionable().getId();
            case ATTACHMENT:
                return option.getAsAttachment().getId();
            default:
                return option.getAsString();
        }
    }
    }


