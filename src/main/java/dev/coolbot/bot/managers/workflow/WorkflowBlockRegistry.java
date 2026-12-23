package dev.coolbot.bot.managers.workflow;

import dev.coolbot.bot.managers.workflow.blocks.AddReactionBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.AddRoleBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.ApiRequestBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.BanMemberBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.CreateTicketBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.DiscordActionBlocks;
import dev.coolbot.bot.managers.workflow.blocks.FeatureServiceWorkflowBlocks;
import dev.coolbot.bot.managers.workflow.blocks.FunctionBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.GetVariableBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.JsonParseBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.KickMemberBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.RemoveRoleBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.ReplyModalBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.SendChannelMessageBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.SendDMBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.SendMessageBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.SendPollBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.UpdateMessageBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.SetVariableBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.TimeoutMemberBlockHandler;
import dev.coolbot.bot.managers.workflow.blocks.UtilityWorkflowBlocks;

import java.util.*;

/**
 * Registry for workflow block types.
 * Each block type has a handler function that executes the block and metadata for the frontend.
 */
public class WorkflowBlockRegistry {
    
    private static WorkflowBlockRegistry instance;
    private final Map<String, BlockHandler> blockHandlers = new HashMap<>();
    private final Map<String, WorkflowBlockDefinition> blockDefinitions = new HashMap<>();
    
    private WorkflowBlockRegistry() {
        initializeBlocks();
    }
    
    public static synchronized WorkflowBlockRegistry getInstance() {
        if (instance == null) {
            instance = new WorkflowBlockRegistry();
        }
        return instance;
    }
    
    /**
     * Initializes all available block types.
     */
    private void initializeBlocks() {
        // Register workflow start blocks (special - no handlers needed, entry points)
        registerCommandStartBlock();
        registerButtonStartBlock();
        registerModalStartBlock();
        registerSelectStartBlock();
        registerScheduledStartBlock();
        registerMessageContentStartBlock();
        registerGuildJoinStartBlock();
        dev.coolbot.bot.services.workflow.RosterWorkflowService.registerStartBlock(this);
        
        // Register core block handlers
        FunctionBlockHandler.register(this);
        SendMessageBlockHandler.register(this); // send_reply
        UpdateMessageBlockHandler.register(this); // update_message
        ReplyModalBlockHandler.register(this); // reply_modal
        SendChannelMessageBlockHandler.register(this); // send_message
        
        // Variable blocks
        SetVariableBlockHandler.register(this);
        GetVariableBlockHandler.register(this);
        
        // Role management blocks
        AddRoleBlockHandler.register(this);
        RemoveRoleBlockHandler.register(this);
        
        // Message blocks
        AddReactionBlockHandler.register(this);
        
        // Member management blocks
        KickMemberBlockHandler.register(this);
        BanMemberBlockHandler.register(this);
        TimeoutMemberBlockHandler.register(this);
        
        // Direct messaging
        SendDMBlockHandler.register(this);

        // Grouped Discord management / lookup blocks
        DiscordActionBlocks.register(this);

        // Poll blocks
        SendPollBlockHandler.register(this);

        // Ticket blocks
        CreateTicketBlockHandler.register(this);

        // Feature service blocks
        FeatureServiceWorkflowBlocks.register(this);

        // Utility blocks
        UtilityWorkflowBlocks.register(this);
        dev.coolbot.bot.managers.workflow.blocks.CoordinationWorkflowBlocks.register(this);
        
        // API & Data blocks
        registerApiRequestBlock();
        ApiRequestBlockHandler.register(this);
        registerJsonParseBlock();
        JsonParseBlockHandler.register(this);
        
        // Control flow blocks
        registerIfBlock();
        registerForLoopBlock();
        registerWhileBlock();
        
        // TODO: Register additional block handlers:
        // - data access blocks (get_analytics, get_roster, etc.) if needed as separate blocks
        //   (currently data is available via Liquid templates in all blocks)
    }
    
