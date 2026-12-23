package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.*;
import dev.coolbot.bot.managers.workflow.WorkflowService;
import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.services.workflow.RosterWorkflowService;
import dev.coolbot.bot.services.workflow.RosterWorkflowService.Rule;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.Permission;
import org.bson.Document;
import spark.*;
import java.util.*;
import static com.mongodb.client.model.Filters.*;
import static com.mongodb.client.model.Sorts.descending;

/** Dedicated, delegated roster editor API. Does not grant access to general workflow management. */
public final class RosterAutomationController {
    private final WorkflowService workflows = new WorkflowService();
    private record Save(String id, String name, boolean active, Rule rule) {}
    public RosterAutomationController() {
        Spark.get("/api/v2/roster-automations/:guild", this::list);
        Spark.post("/api/v2/roster-automations/:guild", this::save);
        Spark.post("/api/v2/roster-automations/:guild/preview", this::preview);
        Spark.delete("/api/v2/roster-automations/:guild/:id", this::delete);
    }
    private net.dv8tion.jda.api.entities.Member member(Request req) {
        var guild = Bot.jda.getGuildById(req.params(":guild"));
        String id = JwtUtils.extractDiscordUserId(req);
        var member = guild == null || id == null ? null : guild.getMemberById(id);
        if (member == null) Spark.halt(403, "You must be a member of this server.");
        return member;
    }
    private Object list(Request req, Response res) {
        var member = member(req);
        String guildId = req.params(":guild");
        boolean global = Authz.canManageServer(member);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Workflow workflow : workflows.getWorkflowsByGuild(guildId)) {
            if (workflow.getType() != Workflow.WorkflowType.ROSTER_EVENT) continue;
            Rule rule = RosterWorkflowService.rule(workflow);
            if (!RosterWorkflowService.canEdit(rule, guildId, member)) continue;
            Map<String, Object> item = new HashMap<>();
            item.put("id", workflow.getSnowflakeID()); item.put("name", workflow.getName()); item.put("active", workflow.isActive());
            item.put("rule", rule); item.put("simple", Boolean.TRUE.equals(RosterWorkflowService.startData(workflow).get("rosterEditor")));
            Document run = Bot.database.getCollection("roster_workflow_runs").find(eq("workflowId", workflow.getSnowflakeID())).sort(descending("at")).first();
            item.put("lastRun", run == null ? null : Map.of("at", run.get("at"), "status", run.getString("status")));
            items.add(item);
        }
        List<Map<String, Object>> rosters = new ArrayList<>();
        for (Document doc : Bot.database.getCollection("roster").find(and(eq("guildID", guildId), ne("archived", true)))) {
            Roster roster = GsonUtils.getGson().fromJson(doc.toJson(), Roster.class);
            if (RosterChecks.canManage(roster, member)) rosters.add(Map.of("id", roster.getSnowflakeID(), "name", roster.getName(), "template", roster.isTemplate(), "draft", roster.isDraft(), "parentTemplateId", Objects.toString(roster.getParentTemplateId(), "")));
        }
        List<Map<String, String>> channels = member.getGuild().getTextChannels().stream()
            .filter(c -> member.hasPermission(c, Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND) && member.getGuild().getSelfMember().hasPermission(c, Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND))
            .map(c -> Map.of("id", c.getId(), "name", c.getName())).toList();
        return ApiResponse.success(Map.of("items", items, "canManageGlobal", global, "rosters", rosters, "channels", global ? channels : List.of()), req.pathInfo(), req);
    }
    private Object save(Request req, Response res) {
        var member = member(req);
        try {
            Save body = GsonUtils.getGson().fromJson(req.body(), Save.class);
            if (body == null) throw new IllegalArgumentException("Missing automation.");
            RosterWorkflowService.validateRule(body.rule());
            String guildId = req.params(":guild");
            if (!RosterWorkflowService.canEdit(body.rule(), guildId, member)) { res.status(403); return ApiResponse.error("FORBIDDEN", "You cannot manage automations for this scope.", "scope", req.pathInfo(), req); }
            Workflow existing = body.id() == null ? null : workflows.getWorkflow(body.id());
            if (body.id() != null && (existing == null || !guildId.equals(existing.getGuildId()) || existing.getType() != Workflow.WorkflowType.ROSTER_EVENT
                || !Boolean.TRUE.equals(RosterWorkflowService.startData(existing).get("rosterEditor"))
                || !RosterWorkflowService.canEdit(RosterWorkflowService.rule(existing), guildId, member))) {
                res.status(403); return ApiResponse.error("FORBIDDEN", "This automation cannot be edited here.", "id", req.pathInfo(), req);
            }
            RosterWorkflowService.validateActions(body.rule(), member);
            Workflow workflow = RosterWorkflowService.compile(guildId, member.getId(), body.name(), body.rule());
            workflow.setActive(body.active());
            if (existing != null) { workflow.setCreatedAt(existing.getCreatedAt()); workflow.version = existing.version; }
            Workflow saved = existing == null ? workflows.createWorkflow(workflow) : workflows.updateWorkflow(existing.getSnowflakeID(), workflow);
            return ApiResponse.success(Map.of("id", saved.getSnowflakeID()), req.pathInfo(), req);
        } catch (IllegalArgumentException e) {
            res.status(400); return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), "rule", req.pathInfo(), req);
        }
    }
    private Object preview(Request req, Response res) {
        var member = member(req);
        try {
            Save body = GsonUtils.getGson().fromJson(req.body(), Save.class);
            if (body == null) throw new IllegalArgumentException("Missing automation.");
            RosterWorkflowService.validateRule(body.rule());
            if (!RosterWorkflowService.canEdit(body.rule(), req.params(":guild"), member)) {
                res.status(403); return ApiResponse.error("FORBIDDEN", "You cannot preview this roster’s automations.", "scope", req.pathInfo(), req);
            }
            RosterWorkflowService.validateActions(body.rule(), member);
            Roster roster = RosterWorkflowService.source(body.rule());
            if (roster == null) throw new IllegalArgumentException("Choose an operation or template to preview.");
            Workflow workflow = RosterWorkflowService.compile(req.params(":guild"), member.getId(), body.name(), body.rule());
            var manager = Bot.guildManagers.get(req.params(":guild"));
            if (manager == null) throw new IllegalArgumentException("The server is not ready. Try again shortly.");
            var context = dev.coolbot.bot.managers.workflow.WorkflowExecutionContext.createDryRun(workflow, manager, member,
                roster.getChannelID() == null ? null : member.getGuild().getTextChannelById(roster.getChannelID()), RosterWorkflowService.eventVariables(roster, body.rule().event(), null));
            new dev.coolbot.bot.managers.workflow.WorkflowExecutor().execute(workflow, context);
            if (context.hasError()) throw new IllegalArgumentException(context.getError() == null ? "Could not preview this rule." : context.getError().getMessage());
            return ApiResponse.success(Map.of("previews", context.getSideEffectPreviews(), "warnings", context.getWarnings(),
                "conditionMet", body.rule().belowSignups() == null || RosterWorkflowService.confirmedMembers(roster).size() < body.rule().belowSignups()), req.pathInfo(), req);
        } catch (IllegalArgumentException e) {
            res.status(400); return ApiResponse.error("VALIDATION_ERROR", e.getMessage(), "rule", req.pathInfo(), req);
        }
    }
    private Object delete(Request req, Response res) {
        var member = member(req);
        Workflow workflow = workflows.getWorkflow(req.params(":id"));
        if (workflow == null || !req.params(":guild").equals(workflow.getGuildId()) || workflow.getType() != Workflow.WorkflowType.ROSTER_EVENT
            || !RosterWorkflowService.canEdit(RosterWorkflowService.rule(workflow), workflow.getGuildId(), member)) {
            res.status(403); return ApiResponse.error("FORBIDDEN", "You cannot delete this automation.", "id", req.pathInfo(), req);
        }
        workflows.deleteWorkflow(workflow.getSnowflakeID());
        return ApiResponse.success(Map.of("deleted", true), req.pathInfo(), req);
    }
}
