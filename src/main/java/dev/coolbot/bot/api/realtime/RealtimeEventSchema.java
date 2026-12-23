package dev.coolbot.bot.api.realtime;

public final class RealtimeEventSchema {

    private RealtimeEventSchema() {}

    public static final class MessageType {
        public static final String HELLO = "hello";
        public static final String AUTH = "auth";
        public static final String REAUTH = "reauth";
        public static final String REQUEST = "request";
        public static final String RESPONSE = "response";
        public static final String AUTH_OK = "auth_ok";
        public static final String AUTH_EXPIRING = "auth_expiring";
        public static final String SUBSCRIBE = "subscribe";
        public static final String SUBSCRIBE_OK = "subscribe_ok";
        public static final String UNSUBSCRIBE = "unsubscribe";
        public static final String UNSUBSCRIBE_OK = "unsubscribe_ok";
        public static final String COLLAB_SUBSCRIBE = "collab_subscribe";
        public static final String COLLAB_SUBSCRIBE_OK = "collab_subscribe_ok";
        public static final String COLLAB_UNSUBSCRIBE = "collab_unsubscribe";
        public static final String COLLAB_UNSUBSCRIBE_OK = "collab_unsubscribe_ok";
        public static final String COLLAB_PRESENCE = "collab_presence";
        public static final String COLLAB_CURSOR = "collab_cursor";
        public static final String COLLAB_CONTENT = "collab_content";
        public static final String COLLAB_LOCK = "collab_lock";
        public static final String COLLAB_UNLOCK = "collab_unlock";
        public static final String PING = "ping";
        public static final String PONG = "pong";
        public static final String ERROR = "error";
        public static final String EVENT = "event";

        private MessageType() {}
    }

    public static final class EventType {
        public static final String ROSTER_MEMBER_UPDATED = "roster.member.updated";
        public static final String ROSTER_UPDATED = "roster.updated";
        public static final String ROSTER_SHOWCASE_UPDATED = "roster.showcase.updated";
        public static final String ROSTER_VOTE_UPDATED = "roster.vote.updated";
        public static final String ROSTER_VOTE_SLOT_UPDATED = "roster.vote.slot.updated";
        public static final String ROSTER_VOTE_SLOT_RESULTS_UPDATED = "roster.vote.slot.results.updated";
        public static final String POLL_VOTE_UPDATED = "poll.vote.updated";
        public static final String POLL_CLOSED = "poll.closed";
        public static final String POLL_UPDATED = "poll.updated";
        public static final String WORKFLOW_UPDATED = "workflow.updated";
        public static final String KB_UPDATED = "kb.updated";
        public static final String VARIABLE_UPDATED = "variable.updated";
        public static final String API_KEY_UPDATED = "apikey.updated";
        public static final String COMPONENTSV2_UPDATED = "componentsv2.updated";
        public static final String TODO_UPDATED = "todo.updated";
        public static final String COLLAB_PRESENCE = "collab.presence";
        public static final String COLLAB_CURSOR = "collab.cursor";
        public static final String COLLAB_CONTENT = "collab.content";
        public static final String COLLAB_LOCK = "collab.lock";
        public static final String COLLAB_SNAPSHOT = "collab.snapshot";
        public static final String GUILD_CONFIG_UPDATED = "guild.config.updated";
        public static final String GUILD_PERMISSIONS_UPDATED = "guild.permissions.updated";
        public static final String ANALYTICS_CONFIG_UPDATED = "analytics.config.updated";
        public static final String AI_CHAT_PROGRESS = "ai.chat.progress";
        public static final String LOG_ENTRY = "log.entry";
        public static final String LOG_SNAPSHOT = "log.snapshot";
        public static final String TICKET_CATEGORY_UPDATED = "ticket_category.updated";
        public static final String TICKET_UPDATED = "ticket.updated";
        public static final String AUDIT_APPENDED = "audit.appended";
        public static final String RSI_COMPARE_MEMBER_UPDATED = "rsi_compare.member.updated";
        public static final String GUILD_MEMBER_UPDATED = "guild.member.updated";
        public static final String GUILD_MEMBER_LEFT = "guild.member.left";
        public static final String OPS_CONTEXT_UPDATED = "ops.context.updated";

