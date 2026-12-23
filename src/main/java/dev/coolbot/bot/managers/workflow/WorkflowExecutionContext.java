package dev.coolbot.bot.managers.workflow;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.db.objects.WorkflowExecutionLog;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberJoinEvent;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Stack;

/**
 * Execution context for workflow execution.
 * Manages variables (global, workflow, loop scopes), Discord context, data access, and execution state.
 */
public class WorkflowExecutionContext {
    public enum ExecutionMode {
        LIVE,
        DRY_RUN
    }

    private final GenericInteractionCreateEvent event;
    private final MessageReceivedEvent messageEvent;
    private final GuildMemberJoinEvent guildMemberJoinEvent;
    private final Workflow workflow;
    private final GuildManager guildManager;
    private final ExecutionMode executionMode;
    
    // Variable scopes: global, workflow, loop (stack for nested loops)
    private final Map<String, Object> globalVariables;
    private final Map<String, Object> workflowVariables;
    private final Stack<Map<String, Object>> loopVariablesStack;
    
    // Execution state
    private String currentNodeId;
    private String currentBlockId; // Current block ID for error context
    private final Map<String, Object> nodeOutputs; // nodeId:port -> value
    private boolean stopped;
    private String stopMessage;
    
    // Error state
    private boolean hasError;
    private Throwable error;
    private String errorBlockId;
    
    // Execution log
    private WorkflowExecutionLog executionLog;
    private final List<Map<String, Object>> sideEffectPreviews;
    private final List<Map<String, Object>> liveReads;
    private final List<String> warnings;
    
    // Template rendering tracking (for logging)
    private Map<String, WorkflowExecutionLog.TemplateRendering> templateRenderings;
    
    // Deferred reply state
    private boolean deferredReply;
    private InteractionHook hook;
    
    // Reply tracking
    private boolean replySent;
    
    // Loop iteration state (for current loop)
    private LoopIterationState currentLoopState;

    // Dry-run fallbacks used when there is no Discord event.
    public void setFallbackMember(Member member) { this.fallbackMember = member; this.fallbackUser = member == null ? null : member.getUser(); }
    public void setFallbackChannel(MessageChannel channel) { this.fallbackChannel = channel; }

    private Member fallbackMember;
    private User fallbackUser;
    private MessageChannel fallbackChannel;
    
    public WorkflowExecutionContext(GenericInteractionCreateEvent event, Workflow workflow, GuildManager guildManager, Map<String, Object> globalVariables) {
        this.event = event;
        this.messageEvent = null;
        this.guildMemberJoinEvent = null;
        this.workflow = workflow;
        this.guildManager = guildManager;
        this.executionMode = ExecutionMode.LIVE;
        this.globalVariables = globalVariables != null ? new HashMap<>(globalVariables) : new HashMap<>();
        this.workflowVariables = new HashMap<>();
        this.loopVariablesStack = new Stack<>();
        this.nodeOutputs = new HashMap<>();
        this.templateRenderings = new HashMap<>();
        this.sideEffectPreviews = new ArrayList<>();
        this.liveReads = new ArrayList<>();
        this.warnings = new ArrayList<>();
        this.stopped = false;
        this.deferredReply = false;
        this.replySent = false;
    }
    
    /** Constructor for message-triggered workflows (no interaction event). */
    public WorkflowExecutionContext(MessageReceivedEvent messageEvent, Workflow workflow, GuildManager guildManager, Map<String, Object> globalVariables) {
        this.event = null;
        this.messageEvent = messageEvent;
        this.guildMemberJoinEvent = null;
        this.workflow = workflow;
        this.guildManager = guildManager;
        this.executionMode = ExecutionMode.LIVE;
        this.globalVariables = globalVariables != null ? new HashMap<>(globalVariables) : new HashMap<>();
        this.workflowVariables = new HashMap<>();
        this.loopVariablesStack = new Stack<>();
        this.nodeOutputs = new HashMap<>();
        this.templateRenderings = new HashMap<>();
        this.sideEffectPreviews = new ArrayList<>();
        this.liveReads = new ArrayList<>();
        this.warnings = new ArrayList<>();
        this.stopped = false;
        this.deferredReply = false;
        this.replySent = false;
    }
    
