package dev.coolbot.bot.utils.exceptions;

public class CommandFailedExecutionException extends Exception {
    public CommandFailedExecutionException(String message) {
        super(message);
    }

    public CommandFailedExecutionException(String message, Throwable cause) {
        super(message, cause);
    }

    public CommandFailedExecutionException() {
    }
}
