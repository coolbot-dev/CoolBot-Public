package dev.coolbot.bot.api.realtime;

import com.google.gson.reflect.TypeToken;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildAuditEntry;
import dev.coolbot.bot.services.GuildAuditService;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.Collection;

public final class RealtimeEvents {

    private RealtimeEvents() {}

    public static void publishRosterJoin(String guildId, String userId, String rosterId, boolean tentative, String roleId) {
        Map<String, Object> guildPayload = new LinkedHashMap<>();
        guildPayload.put(RealtimeEventSchema.PayloadKey.ROSTER_ID, rosterId);
        guildPayload.put(RealtimeEventSchema.PayloadKey.ACTION, "join");
        guildPayload.put(RealtimeEventSchema.PayloadKey.USER_ID, userId);
        guildPayload.put(RealtimeEventSchema.PayloadKey.STATUS, tentative ? "tentative" : "confirmed");
        guildPayload.put(RealtimeEventSchema.PayloadKey.ROLE_ID, roleId);
        guildPayload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DISCORD);

        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.ROSTER_MEMBER_UPDATED, guildPayload);

        Map<String, Object> userPayload = new LinkedHashMap<>(guildPayload);
        userPayload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        RealtimeSocketHub.publishUser(userId, RealtimeEventSchema.EventType.ROSTER_MEMBER_UPDATED, userPayload);

        recordAudit(
            guildId,
            "roster_member",
            joinWithColon(rosterId, userId),
            null,
            "joined",
            userId,
            RealtimeEventSchema.Source.DISCORD,
            List.of(new GuildAuditEntry.Change("membership", "absent", tentative ? "tentative" : "confirmed")),
            GuildAuditService.toMetadata(
                "rosterId", rosterId,
                "userId", userId,
                "status", tentative ? "tentative" : "confirmed",
                "roleId", roleId
            )
        );
    }

    public static void publishRosterLeave(String guildId, String userId, String rosterId) {
        Map<String, Object> guildPayload = new LinkedHashMap<>();
        guildPayload.put(RealtimeEventSchema.PayloadKey.ROSTER_ID, rosterId);
        guildPayload.put(RealtimeEventSchema.PayloadKey.ACTION, "leave");
        guildPayload.put(RealtimeEventSchema.PayloadKey.USER_ID, userId);
        guildPayload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DISCORD);

        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.ROSTER_MEMBER_UPDATED, guildPayload);

        Map<String, Object> userPayload = new LinkedHashMap<>(guildPayload);
        userPayload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        RealtimeSocketHub.publishUser(userId, RealtimeEventSchema.EventType.ROSTER_MEMBER_UPDATED, userPayload);

        recordAudit(
            guildId,
            "roster_member",
            joinWithColon(rosterId, userId),
            null,
            "left",
            userId,
            RealtimeEventSchema.Source.DISCORD,
            List.of(new GuildAuditEntry.Change("membership", "joined", "left")),
            GuildAuditService.toMetadata(
                "rosterId", rosterId,
                "userId", userId
            )
        );
    }

    public static void publishPollVote(String guildId, String userId, String pollId, List<String> selectedOptionIds) {
        Map<String, Object> guildPayload = new LinkedHashMap<>();
        guildPayload.put(RealtimeEventSchema.PayloadKey.POLL_ID, pollId);
        guildPayload.put(RealtimeEventSchema.PayloadKey.USER_ID, userId);
        guildPayload.put(RealtimeEventSchema.PayloadKey.SELECTED_OPTION_IDS, selectedOptionIds);
        guildPayload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DISCORD);

        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.POLL_VOTE_UPDATED, guildPayload);

        Map<String, Object> userPayload = new LinkedHashMap<>(guildPayload);
        userPayload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        RealtimeSocketHub.publishUser(userId, RealtimeEventSchema.EventType.POLL_VOTE_UPDATED, userPayload);

        recordAudit(
            guildId,
            "poll_vote",
            joinWithColon(pollId, userId),
            null,
            "voted",
            userId,
            RealtimeEventSchema.Source.DISCORD,
            GuildAuditService.toMetadata(
                "pollId", pollId,
                "userId", userId,
                "selectedOptionIds", selectedOptionIds
            )
        );
    }

    public static void publishRosterUpdated(String guildId, String rosterId, String action, String updatedBy) {
        publishRosterUpdated(guildId, rosterId, action, updatedBy, RealtimeEventSchema.Source.DASHBOARD_API, null);
    }

    public static void publishRosterUpdated(
        String guildId,
        String rosterId,
        String action,
        String updatedBy,
        Object beforeRoster,
        Object rosterOrSummary
    ) {
        publishRosterUpdated(
            guildId,
            rosterId,
            action,
            updatedBy,
            RealtimeEventSchema.Source.DASHBOARD_API,
            rosterOrSummary,
            diffForRoster(beforeRoster, rosterOrSummary)
        );
    }

    public static void publishRosterUpdated(
        String guildId,
        String rosterId,
        String action,
        String updatedBy,
        String source,
        Object rosterOrSummary
    ) {
        publishRosterUpdated(guildId, rosterId, action, updatedBy, source, rosterOrSummary, List.of());
    }

    /**
     * Publish roster.updated with optional roster/summary for client delta-sync.
     * When rosterOrSummary is non-null, it is serialized and included in the payload under "roster".
     */
    public static void publishRosterUpdated(String guildId, String rosterId, String action, String updatedBy, Object rosterOrSummary) {
        publishRosterUpdated(guildId, rosterId, action, updatedBy, RealtimeEventSchema.Source.DASHBOARD_API, rosterOrSummary, List.of());
    }

    private static void publishRosterUpdated(
        String guildId,
        String rosterId,
        String action,
        String updatedBy,
        String source,
        Object rosterOrSummary,
        List<GuildAuditEntry.Change> changes
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.ROSTER_ID, rosterId);
        payload.put(RealtimeEventSchema.PayloadKey.ACTION, action);
        payload.put(RealtimeEventSchema.PayloadKey.UPDATED_BY, updatedBy);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, source != null ? source : RealtimeEventSchema.Source.DASHBOARD_API);
        if (rosterOrSummary != null) {
            Map<String, Object> rosterMap = GsonUtils.getGson().fromJson(
                GsonUtils.toJson(rosterOrSummary),
                new TypeToken<Map<String, Object>>() {}.getType()
            );
            payload.put(RealtimeEventSchema.PayloadKey.ROSTER, rosterMap);
        }
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.ROSTER_UPDATED, payload);

        List<GuildAuditEntry.Change> effectiveChanges = !changes.isEmpty() ? changes : fallbackRosterChanges(action);

        recordAudit(
            guildId,
            "roster",
            rosterId,
            rosterOrSummary,
            action,
            updatedBy,
            source != null ? source : RealtimeEventSchema.Source.DASHBOARD_API,
            effectiveChanges,
            GuildAuditService.compactMetadata(
                summarizeEntity(rosterOrSummary, "state", "status", "active"),
                "rosterId", rosterId
            )
        );
    }

    public static void publishRosterOwnershipTransferred(String guildId, String rosterId, String updatedBy, String targetUserId) {
        publishRosterOwnershipTransferred(guildId, rosterId, updatedBy, targetUserId, null);
    }

    /**
     * Publish roster.updated with action owner_transferred; optional roster for delta-sync.
     */
    public static void publishRosterOwnershipTransferred(String guildId, String rosterId, String updatedBy, String targetUserId, Object rosterOrSummary) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.ROSTER_ID, rosterId);
        payload.put(RealtimeEventSchema.PayloadKey.ACTION, "owner_transferred");
        payload.put(RealtimeEventSchema.PayloadKey.UPDATED_BY, updatedBy);
        payload.put(RealtimeEventSchema.PayloadKey.TARGET_USER_ID, targetUserId);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DASHBOARD_API);
        if (rosterOrSummary != null) {
            Map<String, Object> rosterMap = GsonUtils.getGson().fromJson(
                GsonUtils.toJson(rosterOrSummary),
                new TypeToken<Map<String, Object>>() {}.getType()
            );
            payload.put(RealtimeEventSchema.PayloadKey.ROSTER, rosterMap);
        }
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.ROSTER_UPDATED, payload);

        recordAudit(
            guildId,
            "roster",
            rosterId,
            rosterOrSummary,
            "transferred",
            updatedBy,
            RealtimeEventSchema.Source.DASHBOARD_API,
            GuildAuditService.compactMetadata(
                summarizeEntity(rosterOrSummary, "state", "status", "active"),
                "rosterId", rosterId,
                "targetUserId", targetUserId
            )
        );
    }

    public static void publishRosterShowcaseUpdated(String guildId, String updatedBy) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        payload.put(RealtimeEventSchema.PayloadKey.UPDATED_BY, updatedBy);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DASHBOARD_API);
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.ROSTER_SHOWCASE_UPDATED, payload);

        recordAudit(
            guildId,
            "roster_showcase_config",
            guildId,
            null,
            "updated",
            updatedBy,
            RealtimeEventSchema.Source.DASHBOARD_API,
            GuildAuditService.singletonMetadata("guildId", guildId)
        );
    }

    /** Legacy global roster vote event retained temporarily for compile compatibility. */
    public static void publishRosterVoteUpdated(String guildId, Object resultsPayload) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DASHBOARD_API);
        if (resultsPayload != null) {
            Map<String, Object> resultsMap = GsonUtils.getGson().fromJson(
                GsonUtils.toJson(resultsPayload),
                new TypeToken<Map<String, Object>>() {}.getType()
            );
            payload.put("results", resultsMap.get("results"));
            if (resultsMap.containsKey("myVote")) {
                payload.put("myVote", resultsMap.get("myVote"));
            }
        }
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.ROSTER_VOTE_UPDATED, payload);
    }

    /** Publish slot created/updated/deleted or lifecycle changes so calendar UIs refresh. */
    public static void publishRosterVoteSlotUpdated(String guildId, String action, String slotId, Object slotPayload, String source) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, source != null ? source : RealtimeEventSchema.Source.DASHBOARD_API);
        payload.put(RealtimeEventSchema.PayloadKey.ACTION, action);
        payload.put("slotId", slotId);
        if (slotPayload != null) {
            Map<String, Object> slotMap = GsonUtils.getGson().fromJson(
                GsonUtils.toJson(slotPayload),
                new TypeToken<Map<String, Object>>() {}.getType()
            );
            payload.put("slot", slotMap);
        }
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.ROSTER_VOTE_SLOT_UPDATED, payload);

        recordAudit(
            guildId,
            "roster_vote_slot",
            slotId,
            slotPayload,
            action,
            extractActorUserId(slotPayload),
            source != null ? source : RealtimeEventSchema.Source.DASHBOARD_API,
            GuildAuditService.compactMetadata(
                summarizeEntity(slotPayload, "status", "state", "startsAt", "endsAt", "rosterId"),
                "slotId", slotId
            )
        );
    }

    /** Publish slot-specific vote count changes without leaking a submitter-specific myVote. */
    public static void publishRosterVoteSlotResultsUpdated(String guildId, String slotId, Object resultsPayload, String source) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, source != null ? source : RealtimeEventSchema.Source.DASHBOARD_API);
        payload.put("slotId", slotId);
        if (resultsPayload != null) {
            Map<String, Object> resultsMap = GsonUtils.getGson().fromJson(
                GsonUtils.toJson(resultsPayload),
                new TypeToken<Map<String, Object>>() {}.getType()
            );
            payload.put("results", resultsMap.get("results"));
            payload.put("leaderTemplateId", resultsMap.get("leaderTemplateId"));
            payload.put("tie", resultsMap.get("tie"));
            payload.put("totalVotes", resultsMap.get("totalVotes"));
        }
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.ROSTER_VOTE_SLOT_RESULTS_UPDATED, payload);
    }

    /** Publish slot vote updates for a single user, including their myVote, so their personal dashboard stays in sync. */
    public static void publishRosterVoteSlotResultsUpdatedForUser(String guildId, String userId, String slotId, Object resultsPayload, String source) {
        if (userId == null || userId.isBlank()) {
            return;
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, source != null ? source : RealtimeEventSchema.Source.DASHBOARD_API);
        payload.put("slotId", slotId);
        if (resultsPayload != null) {
            Map<String, Object> resultsMap = GsonUtils.getGson().fromJson(
                GsonUtils.toJson(resultsPayload),
                new TypeToken<Map<String, Object>>() {}.getType()
            );
            payload.put("results", resultsMap.get("results"));
            payload.put("leaderTemplateId", resultsMap.get("leaderTemplateId"));
            payload.put("tie", resultsMap.get("tie"));
            payload.put("totalVotes", resultsMap.get("totalVotes"));
            if (resultsMap.containsKey("myVote")) {
                payload.put("myVote", resultsMap.get("myVote"));
            }
            if (resultsMap.containsKey("voterBreakdown")) {
                payload.put("voterBreakdown", resultsMap.get("voterBreakdown"));
            }
        }
        RealtimeSocketHub.publishUser(userId, RealtimeEventSchema.EventType.ROSTER_VOTE_SLOT_RESULTS_UPDATED, payload);

        recordAudit(
            guildId,
            "roster_vote_slot",
            slotId,
            null,
            "voted",
            userId,
            source != null ? source : RealtimeEventSchema.Source.DASHBOARD_API,
            GuildAuditService.compactMetadata(
                summarizeResults(resultsPayload),
                "slotId", slotId,
                "userId", userId
            )
        );
    }

    public static void publishPollUpdated(String guildId, String pollId, String action, String updatedBy, String state) {
        publishPollUpdated(guildId, pollId, action, updatedBy, state, List.of());
    }

    public static void publishPollUpdated(
        String guildId,
        String pollId,
        String action,
        String updatedBy,
        String state,
        Object beforePoll,
        Object afterPoll
    ) {
        publishPollUpdated(
            guildId,
            pollId,
            action,
            updatedBy,
            state,
            diffForPoll(beforePoll, afterPoll)
        );
    }

    private static void publishPollUpdated(
        String guildId,
        String pollId,
        String action,
        String updatedBy,
        String state,
        List<GuildAuditEntry.Change> changes
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.POLL_ID, pollId);
        payload.put(RealtimeEventSchema.PayloadKey.ACTION, action);
        payload.put(RealtimeEventSchema.PayloadKey.UPDATED_BY, updatedBy);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DASHBOARD_API);
        if (state != null && !state.isBlank()) {
            payload.put(RealtimeEventSchema.PayloadKey.STATE, state);
        }
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.POLL_UPDATED, payload);

        if (!"closed".equalsIgnoreCase(action)) {
            recordAudit(
                guildId,
                "poll",
                pollId,
                null,
                action,
                updatedBy,
                RealtimeEventSchema.Source.DASHBOARD_API,
                changes,
                GuildAuditService.compactMetadata(
                    GuildAuditService.singletonMetadata("pollId", pollId),
                    "state", state
                )
            );
        }
    }

    public static void publishWorkflowUpdated(String guildId, String workflowId, String action, String updatedBy) {
        publishWorkflowUpdated(guildId, workflowId, action, updatedBy, List.of());
    }

    public static void publishWorkflowUpdated(
        String guildId,
        String workflowId,
        String action,
        String updatedBy,
        Object beforeWorkflow,
        Object afterWorkflow
    ) {
        publishWorkflowUpdated(
            guildId,
            workflowId,
            action,
            updatedBy,
            diffForWorkflow(beforeWorkflow, afterWorkflow)
        );
    }

    private static void publishWorkflowUpdated(
        String guildId,
        String workflowId,
        String action,
        String updatedBy,
        List<GuildAuditEntry.Change> changes
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.WORKFLOW_ID, workflowId);
        payload.put(RealtimeEventSchema.PayloadKey.ACTION, action);
        payload.put(RealtimeEventSchema.PayloadKey.UPDATED_BY, updatedBy);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DASHBOARD_API);
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.WORKFLOW_UPDATED, payload);

        recordAudit(
            guildId,
            "workflow",
            workflowId,
            null,
            action,
            updatedBy,
            RealtimeEventSchema.Source.DASHBOARD_API,
            changes,
            GuildAuditService.singletonMetadata("workflowId", workflowId)
        );
    }

    public static void publishAnalyticsConfigUpdated(String guildId, String updatedBy) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        payload.put(RealtimeEventSchema.PayloadKey.UPDATED_BY, updatedBy);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DASHBOARD_API);
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.ANALYTICS_CONFIG_UPDATED, payload);
    }

    public static void publishKbUpdated(String guildId, String articleId, String action, String updatedBy) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.ARTICLE_ID, articleId);
        payload.put(RealtimeEventSchema.PayloadKey.ACTION, action);
        payload.put(RealtimeEventSchema.PayloadKey.UPDATED_BY, updatedBy);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DASHBOARD_API);
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.KB_UPDATED, payload);

        recordAudit(
            guildId,
            "guild_kb_article",
            articleId,
            null,
            action,
            updatedBy,
            RealtimeEventSchema.Source.DASHBOARD_API,
            GuildAuditService.singletonMetadata("articleId", articleId)
        );
    }

    public static void publishVariableUpdated(String guildId, String variableId, String action, String updatedBy, String source) {
        publishVariableUpdated(guildId, variableId, action, updatedBy, source, List.of());
    }

    public static void publishVariableUpdated(
        String guildId,
        String variableId,
        String action,
        String updatedBy,
        String source,
        Object beforeVariable,
        Object afterVariable
    ) {
        publishVariableUpdated(
            guildId,
            variableId,
            action,
            updatedBy,
            source,
            diffForVariable(beforeVariable, afterVariable)
        );
    }

    private static void publishVariableUpdated(
        String guildId,
        String variableId,
        String action,
        String updatedBy,
        String source,
        List<GuildAuditEntry.Change> changes
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.VARIABLE_ID, variableId);
        payload.put(RealtimeEventSchema.PayloadKey.ACTION, action);
        payload.put(RealtimeEventSchema.PayloadKey.UPDATED_BY, updatedBy);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, source != null ? source : RealtimeEventSchema.Source.DASHBOARD_API);
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.VARIABLE_UPDATED, payload);

        recordAudit(
            guildId,
            "global_variable",
            variableId,
            null,
            action,
            updatedBy,
            source != null ? source : RealtimeEventSchema.Source.DASHBOARD_API,
            changes,
            GuildAuditService.singletonMetadata("variableId", variableId)
        );
    }

    public static void publishApiKeyUpdated(String guildId, String apiKeyId, String action, String updatedBy) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.API_KEY_ID, apiKeyId);
        payload.put(RealtimeEventSchema.PayloadKey.ACTION, action);
        payload.put(RealtimeEventSchema.PayloadKey.UPDATED_BY, updatedBy);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DASHBOARD_API);
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.API_KEY_UPDATED, payload);

        recordAudit(
            guildId,
            "api_key",
            apiKeyId,
            null,
            action,
            updatedBy,
            RealtimeEventSchema.Source.DASHBOARD_API,
            GuildAuditService.singletonMetadata("apiKeyId", apiKeyId)
        );
    }

    public static void publishComponentsV2Updated(String guildId, String componentId, String action, String updatedBy) {
        publishComponentsV2Updated(guildId, componentId, action, updatedBy, List.of());
    }

    public static void publishComponentsV2Updated(
        String guildId,
        String componentId,
        String action,
        String updatedBy,
        Object beforeComponents,
        Object afterComponents
    ) {
        publishComponentsV2Updated(
            guildId,
            componentId,
            action,
            updatedBy,
            diffForComponentsV2(beforeComponents, afterComponents)
        );
    }

    private static void publishComponentsV2Updated(
        String guildId,
        String componentId,
        String action,
        String updatedBy,
        List<GuildAuditEntry.Change> changes
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.COMPONENT_ID, componentId);
        payload.put(RealtimeEventSchema.PayloadKey.ACTION, action);
        payload.put(RealtimeEventSchema.PayloadKey.UPDATED_BY, updatedBy);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DASHBOARD_API);
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.COMPONENTSV2_UPDATED, payload);

        recordAudit(
            guildId,
            "componentsv2",
            componentId,
            null,
            action,
            updatedBy,
            RealtimeEventSchema.Source.DASHBOARD_API,
            changes,
            GuildAuditService.singletonMetadata("componentId", componentId)
        );
    }

    public static void publishTodoUpdated(String userId, String todoId, String action) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.TODO_ID, todoId);
        payload.put(RealtimeEventSchema.PayloadKey.ACTION, action);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DASHBOARD_API);
        RealtimeSocketHub.publishUser(userId, RealtimeEventSchema.EventType.TODO_UPDATED, payload);
    }

    public static void publishPollClosedDiscord(String guildId, String pollId, String closedBy) {
        publishPollClosed(guildId, pollId, closedBy, RealtimeEventSchema.Source.DISCORD);
    }

    public static void publishPollClosedScheduler(String guildId, String pollId, String closedBy) {
        publishPollClosed(guildId, pollId, closedBy, RealtimeEventSchema.Source.SCHEDULER);
    }

    public static void publishGuildConfigSaved(String guildId, String updatedBy) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        payload.put(RealtimeEventSchema.PayloadKey.UPDATED_BY, updatedBy);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DASHBOARD_API);
        payload.put(RealtimeEventSchema.PayloadKey.CHANGE, "guild_config_saved");

        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.GUILD_CONFIG_UPDATED, payload);
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.GUILD_PERMISSIONS_UPDATED, payload);

        recordAudit(
            guildId,
            "guild_config",
            guildId,
            null,
            "updated",
            updatedBy,
            RealtimeEventSchema.Source.DASHBOARD_API,
            GuildAuditService.singletonMetadata("change", "guild_config_saved")
        );
    }

    public static void publishAiChatProgress(
            String userId,
            String guildId,
            String feature,
            String requestId,
            String phase,
            String name,
            Integer length,
            String content
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        payload.put(RealtimeEventSchema.PayloadKey.FEATURE, feature);
        payload.put(RealtimeEventSchema.PayloadKey.REQUEST_ID, requestId);
        payload.put(RealtimeEventSchema.PayloadKey.PHASE, phase);

        if (name != null && !name.isBlank()) {
            payload.put(RealtimeEventSchema.PayloadKey.NAME, name);
        }
        if (length != null) {
            payload.put(RealtimeEventSchema.PayloadKey.LENGTH, length);
        }
        if (content != null) {
            payload.put(RealtimeEventSchema.PayloadKey.CONTENT, content);
        }

        RealtimeSocketHub.publishUser(userId, RealtimeEventSchema.EventType.AI_CHAT_PROGRESS, payload);
    }

    private static void publishPollClosed(String guildId, String pollId, String closedBy, String source) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.POLL_ID, pollId);
        payload.put(RealtimeEventSchema.PayloadKey.CLOSED_BY, closedBy);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, source);

        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.POLL_CLOSED, payload);

        recordAudit(
            guildId,
            "poll",
            pollId,
            null,
            "closed",
            closedBy,
            source,
            GuildAuditService.compactMetadata(
                GuildAuditService.singletonMetadata("pollId", pollId),
                "closedBy", closedBy
            )
        );
    }

    public static void publishTicketCategoryUpdated(String guildId, String categoryId, String action, String updatedBy) {
        publishTicketCategoryUpdated(guildId, categoryId, action, updatedBy, null);
    }

    public static void publishTicketCategoryUpdated(
        String guildId,
        String categoryId,
        String action,
        String updatedBy,
        Object beforeCategory,
        Object category
    ) {
        publishTicketCategoryUpdated(
            guildId,
            categoryId,
            action,
            updatedBy,
            category,
            diffForTicketCategory(beforeCategory, category)
        );
    }

    /**
     * Publish ticket_category.updated; when category is non-null (e.g. created/updated), include it for client delta-sync.
     */
    public static void publishTicketCategoryUpdated(String guildId, String categoryId, String action, String updatedBy, Object category) {
        publishTicketCategoryUpdated(guildId, categoryId, action, updatedBy, category, List.of());
    }

    private static void publishTicketCategoryUpdated(
        String guildId,
        String categoryId,
        String action,
        String updatedBy,
        Object category,
        List<GuildAuditEntry.Change> changes
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.CATEGORY_ID, categoryId);
        payload.put(RealtimeEventSchema.PayloadKey.ACTION, action);
        payload.put(RealtimeEventSchema.PayloadKey.UPDATED_BY, updatedBy);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DASHBOARD_API);
        if (category != null) {
            Map<String, Object> categoryMap = GsonUtils.getGson().fromJson(
                GsonUtils.toJson(category),
                new TypeToken<Map<String, Object>>() {}.getType()
            );
            payload.put("category", categoryMap);
        }
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.TICKET_CATEGORY_UPDATED, payload);

        recordAudit(
            guildId,
            "ticket_category",
            categoryId,
            category,
            action,
            updatedBy,
            RealtimeEventSchema.Source.DASHBOARD_API,
            changes,
            GuildAuditService.compactMetadata(
                summarizeEntity(category, "status", "active", "channelId"),
                "categoryId", categoryId
            )
        );
    }

    public static void publishTicketUpdated(String guildId, String ticketId, String action, String updatedBy, Object ticket) {
        publishTicketUpdated(guildId, ticketId, action, updatedBy, null, ticket);
    }

    public static void publishTicketUpdated(
        String guildId,
        String ticketId,
        String action,
        String updatedBy,
        Object beforeTicket,
        Object ticket
    ) {
        publishTicketUpdated(guildId, ticketId, action, updatedBy, ticket, diffForTicket(beforeTicket, ticket));
    }

    private static void publishTicketUpdated(
        String guildId,
        String ticketId,
        String action,
        String updatedBy,
        Object ticket,
        List<GuildAuditEntry.Change> changes
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.TICKET_ID, ticketId);
        payload.put(RealtimeEventSchema.PayloadKey.ACTION, action);
        payload.put(RealtimeEventSchema.PayloadKey.UPDATED_BY, updatedBy);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DASHBOARD_API);
        if (ticket != null) {
            Map<String, Object> ticketMap = GsonUtils.getGson().fromJson(
                GsonUtils.toJson(ticket),
                new TypeToken<Map<String, Object>>() {}.getType()
            );
            payload.put("ticket", ticketMap);
        }
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.TICKET_UPDATED, payload);

        if (!"message_added".equalsIgnoreCase(action)) {
            recordAudit(
                guildId,
                "ticket",
                ticketId,
                ticket,
                action,
                updatedBy,
                RealtimeEventSchema.Source.DASHBOARD_API,
                changes,
                GuildAuditService.compactMetadata(
                    summarizeEntity(ticket, "status", "state", "assignedUserId", "categoryId"),
                    "ticketId", ticketId
                )
            );
        }
    }

    /**
     * Publish RSI compare member updated (set_rank, kick, set_discord_role, set_nickname).
     * Payload: guildId, action, rsiMemberId, discordUserId, optional status, optional row.
     */
    public static void publishRsiCompareMemberUpdated(
            String guildId,
            String action,
            String rsiMemberId,
            String discordUserId,
            String status,
            Object row
    ) {
        publishRsiCompareMemberUpdated(guildId, action, rsiMemberId, discordUserId, status, row, null);
    }

    public static void publishRsiCompareMemberUpdated(
            String guildId,
            String action,
            String rsiMemberId,
            String discordUserId,
            String status,
            Object row,
            String actorUserId
    ) {
        publishRsiCompareMemberUpdated(
            guildId,
            action,
            rsiMemberId,
            discordUserId,
            status,
            row,
            actorUserId,
            RealtimeEventSchema.Source.DASHBOARD_API,
            null
        );
    }

    public static void publishRsiCompareMemberUpdated(
            String guildId,
            String action,
            String rsiMemberId,
            String discordUserId,
            String status,
            Object row,
            String actorUserId,
            String source,
            Map<String, Object> extraAuditMetadata
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        payload.put(RealtimeEventSchema.PayloadKey.ACTION, action);
        payload.put(RealtimeEventSchema.PayloadKey.RSI_MEMBER_ID, rsiMemberId);
        payload.put(RealtimeEventSchema.PayloadKey.DISCORD_USER_ID, discordUserId);
        payload.put(RealtimeEventSchema.PayloadKey.STATUS, status);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, source != null ? source : RealtimeEventSchema.Source.DASHBOARD_API);
        if (row != null) {
            Map<String, Object> rowMap = GsonUtils.getGson().fromJson(
                GsonUtils.toJson(row),
                new TypeToken<Map<String, Object>>() {}.getType()
            );
            payload.put("row", rowMap);
        }
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.RSI_COMPARE_MEMBER_UPDATED, payload);

        Map<String, Object> auditMetadata = GuildAuditService.compactMetadata(
            summarizeEntity(row, "status", "rankName", "nickname"),
            "rsiMemberId", rsiMemberId,
            "discordUserId", discordUserId,
            "status", status
        );
        if (extraAuditMetadata != null && !extraAuditMetadata.isEmpty()) {
            auditMetadata.putAll(extraAuditMetadata);
        }

        recordAudit(
            guildId,
            "rsi_compare_member_action",
            rsiMemberId != null && !rsiMemberId.isBlank() ? rsiMemberId : discordUserId,
            row,
            action,
            actorUserId,
            source != null ? source : RealtimeEventSchema.Source.DASHBOARD_API,
            auditMetadata
        );
    }

    /** Publish guild.member.updated when nickname or roles change in Discord (e.g. by another user). */
    public static void publishGuildMemberUpdated(String guildId, String userId, String changeType) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        payload.put(RealtimeEventSchema.PayloadKey.USER_ID, userId);
        payload.put(RealtimeEventSchema.PayloadKey.CHANGE_TYPE, changeType);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DISCORD);
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.GUILD_MEMBER_UPDATED, payload);
    }

    /** Publish guild.member.left when a member leaves the Discord server. */
    public static void publishGuildMemberLeft(String guildId, String userId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(RealtimeEventSchema.PayloadKey.GUILD_ID, guildId);
        payload.put(RealtimeEventSchema.PayloadKey.USER_ID, userId);
        payload.put(RealtimeEventSchema.PayloadKey.SOURCE, RealtimeEventSchema.Source.DISCORD);
        RealtimeSocketHub.publishGuild(guildId, RealtimeEventSchema.EventType.GUILD_MEMBER_LEFT, payload);
    }

    private static void recordAudit(
        String guildId,
        String entityType,
        String entityId,
        Object entityPayload,
        String action,
        String actorUserId,
        String source,
        Map<String, Object> metadata
    ) {
        recordAudit(guildId, entityType, entityId, entityPayload, action, actorUserId, source, List.of(), metadata);
    }

    private static void recordAudit(
        String guildId,
        String entityType,
        String entityId,
        Object entityPayload,
        String action,
        String actorUserId,
        String source,
        List<GuildAuditEntry.Change> changes,
        Map<String, Object> metadata
    ) {
        if (guildId == null || guildId.isBlank() || entityType == null || entityType.isBlank() || action == null || action.isBlank()) {
            return;
        }

        GuildAuditService.record(
            guildId,
            entityType,
            entityId,
            GuildAuditService.deriveEntityLabel(entityPayload, entityId),
            action,
            actorUserId,
            null,
            source,
            changes,
            metadata
        );
    }

    private static List<GuildAuditEntry.Change> diffForRoster(Object beforeRoster, Object afterRoster) {
        return GuildAuditService.diffSimpleFields(
            beforeRoster,
            afterRoster,
            "name", "description", "startTime", "rondevous", "roleID", "draft", "template",
            "archived", "started", "ended", "readyTimeOffset", "tags", "mediaUrls",
            "channelID", "recurrence", "parentTemplateId"
        );
    }

    private static List<GuildAuditEntry.Change> diffForPoll(Object beforePoll, Object afterPoll) {
        return GuildAuditService.diffSimpleFields(
            beforePoll,
            afterPoll,
            "name", "description", "state", "maxChoicesPerUser", "anonymous", "endTime", "mediaUrls"
        );
    }

    private static List<GuildAuditEntry.Change> diffForWorkflow(Object beforeWorkflow, Object afterWorkflow) {
        return GuildAuditService.diffSimpleFields(
            beforeWorkflow,
            afterWorkflow,
            "name", "description", "type", "requiredRoles", "isActive", "parentWorkflowId", "componentId", "componentType"
        );
    }

    private static List<GuildAuditEntry.Change> diffForVariable(Object beforeVariable, Object afterVariable) {
        return GuildAuditService.diffSimpleFields(beforeVariable, afterVariable, "name", "value");
    }

    private static List<GuildAuditEntry.Change> diffForComponentsV2(Object beforeComponents, Object afterComponents) {
        return GuildAuditService.diffSimpleFields(
            beforeComponents,
            afterComponents,
            "title", "draft", "channelID", "container", "actionRows", "componentOrder"
        );
    }

    private static List<GuildAuditEntry.Change> diffForTicket(Object beforeTicket, Object afterTicket) {
        return GuildAuditService.diffSimpleFields(
            beforeTicket,
            afterTicket,
            "handlerID", "staff", "users", "subject", "status", "closeReason",
            "transcriptChannelId", "closedAt", "lastActivityUserId", "lastActivitySide"
        );
    }

    private static List<GuildAuditEntry.Change> fallbackRosterChanges(String action) {
        if (action == null || action.isBlank()) {
            return List.of();
        }
        return switch (action.toLowerCase()) {
            case "started" -> List.of(new GuildAuditEntry.Change("started", "false", "true"));
            case "ended" -> List.of(new GuildAuditEntry.Change("ended", "false", "true"));
            case "published" -> List.of(new GuildAuditEntry.Change("published", "false", "true"));
            case "archived" -> List.of(new GuildAuditEntry.Change("archived", "false", "true"));
            case "deleted" -> List.of(new GuildAuditEntry.Change("deleted", "false", "true"));
            case "archive_deleted" -> List.of(new GuildAuditEntry.Change("archiveDeleted", "false", "true"));
            default -> List.of();
        };
    }

    private static List<GuildAuditEntry.Change> diffForTicketCategory(Object beforeCategory, Object afterCategory) {
        return GuildAuditService.diffSimpleFields(
            beforeCategory,
            afterCategory,
            "name", "slug", "discordCategoryId", "managerRoleId", "transcriptChannelId",
            "openMessage", "firstResponseMessage", "creationMessage", "buttonLabel",
            "buttonEmoji", "creationMessageChannelId", "appendHandlerToName"
        );
    }

    private static Map<String, Object> summarizeEntity(Object payload, String... fields) {
        Map<String, Object> map = asMap(payload);
        if (map == null || map.isEmpty() || fields == null || fields.length == 0) {
            return Map.of();
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        for (String field : fields) {
            if (field == null || field.isBlank() || !map.containsKey(field)) {
                continue;
            }
            Object value = map.get(field);
            if (value == null) {
                continue;
            }
            summary.put(field, value);
        }
        return summary;
    }

    private static Map<String, Object> summarizeResults(Object payload) {
        Map<String, Object> map = asMap(payload);
        if (map == null || map.isEmpty()) {
            return Map.of();
        }
        return summarizeEntity(map, "leaderTemplateId", "tie", "totalVotes", "myVote");
    }

    private static Map<String, Object> asMap(Object payload) {
        if (payload == null) {
            return null;
        }
        if (payload instanceof Map<?, ?> existing) {
            Map<String, Object> normalized = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : existing.entrySet()) {
                if (entry.getKey() == null) {
                    continue;
                }
                normalized.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return normalized;
        }
        return GsonUtils.getGson().fromJson(
            GsonUtils.toJson(payload),
            new TypeToken<Map<String, Object>>() {}.getType()
        );
    }

    private static String extractActorUserId(Object payload) {
        Map<String, Object> map = asMap(payload);
        if (map == null || map.isEmpty()) {
            return null;
        }
        for (String key : List.of("updatedBy", "actorUserId", "createdBy")) {
            String value = stringValue(map, key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String stringValue(Map<String, Object> map, String key) {
        if (map == null || key == null) {
            return null;
        }
        Object value = map.get(key);
        if (value == null) {
            return null;
        }
        String stringValue = String.valueOf(value);
        return stringValue.isBlank() ? null : stringValue;
    }

    private static String joinWithColon(String first, String second) {
        if ((first == null || first.isBlank()) && (second == null || second.isBlank())) {
            return null;
        }
        if (first == null || first.isBlank()) {
            return second;
        }
        if (second == null || second.isBlank()) {
            return first;
        }
        return first + ":" + second;
    }
}
