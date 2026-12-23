package dev.coolbot.bot.services;

/**
 * Fixed feature limits after plan-tier billing removal.
 * AI credits remain purchasable via Stripe; free token allocation uses {@link #AI_MONTHLY_FREE_TOKENS}.
 */
public final class DefaultFeatureLimits {

    private DefaultFeatureLimits() {}

    public static final int ACTIVE_ROSTERS = Integer.MAX_VALUE;
    public static final int ARCHIVE_ROSTERS = Integer.MAX_VALUE;
    public static final int TEMPLATE_ROSTERS = Integer.MAX_VALUE;
    public static final int ANALYTICS_RETENTION_DAYS = 365;
    public static final int ACTIVE_WORKFLOWS = Integer.MAX_VALUE;
    public static final int WORKFLOW_VERSIONS = Integer.MAX_VALUE;
    public static final int WORKFLOW_HISTORY_DAYS = 365;
    public static final int WORKFLOW_HISTORY_RUN_CAP = Integer.MAX_VALUE;
    public static final int KB_ARTICLES = Integer.MAX_VALUE;
    public static final int TICKET_CATEGORIES = Integer.MAX_VALUE;
    public static final int TICKET_ARCHIVE_RETENTION_DAYS = Integer.MAX_VALUE;
    public static final int INVENTORY_TYPES = Integer.MAX_VALUE;
    public static final int INVENTORY_CUSTOM_FIELDS = 20;

    public static final long AI_MONTHLY_FREE_TOKENS = 8_000_000L;
    /** -1 means unlimited conversation history. */
    public static final int AI_CONVERSATION_HISTORY_MESSAGES = -1;

    public static final int AUDIT_RETENTION_DAYS = 365;
    public static final int API_KEYS = 50;
    public static final int LIFECYCLE_CUSTOM_STAGES = 50;

    public static boolean isUnlimitedInt(int limit) {
        return limit < 0 || limit == Integer.MAX_VALUE;
    }
}
