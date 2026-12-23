package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.services.DefaultFeatureLimits;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.db.objects.WorkflowExecutionLog;
import dev.coolbot.bot.api.v2.dto.WorkflowExecutionTraceDTO;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.workflow.*;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.*;

public class WorkflowController {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();
    private final WorkflowService workflowService = new WorkflowService();
    
    public WorkflowController() {
        new RosterAutomationController();
        // GET routes
        Spark.get(path("/workflows/blocks/types"), this::handleGetBlockTypes);
        Spark.get(path("/workflows/context/variables"), this::handleGetContextVariables);
        Spark.get(path("/workflows/byguild/:guildid"), this::handleGetWorkflowsByGuild);
        Spark.get(path("/workflows/:id"), this::handleGetWorkflow);
        Spark.get(path("/workflows/:id/versions"), this::handleGetWorkflowVersions);
        Spark.get(path("/workflows/:id/logs"), this::handleGetWorkflowLogs);
        Spark.get(path("/workflows/:id/export"), this::handleExportWorkflow);
        
        // POST routes
        Spark.post(path("/workflows"), this::handleCreateWorkflow);
        Spark.post(path("/workflows/:id"), this::handleUpdateWorkflow);
        Spark.post(path("/workflows/:id/validate"), this::handleValidateWorkflow);
        Spark.post(path("/workflows/:id/restore"), this::handleRestoreWorkflow);
        Spark.post(path("/workflows/:id/execute"), this::handleExecuteWorkflow);
        Spark.post(path("/workflows/:id/child"), this::handleCreateChildWorkflow);
        Spark.post(path("/workflows/import"), this::handleImportWorkflow);
        
        // DELETE routes
        Spark.delete(path("/workflows/:id"), this::handleDeleteWorkflow);
    }
    
    private String path(String route) {
        return URL_SLUG + route;
    }
    
    private Object handleGetWorkflow(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String snowflakeID = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/workflows/:id", req);
            }
            
            Workflow workflow = workflowService.getWorkflow(snowflakeID);
            if (workflow == null) {
                return ApiResponse.error("NOT_FOUND", "Workflow not found", "id", "/workflows/:id", req);
            }
            
            Guild guild = Bot.jda.getGuildById(workflow.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/workflows/:id", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/workflows/:id", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view workflows", "user", "/workflows/:id", req);
            }
            