    /**
     * Creates a new execution context with global variables loaded from the database.
     * Also extracts command options/interaction values and adds them as workflow variables.
     */
    public static WorkflowExecutionContext create(GenericInteractionCreateEvent event, Workflow workflow, GuildManager guildManager) {
        GlobalVariableService variableService = new GlobalVariableService();
        Map<String, Object> globalVariables = variableService.loadGlobalVariablesMap(workflow.getGuildId());
        WorkflowExecutionContext context = new WorkflowExecutionContext(event, workflow, guildManager, globalVariables);
        
        // Extract command options/interaction values and add as workflow variables
        if (event instanceof SlashCommandInteractionEvent slashEvent) {
            // Extract command options and pass as variables
            for (OptionMapping option : slashEvent.getOptions()) {
                Object value = extractOptionValue(option);
                context.setVariable(option.getName(), value);
            }
        } else if (event instanceof ModalInteractionEvent) {
            // Modal values are accessed via getValue(id) in workflow blocks when needed.
            // We don't extract them here because we don't know the field IDs in advance.
        } else if (event instanceof StringSelectInteractionEvent selectEvent) {
            // Extract selected values and pass as variables
            context.setVariable("selected_values", selectEvent.getValues());
            if (selectEvent.getValues().size() == 1) {
                context.setVariable("selected_value", selectEvent.getValues().get(0));
            }
        }
        
        return context;
    }

    /**
     * Creates a dry-run execution context using the requesting member as the default user.
     */
    public static WorkflowExecutionContext createDryRun(
            Workflow workflow,
            GuildManager guildManager,
            Member member,
            MessageChannel channel,
            Map<String, Object> initialVariables
    ) {
        return createDryRun(workflow, guildManager, member, channel, initialVariables, null, null);
    }

    public static WorkflowExecutionContext createDryRun(
            Workflow workflow,
            GuildManager guildManager,
            Member member,
            MessageChannel channel,
            Map<String, Object> initialVariables,
            String messageContent,
            String messageId
    ) {
        GlobalVariableService variableService = new GlobalVariableService();
        Map<String, Object> globalVariables = variableService.loadGlobalVariablesMap(workflow.getGuildId());
        WorkflowExecutionContext context = new WorkflowExecutionContext(workflow, guildManager, globalVariables, ExecutionMode.DRY_RUN);
        context.fallbackMember = member;
        context.fallbackUser = member != null ? member.getUser() : (Bot.jda != null ? Bot.jda.getSelfUser() : null);
        context.fallbackChannel = channel;
        if (initialVariables != null) {
            initialVariables.forEach(context::setVariable);
        }
        if (member != null) {
            context.setVariable("user_id", member.getId());
            context.setVariable("member_id", member.getId());
        }
        if (messageContent != null) {
            context.setVariable("content", messageContent);
        }
        if (messageId != null) {
            context.setVariable("message_id", messageId);
        }
        return context;
    }
    
    /**
     * Creates an execution context for a message-triggered workflow (MESSAGE_CONTENT type).
     * Sets user, guild, channel from the message event and workflow variables content, message_id.
     */
    public static WorkflowExecutionContext createForMessage(MessageReceivedEvent messageEvent, Workflow workflow, GuildManager guildManager) {
        GlobalVariableService variableService = new GlobalVariableService();
        Map<String, Object> globalVariables = variableService.loadGlobalVariablesMap(workflow.getGuildId());
        WorkflowExecutionContext context = new WorkflowExecutionContext(messageEvent, workflow, guildManager, globalVariables);
        if (messageEvent != null && messageEvent.getMessage() != null) {
            context.setVariable("content", messageEvent.getMessage().getContentRaw());
            context.setVariable("message_id", messageEvent.getMessage().getId());
        }
        return context;
    }
    
