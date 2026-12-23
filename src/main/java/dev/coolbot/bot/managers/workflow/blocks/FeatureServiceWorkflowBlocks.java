package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.db.dbutils.PollUtils;
import dev.coolbot.bot.db.dbutils.TicketsUtils;
import dev.coolbot.bot.db.objects.GuildAnalytics;
import dev.coolbot.bot.db.objects.Poll;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowBlockUtils;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import dev.coolbot.bot.services.rsi.RsiCompareConfigService;
import org.bson.Document;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Feature-gated domain/service blocks.
 */
public final class FeatureServiceWorkflowBlocks {

    private static final RsiCompareConfigService RSI_COMPARE_CONFIG_SERVICE = new RsiCompareConfigService();

    private FeatureServiceWorkflowBlocks() {}

    public static void register(WorkflowBlockRegistry registry) {
        registry.registerBlock("roster_service", FeatureServiceWorkflowBlocks::executeRoster, rosterDefinition());
        registry.registerBlock("poll_service", FeatureServiceWorkflowBlocks::executePoll, pollDefinition());
        registry.registerBlock("kb_service", FeatureServiceWorkflowBlocks::executeKb, kbDefinition());
        registry.registerBlock("rsi_compare_service", FeatureServiceWorkflowBlocks::executeRsiCompare, rsiCompareDefinition());
        registry.registerBlock("ticket_service", FeatureServiceWorkflowBlocks::executeTickets, ticketDefinition());
        registry.registerBlock("analytics_service", FeatureServiceWorkflowBlocks::executeAnalytics, analyticsDefinition());
    }

    private static WorkflowBlockDefinition rosterDefinition() {
        return serviceDefinition(
                "roster_service", "Roster Service", "Read roster data or list rosters for this guild.", "ROSTER",
                new WorkflowBlockDefinition.BlockInput("mode", "string", "Mode", "Choose what roster data to fetch.", true, null, Arrays.asList(
                        option("Get roster", "get_roster"),
                        option("List rosters", "list_rosters")
                )).withEditorKind("select"),
                new WorkflowBlockDefinition.BlockInput("id", "template", "Roster ID", "Roster ID used by get roster.", false)
                        .withDependsOn("mode=get_roster")
                        .withEditorKind("text")
                        .withAllowTemplate(true),
                new WorkflowBlockDefinition.BlockInput("limit", "number", "Limit", "Optional list limit.", false, 10, null)
                        .withDependsOn("mode=list_rosters")
                        .withEditorKind("number")
        );
    }

    private static WorkflowBlockDefinition pollDefinition() {
        return serviceDefinition(
                "poll_service", "Poll Service", "Read poll data or list polls for this guild.", "POLL",
                new WorkflowBlockDefinition.BlockInput("mode", "string", "Mode", "Choose what poll data to fetch.", true, null, Arrays.asList(
                        option("Get poll", "get_poll"),
                        option("List polls", "list_polls")
                )).withEditorKind("select"),
                new WorkflowBlockDefinition.BlockInput("id", "template", "Poll ID", "Poll ID used by get poll.", false)
                        .withDependsOn("mode=get_poll")
                        .withEditorKind("text")
                        .withAllowTemplate(true),
                new WorkflowBlockDefinition.BlockInput("limit", "number", "Limit", "Optional list limit.", false, 10, null)
                        .withDependsOn("mode=list_polls")
                        .withEditorKind("number"),
                new WorkflowBlockDefinition.BlockInput("state", "string", "State", "Optional poll state filter.", false, null, null)
                        .withDependsOn("mode=list_polls")
                        .withEditorKind("select")
                        .withOptionSource("poll_states")
        );
    }

    private static WorkflowBlockDefinition kbDefinition() {
        return serviceDefinition(
                "kb_service", "KB Service", "Read guild knowledge base articles.", "GUILD_KB",
                new WorkflowBlockDefinition.BlockInput("mode", "string", "Mode", "Choose what KB data to fetch.", true, null, Arrays.asList(
                        option("Get article", "get_article"),
                        option("List articles", "list_articles")
                )).withEditorKind("select"),
                new WorkflowBlockDefinition.BlockInput("id", "template", "Article ID or slug", "Article ID or slug used by get article.", false)
                        .withDependsOn("mode=get_article")
                        .withEditorKind("text")
                        .withAllowTemplate(true),
                new WorkflowBlockDefinition.BlockInput("limit", "number", "Limit", "Optional list limit.", false, 10, null)
                        .withDependsOn("mode=list_articles")
                        .withEditorKind("number")
        );
    }

    private static WorkflowBlockDefinition rsiCompareDefinition() {
        return serviceDefinition(
                "rsi_compare_service", "RSI Compare Service", "Read the RSI Compare guild configuration.", "RSICOMPARE",
                new WorkflowBlockDefinition.BlockInput("mode", "string", "Mode", "Choose what RSI Compare data to fetch.", true, "get_config", Arrays.asList(
                        option("Get config", "get_config")
                )).withEditorKind("select")
        );
    }