            return ApiResponse.success(workflow, "/workflows/:id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve workflow", null, "/workflows/:id", req);
        }
    }
    
    private Object handleGetWorkflowsByGuild(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.params(":guildid");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/workflows/byguild/:guildid", req);
            }
            if (!guildCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/workflows/byguild/:guildid", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/workflows/byguild/:guildid", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/workflows/byguild/:guildid", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view workflows", "user", "/workflows/byguild/:guildid", req);
            }
            
            List<Workflow> workflows = workflowService.getWorkflowsByGuild(guildId);
            
            return ApiResponse.success(workflows, "/workflows/byguild/:guildid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve workflows", null, "/workflows/byguild/:guildid", req);
        }
    }
    
    private Object handleCreateWorkflow(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/workflows", req);
            }
            
            Workflow workflow = gson.fromJson(req.body(), Workflow.class);
            if (workflow == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid workflow JSON", "body", "/workflows", req);
            }
            
            if (workflow.getGuildId() == null || workflow.getGuildId().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Guild ID is required", "guildId", "/workflows", req);
            }
            
            Guild guild = Bot.jda.getGuildById(workflow.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/workflows", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/workflows", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to create workflows", "user", "/workflows", req);
            }

            if (wouldExceedActiveWorkflowLimit(workflow.getGuildId(), workflow, null)) {
                return ApiResponse.error("PLAN_UPGRADE_REQUIRED", "Your current plan has reached the active workflow limit.", "planTier", "/workflows", req);
            }

            workflow.setCreatedBy(uId);
            
            Workflow createdWorkflow = workflowService.createWorkflow(workflow);
            
            // Reload workflows and update Discord commands
            dev.coolbot.bot.managers.GuildManager guildManager = dev.coolbot.bot.Bot.guildManagers.get(workflow.getGuildId());
            if (guildManager != null) {
                guildManager.reloadWorkflows();
            }
            
            // If this is a scheduled workflow, schedule it
            if (createdWorkflow.getType() == Workflow.WorkflowType.SCHEDULED && createdWorkflow.isActive()) {
                dev.coolbot.bot.services.workflow.WorkflowScheduler.getInstance().scheduleWorkflow(createdWorkflow);
            }
            
            Log.info("API v2 - Create Workflow: Workflow created - snowflakeID=" + createdWorkflow.getSnowflakeID() + ", userId=" + uId);
            RealtimeEvents.publishWorkflowUpdated(createdWorkflow.getGuildId(), createdWorkflow.getSnowflakeID(), "created", uId);
            return ApiResponse.success(createdWorkflow, "/workflows", req);
        } catch (IllegalArgumentException e) {
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), null, "/workflows", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create workflow: " + e.getMessage(), null, "/workflows", req);
        }
    }
    
    private Object handleUpdateWorkflow(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String snowflakeID = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/workflows/:id", req);
            }
            
            Workflow existingWorkflow = workflowService.getWorkflow(snowflakeID);
            Workflow workflowFromBody = gson.fromJson(req.body(), Workflow.class);
            if (workflowFromBody == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid workflow JSON", "body", "/workflows/:id", req);
            }
            
            // If workflow doesn't exist, create it (new workflow with generated ID)
            if (existingWorkflow == null) {
                // Validate guild ID
                if (workflowFromBody.getGuildId() == null || workflowFromBody.getGuildId().isEmpty()) {
                    return ApiResponse.error("VALIDATION_ERROR", "Guild ID is required", "guildId", "/workflows/:id", req);
                }
                
                Guild guild = Bot.jda.getGuildById(workflowFromBody.getGuildId());
                if (guild == null) {
                    return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/workflows/:id", req);
                }
                
                Member member = guild.getMemberById(uId);
                if (member == null) {
                    return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/workflows/:id", req);
                }
                
                if (!Authz.canManageServer(member)) {
                    return ApiResponse.error("FORBIDDEN", "Insufficient permissions to create workflows", "user", "/workflows/:id", req);
                }

                if (wouldExceedActiveWorkflowLimit(workflowFromBody.getGuildId(), workflowFromBody, null)) {
                    return ApiResponse.error("PLAN_UPGRADE_REQUIRED", "Your current plan has reached the active workflow limit.", "planTier", "/workflows/:id", req);
                }

                // Set the snowflakeID from the URL parameter and create the workflow
                workflowFromBody.setSnowflakeID(snowflakeID);
                workflowFromBody.setCreatedBy(uId);
                
                Workflow createdWorkflow = workflowService.createWorkflow(workflowFromBody);
                
                // Reload workflows and update Discord commands
                dev.coolbot.bot.managers.GuildManager guildManager = dev.coolbot.bot.Bot.guildManagers.get(createdWorkflow.getGuildId());
                if (guildManager != null) {
                    guildManager.reloadWorkflows();
                }
                
                // If this is a scheduled workflow, schedule it
                if (createdWorkflow.getType() == Workflow.WorkflowType.SCHEDULED && createdWorkflow.isActive()) {
                    dev.coolbot.bot.services.workflow.WorkflowScheduler.getInstance().scheduleWorkflow(createdWorkflow);
                }
                
                Log.info("API v2 - Create Workflow (via /:id): Workflow created - snowflakeID=" + createdWorkflow.getSnowflakeID() + ", userId=" + uId);
                RealtimeEvents.publishWorkflowUpdated(createdWorkflow.getGuildId(), createdWorkflow.getSnowflakeID(), "created", uId);
                return ApiResponse.success(createdWorkflow, "/workflows/:id", req);
            }
            
            // Workflow exists, update it
            Guild guild = Bot.jda.getGuildById(existingWorkflow.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/workflows/:id", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/workflows/:id", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to update workflows", "user", "/workflows/:id", req);
            }

            if (wouldExceedActiveWorkflowLimit(existingWorkflow.getGuildId(), workflowFromBody, existingWorkflow)) {
                return ApiResponse.error("PLAN_UPGRADE_REQUIRED", "Your current plan has reached the active workflow limit.", "planTier", "/workflows/:id", req);
            }

            Workflow savedWorkflow = workflowService.updateWorkflow(snowflakeID, workflowFromBody);
            
            // Check if isActive status changed (important for Discord command registration)
            boolean wasActive = existingWorkflow.isActive();
            boolean isActive = savedWorkflow.isActive();
            boolean isSlashCommand = existingWorkflow.getType() == Workflow.WorkflowType.SLASH_COMMAND || 
                                    savedWorkflow.getType() == Workflow.WorkflowType.SLASH_COMMAND;
            
            // Reload workflows and update Discord commands
            // Always reload to ensure commands are properly registered/unregistered
            dev.coolbot.bot.managers.GuildManager guildManager = dev.coolbot.bot.Bot.guildManagers.get(existingWorkflow.getGuildId());
            if (guildManager != null) {
                if (isSlashCommand && wasActive != isActive) {
                    // Active status changed for slash command - log and reload
                    Log.info("Workflow " + snowflakeID + " (SLASH_COMMAND) active status changed from " + wasActive + " to " + isActive + 
                            " - reloading workflows and updating Discord commands");
                }
                guildManager.reloadWorkflows();
            }
            
            // Handle scheduled workflow updates
            // Check if workflow was previously scheduled or is now scheduled
            boolean wasScheduled = existingWorkflow.getType() == Workflow.WorkflowType.SCHEDULED;
            boolean isScheduled = savedWorkflow.getType() == Workflow.WorkflowType.SCHEDULED;
            
            if (wasScheduled || isScheduled) {
                // Always reload - this will unschedule if inactive or not scheduled, and reschedule if active and scheduled
                dev.coolbot.bot.services.workflow.WorkflowScheduler.getInstance().reloadWorkflow(savedWorkflow.getSnowflakeID());
            }
            
            Log.info("API v2 - Update Workflow: Workflow updated - snowflakeID=" + snowflakeID + ", userId=" + uId);
            RealtimeEvents.publishWorkflowUpdated(savedWorkflow.getGuildId(), savedWorkflow.getSnowflakeID(), "updated", uId, existingWorkflow, savedWorkflow);
            return ApiResponse.success(savedWorkflow, "/workflows/:id", req);
        } catch (IllegalArgumentException e) {
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), null, "/workflows/:id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update workflow: " + e.getMessage(), null, "/workflows/:id", req);
        }
    }
    
    private Object handleDeleteWorkflow(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String snowflakeID = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/workflows/:id", req);
            }
            
            Workflow workflow = workflowService.getWorkflow(snowflakeID);
            if (workflow == null) {
                return ApiResponse.error("NOT_FOUND", "Workflow not found", "id", "/workflows/:id", req);
            }
            
            Guild guild = Bot.jda.getGuildById(workflow.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/workflows/:id", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/workflows/:id", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to delete workflows", "user", "/workflows/:id", req);
            }
            
            boolean deleted = workflowService.deleteWorkflow(snowflakeID);
            if (!deleted) {
                return ApiResponse.error("INTERNAL_ERROR", "Failed to delete workflow", null, "/workflows/:id", req);
            }
            
            // Reload workflows and update Discord commands
            dev.coolbot.bot.managers.GuildManager guildManager = dev.coolbot.bot.Bot.guildManagers.get(workflow.getGuildId());
            if (guildManager != null) {
                guildManager.reloadWorkflows();
            }
            
            // If this was a scheduled workflow, unschedule it
            if (workflow.getType() == Workflow.WorkflowType.SCHEDULED) {
                dev.coolbot.bot.services.workflow.WorkflowScheduler.getInstance().unscheduleWorkflow(snowflakeID);
            }
            
            Log.info("API v2 - Delete Workflow: Workflow deleted - snowflakeID=" + snowflakeID + ", userId=" + uId);
            RealtimeEvents.publishWorkflowUpdated(workflow.getGuildId(), workflow.getSnowflakeID(), "deleted", uId);
            return ApiResponse.success(new HashMap<>(), "/workflows/:id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to delete workflow", null, "/workflows/:id", req);
        }
    }
    
    private Object handleGetWorkflowVersions(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String snowflakeID = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/workflows/:id/versions", req);
            }
            
            Workflow workflow = workflowService.getWorkflow(snowflakeID);
            if (workflow == null) {
                return ApiResponse.error("NOT_FOUND", "Workflow not found", "id", "/workflows/:id/versions", req);
            }
            
            Guild guild = Bot.jda.getGuildById(workflow.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/workflows/:id/versions", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/workflows/:id/versions", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view workflow versions", "user", "/workflows/:id/versions", req);
            }
            
            List<dev.coolbot.bot.db.objects.WorkflowVersion> versions = workflowService.getWorkflowVersions(snowflakeID);
            int maxVersions = DefaultFeatureLimits.WORKFLOW_VERSIONS;
            if (maxVersions != Integer.MAX_VALUE && versions.size() > maxVersions) {
                versions = new ArrayList<>(versions.subList(0, maxVersions));
            }
            return ApiResponse.success(versions, "/workflows/:id/versions", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve workflow versions", null, "/workflows/:id/versions", req);
        }
    }
    
    private Object handleRestoreWorkflow(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String snowflakeID = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/workflows/:id/restore", req);
            }
            
            // Parse version from request body
            @SuppressWarnings("unchecked")
            Map<String, Object> body = gson.fromJson(req.body(), Map.class);
            if (body == null || !body.containsKey("version")) {
                return ApiResponse.error("VALIDATION_ERROR", "Version is required in request body", "version", "/workflows/:id/restore", req);
            }
            
            int version = ((Number) body.get("version")).intValue();
            
            Workflow workflow = workflowService.getWorkflow(snowflakeID);
            if (workflow == null) {
                return ApiResponse.error("NOT_FOUND", "Workflow not found", "id", "/workflows/:id/restore", req);
            }
            
            Guild guild = Bot.jda.getGuildById(workflow.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/workflows/:id/restore", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/workflows/:id/restore", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to restore workflows", "user", "/workflows/:id/restore", req);
            }
            
            Workflow restoredWorkflow = workflowService.restoreWorkflow(snowflakeID, version);
            
            // Reload workflows and update Discord commands
            dev.coolbot.bot.managers.GuildManager guildManager = dev.coolbot.bot.Bot.guildManagers.get(restoredWorkflow.getGuildId());
            if (guildManager != null) {
                guildManager.reloadWorkflows();
            }
            
            // Handle scheduled workflow updates after restore
            // Check if workflow was previously scheduled or is now scheduled
            boolean wasScheduled = workflow.getType() == Workflow.WorkflowType.SCHEDULED;
            boolean isScheduled = restoredWorkflow.getType() == Workflow.WorkflowType.SCHEDULED;
            
            if (wasScheduled || isScheduled) {
                // Always reload - this will unschedule if inactive or not scheduled, and reschedule if active and scheduled
                dev.coolbot.bot.services.workflow.WorkflowScheduler.getInstance().reloadWorkflow(restoredWorkflow.getSnowflakeID());
            }
            
            Log.info("API v2 - Restore Workflow: Workflow restored to version " + version + " - snowflakeID=" + snowflakeID + ", userId=" + uId);
            RealtimeEvents.publishWorkflowUpdated(restoredWorkflow.getGuildId(), restoredWorkflow.getSnowflakeID(), "restored", uId);
            return ApiResponse.success(restoredWorkflow, "/workflows/:id/restore", req);
        } catch (IllegalArgumentException e) {
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), null, "/workflows/:id/restore", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to restore workflow: " + e.getMessage(), null, "/workflows/:id/restore", req);
        }
    }
    
    private Object handleExportWorkflow(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String snowflakeID = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/workflows/:id/export", req);
            }
            
            Workflow workflow = workflowService.getWorkflow(snowflakeID);
            if (workflow == null) {
                return ApiResponse.error("NOT_FOUND", "Workflow not found", "id", "/workflows/:id/export", req);
            }
            
            Guild guild = Bot.jda.getGuildById(workflow.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/workflows/:id/export", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/workflows/:id/export", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to export workflows", "user", "/workflows/:id/export", req);
            }
            
            // Return the workflow as JSON (export format)
            // Remove server-specific fields that shouldn't be exported
            Map<String, Object> exportData = new HashMap<>();
            exportData.put("name", workflow.getName());
            exportData.put("description", workflow.getDescription());
            exportData.put("type", workflow.getType().toString());
            exportData.put("nodes", workflow.getNodes());
            exportData.put("edges", workflow.getEdges());
            exportData.put("exportedAt", System.currentTimeMillis());
            exportData.put("exportedBy", uId);
            
            Log.info("API v2 - Export Workflow: Workflow exported - snowflakeID=" + snowflakeID + ", userId=" + uId);
            return ApiResponse.success(exportData, "/workflows/:id/export", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to export workflow: " + e.getMessage(), null, "/workflows/:id/export", req);
        }
    }
    
    private Object handleImportWorkflow(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/workflows/import", req);
            }
            
            // Parse request body
            @SuppressWarnings("unchecked")
            Map<String, Object> importData = gson.fromJson(req.body(), Map.class);
            if (importData == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Request body is required", "body", "/workflows/import", req);
            }
            
            // Extract guildId from query parameter or request body
            String guildId = req.queryParams("guildId");
            if (guildId == null || guildId.isEmpty()) {
                guildId = (String) importData.get("guildId");
            }
            
            if (guildId == null || guildId.isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "guildId is required (query parameter or in body)", "guildId", "/workflows/import", req);
            }
            
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/workflows/import", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/workflows/import", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to import workflows", "user", "/workflows/import", req);
            }

            // Create workflow from import data
            Workflow importedWorkflow = gson.fromJson(gson.toJson(importData), Workflow.class);
            if (wouldExceedActiveWorkflowLimit(guildId, importedWorkflow, null)) {
                return ApiResponse.error("PLAN_UPGRADE_REQUIRED", "Your current plan has reached the active workflow limit.", "planTier", "/workflows/import", req);
            }
            
            // Validate required fields
            if (importedWorkflow.getName() == null || importedWorkflow.getName().isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "Workflow name is required", "name", "/workflows/import", req);
            }
            
            if (importedWorkflow.getType() == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Workflow type is required", "type", "/workflows/import", req);
            }
            
            // Set server-specific fields
            importedWorkflow.setGuildId(guildId);
            importedWorkflow.setCreatedBy(uId);
            importedWorkflow.setSnowflakeID(null); // Will be generated on create
            importedWorkflow.setActive(true);
            
            // Reset version and timestamps (will be set on create)
            importedWorkflow.version = 0;
            importedWorkflow.setCreatedAt(System.currentTimeMillis());
            importedWorkflow.setUpdatedAt(System.currentTimeMillis());
            
            // Clear parent/component IDs (imported workflows are standalone)
            importedWorkflow.setParentWorkflowId(null);
            importedWorkflow.setComponentId(null);
            importedWorkflow.setComponentType(null);
            
            // Create the workflow
            Workflow createdWorkflow = workflowService.createWorkflow(importedWorkflow);
            
            Log.info("API v2 - Import Workflow: Workflow imported - name=" + createdWorkflow.getName() + ", snowflakeID=" + createdWorkflow.getSnowflakeID() + ", userId=" + uId);
            RealtimeEvents.publishWorkflowUpdated(createdWorkflow.getGuildId(), createdWorkflow.getSnowflakeID(), "imported", uId);
            return ApiResponse.success(createdWorkflow, "/workflows/import", req);
        } catch (IllegalArgumentException e) {
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), null, "/workflows/import", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to import workflow: " + e.getMessage(), null, "/workflows/import", req);
        }
    }
    
    private Object handleValidateWorkflow(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/workflows/:id/validate", req);
            }
            
            Workflow workflow = gson.fromJson(req.body(), Workflow.class);
            if (workflow == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid workflow JSON", "body", "/workflows/:id/validate", req);
            }
            
            GuildManager guildManager = workflow.getGuildId() != null ? Bot.guildManagers.get(workflow.getGuildId()) : null;

            // Validate workflow
            dev.coolbot.bot.managers.workflow.WorkflowValidator validator = new dev.coolbot.bot.managers.workflow.WorkflowValidator();
            dev.coolbot.bot.managers.workflow.WorkflowValidator.ValidationResult result = validator.validate(workflow, null, null, guildManager);
            
            Map<String, Object> validationResult = new HashMap<>();
            validationResult.put("valid", result.isValid());
            validationResult.put("errors", result.getErrors());
            validationResult.put("warnings", result.getWarnings());
            validationResult.put("blockingIssues", result.getBlockingIssues());
            
            return ApiResponse.success(validationResult, "/workflows/:id/validate", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to validate workflow: " + e.getMessage(), null, "/workflows/:id/validate", req);
        }
    }
    
    private Object handleExecuteWorkflow(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String snowflakeID = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/workflows/:id/execute", req);
            }
            
            Workflow workflow = workflowService.getWorkflow(snowflakeID);
            if (workflow == null) {
                return ApiResponse.error("NOT_FOUND", "Workflow not found", "id", "/workflows/:id/execute", req);
            }
            
            Guild guild = Bot.jda.getGuildById(workflow.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/workflows/:id/execute", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/workflows/:id/execute", req);
            }
            
            // Only allow admins/owners to test execute workflows
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to execute workflows", "user", "/workflows/:id/execute", req);
            }
            
            WorkflowValidator validator = new WorkflowValidator();

            JsonObject body = JsonParser.parseString(req.body() != null && !req.body().isBlank() ? req.body() : "{}").getAsJsonObject();
            GuildManager guildManager = Bot.guildManagers.get(workflow.getGuildId());
            if (guildManager == null) {
                return ApiResponse.error("NOT_FOUND", "Guild manager not found", "guild", "/workflows/:id/execute", req);
            }

            if (body.has("scenario") && body.get("scenario").isJsonObject()) {
                JsonObject scenario = body.getAsJsonObject("scenario");
                if (scenario.has("userId") && !scenario.get("userId").isJsonNull()) {
                    Member requestedMember = guild.getMemberById(scenario.get("userId").getAsString());
                    if (requestedMember != null) {
                        member = requestedMember;
                    }
                }
            }

            WorkflowValidator.ValidationResult validation = validator.validate(workflow, workflowService, null, guildManager);

            MessageChannel channel = null;
            if (body.has("channelId") && !body.get("channelId").isJsonNull()) {
                channel = guild.getTextChannelById(body.get("channelId").getAsString());
            }
            if (channel == null && body.has("scenario") && body.get("scenario").isJsonObject()) {
                JsonObject scenario = body.getAsJsonObject("scenario");
                if (scenario.has("channelId") && !scenario.get("channelId").isJsonNull()) {
                    channel = guild.getGuildChannelById(scenario.get("channelId").getAsString()) instanceof MessageChannel messageChannel ? messageChannel : null;
                }
            }

            Map<String, Object> initialVariables = new HashMap<>();
            if (body.has("variables") && body.get("variables").isJsonObject()) {
                JsonObject variables = body.getAsJsonObject("variables");
                for (Map.Entry<String, JsonElement> entry : variables.entrySet()) {
                    initialVariables.put(entry.getKey(), gson.fromJson(entry.getValue(), Object.class));
                }
            }
            String messageContent = null;
            String messageId = null;
            if (body.has("scenario") && body.get("scenario").isJsonObject()) {
                JsonObject scenario = body.getAsJsonObject("scenario");
                if (scenario.has("messageContent") && !scenario.get("messageContent").isJsonNull()) {
                    messageContent = scenario.get("messageContent").getAsString();
                }
                if (scenario.has("messageId") && !scenario.get("messageId").isJsonNull()) {
                    messageId = scenario.get("messageId").getAsString();
                }
                if (scenario.has("variables") && scenario.get("variables").isJsonObject()) {
                    JsonObject variables = scenario.getAsJsonObject("variables");
                    for (Map.Entry<String, JsonElement> entry : variables.entrySet()) {
                        initialVariables.put(entry.getKey(), gson.fromJson(entry.getValue(), Object.class));
                    }
                }
            }

            WorkflowExecutionContext context = WorkflowExecutionContext.createDryRun(workflow, guildManager, member, channel, initialVariables, messageContent, messageId);
            WorkflowBlockCapabilities.InspectionResult capabilityInspection = WorkflowBlockCapabilities.inspectWorkflowDetailed(workflow, context);
            WorkflowExecutionTraceDTO trace = new WorkflowExecutionTraceDTO();
            trace.setDryRun(true);
            trace.setValid(validation.isValid() && capabilityInspection.getBlockingIssues().isEmpty() && validation.getBlockingIssues().isEmpty());
            trace.setValidationErrors(validation.getErrors());
            trace.setValidationWarnings(validation.getWarnings());
            List<String> blockingIssues = new ArrayList<>(validation.getBlockingIssues());
            blockingIssues.addAll(capabilityInspection.getBlockingIssues());
            trace.setBlockingIssues(blockingIssues);
            trace.setWarnings(capabilityInspection.getWarnings());

            if (validation.isValid() && blockingIssues.isEmpty()) {
                new WorkflowExecutor().execute(workflow, context);
                trace.setWorkflowVariables(context.getWorkflowVariables());
                trace.setGlobalVariables(context.getGlobalVariables());
                Map<String, Object> nodeOutputs = new HashMap<>();
                context.getAllNodeOutputs().forEach(nodeOutputs::put);
                trace.setNodeOutputs(nodeOutputs);
                trace.setSimulatedSideEffects(context.getSideEffectPreviews());
                trace.setLiveReads(context.getLiveReads());
                List<String> runtimeWarnings = new ArrayList<>(trace.getWarnings());
                runtimeWarnings.addAll(context.getWarnings());
                trace.setWarnings(runtimeWarnings);
                trace.setStopped(context.isStopped());
                trace.setStopMessage(context.getStopMessage());
                WorkflowExecutionLog executionLog = context.getExecutionLog();
                trace.setExecutionLog(executionLog);
                if (executionLog != null && executionLog.getBlockLogs() != null) {
                    trace.setExecutedNodeIds(executionLog.getBlockLogs().stream()
                            .map(WorkflowExecutionLog.BlockExecutionLog::getBlockId)
                            .filter(Objects::nonNull)
                            .toList());
                    trace.setError(executionLog.getError());
                }
            }

            RealtimeEvents.publishWorkflowUpdated(workflow.getGuildId(), workflow.getSnowflakeID(), "execute_requested", uId);
            
            return ApiResponse.success(trace, "/workflows/:id/execute", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to execute workflow: " + e.getMessage(), null, "/workflows/:id/execute", req);
        }
    }
    
    private Object handleGetWorkflowLogs(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String snowflakeID = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/workflows/:id/logs", req);
            }
            
            Workflow workflow = workflowService.getWorkflow(snowflakeID);
            if (workflow == null) {
                return ApiResponse.error("NOT_FOUND", "Workflow not found", "id", "/workflows/:id/logs", req);
            }
            
            Guild guild = Bot.jda.getGuildById(workflow.getGuildId());
            if (guild == null) {
                return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/workflows/:id/logs", req);
            }
            
            Member member = guild.getMemberById(uId);
            if (member == null) {
                return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/workflows/:id/logs", req);
            }
            
            if (!Authz.canManageServer(member)) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view workflow logs", "user", "/workflows/:id/logs", req);
            }
            
            List<dev.coolbot.bot.db.objects.WorkflowExecutionLog> logs = workflowService.getExecutionLogs(snowflakeID);
            int freeRunCap = DefaultFeatureLimits.WORKFLOW_HISTORY_RUN_CAP;
            int historyDays = DefaultFeatureLimits.WORKFLOW_HISTORY_DAYS;
            if (historyDays > 0 && historyDays != Integer.MAX_VALUE) {
                long cutoff = System.currentTimeMillis() - (historyDays * 24L * 60L * 60L * 1000L);
                List<dev.coolbot.bot.db.objects.WorkflowExecutionLog> filtered = new ArrayList<>();
                for (dev.coolbot.bot.db.objects.WorkflowExecutionLog log : logs) {
                    if (log != null && log.getTriggeredAt() >= cutoff) {
                        filtered.add(log);
                    }
                }
                logs = filtered;
            }
            if (freeRunCap != Integer.MAX_VALUE && logs.size() > freeRunCap) {
                logs = new ArrayList<>(logs.subList(0, freeRunCap));
            }
            
            return ApiResponse.success(logs, "/workflows/:id/logs", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve workflow logs", null, "/workflows/:id/logs", req);
        }
    }
    
    private Object handleGetBlockTypes(Request req, Response res) {
        try {
            // Return ALL block definitions from WorkflowBlockRegistry
            // The frontend will filter out hidden blocks (button_start, modal_start, select_start) for the sidebar
            // but we need all definitions available when loading existing workflows
            dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry registry = 
                dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry.getInstance();
            
            List<dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition> blocks = registry.getAllDefinitions();
            
            return ApiResponse.success(blocks, "/workflows/blocks/types", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve block types", null, "/workflows/blocks/types", req);
        }
    }
    
    private Object handleGetContextVariables(Request req, Response res) {
        try {
            dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata metadata = 
                buildContextVariableMetadata();
            
            return ApiResponse.success(metadata, "/workflows/context/variables", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve context variables", null, "/workflows/context/variables", req);
        }
    }
    
    private dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata buildContextVariableMetadata() {
        dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata metadata = 
            new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata();
        
        var rosterEventCategory = new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory(
            "Roster Event", "roster", "The roster that triggered this workflow");
        for (String field : List.of("id", "name", "owner_id", "channel_id", "start_time", "signup_count", "url")) {
            rosterEventCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
                field.replace('_', ' '), "{{ vars.event_roster." + field + " }}", "Available in roster-triggered workflows"));
        }
        rosterEventCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Event member ID", "{{ vars.event_member_id }}", "Member who signed up or withdrew; blank for other events"));
        metadata.getCategories().add(rosterEventCategory);

        // User context
        dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory userCategory = 
            new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory(
                "User", "user", "Discord user information from the interaction");
        userCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "User ID", "{{ user.id }}", "The Discord user ID"));
        userCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Username", "{{ user.name }}", "The Discord username"));
        userCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "User Mention", "{{ user.mention }}", "Mention string for the user"));
        metadata.getCategories().add(userCategory);
        
        // Guild context
        dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory guildCategory = 
            new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory(
                "Guild", "guild", "Discord server (guild) information");
        guildCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Guild ID", "{{ guild.id }}", "The Discord server ID"));
        guildCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Guild Name", "{{ guild.name }}", "The Discord server name"));
        metadata.getCategories().add(guildCategory);
        
        // Channel context
        dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory channelCategory = 
            new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory(
                "Channel", "channel", "Discord channel information (available for command/button interactions)");
        channelCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Channel ID", "{{ channel.id }}", "The Discord channel ID"));
        channelCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Channel Name", "{{ channel.name }}", "The Discord channel name"));
        channelCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Channel Mention", "{{ channel.mention }}", "Mention string for the channel"));
        metadata.getCategories().add(channelCategory);
        
        // User Analytics (for the user running the command)
        dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory userAnalyticsCategory = 
            new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory(
                "User Analytics", "analytics", "User engagement and activity analytics (for the user running the command)");
        userAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Engagement Score", "{{ analytics.user.engagement_score }}", "Total weighted engagement points"));
        userAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Average Messages Per Day", "{{ analytics.user.avg_messages_per_day }}", "Average messages sent per day (30d window)"));
        userAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Average Voice Minutes Per Day", "{{ analytics.user.avg_voice_minutes_per_day }}", "Average voice channel minutes per day (30d window)"));
        userAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Most Active Hour", "{{ analytics.user.most_active_hour }}", "Hour of day (0-23) when user is most active"));
        userAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Roster Bonus Points", "{{ analytics.user.roster_bonus_points }}", "Bonus points from roster attendance"));
        userAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Attended Rosters Count", "{{ analytics.user.attended_rosters.size }}", "Number of rosters user has attended"));
        userAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Signed Up Rosters Count", "{{ analytics.user.signed_up_rosters.size }}", "Number of rosters user has signed up for"));
        metadata.getCategories().add(userAnalyticsCategory);
        
        // Guild Analytics
        dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory guildAnalyticsCategory = 
            new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory(
                "Guild Analytics", "analytics", "Server-wide engagement and activity analytics");
        guildAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Active Members (30d)", "{{ analytics.guild.active_members_30d }}", "Number of active members in last 30 days"));
        guildAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Average Engagement Score", "{{ analytics.guild.engagement_score_avg }}", "Average engagement score across all members"));
        guildAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Average Messages Per Day", "{{ analytics.guild.avg_messages_per_day }}", "Average messages per day across all members"));
        guildAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Average Voice Minutes Per Day", "{{ analytics.guild.avg_voice_minutes_per_day }}", "Average voice minutes per day across all members"));
        guildAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Churn Rate (30d)", "{{ analytics.guild.churn_rate_30d }}", "Member churn rate percentage (last 30 days)"));
        guildAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Total Joins (30d)", "{{ analytics.guild.total_joins_30d }}", "Total member joins in last 30 days"));
        guildAnalyticsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Total Leaves (30d)", "{{ analytics.guild.total_leaves_30d }}", "Total member leaves in last 30 days"));
        metadata.getCategories().add(guildAnalyticsCategory);
        
        // Roster context (accessed by ID)
        dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory rosterCategory = 
            new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory(
                "Roster", "roster", "Roster event data (access by roster ID)");
        rosterCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Roster ID", "{{ roster[roster_id].id }}", "The roster ID"));
        rosterCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Roster Name", "{{ roster[roster_id].name }}", "The roster name"));
        rosterCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Roster Description", "{{ roster[roster_id].description }}", "The roster description"));
        rosterCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Roster Channel ID", "{{ roster[roster_id].channel_id }}", "The channel ID where the roster is posted"));
        rosterCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Roster Start Time", "{{ roster[roster_id].start_time }}", "Roster start time (Unix timestamp)"));
        rosterCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Roster Location", "{{ roster[roster_id].location }}", "Roster rendezvous/location"));
        metadata.getCategories().add(rosterCategory);
        
        // Variables (workflow-scoped)
        dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory varsCategory = 
            new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory(
                "Variables", "vars", "Workflow-scoped variables (set during execution)");
        varsCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Workflow Variable", "{{ vars.variable_name }}", "Access a workflow-scoped variable by name"));
        metadata.getCategories().add(varsCategory);
        
        // Global Variables
        dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory globalCategory = 
            new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory(
                "Global Variables", "global", "Global variables shared across all workflows");
        globalCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Global Variable", "{{ global.variable_name }}", "Access a global variable by name"));
        metadata.getCategories().add(globalCategory);
        
        // System Variables (Managed - Read-only bot/guild state)
        dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory systemCategory = 
            new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableCategory(
                "System Variables", "settings", "Managed system variables (read-only bot/guild state)");
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Next Scheduled Roster ID", "{{ global.sys_next_scheduled_roster_id }}", "ID of the next scheduled roster (null if none)"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Next Scheduled Roster Name", "{{ global.sys_next_scheduled_roster_name }}", "Name of the next scheduled roster"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Guild Member Count", "{{ global.sys_guild_member_count }}", "Total number of members in the server"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Guild Boost Level", "{{ global.sys_guild_boost_level }}", "Server boost tier (0-3)"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Guild Boost Count", "{{ global.sys_guild_boost_count }}", "Number of active boosts"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Guild Owner ID", "{{ global.sys_guild_owner_id }}", "Discord user ID of the server owner"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Total Channels", "{{ global.sys_guild_total_channels }}", "Total number of channels"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Active Voice Channels", "{{ global.sys_guild_active_voice_channels }}", "Number of voice channels with active members"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Total Roles", "{{ global.sys_guild_total_roles }}", "Total number of roles"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Current Timestamp (ms)", "{{ global.sys_current_timestamp_ms }}", "Current Unix timestamp in milliseconds"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Current Timestamp (s)", "{{ global.sys_current_timestamp_s }}", "Current Unix timestamp in seconds"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Current Year", "{{ global.sys_current_year }}", "Current year (UTC)"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Current Month", "{{ global.sys_current_month }}", "Current month (1-12, UTC)"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Current Day", "{{ global.sys_current_day }}", "Current day of month (1-31, UTC)"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Current Hour", "{{ global.sys_current_hour }}", "Current hour (0-23, UTC)"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Day of Week", "{{ global.sys_current_day_of_week }}", "Current day of week (1=Monday, 7=Sunday, UTC)"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Is Weekend", "{{ global.sys_is_weekend }}", "Whether current day is weekend (Saturday/Sunday)"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Is Weekday", "{{ global.sys_is_weekday }}", "Whether current day is weekday (Monday-Friday)"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Guild Online Members", "{{ global.sys_guild_online_members }}", "Count of members with online status"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Guild Idle Members", "{{ global.sys_guild_idle_members }}", "Count of members with idle status"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Guild DND Members", "{{ global.sys_guild_dnd_members }}", "Count of members with do-not-disturb status"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Guild Offline Members", "{{ global.sys_guild_offline_members }}", "Count of members with offline status"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Bot Uptime (ms)", "{{ global.sys_bot_uptime_ms }}", "Bot uptime in milliseconds"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Bot Uptime (s)", "{{ global.sys_bot_uptime_s }}", "Bot uptime in seconds"));
        systemCategory.getVariables().add(new dev.coolbot.bot.api.v2.dto.WorkflowContextVariableMetadata.VariableDefinition(
            "Bot Start Time", "{{ global.sys_bot_start_time }}", "Bot startup timestamp (milliseconds)"));
        metadata.getCategories().add(systemCategory);
        
        return metadata;
    }

    private boolean wouldExceedActiveWorkflowLimit(String guildId, Workflow candidate, Workflow existingWorkflow) {
        if (guildId == null || candidate == null || !candidate.isActive()) {
            return false;
        }

        int limit = DefaultFeatureLimits.ACTIVE_WORKFLOWS;
        if (limit == Integer.MAX_VALUE) {
            return false;
        }

        int activeTopLevel = 0;
        for (Workflow workflow : workflowService.getWorkflowsByGuild(guildId)) {
            if (workflow == null || !workflow.isActive() || workflow.getParentWorkflowId() != null) {
                continue;
            }
            if (existingWorkflow != null && workflow.getSnowflakeID().equals(existingWorkflow.getSnowflakeID())) {
                continue;
            }
            activeTopLevel++;
        }

        boolean topLevelCandidate = candidate.getParentWorkflowId() == null;
        return topLevelCandidate && activeTopLevel >= limit;
    }
    
    private Object handleCreateChildWorkflow(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String parentSnowflakeID = req.params(":id");
            
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/workflows/:id/child", req);
            }
            
            // Parse request body first to get guildId
            Map<String, Object> requestBody = gson.fromJson(req.body(), Map.class);
            if (requestBody == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Invalid request body", "body", "/workflows/:id/child", req);
            }
            
            String componentId = (String) requestBody.get("componentId");
            String componentType = (String) requestBody.get("componentType");
            @SuppressWarnings("unchecked")
            Map<String, Object> componentMetadata = (Map<String, Object>) requestBody.get("componentMetadata");
            String guildId = (String) requestBody.get("guildId");
            
            if (componentId == null || componentId.isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "componentId is required", "componentId", "/workflows/:id/child", req);
            }
            
            if (componentType == null || componentType.isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "componentType is required", "componentType", "/workflows/:id/child", req);
            }
            
            if (!componentType.equals("button") && !componentType.equals("select_menu") && !componentType.equals("modal")) {
                return ApiResponse.error("VALIDATION_ERROR", "componentType must be 'button', 'select_menu', or 'modal'", "componentType", "/workflows/:id/child", req);
            }
            
            if (guildId == null || guildId.isEmpty()) {
                return ApiResponse.error("VALIDATION_ERROR", "guildId is required", "guildId", "/workflows/:id/child", req);
            }
            
            // Try to load parent workflow - if it doesn't exist yet, that's okay (it's a new workflow)
            Workflow parentWorkflow = workflowService.getWorkflow(parentSnowflakeID);
            
            // Validate guild and permissions if parent exists
            if (parentWorkflow != null) {
                Guild guild = Bot.jda.getGuildById(guildId);
                if (guild == null) {
                    return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/workflows/:id/child", req);
                }
                
                Member member = guild.getMemberById(uId);
                if (member == null) {
                    return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/workflows/:id/child", req);
                }
                
                if (!Authz.canManageServer(member)) {
                    return ApiResponse.error("FORBIDDEN", "Insufficient permissions to create child workflows", "user", "/workflows/:id/child", req);
                }
            }
            
            Workflow childWorkflow = workflowService.createChildWorkflow(
                parentSnowflakeID,
                componentId,
                componentType,
                guildId,
                uId,
                componentMetadata,
                parentWorkflow != null ? parentWorkflow.getName() : "New Workflow"
            );
            
            Log.info("API v2 - Create Child Workflow: Child workflow created - parentSnowflakeID=" + parentSnowflakeID + ", childSnowflakeID=" + childWorkflow.getSnowflakeID() + ", userId=" + uId);
            RealtimeEvents.publishWorkflowUpdated(childWorkflow.getGuildId(), childWorkflow.getSnowflakeID(), "child_created", uId);
            return ApiResponse.success(childWorkflow, "/workflows/:id/child", req);
        } catch (IllegalArgumentException e) {
            return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), null, "/workflows/:id/child", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create child workflow: " + e.getMessage(), null, "/workflows/:id/child", req);
        }
    }
}

