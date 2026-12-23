package dev.coolbot.bot.utils.exceptions;

public class CommandDoesNotExistException extends Exception {
    public CommandDoesNotExistException(String message) {
        super(message);
    }

    public CommandDoesNotExistException(String message, Throwable cause) {
        super(message, cause);
    }

    public CommandDoesNotExistException() {
    }
}