        private EventType() {}
    }

    public static final class PayloadKey {
        public static final String REQUEST_ID = "requestId";
        public static final String ACTION = "action";
        public static final String SUCCESS = "success";
        public static final String ERROR = "error";
        public static final String GUILD_ID = "guildId";
        public static final String USER_ID = "userId";
        public static final String SOURCE = "source";
        public static final String STATUS = "status";
        public static final String ROSTER_ID = "rosterId";
        public static final String ROLE_ID = "roleId";
        public static final String POLL_ID = "pollId";
        public static final String SELECTED_OPTION_IDS = "selectedOptionIds";
        public static final String CLOSED_BY = "closedBy";
        public static final String UPDATED_BY = "updatedBy";
        public static final String CHANGE = "change";
        public static final String WORKFLOW_ID = "workflowId";
        public static final String ARTICLE_ID = "articleId";
        public static final String VARIABLE_ID = "variableId";
        public static final String API_KEY_ID = "apiKeyId";
        public static final String COMPONENT_ID = "componentId";
        public static final String TODO_ID = "todoId";
        public static final String FEATURE = "feature";
        public static final String PHASE = "phase";
        public static final String NAME = "name";
        public static final String LENGTH = "length";
        public static final String CONTENT = "content";
        public static final String STATE = "state";
        public static final String TARGET_USER_ID = "targetUserId";
        public static final String SECTION = "section";
        public static final String FIELD = "field";
        public static final String POSITION = "position";
        public static final String SELECTION_START = "selectionStart";
        public static final String SELECTION_END = "selectionEnd";
        public static final String LOCKED = "locked";
        public static final String EXPIRES_AT = "expiresAt";
        public static final String ENTITY_TYPE = "entityType";
        public static final String ENTITY_ID = "entityId";
        public static final String TARGETS = "targets";
        public static final String ACCEPTED = "accepted";
        public static final String REJECTED = "rejected";
        public static final String PRESENCE = "presence";
        public static final String LOCKS = "locks";
        /** Roster or roster summary object in roster.updated event payload for delta-sync */
        public static final String ROSTER = "roster";
        /** Log stream: level, message, ts, thread (single entry or element in lines array) */
        public static final String LEVEL = "level";
        public static final String MESSAGE = "message";
        public static final String THREAD = "thread";
        public static final String LINES = "lines";
        public static final String CATEGORY_ID = "categoryId";
        public static final String TICKET_ID = "ticketId";
        public static final String RSI_MEMBER_ID = "rsiMemberId";
        public static final String DISCORD_USER_ID = "discordUserId";
        public static final String CHANGE_TYPE = "changeType";
        public static final String CASE_ID = "caseId";
        public static final String REPORT_ID = "reportId";
        public static final String EVIDENCE_ID = "evidenceId";
        public static final String ACTION_ID = "actionId";
        public static final String NOTE_ID = "noteId";
        public static final String MESSAGE_ID = "messageId";
        public static final String TRUST_SCORE = "trustScore";
        public static final String RISK_TIER = "riskTier";
        public static final String CONFIDENCE = "confidence";
        public static final String SIGNAL_ID = "signalId";
        public static final String SIGNAL_TYPE = "signalType";
        public static final String SEVERITY = "severity";
        public static final String SCORE_IMPACT = "scoreImpact";

        private PayloadKey() {}
    }

    public static final class Source {
        public static final String DISCORD = "discord";
        public static final String DASHBOARD_API = "dashboard_api";
        public static final String DASHBOARD_WS = "dashboard_ws";
        public static final String SCHEDULER = "scheduler";

        private Source() {}
    }

    public static final class AiPhase {
        public static final String THINKING = "thinking";
        public static final String TOOL_CALL = "tool_call";
        public static final String TOOL_RESULT = "tool_result";
        public static final String DONE = "done";

        private AiPhase() {}
    }

    public static final class EntityType {
        public static final String ROSTER = "roster";
        public static final String GUILD_KB_ARTICLE = "guild_kb_article";

        private EntityType() {}
    }
}