    /**
     * Creates an execution context for a guild-member-join-triggered workflow (GUILD_MEMBER_JOIN type).
     * Sets user and guild from the join event. Channel is null (use send_message with explicit channel_id).
     */
    public static WorkflowExecutionContext createForGuildMemberJoin(GuildMemberJoinEvent guildMemberJoinEvent, Workflow workflow, GuildManager guildManager) {
        GlobalVariableService variableService = new GlobalVariableService();
        Map<String, Object> globalVariables = variableService.loadGlobalVariablesMap(workflow.getGuildId());
        return new WorkflowExecutionContext(guildMemberJoinEvent, workflow, guildManager, globalVariables);
    }
    
    /** Constructor for guild-member-join-triggered workflows. */
    public WorkflowExecutionContext(GuildMemberJoinEvent guildMemberJoinEvent, Workflow workflow, GuildManager guildManager, Map<String, Object> globalVariables) {
        this.event = null;
        this.messageEvent = null;
        this.guildMemberJoinEvent = guildMemberJoinEvent;
        this.workflow = workflow;
        this.guildManager = guildManager;
        this.executionMode = ExecutionMode.LIVE;
        this.globalVariables = globalVariables != null ? new HashMap<>(globalVariables) : new HashMap<>();
        this.workflowVariables = new HashMap<>();
        this.loopVariablesStack = new Stack<>();
        this.nodeOutputs = new HashMap<>();
        this.templateRenderings = new HashMap<>();
        this.sideEffectPreviews = new ArrayList<>();
        this.liveReads = new ArrayList<>();
        this.warnings = new ArrayList<>();
        this.stopped = false;
        this.deferredReply = false;
        this.replySent = false;
    }

    private WorkflowExecutionContext(Workflow workflow, GuildManager guildManager, Map<String, Object> globalVariables, ExecutionMode executionMode) {
        this.event = null;
        this.messageEvent = null;
        this.guildMemberJoinEvent = null;
        this.workflow = workflow;
        this.guildManager = guildManager;
        this.executionMode = executionMode != null ? executionMode : ExecutionMode.LIVE;
        this.globalVariables = globalVariables != null ? new HashMap<>(globalVariables) : new HashMap<>();
        this.workflowVariables = new HashMap<>();
        this.loopVariablesStack = new Stack<>();
        this.nodeOutputs = new HashMap<>();
        this.templateRenderings = new HashMap<>();
        this.sideEffectPreviews = new ArrayList<>();
        this.liveReads = new ArrayList<>();
        this.warnings = new ArrayList<>();
        this.stopped = false;
        this.deferredReply = false;
        this.replySent = false;
    }
    
    /**
     * Extracts the value from an OptionMapping based on its type.
     */
    private static Object extractOptionValue(OptionMapping option) {
        switch (option.getType()) {
            case STRING:
                return option.getAsString();
            case INTEGER:
                return option.getAsLong();
            case BOOLEAN:
                return option.getAsBoolean();
            case USER:
                return option.getAsUser().getId(); // Store user ID
            case CHANNEL:
                return option.getAsChannel().getId(); // Store channel ID
            case ROLE:
                return option.getAsRole().getId(); // Store role ID
            case MENTIONABLE:
                return option.getAsMentionable().getId(); // Store mentionable ID
            case NUMBER:
                return option.getAsDouble();
            case ATTACHMENT:
                var attachment = option.getAsAttachment();
                Map<String, Object> attachmentMap = new HashMap<>();
                attachmentMap.put("id", attachment.getId());
                attachmentMap.put("name", attachment.getFileName());
                attachmentMap.put("url", attachment.getUrl());
                attachmentMap.put("proxy_url", attachment.getProxyUrl());
                attachmentMap.put("size", attachment.getSize());
                attachmentMap.put("content_type", attachment.getContentType());
                return attachmentMap;
            default:
                return option.getAsString(); // Fallback to string
        }
    }
    
