package dev.coolbot.bot.services.workflow;

import com.cronutils.model.Cron;
import com.cronutils.model.CronType;
import com.cronutils.model.definition.CronDefinitionBuilder;
import com.cronutils.model.time.ExecutionTime;
import com.cronutils.parser.CronParser;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import dev.coolbot.bot.managers.workflow.WorkflowExecutor;
import dev.coolbot.bot.managers.workflow.WorkflowService;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Schedules and executes scheduled workflows based on cron expressions.
 * Loads all active SCHEDULED workflows on startup and schedules them to run at their specified times.
 */
public class WorkflowScheduler {
    
    private static WorkflowScheduler instance;
    private final Map<String, ScheduledFuture<?>> scheduledTasks = new HashMap<>();
    private final WorkflowService workflowService = new WorkflowService();
    private final CronParser cronParser;
    
    private WorkflowScheduler() {
        // Initialize cron parser (Unix cron format)
        cronParser = new CronParser(
            CronDefinitionBuilder.instanceDefinitionFor(CronType.UNIX)
        );
    }
    
    public static synchronized WorkflowScheduler getInstance() {
        if (instance == null) {
            instance = new WorkflowScheduler();
        }
        return instance;
    }
    
    /**
     * Initializes the scheduler by loading all active scheduled workflows and scheduling them.
     * Should be called on bot startup.
     */
    public void initialize() {
        Log.info("Initializing WorkflowScheduler...");
        RosterWorkflowService.initialize();
        
        try {
            // Load all active scheduled workflows from all guilds
            for (Guild guild : Bot.jda.getGuilds()) {
                try {
                    List<Workflow> workflows = workflowService.getWorkflowsByGuild(guild.getId());
                    for (Workflow workflow : workflows) {
                        if (workflow.getType() == Workflow.WorkflowType.SCHEDULED && workflow.isActive()) {
                            scheduleWorkflow(workflow);
                        }
                    }
                } catch (Exception e) {
                    Log.error("Failed to load scheduled workflows for guild " + guild.getId() + ": " + e.getMessage(), e);
                }
            }
            
            Log.info("WorkflowScheduler initialized. Scheduled " + scheduledTasks.size() + " workflows.");
        } catch (Exception e) {
            Log.error("Failed to initialize WorkflowScheduler: " + e.getMessage(), e);
        }
    }
    
    /**
     * Schedules a workflow to run based on its cron expression.
     * If the workflow is already scheduled, it will be rescheduled.
     */
    public void scheduleWorkflow(Workflow workflow) {
        if (workflow == null || workflow.getType() != Workflow.WorkflowType.SCHEDULED || !workflow.isActive()) {
            return;
        }
        
        // Cancel existing task if any
        unscheduleWorkflow(workflow.getSnowflakeID());
        
        try {
            // Find the scheduled_start node
            Workflow.WorkflowNode startNode = workflow.getNodes().stream()
                .filter(n -> "scheduled_start".equals(n.getType()))
                .findFirst()
                .orElse(null);
            
            if (startNode == null) {
                Log.warn("Scheduled workflow " + workflow.getSnowflakeID() + " has no scheduled_start node");
                return;
            }
            
            // Get cron expression from node data
            Map<String, Object> nodeData = startNode.getData();
            if (nodeData == null) {
                Log.warn("Scheduled workflow " + workflow.getSnowflakeID() + " scheduled_start node has no data");
                return;
            }
            
            Object cronExprObj = nodeData.get("cron_expression");
            if (cronExprObj == null || cronExprObj.toString().trim().isEmpty()) {
                Log.warn("Scheduled workflow " + workflow.getSnowflakeID() + " has no cron_expression");
                return;
            }
            
            String cronExpression = cronExprObj.toString().trim();
            
            // Get timezone (default to UTC)
            String timezoneStr = "UTC";
            Object timezoneObj = nodeData.get("timezone");
            if (timezoneObj != null && !timezoneObj.toString().trim().isEmpty()) {
                timezoneStr = timezoneObj.toString().trim();
            }
            
            ZoneId timezone;
            try {
                timezone = ZoneId.of(timezoneStr);
            } catch (Exception e) {
                Log.warn("Invalid timezone '" + timezoneStr + "' for workflow " + workflow.getSnowflakeID() + ", using UTC");
                timezone = ZoneId.of("UTC");
            }
            
            // Parse cron expression
            Cron cron;
            try {
                cron = cronParser.parse(cronExpression);
            } catch (Exception e) {
                Log.error("Invalid cron expression '" + cronExpression + "' for workflow " + workflow.getSnowflakeID() + ": " + e.getMessage());
                return;
            }
            
            ExecutionTime executionTime = ExecutionTime.forCron(cron);
            
            // Get next execution time
            ZonedDateTime now = ZonedDateTime.now(timezone);
            java.util.Optional<ZonedDateTime> nextExecution = executionTime.nextExecution(now);
            
            if (nextExecution.isEmpty()) {
                Log.warn("No next execution time found for workflow " + workflow.getSnowflakeID() + " with cron: " + cronExpression);
                return;
            }
            
            ZonedDateTime nextExec = nextExecution.get();
            long delayMs = java.time.Duration.between(now, nextExec).toMillis();
            
            if (delayMs < 0) {
                Log.warn("Next execution time is in the past for workflow " + workflow.getSnowflakeID());
                return;
            }
            
            // Schedule the task
            ScheduledFuture<?> future = Bot.scheduler.schedule(() -> {
                executeScheduledWorkflow(workflow.getSnowflakeID());
                // After execution, reschedule for next time
                rescheduleWorkflow(workflow.getSnowflakeID());
            }, delayMs, TimeUnit.MILLISECONDS);
            
            scheduledTasks.put(workflow.getSnowflakeID(), future);
            Log.info("Scheduled workflow '" + workflow.getName() + "' (" + workflow.getSnowflakeID() + ") to run at " + nextExec + " (in " + delayMs + "ms)");
            
        } catch (Exception e) {
            Log.error("Failed to schedule workflow " + workflow.getSnowflakeID() + ": " + e.getMessage(), e);
        }
    }
    
