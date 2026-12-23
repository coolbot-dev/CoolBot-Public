package dev.coolbot.bot.services;

/**
 * Callback used to resume an AI conversation after the user has submitted the request_user_input modal.
 */
public interface PendingInputResumer {
    /**
     * Called with the assistant's text response after the user submitted the modal and we got the next completion.
     */
    void resumeWithContent(String assistantContent);
}
