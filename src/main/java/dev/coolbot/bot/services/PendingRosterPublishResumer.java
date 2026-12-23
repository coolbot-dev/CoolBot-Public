package dev.coolbot.bot.services;

/**
 * Callback used to resume the AI thread after the user confirms or cancels a roster publish.
 */
public interface PendingRosterPublishResumer {
    /**
     * Called with the outcome message after the user clicked Publish or Cancel.
     */
    void resumeWithResult(String message);
}
