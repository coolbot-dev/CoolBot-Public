package dev.coolbot.bot.services.workflow;

import com.mongodb.MongoWriteException;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.managers.workflow.*;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent;
import org.bson.Document;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static com.mongodb.client.model.Filters.*;

/** Roster rules compile to ordinary workflow graphs; dispatch uses the existing executor. */
public final class RosterWorkflowService {
    private static boolean initialized;
    private static final WorkflowService WORKFLOWS = new WorkflowService();
    public static final Set<String> EVENTS = Set.of("starts_in", "start_time", "started", "published", "archived", "signup_added", "signup_removed");
    public record Action(String kind, String channelId, String message) {}
    public record Rule(String scope, String rosterId, String event, int minutesBefore, Integer belowSignups, List<Action> actions) {}

    private RosterWorkflowService() {}

    public static void registerStartBlock(WorkflowBlockRegistry registry) {
        registry.registerBlockDefinition(new WorkflowBlockDefinition("roster_event_start", "roster_event_start", "Roster Event", "Entry",
            "Run when any roster reaches a scheduled time or changes state.", "#22C55E",
            List.of(new WorkflowBlockDefinition.BlockInput("event", "string", "When", "Choose the roster event.", true, "starts_in",
                List.of(new WorkflowBlockDefinition.Option("Starts in X minutes", "starts_in"),
                    new WorkflowBlockDefinition.Option("Scheduled start time arrives", "start_time"),
                    new WorkflowBlockDefinition.Option("Is started", "started"),
                    new WorkflowBlockDefinition.Option("Is published", "published"),
                    new WorkflowBlockDefinition.Option("Is archived", "archived"),
                    new WorkflowBlockDefinition.Option("Member signs up", "signup_added"),
                    new WorkflowBlockDefinition.Option("Member withdraws", "signup_removed"))).withEditorKind("select"),
                new WorkflowBlockDefinition.BlockInput("minutesBefore", "number", "Minutes before start", "Used by starts in X minutes.", false, 30, null).withEditorKind("number").withDependsOn("event=starts_in")),
            List.of(new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next"))));
    }

    public static Map<String, Object> startData(Workflow workflow) {
        if (workflow == null || workflow.getNodes() == null) return Map.of();
        return workflow.getNodes().stream().filter(n -> "roster_event_start".equals(n.getType()))
            .map(Workflow.WorkflowNode::getData).filter(Objects::nonNull).findFirst().orElse(Map.of());
    }
    public static Rule rule(Workflow workflow) {
        return GsonUtils.getGson().fromJson(GsonUtils.getGson().toJson(startData(workflow)), Rule.class);
    }
    public static Roster source(Rule rule) {
        return rule.rosterId() == null || rule.rosterId().isBlank() ? null : DBUtils.findRosterByID(rule.rosterId()).orElseGet(() -> DBUtils.findArchiveRosterByID(rule.rosterId()).orElse(null));
    }
    public static boolean canEdit(Rule rule, String guildId, Member member) {
        if (member == null || rule == null || !guildId.equals(member.getGuild().getId())) return false;
        if (rule.scope() == null || "guild".equals(rule.scope())) return Authz.canManageServer(member);
        Roster roster = source(rule);
        return roster != null && guildId.equals(roster.getGuildID()) && RosterChecks.canManage(roster, member)
            && ("template".equals(rule.scope()) ? roster.isTemplate() : "roster".equals(rule.scope()) && !roster.isTemplate());
    }
    public static void validateRule(Rule rule) {
        if (rule == null || !Set.of("guild", "roster", "template").contains(Objects.toString(rule.scope(), ""))) throw new IllegalArgumentException("Choose a valid automation scope.");
        if (!EVENTS.contains(Objects.toString(rule.event(), ""))) throw new IllegalArgumentException("Choose a valid roster event.");
        if (rule.minutesBefore() < 0 || rule.minutesBefore() > 10080) throw new IllegalArgumentException("Lead time must be between 0 and 10080 minutes.");
        if (rule.belowSignups() != null && (rule.belowSignups() < 1 || rule.belowSignups() > 10000)) throw new IllegalArgumentException("Signup threshold must be between 1 and 10000.");
        if (rule.actions() == null || rule.actions().isEmpty() || rule.actions().size() > 5) throw new IllegalArgumentException("Add between one and five actions.");
        for (Action action : rule.actions()) {
            if (action == null || !Set.of("post_roster", "notify_organizer", "send_channel").contains(Objects.toString(action.kind(), ""))) throw new IllegalArgumentException("Unknown roster action.");
            if (action.message() == null || action.message().isBlank() || action.message().length() > 2000) throw new IllegalArgumentException("Each message must contain 1-2000 characters.");
        }
    }
    public static void validateActions(Rule rule, Member member) {
        for (Action action : rule.actions()) {
            if (!"send_channel".equals(action.kind())) continue;
            if (!Authz.canManageServer(member)) throw new IllegalArgumentException("Sending to another channel requires Manage Server.");
            var channel = action.channelId() == null ? null : member.getGuild().getTextChannelById(action.channelId());
            if (channel == null || !member.hasPermission(channel, Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND)
                || !member.getGuild().getSelfMember().hasPermission(channel, Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND))
                throw new IllegalArgumentException("Choose a channel you and the bot can send messages to.");
        }
    }
    public static Workflow compile(String guildId, String author, String name, Rule rule) {
        validateRule(rule);
        if (name == null || name.isBlank() || name.length() > 100) throw new IllegalArgumentException("Give the automation a name of 1-100 characters.");
        Workflow workflow = new Workflow(guildId, name.trim(), "Roster automation", Workflow.WorkflowType.ROSTER_EVENT, author);
        @SuppressWarnings("unchecked") Map<String, Object> data = GsonUtils.getGson().fromJson(GsonUtils.getGson().toJson(rule), Map.class);
        data.put("rosterEditor", true);
        List<Workflow.WorkflowNode> nodes = new ArrayList<>();
        List<Workflow.WorkflowEdge> edges = new ArrayList<>();
        nodes.add(node("start", "roster_event_start", data));
        String previous = "start";
        for (int i = 0; i < rule.actions().size(); i++) {
            Action action = rule.actions().get(i);
            String id = "action_" + i;
            Map<String, Object> actionData = new HashMap<>();
            actionData.put("message", action.message());
            boolean dm = "notify_organizer".equals(action.kind());
            if (dm) actionData.put("user_id", "{{ vars.event_roster.owner_id }}");
            else actionData.put("channel_id", "send_channel".equals(action.kind()) ? action.channelId() : "{{ vars.event_roster.channel_id }}");
            nodes.add(node(id, dm ? "send_dm" : "send_message", actionData));
            Workflow.WorkflowEdge edge = new Workflow.WorkflowEdge();
            edge.setId(previous + "_" + id); edge.setSource(previous); edge.setTarget(id); edge.setType("flow");
            edges.add(edge); previous = id;
        }
        workflow.setNodes(nodes); workflow.setEdges(edges);
        return workflow;
    }
    private static Workflow.WorkflowNode node(String id, String type, Map<String, Object> data) {
        Workflow.WorkflowNode node = new Workflow.WorkflowNode(); node.setId(id); node.setType(type); node.setData(data); return node;
    }
    public static boolean matches(Rule rule, Roster roster) {
        if (roster.isTemplate()) return false;
        return rule.scope() == null || "guild".equals(rule.scope())
            || ("roster".equals(rule.scope()) && Objects.equals(rule.rosterId(), roster.getSnowflakeID()))
            || ("template".equals(rule.scope()) && Objects.equals(rule.rosterId(), roster.getParentTemplateId()));
    }
    public static Set<String> confirmedMembers(Roster roster) {
        Set<String> members = new HashSet<>();
        roster.syncRolesMapFromVCGroups();
        for (var role : roster.getRoles().values()) {
            if ("none".equals(role.getId())) continue;
            if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                for (var sub : role.getSubRoles().values()) if (sub.getMemberIDs() != null) members.addAll(sub.getMemberIDs());
            } else if (role.getMemberIDs() != null) members.addAll(role.getMemberIDs());
        }
        return members;
    }
    public static long dueTime(Rule rule, Roster roster) {
        return roster.getStartTimeMs() - ("starts_in".equals(rule.event()) ? rule.minutesBefore() * 60000L : 0);
    }
    public static boolean isDue(Workflow workflow, Rule rule, Roster roster, long now) {
        if (roster.isTemplate() || roster.isDraft() || roster.isArchived() || roster.isEnded() || roster.getStartTimeMs() <= 0) return false;
        if (!Set.of("starts_in", "start_time").contains(Objects.toString(rule.event(), ""))) return false;
        if ("starts_in".equals(rule.event()) && roster.isStarted()) return false;
        long due = dueTime(rule, roster);
        return due >= Math.max(workflow.getCreatedAt(), now - 120000) && due <= now;
    }
    public static synchronized void initialize() {
        if (initialized) return;
        initialized = true;
        Bot.scheduler.scheduleWithFixedDelay(() -> {
            try { tick(); } catch (Exception e) { Log.error("Roster automation timer failed", e); }
        }, 15, 15, TimeUnit.SECONDS);
    }
    private static List<Workflow> active(String guildId) {
        return WORKFLOWS.getWorkflowsByGuild(guildId).stream().filter(w -> w.isActive() && w.getType() == Workflow.WorkflowType.ROSTER_EVENT).toList();
    }
    private static void tick() {
        if (Bot.jda == null || Bot.database == null) return;
        long now = System.currentTimeMillis();
        for (var guild : Bot.jda.getGuilds()) {
            List<Workflow> workflows = active(guild.getId());
            if (workflows.isEmpty()) continue;
            for (Document doc : Bot.database.getCollection("roster").find(and(eq("guildID", guild.getId()), ne("draft", true), ne("template", true), ne("archived", true), ne("ended", true)))) {
                Roster roster = GsonUtils.getGson().fromJson(doc.toJson(), Roster.class);
                if (roster.getStartTimeMs() <= 0) continue;
                for (Workflow workflow : workflows) {
                    Rule rule = rule(workflow);
                    if (!Set.of("starts_in", "start_time").contains(Objects.toString(rule.event(), ""))) continue;
                    // Catch brief delays/restarts, without replaying old operations or newly installed rules.
                    if (isDue(workflow, rule, roster, now))
                        Bot.scheduler.execute(() -> dispatch(workflow, rule, roster, rule.event(), Long.toString(roster.getStartTimeMs()), null));
                }
            }
        }
    }
    public record RosterChange(String event, String memberId) {}
    public static List<RosterChange> changes(Roster before, Roster after) {
        if (after.isTemplate() || after.isDraft()) return List.of();
        List<RosterChange> events = new ArrayList<>();
        if (after.getMessageID() != null && !after.getMessageID().isBlank() && (before == null || before.isDraft() || before.getMessageID() == null || before.getMessageID().isBlank()) && !after.isArchived()) events.add(new RosterChange("published", null));
        if (after.isStarted() && (before == null || !before.isStarted())) events.add(new RosterChange("started", null));
        if (after.isArchived() && (before == null || !before.isArchived())) events.add(new RosterChange("archived", null));
        if (before != null && !before.isDraft() && !after.isArchived()) {
            Set<String> previous = confirmedMembers(before), next = confirmedMembers(after);
            for (String id : next) if (!previous.contains(id)) events.add(new RosterChange("signup_added", id));
            for (String id : previous) if (!next.contains(id)) events.add(new RosterChange("signup_removed", id));
        }
        return events;
    }
    /** Called after successful persistence, using immutable DB snapshots rather than cached objects. */
    public static void changed(Document before, Document after) {
        if (after == null || Bot.scheduler == null) return;
        try {
            Bot.scheduler.execute(() -> {
                try {
                    Roster current = GsonUtils.getGson().fromJson(after.toJson(), Roster.class);
                    Roster old = before == null ? null : GsonUtils.getGson().fromJson(before.toJson(), Roster.class);
                    if (current.isTemplate() || current.isDraft()) return;
                    List<Workflow> workflows = active(current.getGuildID());
                    if (workflows.isEmpty()) return;
                    String occurrence = UUID.randomUUID().toString();
                    for (Workflow workflow : workflows) {
                        Rule rule = rule(workflow);
                        for (RosterChange change : changes(old, current)) {
                            dispatch(workflow, rule, current, change.event(), change.memberId() == null ? change.event() : occurrence + ":" + change.memberId(), change.memberId());
                        }
                    }
                } catch (Exception e) { Log.error("Roster automation event failed", e); }
            });
        } catch (Exception e) { Log.error("Could not queue roster automation", e); }
    }
    public static Map<String, Object> eventVariables(Roster roster, String event, String memberId) {
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("id", roster.getSnowflakeID()); snapshot.put("name", roster.getName()); snapshot.put("owner_id", roster.getOwnerID());
        snapshot.put("channel_id", Objects.toString(roster.getChannelID(), "")); snapshot.put("start_time", roster.getStartTimeSeconds());
        snapshot.put("signup_count", confirmedMembers(roster).size()); snapshot.put("url", "https://discord.com/channels/" + roster.getGuildID() + "/" + roster.getChannelID() + "/" + roster.getMessageID());
        return Map.of("event_roster", snapshot, "roster_id", roster.getSnowflakeID(), "roster_event", event, "event_member_id", Objects.toString(memberId, ""));
    }
    private static void dispatch(Workflow workflow, Rule rule, Roster roster, String event, String occurrence, String memberId) {
        try { dispatchChecked(workflow, rule, roster, event, occurrence, memberId); }
        catch (Exception e) { Log.error("Could not dispatch roster automation", e); }
    }
    private static void dispatchChecked(Workflow workflow, Rule rule, Roster roster, String event, String occurrence, String memberId) {
        workflow = WORKFLOWS.getWorkflow(workflow.getSnowflakeID());
        if (workflow == null || !workflow.isActive() || workflow.getType() != Workflow.WorkflowType.ROSTER_EVENT) return;
        rule = rule(workflow);
        if (Set.of("starts_in", "start_time").contains(event)) {
            roster = DBUtils.findRosterByID(roster.getSnowflakeID()).orElse(null);
            if (roster == null || !occurrence.equals(Long.toString(roster.getStartTimeMs())) || !isDue(workflow, rule, roster, System.currentTimeMillis())) return;
        }
        if (!Objects.equals(rule.event(), event) || !matches(rule, roster)) return;
        String key = workflow.getSnowflakeID() + ":" + roster.getSnowflakeID() + ":" + event + ":" + occurrence;
        var runs = Bot.database.getCollection("roster_workflow_runs");
        try { runs.insertOne(new Document("_id", key).append("workflowId", workflow.getSnowflakeID()).append("rosterId", roster.getSnowflakeID()).append("event", event).append("at", System.currentTimeMillis()).append("status", "running")); }
        catch (MongoWriteException e) { if (e.getError().getCode() == 11000) return; throw e; }
        try {
            int count = confirmedMembers(roster).size();
            if (rule.belowSignups() != null && count >= rule.belowSignups()) { runs.updateOne(eq("_id", key), new Document("$set", new Document("status", "skipped"))); return; }
            var guild = Bot.jda.getGuildById(workflow.getGuildId());
            var creator = guild == null || workflow.getCreatedBy() == null ? null : guild.getMemberById(workflow.getCreatedBy());
            if (!canEdit(rule, workflow.getGuildId(), creator)) { runs.updateOne(eq("_id", key), new Document("$set", new Document("status", "blocked").append("error", "The author no longer has access to this roster."))); return; }
            if (Boolean.TRUE.equals(startData(workflow).get("rosterEditor"))) {
                // Recompile the restricted editor's graph at dispatch. Never trust an edited graph under delegated permissions.
                validateActions(rule, creator);
                Workflow compiled = compile(workflow.getGuildId(), workflow.getCreatedBy(), workflow.getName(), rule);
                compiled.setSnowflakeID(workflow.getSnowflakeID()); compiled.version = workflow.version;
                workflow = compiled;
            } else if (!Authz.canManageServer(creator)) { runs.updateOne(eq("_id", key), new Document("$set", new Document("status", "blocked"))); return; }
            var manager = Bot.guildManagers.get(workflow.getGuildId());
            if (manager == null) throw new IllegalStateException("Guild is not ready");
            var context = WorkflowExecutionContext.create((GenericInteractionCreateEvent) null, workflow, manager);
            context.setFallbackMember(creator);
            var channel = roster.getChannelID() == null ? null : guild.getTextChannelById(roster.getChannelID());
            context.setFallbackChannel(channel);
            eventVariables(roster, event, memberId).forEach(context::setVariable);
            new WorkflowExecutor().execute(workflow, context);
            runs.updateOne(eq("_id", key), new Document("$set", new Document("status", context.hasError() || context.getExecutionLog().getStatus() != dev.coolbot.bot.db.objects.WorkflowExecutionLog.ExecutionStatus.SUCCESS ? "error" : "success")));
        } catch (Exception e) {
            runs.updateOne(eq("_id", key), new Document("$set", new Document("status", "error").append("error", Objects.toString(e.getMessage(), "Execution failed"))));
            Log.error("Roster automation execution failed", e);
        }
    }
}