    private static WorkflowBlockDefinition ticketDefinition() {
        return serviceDefinition(
                "ticket_service", "Ticket Service", "Read ticket data or list tickets for this guild.", null,
                new WorkflowBlockDefinition.BlockInput("mode", "string", "Mode", "Choose what ticket data to fetch.", true, null, Arrays.asList(
                        option("Get ticket", "get_ticket"),
                        option("List active tickets", "list_active"),
                        option("List tickets", "list_tickets")
                )).withEditorKind("select"),
                new WorkflowBlockDefinition.BlockInput("id", "template", "Ticket ID", "Ticket ID used by get ticket.", false)
                        .withDependsOn("mode=get_ticket")
                        .withEditorKind("text")
                        .withAllowTemplate(true),
                new WorkflowBlockDefinition.BlockInput("limit", "number", "Limit", "Optional list limit.", false, 10, null)
                        .withDependsOn("mode=list_tickets")
                        .withEditorKind("number"),
                new WorkflowBlockDefinition.BlockInput("state", "string", "State", "Optional ticket state filter.", false, null, null)
                        .withDependsOn("mode=list_tickets")
                        .withEditorKind("select")
                        .withOptionSource("ticket_states")
        );
    }

    private static WorkflowBlockDefinition analyticsDefinition() {
        return serviceDefinition(
                "analytics_service", "Analytics Service", "Read user or guild analytics.", "ANALYTICS",
                new WorkflowBlockDefinition.BlockInput("mode", "string", "Mode", "Choose what analytics data to fetch.", true, null, Arrays.asList(
                        option("Guild analytics", "guild_analytics"),
                        option("User analytics", "user_analytics")
                )).withEditorKind("select"),
                new WorkflowBlockDefinition.BlockInput("user_id", "template", "User ID", "Optional user ID for user analytics.", false)
                        .withDependsOn("mode=user_analytics")
                        .withEditorKind("entity_picker")
                        .withResourceType("member")
                        .withAllowTemplate(true)
        );
    }

    private static WorkflowBlockDefinition serviceDefinition(
            String id,
            String label,
            String description,
            String featureDependency,
            WorkflowBlockDefinition.BlockInput... inputs
    ) {
        WorkflowBlockDefinition definition = new WorkflowBlockDefinition(
                id,
                id,
                label,
                "Services",
                description,
                "#F59E0B",
                Arrays.asList(inputs),
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockOutput("found", "boolean", "Found"),
                        new WorkflowBlockDefinition.BlockOutput("data", "object", "Data"),
                        new WorkflowBlockDefinition.BlockOutput("items", "array", "Items"),
                        new WorkflowBlockDefinition.BlockOutput("count", "number", "Count"),
                        new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
                )
        ).withGuildOnly(true);