    // Event access
    public GenericInteractionCreateEvent getEvent() { return event; }
    public Workflow getWorkflow() { return workflow; }
    public GuildManager getGuildManager() { return guildManager; }
    
    public SlashCommandInteractionEvent getSlashEvent() {
        return event instanceof SlashCommandInteractionEvent ? (SlashCommandInteractionEvent) event : null;
    }
    
    public ButtonInteractionEvent getButtonEvent() {
        return event instanceof ButtonInteractionEvent ? (ButtonInteractionEvent) event : null;
    }
    
    public ModalInteractionEvent getModalEvent() {
        return event instanceof ModalInteractionEvent ? (ModalInteractionEvent) event : null;
    }
    
    public StringSelectInteractionEvent getSelectEvent() {
        return event instanceof StringSelectInteractionEvent ? (StringSelectInteractionEvent) event : null;
    }
    
    // Guild, User, Channel access
    public Guild getGuild() {
        if (event != null) {
            return event.getGuild();
        }
        if (messageEvent != null) {
            return messageEvent.getGuild();
        }
        if (guildMemberJoinEvent != null) {
            return guildMemberJoinEvent.getGuild();
        }
        // For scheduled workflows, get guild from workflow
        if (workflow != null && workflow.getGuildId() != null && guildManager != null) {
            return guildManager.guild;
        }
        if (fallbackMember != null) {
            return fallbackMember.getGuild();
        }
        return null;
    }
    
    public String getGuildId() {
        if (event != null && event.getGuild() != null) {
            return event.getGuild().getId();
        }
        if (messageEvent != null && messageEvent.getGuild() != null) {
            return messageEvent.getGuild().getId();
        }
        if (guildMemberJoinEvent != null && guildMemberJoinEvent.getGuild() != null) {
            return guildMemberJoinEvent.getGuild().getId();
        }
        // For scheduled workflows, get guild ID from workflow
        if (workflow != null) {
            return workflow.getGuildId();
        }
        return null;
    }
    
    public User getUser() {
        if (event != null) {
            return event.getUser();
        }
        if (messageEvent != null) {
            return messageEvent.getAuthor();
        }
        if (guildMemberJoinEvent != null) {
            return guildMemberJoinEvent.getUser();
        }
        if (fallbackUser != null) {
            return fallbackUser;
        }
        // Scheduled workflows don't have a user - return bot user
        if (Bot.jda != null && Bot.jda.getSelfUser() != null) {
            return Bot.jda.getSelfUser();
        }
        return null;
    }
    
    public String getUserId() {
        if (event != null && event.getUser() != null) {
            return event.getUser().getId();
        }
        if (messageEvent != null && messageEvent.getAuthor() != null) {
            return messageEvent.getAuthor().getId();
        }
        if (guildMemberJoinEvent != null && guildMemberJoinEvent.getUser() != null) {
            return guildMemberJoinEvent.getUser().getId();
        }
        if (fallbackUser != null) {
            return fallbackUser.getId();
        }
        // Scheduled workflows don't have a user - return bot ID
        if (Bot.jda != null && Bot.jda.getSelfUser() != null) {
            return Bot.jda.getSelfUser().getId();
        }
        return null;
    }
    
    public Member getMember() {
        if (event != null) {
            return event.getMember();
        }
        if (messageEvent != null) {
            return messageEvent.getMember();
        }
        if (guildMemberJoinEvent != null) {
            return guildMemberJoinEvent.getMember();
        }
        if (fallbackMember != null) {
            return fallbackMember;
        }
        return null;
    }
    
    public MessageChannel getChannel() {
        if (event != null) {
            if (event.getChannel() instanceof MessageChannel) {
                return (MessageChannel) event.getChannel();
            }
        }
        if (messageEvent != null && messageEvent.getChannel() instanceof MessageChannel) {
            return (MessageChannel) messageEvent.getChannel();
        }
        // Guild member join event has no channel
        if (fallbackChannel != null) {
            return fallbackChannel;
        }
        return null;
    }
    
