package dev.coolbot.bot.utils.exceptions;

public class ChannelMessageSendPermissionException extends CommandFailedExecutionException {
    public ChannelMessageSendPermissionException(String message) {
        super(message);
    }

    public ChannelMessageSendPermissionException(String message, Throwable cause) {
        super(message, cause);
    }

    public ChannelMessageSendPermissionException() {
        super();
    }
}