    /**
     * Registers the command_start block definition.
     * Entry point for slash command workflows with command configuration.
     */
    private void registerCommandStartBlock() {
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "command_start",
            "command_start",
            "Command Start",
            "Entry",
            "Slash command entry point",
            "#22C55E", // Entry - Green
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("name", "string", "Command Name", "The slash command name (e.g., 'ping', 'ban')", true)
                    .withEditorKind("text")
                    .withPlaceholder("new-command"),
                new WorkflowBlockDefinition.BlockInput("description", "string", "Description", "The command description shown in Discord", true)
                    .withEditorKind("text")
                    .withPlaceholder("Describe what this command does"),
                new WorkflowBlockDefinition.BlockInput("options", "array", "Command Options", "Array of command option definitions including choices, min/max, and channel filters.", false)
                    .withEditorKind("command_options"),
                new WorkflowBlockDefinition.BlockInput("default_member_permissions", "array", "Default Member Permissions", "Discord permissions required to see this command.", false)
                    .withEditorKind("multi_select")
                    .withOptionSource("discord_permissions")
                    .withEmptyLabel("Everyone can see this command"),
                new WorkflowBlockDefinition.BlockInput("deferredReply", "boolean", "Deferred Reply", "Send a deferred response immediately, then edit later", false)
                    .withEditorKind("toggle")
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("user", "user", "User"),
                new WorkflowBlockDefinition.BlockOutput("guild", "guild", "Guild"),
                new WorkflowBlockDefinition.BlockOutput("channel", "channel", "Channel"),
                new WorkflowBlockDefinition.BlockOutput("options", "object", "Command Options"),
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        );
        registerBlockDefinition(definition);
    }
    
    /**
     * Registers the button_start block definition.
     * Entry point for button interaction workflows.
     */
    private void registerButtonStartBlock() {
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "button_start",
            "button_start",
            "Button Start",
            "Entry",
            "Button click entry point",
            "#3B82F6",
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("workflow_id", "string", "Workflow ID", "The workflow this button triggers (read-only)", false, true, null, null),
                new WorkflowBlockDefinition.BlockInput("button_label", "string", "Button Label", "The label shown on the button (read-only)", false, true, null, null)
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("user", "user", "User"),
                new WorkflowBlockDefinition.BlockOutput("guild", "guild", "Guild"),
                new WorkflowBlockDefinition.BlockOutput("channel", "channel", "Channel"),
                new WorkflowBlockDefinition.BlockOutput("button_id", "string", "Button ID"),
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        );
        registerBlockDefinition(definition);
    }
    
    /**
     * Registers the modal_start block definition.
     * Entry point for modal submission workflows.
     */
    private void registerModalStartBlock() {
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "modal_start",
            "modal_start",
            "Modal Start",
            "Entry",
            "Modal submission entry point",
            "#8B5CF6",
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("workflow_id", "string", "Workflow ID", "The workflow this modal triggers (read-only)", false, true, null, null),
                new WorkflowBlockDefinition.BlockInput("modal_title", "string", "Modal Title", "The title shown on the modal (read-only)", false, true, null, null)
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("user", "user", "User"),
                new WorkflowBlockDefinition.BlockOutput("guild", "guild", "Guild"),
                new WorkflowBlockDefinition.BlockOutput("channel", "channel", "Channel"),
                new WorkflowBlockDefinition.BlockOutput("fields", "object", "Modal Fields"),
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        );
        registerBlockDefinition(definition);
    }
    
    /**
     * Registers the select_start block definition.
     * Entry point for select menu interaction workflows.
     */
    private void registerSelectStartBlock() {
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "select_start",
            "select_start",
            "Select Start",
            "Entry",
            "Select menu entry point",
            "#8B5CF6", // Variables - Purple (Function is in Variables category)
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("workflow_id", "string", "Workflow ID", "The workflow this select menu triggers (read-only)", false, true, null, null),
                new WorkflowBlockDefinition.BlockInput("placeholder", "string", "Placeholder", "The placeholder text shown on the select menu (read-only)", false, true, null, null)
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("user", "user", "User"),
                new WorkflowBlockDefinition.BlockOutput("guild", "guild", "Guild"),
                new WorkflowBlockDefinition.BlockOutput("channel", "channel", "Channel"),
                new WorkflowBlockDefinition.BlockOutput("selected_values", "array", "Selected Values"),
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        );
        registerBlockDefinition(definition);
    }
    
    /**
     * Registers the scheduled_start block definition.
     * Entry point for scheduled/cron-based workflows.
     */
    private void registerScheduledStartBlock() {
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "scheduled_start",
            "scheduled_start",
            "Scheduled Start",
            "Entry",
            "Scheduled/cron entry point",
            "#F59E0B",
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("cron_expression", "string", "Cron Expression", "Cron expression defining the schedule (e.g., '0 0 * * *' for daily at midnight)", true),
                new WorkflowBlockDefinition.BlockInput("timezone", "string", "Timezone", "Timezone for the schedule (e.g., 'UTC', 'America/New_York')", false, "UTC", null)
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("guild", "guild", "Guild"),
                new WorkflowBlockDefinition.BlockOutput("timestamp", "number", "Execution Timestamp"),
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        );
        registerBlockDefinition(definition);
    }
    
    /**
     * Registers the message_content_start block definition.
     * Entry point for message-triggered workflows.
     */
    private void registerMessageContentStartBlock() {
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "message_content_start",
            "message_content_start",
            "Message Content Start",
            "Entry",
            "Runs on every message or only when the message matches one of your trigger strings.",
            "#10B981",
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("trigger_mode", "string", "Trigger Mode", "Choose whether this workflow runs for all messages or only matching messages.", true, "any_message", null)
                    .withEditorKind("select")
                    .withOptionSource("message_trigger_modes"),
                new WorkflowBlockDefinition.BlockInput("trigger_strings", "array", "Trigger Strings", "List of strings; if any is contained in the message content (case-insensitive), the workflow runs", false)
                    .withDependsOn("trigger_mode=contains_any")
                    .withEditorKind("chips")
                    .withPlaceholder("Add trigger text")
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("user", "user", "User"),
                new WorkflowBlockDefinition.BlockOutput("guild", "guild", "Guild"),
                new WorkflowBlockDefinition.BlockOutput("channel", "channel", "Channel"),
                new WorkflowBlockDefinition.BlockOutput("content", "string", "Message Content"),
                new WorkflowBlockDefinition.BlockOutput("message_id", "string", "Message ID"),
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        );
        registerBlockDefinition(definition);
    }
    
    /**
     * Registers the guild_join_start block definition.
     * Entry point for guild member join workflows (runs when a member joins the server).
     */
    private void registerGuildJoinStartBlock() {
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "guild_join_start",
            "guild_join_start",
            "Guild Join Start",
            "Entry",
            "Runs when a member joins the server",
            "#06B6D4",
            Arrays.asList(),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("user", "user", "User"),
                new WorkflowBlockDefinition.BlockOutput("member", "user", "Member"),
                new WorkflowBlockDefinition.BlockOutput("guild", "guild", "Guild"),
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        );
        registerBlockDefinition(definition);
    }
    
    
    /**
     * Registers the api_request block definition.
     * Makes HTTP requests to external APIs.
     */
    private void registerApiRequestBlock() {
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "api_request",
            "api_request",
            "API Request",
            "API & Data",
            "Make an HTTP request to an external API",
            "#F59E0B",
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("url", "template", "URL", "Request URL (supports Liquid templates)", true),
                new WorkflowBlockDefinition.BlockInput("method", "string", "Method", "HTTP method", false, "GET", Arrays.asList(
                    new WorkflowBlockDefinition.Option("GET", "GET"),
                    new WorkflowBlockDefinition.Option("POST", "POST"),
                    new WorkflowBlockDefinition.Option("PUT", "PUT"),
                    new WorkflowBlockDefinition.Option("PATCH", "PATCH"),
                    new WorkflowBlockDefinition.Option("DELETE", "DELETE")
                )),
                new WorkflowBlockDefinition.BlockInput("headers", "template", "Headers (JSON)", "Request headers as JSON object", false),
                new WorkflowBlockDefinition.BlockInput("body", "template", "Body", "Request body (for POST/PUT/PATCH)", false)
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("response", "object", "Response"),
                new WorkflowBlockDefinition.BlockOutput("response_body", "string", "Response Body (Raw)"),
                new WorkflowBlockDefinition.BlockOutput("status", "number", "Status Code"),
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        ).withAudience("advanced");
        registerBlockDefinition(definition);
    }
    
    /**
     * Registers the json_parse block definition.
     * Parses JSON strings into objects and extracts values using JSONPath expressions.
     */
    private void registerJsonParseBlock() {
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "json_parse",
            "json_parse",
            "Parse JSON",
            "API & Data",
            "Parse JSON string and extract values using JSONPath expressions",
            "#F59E0B",
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("json", "template", "JSON String", "JSON string to parse (supports Liquid templates)", true)
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("is_valid", "boolean", "Is Valid"),
                new WorkflowBlockDefinition.BlockOutput("error", "string", "Error Message"),
                new WorkflowBlockDefinition.BlockOutput("parsed", "object", "Parsed Data"),
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        ).withAudience("advanced");
        registerBlockDefinition(definition);
    }
    
    /**
     * Registers the if block definition.
     * Conditional branching block (handled by WorkflowExecutor, not a handler).
     */
    private void registerIfBlock() {
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "if",
            "if",
            "If",
            "Control Flow",
            "Conditional branching based on a Liquid expression",
            "#8B5CF6",
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("condition", "template", "Condition", "Liquid expression that evaluates to true/false (e.g., {% if user.id == '123' %}true{% else %}false{% endif %})", true)
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("true", "flow", "True"),
                new WorkflowBlockDefinition.BlockOutput("false", "flow", "False")
            )
        );
        registerBlockDefinition(definition);
    }
    
    /**
     * Registers the for_loop block definition.
     * Loop block that iterates over a collection (handled by WorkflowExecutor, not a handler).
     */
    private void registerForLoopBlock() {
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "for_loop",
            "for_loop",
            "For Loop",
            "Control Flow",
            "Iterates over a collection and executes a subgraph for each item. Inside the subgraph, use {{loop.item}} for the current item, {{loop.index}} for 1-based index, {{loop.index0}} for 0-based index, {{loop.first}}/{{loop.last}} for position, and {{loop.length}} for total count.",
            "#8B5CF6",
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("collection", "template", "Collection", "Array or collection to iterate over (supports Liquid templates, e.g., {{api_request.response.items}}). Inside the subgraph, access the current item with {{loop.item}}.", true)
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        );
        registerBlockDefinition(definition);
    }
    
    /**
     * Registers the while block definition.
     * Loop block that repeats a subgraph while a condition is true (handled by WorkflowExecutor, not a handler).
     */
    private void registerWhileBlock() {
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
            "while",
            "while",
            "While Loop",
            "Control Flow",
            "Repeats a subgraph while a condition is true",
            "#8B5CF6",
            Arrays.asList(
                new WorkflowBlockDefinition.BlockInput("condition", "template", "Condition", "Liquid expression that evaluates to true/false. Loop continues while condition is true (e.g., {% if counter < 10 %}true{% else %}false{% endif %})", true)
            ),
            Arrays.asList(
                new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
            )
        ).withAudience("advanced");
        registerBlockDefinition(definition);
    }
    
    /**
     * Registers a block handler.
     */
    public void registerBlock(String blockType, BlockHandler handler) {
        blockHandlers.put(blockType, handler);
    }
    
    /**
     * Registers a block definition (metadata for frontend).
     */
    public void registerBlockDefinition(WorkflowBlockDefinition definition) {
        blockDefinitions.put(definition.getId(), definition);
    }
    
    /**
     * Registers both handler and definition for a block.
     */
    public void registerBlock(String blockType, BlockHandler handler, WorkflowBlockDefinition definition) {
        blockHandlers.put(blockType, handler);
        blockDefinitions.put(definition.getId(), definition);
    }
    
    /**
     * Gets a block handler for a given block type.
     */
    public BlockHandler getHandler(String blockType) {
        return blockHandlers.get(blockType);
    }
    
    /**
     * Gets a block definition for a given block type.
     */
    public WorkflowBlockDefinition getDefinition(String blockType) {
        return blockDefinitions.get(blockType);
    }
    
    /**
     * Gets all registered block definitions.
     */
    public List<WorkflowBlockDefinition> getAllDefinitions() {
        return new ArrayList<>(blockDefinitions.values());
    }
    
    /**
     * Gets all visible block definitions (excludes auto-generated start blocks).
     * Auto-generated starts (button_start, modal_start, select_start) are hidden
     * as they are automatically created when components are added to messages.
     */
    public List<WorkflowBlockDefinition> getVisibleDefinitions() {
        List<WorkflowBlockDefinition> visible = new ArrayList<>();
        for (WorkflowBlockDefinition def : blockDefinitions.values()) {
            String id = def.getId();
            // Hide auto-generated start blocks
            if (!id.equals("button_start") && !id.equals("modal_start") && !id.equals("select_start")) {
                visible.add(def);
            }
        }
        return visible;
    }
    
    /**
     * Checks if a block type is registered.
     */
    public boolean hasHandler(String blockType) {
        return blockHandlers.containsKey(blockType);
    }
    
    /**
     * Functional interface for block handlers.
     * Handlers receive the node data and context, and execute the block.
     */
    @FunctionalInterface
    public interface BlockHandler {
        /**
         * Executes a block.
         * 
         * @param nodeData The node's configuration data
         * @param context The workflow execution context
         * @return A map of output port names to values (can be empty if block has no outputs)
         */
        Map<String, Object> execute(Map<String, Object> nodeData, WorkflowExecutionContext context);
    }
}