    public String getChannelId() {
        MessageChannel channel = getChannel();
        if (channel != null) {
            return channel.getId();
        }
        return null;
    }
    
    // Variable management - Global scope
    public void setGlobalVariable(String name, Object value) {
        globalVariables.put(name, value);
    }
    
    public Object getGlobalVariable(String name) {
        return globalVariables.get(name);
    }
    
    public Map<String, Object> getGlobalVariables() {
        return new HashMap<>(globalVariables); // Return a copy for safety
    }
    
    // Variable management - Workflow scope
    public void setVariable(String name, Object value) {
        workflowVariables.put(name, value);
    }
    
    public Map<String, Object> getWorkflowVariables() {
        return new HashMap<>(workflowVariables); // Return a copy for safety
    }
    
    public Object getVariable(String name) {
        // Check loop scope first (if in loop)
        if (!loopVariablesStack.isEmpty()) {
            Map<String, Object> loopVars = loopVariablesStack.peek();
            if (loopVars.containsKey(name)) {
                return loopVars.get(name);
            }
        }
        // Then workflow scope
        if (workflowVariables.containsKey(name)) {
            return workflowVariables.get(name);
        }
        // Then global scope
        return globalVariables.get(name);
    }
    
    public boolean hasVariable(String name) {
        // Check all scopes
        if (!loopVariablesStack.isEmpty() && loopVariablesStack.peek().containsKey(name)) {
            return true;
        }
        if (workflowVariables.containsKey(name)) {
            return true;
        }
        return globalVariables.containsKey(name);
    }
    
    // Variable management - Loop scope
    public void pushLoopScope() {
        loopVariablesStack.push(new HashMap<>());
    }
    
    public void popLoopScope() {
        if (!loopVariablesStack.isEmpty()) {
            loopVariablesStack.pop();
        }
    }
    
    public void setLoopVariable(String name, Object value) {
        if (!loopVariablesStack.isEmpty()) {
            loopVariablesStack.peek().put(name, value);
        } else {
            // If not in a loop, set in workflow scope as fallback
            setVariable(name, value);
        }
    }
    
    public Object getLoopVariable(String name) {
        if (!loopVariablesStack.isEmpty()) {
            return loopVariablesStack.peek().get(name);
        }
        return null;
    }
    
    // Loop iteration state (loop.item, loop.index, etc.)
    public void setCurrentLoopState(LoopIterationState state) {
        this.currentLoopState = state;
        if (state != null && !loopVariablesStack.isEmpty()) {
            Map<String, Object> loopVars = loopVariablesStack.peek();
            loopVars.put("item", state.getItem());
            loopVars.put("index", state.getIndex());
            loopVars.put("index0", state.getIndex0());
            loopVars.put("first", state.isFirst());
            loopVars.put("last", state.isLast());
            loopVars.put("length", state.getLength());
        }
    }
    
    public LoopIterationState getCurrentLoopState() {
        return currentLoopState;
    }
    
    // Node output management (for edge connections)
    public void setNodeOutput(String nodeId, String port, Object value) {
        String key = nodeId + ":" + port;
        nodeOutputs.put(key, value);
    }
    
    public Object getNodeOutput(String nodeId, String port) {
        String key = nodeId + ":" + port;
        return nodeOutputs.get(key);
    }
    
    public Object getNodeOutput(String nodeId, String port, Object defaultValue) {
        String key = nodeId + ":" + port;
        return nodeOutputs.getOrDefault(key, defaultValue);
    }
    
    /**
     * Gets all node outputs as a map of nodeId -> map of port -> value.
     * Used for building template context with node outputs.
     */
    public Map<String, Map<String, Object>> getAllNodeOutputs() {
        Map<String, Map<String, Object>> result = new HashMap<>();
        for (Map.Entry<String, Object> entry : nodeOutputs.entrySet()) {
            String key = entry.getKey();
            int colonIndex = key.indexOf(':');
            if (colonIndex > 0) {
                String nodeId = key.substring(0, colonIndex);
                String port = key.substring(colonIndex + 1);
                result.computeIfAbsent(nodeId, k -> new HashMap<>()).put(port, entry.getValue());
            }
        }
        return result;
    }
    
