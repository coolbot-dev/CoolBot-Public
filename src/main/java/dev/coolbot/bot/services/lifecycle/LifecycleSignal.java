package dev.coolbot.bot.services.lifecycle;

public enum LifecycleSignal {
    MEMBER_JOINED,
    TICKET_CREATED,
    TICKET_UPDATED,
    MANUAL_DECISION,
    ACTIVITY_RECORDED,
    INACTIVITY_CUTOFF,
    INACTIVITY_RESTORED,
    RSI_COMPARE_REFRESH,
    /** Emitted when RSI Compare applies a role change (add/remove) for analytics. Optional; rescued on failure. */
    COMPARE_APPLIED
}