        if (featureDependency != null && !featureDependency.isBlank()) {
            definition.withFeatureDependencies(featureDependency);
        }
        return definition.withAudience("advanced");
    }

    private static Map<String, Object> executeRoster(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = baseOutputs();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "get_roster");
        recordLiveRead(context, "roster_service", "Roster service query", mode);
        if ("list_rosters".equals(mode)) {
            List<Roster> rosters = applyLimit(DBUtils.findRostersByServer(context.getGuildId()), WorkflowBlockUtils.renderInteger(nodeData, "limit", context, 10));
            outputs.put("items", rosters.stream().map(WorkflowBlockUtils::toMap).toList());
            outputs.put("count", rosters.size());
            outputs.put("found", !rosters.isEmpty());
            outputs.put("flow_out", true);
            return outputs;
        }

        String rosterId = WorkflowBlockUtils.renderString(nodeData, "id", context);
        Roster roster = DBUtils.findRosterByID(rosterId).or(() -> DBUtils.findArchiveRosterByID(rosterId)).orElse(null);
        outputs.put("found", roster != null);
        outputs.put("data", WorkflowBlockUtils.toMap(roster));
        outputs.put("count", roster != null ? 1 : 0);
        outputs.put("flow_out", true);
        return outputs;
    }

    private static Map<String, Object> executePoll(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = baseOutputs();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "get_poll");
        recordLiveRead(context, "poll_service", "Poll service query", mode);
        if ("list_polls".equals(mode)) {
            String state = WorkflowBlockUtils.renderString(nodeData, "state", context);
            List<Poll> polls = state != null && !state.isBlank()
                    ? PollUtils.getPollsByGuildAndState(context.getGuildId(), Poll.State.valueOf(state.trim().toUpperCase()))
                    : PollUtils.getPollsByGuild(context.getGuildId());
            polls = applyLimit(polls, WorkflowBlockUtils.renderInteger(nodeData, "limit", context, 10));
            outputs.put("items", polls.stream().map(WorkflowBlockUtils::toMap).toList());
            outputs.put("count", polls.size());
            outputs.put("found", !polls.isEmpty());
            outputs.put("flow_out", true);
            return outputs;
        }

        Poll poll = PollUtils.findPollByID(WorkflowBlockUtils.renderString(nodeData, "id", context)).orElse(null);
        outputs.put("found", poll != null);
        outputs.put("data", WorkflowBlockUtils.toMap(poll));
        outputs.put("count", poll != null ? 1 : 0);
        outputs.put("flow_out", true);
        return outputs;
    }

    private static Map<String, Object> executeKb(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = baseOutputs();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "get_article");
        recordLiveRead(context, "kb_service", "KB service query", mode);
        if ("list_articles".equals(mode)) {
            List<Document> docs = applyLimit(GuildKbArticleUtils.list(context.getGuildId(), true, false), WorkflowBlockUtils.renderInteger(nodeData, "limit", context, 10));
            outputs.put("items", docs.stream().map(WorkflowBlockUtils::toMap).toList());
            outputs.put("count", docs.size());
            outputs.put("found", !docs.isEmpty());
            outputs.put("flow_out", true);
            return outputs;
        }

        Document doc = GuildKbArticleUtils.findByIdOrSlug(context.getGuildId(), WorkflowBlockUtils.renderString(nodeData, "id", context));
        outputs.put("found", doc != null);
        outputs.put("data", WorkflowBlockUtils.toMap(doc));
        outputs.put("count", doc != null ? 1 : 0);
        outputs.put("flow_out", true);
        return outputs;
    }

    private static Map<String, Object> executeRsiCompare(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = baseOutputs();
        recordLiveRead(context, "rsi_compare_service", "RSI Compare service query", "get_config");
        Object config = RSI_COMPARE_CONFIG_SERVICE.get(context.getGuildId());
        outputs.put("found", config != null);
        outputs.put("data", WorkflowBlockUtils.toMap(config));
        outputs.put("count", config != null ? 1 : 0);
        outputs.put("flow_out", true);
        return outputs;
    }

    private static Map<String, Object> executeTickets(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = baseOutputs();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "list_active");
        recordLiveRead(context, "ticket_service", "Ticket service query", mode);
        if ("get_ticket".equals(mode)) {
            Ticket ticket = TicketsUtils.findTicketByIdOptional(WorkflowBlockUtils.renderString(nodeData, "id", context)).orElse(null);
            outputs.put("found", ticket != null);
            outputs.put("data", WorkflowBlockUtils.toMap(ticket));
            outputs.put("count", ticket != null ? 1 : 0);
        } else {
            List<Ticket> tickets = "list_active".equals(mode)
                    ? TicketsUtils.findActiveByGuildId(context.getGuildId())
                    : TicketsUtils.findByGuildId(context.getGuildId());
            String state = WorkflowBlockUtils.renderString(nodeData, "state", context);
            if (state != null && !state.isBlank()) {
                tickets = tickets.stream()
                        .filter(ticket -> ticket.getStatus() != null && state.equalsIgnoreCase(ticket.getStatus().name()))
                        .toList();
            }
            tickets = applyLimit(tickets, WorkflowBlockUtils.renderInteger(nodeData, "limit", context, 10));
            outputs.put("items", tickets.stream().map(WorkflowBlockUtils::toMap).toList());
            outputs.put("count", tickets.size());
            outputs.put("found", !tickets.isEmpty());
        }
        outputs.put("flow_out", true);
        return outputs;
    }

    private static Map<String, Object> executeAnalytics(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = baseOutputs();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "guild_analytics");
        recordLiveRead(context, "analytics_service", "Analytics service query", mode);
        if ("user_analytics".equals(mode)) {
            String userId = WorkflowBlockUtils.renderString(nodeData, "user_id", context, context.getUserId());
            UserAnalytics analytics = context.getGuildManager() != null ? context.getGuildManager().getUserAnalytics(userId) : null;
            outputs.put("found", analytics != null);
            outputs.put("data", WorkflowBlockUtils.toMap(analytics));
            outputs.put("count", analytics != null ? 1 : 0);
        } else {
            GuildAnalytics analytics = context.getGuildManager() != null ? context.getGuildManager().getGuildAnalytics() : null;
            outputs.put("found", analytics != null);
            outputs.put("data", WorkflowBlockUtils.toMap(analytics));
            outputs.put("count", analytics != null ? 1 : 0);
        }
        outputs.put("flow_out", true);
        return outputs;
    }

    private static Map<String, Object> baseOutputs() {
        Map<String, Object> outputs = new HashMap<>();
        outputs.put("items", new ArrayList<>());
        outputs.put("count", 0);
        outputs.put("found", false);
        return outputs;
    }

    private static WorkflowBlockDefinition.Option option(String label, Object value) {
        return new WorkflowBlockDefinition.Option(label, value);
    }

    private static void recordLiveRead(WorkflowExecutionContext context, String kind, String title, String mode) {
        if (context != null && context.isDryRun()) {
            context.addLiveRead(kind, title, "Queried live guild data for the dry run preview.", Map.of("mode", mode));
        }
    }

    private static <T> List<T> applyLimit(List<T> items, Integer requestedLimit) {
        if (items == null || items.isEmpty()) {
            return items == null ? List.of() : items;
        }
        int limit = Math.max(1, requestedLimit != null ? requestedLimit : 10);
        if (items.size() <= limit) {
            return items;
        }
        return new ArrayList<>(items.subList(0, limit));
    }
}