    // Execution state
    public String getCurrentNodeId() { return currentNodeId; }
    public void setCurrentNodeId(String currentNodeId) { this.currentNodeId = currentNodeId; }
    
    // Execution control
    public void stopExecution() {
        this.stopped = true;
    }
    
    public void stopExecution(String message) {
        this.stopped = true;
        this.stopMessage = message;
    }
    
    public boolean isStopped() {
        return stopped;
    }
    
    public String getStopMessage() {
        return stopMessage;
    }
    
    // Error handling
    public void setError(Throwable error) {
        this.hasError = true;
        this.error = error;
    }
    
    public void setError(String blockId, Throwable error) {
        this.hasError = true;
        this.error = error;
        this.errorBlockId = blockId;
    }
    
    public boolean hasError() {
        return hasError;
    }
    
    public Throwable getError() {
        return error;
    }
    
    public String getErrorBlockId() {
        return errorBlockId;
    }
    
    /**
     * Sets the current block ID for error context.
     */
    public void setCurrentBlockId(String blockId) {
        this.currentBlockId = blockId;
    }
    
    /**
     * Gets the current block ID for error context.
     */
    public String getCurrentBlockId() {
        return currentBlockId;
    }
    
    public void clearError() {
        this.hasError = false;
        this.error = null;
        this.errorBlockId = null;
    }
    
    // Deferred reply
    public void setDeferredReply(boolean deferred) {
        this.deferredReply = deferred;
    }
    
    public boolean isDeferredReply() {
        return deferredReply;
    }
    
    public void setHook(InteractionHook hook) {
        this.hook = hook;
        if (hook != null) {
            this.deferredReply = true;
        }
    }
    
    public InteractionHook getHook() {
        return hook;
    }
    
    // Reply tracking
    public void markReplySent() {
        this.replySent = true;
    }
    
    public boolean isReplySent() {
        return replySent;
    }
    
    // Data access helpers (these will be used by Liquid template engine)
    // Analytics, config, roster, economy access will be provided via data access blocks
    // or directly accessible in Liquid templates through the context
    
    // Execution log access
    public WorkflowExecutionLog getExecutionLog() {
        return executionLog;
    }
    
    public void setExecutionLog(WorkflowExecutionLog executionLog) {
        this.executionLog = executionLog;
    }

    public ExecutionMode getExecutionMode() {
        return executionMode;
    }

    public boolean isDryRun() {
        return executionMode == ExecutionMode.DRY_RUN;
    }

    public void addSideEffectPreview(String previewType, Map<String, Object> preview) {
        sideEffectPreviews.add(normalizeTraceEntry(previewType, preview, true));
    }

    public void addLiveRead(String previewType, String title, String description, Map<String, ?> details) {
        Map<String, Object> preview = new HashMap<>();
        if (title != null && !title.isBlank()) {
            preview.put("title", title);
        }
        if (description != null && !description.isBlank()) {
            preview.put("description", description);
        }
        if (details != null && !details.isEmpty()) {
            preview.put("details", new HashMap<>(details));
        }
        liveReads.add(normalizeTraceEntry(previewType, preview, false));
    }

    public List<Map<String, Object>> getSideEffectPreviews() {
        return new ArrayList<>(sideEffectPreviews);
    }

    public List<Map<String, Object>> getLiveReads() {
        return new ArrayList<>(liveReads);
    }

    public void addWarning(String warning) {
        if (warning != null && !warning.isBlank()) {
            warnings.add(warning);
        }
    }

    public List<String> getWarnings() {
        return new ArrayList<>(warnings);
    }

    private Map<String, Object> normalizeTraceEntry(String previewType, Map<String, Object> preview, boolean simulated) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("kind", previewType);
        payload.put("type", previewType);
        payload.put("blockId", currentBlockId);
        payload.put("simulated", simulated);