    /**
     * Reschedules a workflow (called after execution to schedule the next run).
     */
    private void rescheduleWorkflow(String workflowId) {
        try {
            Workflow workflow = workflowService.getWorkflow(workflowId);
            if (workflow != null && workflow.isActive() && workflow.getType() == Workflow.WorkflowType.SCHEDULED) {
                scheduleWorkflow(workflow);
            }
        } catch (Exception e) {
            Log.error("Failed to reschedule workflow " + workflowId + ": " + e.getMessage(), e);
        }
    }
    
    /**
     * Unschedules a workflow (cancels its scheduled task).
     */
    public void unscheduleWorkflow(String workflowId) {
        ScheduledFuture<?> future = scheduledTasks.remove(workflowId);
        if (future != null) {
            future.cancel(false);
            Log.debug("Unscheduled workflow " + workflowId);
        }
    }
    
    /**
     * Executes a scheduled workflow.
     */
    private void executeScheduledWorkflow(String workflowId) {
        try {
            Workflow workflow = workflowService.getWorkflow(workflowId);
            if (workflow == null || !workflow.isActive() || workflow.getType() != Workflow.WorkflowType.SCHEDULED) {
                Log.warn("Cannot execute scheduled workflow " + workflowId + " - not found, inactive, or wrong type");
                return;
            }
            
            Guild guild = Bot.jda.getGuildById(workflow.getGuildId());
            if (guild == null) {
                Log.warn("Cannot execute scheduled workflow " + workflowId + " - guild not found: " + workflow.getGuildId());
                return;
            }
            
            GuildManager guildManager = Bot.guildManagers.get(workflow.getGuildId());
            if (guildManager == null) {
                Log.warn("Cannot execute scheduled workflow " + workflowId + " - guild manager not found");
                return;
            }
            
            Log.info("Executing scheduled workflow: " + workflow.getName() + " (" + workflowId + ")");
            
            // Create execution context without an interaction event (scheduled workflows don't have one)
            // We'll create a minimal context with just the guild and timestamp
            WorkflowExecutionContext context = createScheduledContext(workflow, guildManager);
            
            // Execute workflow
            WorkflowExecutor executor = new WorkflowExecutor();
            executor.execute(workflow, context);
            
            Log.debug("Scheduled workflow execution completed: " + workflow.getName());
            
        } catch (Exception e) {
            Log.error("Error executing scheduled workflow " + workflowId + ": " + e.getMessage(), e);
        }
    }
    
    /**
     * Creates an execution context for a scheduled workflow.
     * Scheduled workflows don't have interaction events, so we create a minimal context.
     */
    private WorkflowExecutionContext createScheduledContext(Workflow workflow, GuildManager guildManager) {
        // Load global variables
        dev.coolbot.bot.managers.workflow.GlobalVariableService variableService = 
            new dev.coolbot.bot.managers.workflow.GlobalVariableService();
        Map<String, Object> globalVariables = variableService.loadGlobalVariablesMap(workflow.getGuildId());
        
        // Create context with null event (scheduled workflows don't have interaction events)
        WorkflowExecutionContext context = new WorkflowExecutionContext((net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent) null, workflow, guildManager, globalVariables);
        
        // Set timestamp variable for scheduled workflows
        context.setVariable("timestamp", System.currentTimeMillis());
        
        return context;
    }
    
    /**
     * Reloads all scheduled workflows (useful after workflow updates).
     */
    public void reloadScheduledWorkflows() {
        Log.info("Reloading scheduled workflows...");
        
        // Cancel all existing tasks
        for (String workflowId : new java.util.HashSet<>(scheduledTasks.keySet())) {
            unscheduleWorkflow(workflowId);
        }
        
        // Reschedule all active scheduled workflows
        initialize();
    }
    
    /**
     * Reloads a specific workflow (useful after workflow update).
     */
    public void reloadWorkflow(String workflowId) {
        try {
            unscheduleWorkflow(workflowId);
            Workflow workflow = workflowService.getWorkflow(workflowId);
            if (workflow != null && workflow.getType() == Workflow.WorkflowType.SCHEDULED && workflow.isActive()) {
                scheduleWorkflow(workflow);
            }
        } catch (Exception e) {
            Log.error("Failed to reload workflow " + workflowId + ": " + e.getMessage(), e);
        }
    }
}