        Map<String, Object> raw = preview != null ? new HashMap<>(preview) : new HashMap<>();
        Object title = raw.remove("title");
        Object summary = raw.containsKey("summary") ? raw.remove("summary") : raw.remove("description");
        Object details = raw.remove("details");

        payload.put("title", title != null ? String.valueOf(title) : toTitle(previewType));
        payload.put("summary", summary != null ? String.valueOf(summary) : (simulated
                ? "Would perform this action during live execution."
                : "Read live data during dry run."));

        Map<String, Object> normalizedDetails = new HashMap<>();
        if (details instanceof Map<?, ?> detailsMap) {
            for (Map.Entry<?, ?> entry : detailsMap.entrySet()) {
                normalizedDetails.put(String.valueOf(entry.getKey()), entry.getValue());
            }
        }
        normalizedDetails.putAll(raw);
        payload.put("details", normalizedDetails);
        return payload;
    }

    private String toTitle(String previewType) {
        if (previewType == null || previewType.isBlank()) {
            return "Workflow preview";
        }
        String[] words = previewType.toLowerCase(Locale.ROOT).split("_");
        StringBuilder builder = new StringBuilder();
        for (String word : words) {
            if (word.isBlank()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return builder.toString();
    }
    
    // Utility methods
    public void log(String message) {
        // Escape format specifiers in the message to prevent String.format errors
        // Replace % with %% so it's treated as a literal percent sign
        String escapedMessage = message.replace("%", "%%");
        Log.info("[WorkflowExecution] " + escapedMessage);
    }
    
    public void logError(String message) {
        logError(message, null);
    }
    
    public void logError(String message, Throwable throwable) {
        if (throwable != null) {
            Log.error("[WorkflowExecution] " + message, throwable);
            WorkflowErrorHandler.handleError(this, throwable, null);
        } else {
            Log.error("[WorkflowExecution] " + message);
            // If no throwable provided, create a generic error
            WorkflowErrorHandler.handleError(this, new RuntimeException(message), null);
        }
    }
    
    /**
     * Logs a block execution to the execution log.
     */
    public void logBlockExecution(String blockId, String blockType, Map<String, Object> inputs, 
                                  Map<String, Object> outputs, long startTime, long endTime, 
                                  String status, String errorMessage) {
        logBlockExecution(blockId, blockType, inputs, outputs, null, startTime, endTime, status, errorMessage);
    }
    
    /**
     * Logs a block execution to the execution log with template rendering details and execution context.
     */
    public void logBlockExecution(String blockId, String blockType, Map<String, Object> inputs, 
                                  Map<String, Object> outputs, Map<String, WorkflowExecutionLog.TemplateRendering> templateRenderings,
                                  long startTime, long endTime, String status, String errorMessage) {
        if (executionLog != null) {
            WorkflowExecutionLog.BlockExecutionLog entry = new WorkflowExecutionLog.BlockExecutionLog(blockId, blockType);
            entry.setInputs(inputs);
            entry.setOutputs(outputs);
            if (templateRenderings != null) {
                entry.setTemplateRenderings(templateRenderings);
            }
            
            // Capture execution context
            WorkflowExecutionLog.ExecutionContext execContext = buildExecutionContext();
            entry.setExecutionContext(execContext);
            
            entry.setExecutionTimeMs(endTime - startTime);
            if (errorMessage != null) {
                entry.setError(errorMessage);
            }
            executionLog.addBlockLog(entry);
        }
    }
    
    /**
     * Builds an ExecutionContext object from the current workflow execution context.
     * This captures all available context that was available to the block at execution time.
     */
    private WorkflowExecutionLog.ExecutionContext buildExecutionContext() {
        WorkflowExecutionLog.ExecutionContext context = new WorkflowExecutionLog.ExecutionContext();
        
        // User context
        User user = getUser();
        if (user != null) {
            Map<String, Object> userMap = new HashMap<>();
            userMap.put("id", user.getId());
            userMap.put("name", user.getName());
            userMap.put("mention", user.getAsMention());
            context.setUser(userMap);
        }
        
        // Guild context
        Guild guild = getGuild();
        if (guild != null) {
            Map<String, Object> guildMap = new HashMap<>();
            guildMap.put("id", guild.getId());
            guildMap.put("name", guild.getName());
            context.setGuild(guildMap);
        }
        
        // Channel context (may be null for scheduled workflows)
        MessageChannel channel = getChannel();
        if (channel != null) {
            Map<String, Object> channelMap = new HashMap<>();
            channelMap.put("id", channel.getId());
            channelMap.put("name", channel.getName());
            if (channel instanceof net.dv8tion.jda.api.entities.channel.middleman.GuildChannel guildChannel) {
                channelMap.put("mention", guildChannel.getAsMention());
            }
            context.setChannel(channelMap);
        }
        
        // Workflow variables (copy to avoid exposing internal state)
        context.setWorkflowVariables(new HashMap<>(getWorkflowVariables()));
        
        // Global variables (copy to avoid exposing internal state)
        context.setGlobalVariables(new HashMap<>(getGlobalVariables()));
        
        // Node outputs from previous blocks
        Map<String, Map<String, Object>> allNodeOutputs = getAllNodeOutputs();
        // Convert to a more readable format: nodeId -> { port1: value1, port2: value2 }
        Map<String, Object> nodeOutputsMap = new HashMap<>();
        for (Map.Entry<String, Map<String, Object>> entry : allNodeOutputs.entrySet()) {
            nodeOutputsMap.put(entry.getKey(), new HashMap<>(entry.getValue()));
        }
        context.setNodeOutputs(nodeOutputsMap);
        
        // Loop state (if in a loop)
        LoopIterationState loopState = getCurrentLoopState();
        if (loopState != null) {
            Map<String, Object> loopMap = new HashMap<>();
            loopMap.put("item", loopState.getItem());
            loopMap.put("index", loopState.getIndex());
            loopMap.put("index0", loopState.getIndex0());
            loopMap.put("first", loopState.isFirst());
            loopMap.put("last", loopState.isLast());
            loopMap.put("length", loopState.getLength());
            context.setLoopState(loopMap);
        }
        
        return context;
    }
    
    /**
     * Records a template rendering for logging purposes.
     */
    public void recordTemplateRendering(String fieldName, String rawTemplate, String renderedValue) {
        if (this.templateRenderings == null) {
            this.templateRenderings = new HashMap<>();
        }
        this.templateRenderings.put(fieldName, new WorkflowExecutionLog.TemplateRendering(rawTemplate, renderedValue));
    }
    
    /**
     * Gets all template renderings recorded for the current block execution.
     */
    public Map<String, WorkflowExecutionLog.TemplateRendering> getTemplateRenderings() {
        return templateRenderings != null ? new HashMap<>(templateRenderings) : new HashMap<>();
    }
    
    /**
     * Clears all template renderings (called after logging a block execution).
     */
    public void clearTemplateRenderings() {
        if (this.templateRenderings != null) {
            this.templateRenderings.clear();
        }
    }
    
    /**
     * Represents the state of a loop iteration.
     * Provides access to loop.item, loop.index, loop.first, loop.last, etc.
     */
    public static class LoopIterationState {
        private final Object item;
        private final int index;
        private final int index0;
        private final boolean first;
        private final boolean last;
        private final int length;
        
        public LoopIterationState(Object item, int index, int length) {
            this.item = item;
            this.index = index + 1; // 1-based index
            this.index0 = index; // 0-based index
            this.first = index == 0;
            this.last = index == length - 1;
            this.length = length;
        }
        
        public Object getItem() { return item; }
        public int getIndex() { return index; }
        public int getIndex0() { return index0; }
        public boolean isFirst() { return first; }
        public boolean isLast() { return last; }
        public int getLength() { return length; }
    }
}
