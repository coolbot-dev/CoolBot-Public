package dev.coolbot.bot.services.lifecycle;

/**
 * Thrown when a lifecycle role operation (add/remove role during stage transition or restore)
 * fails due to Discord API errors. Maps to user-visible HTTP responses: 403, 404, 503.
 */
public class LifecycleRoleOpException extends RuntimeException {

    public enum Kind {
        FORBIDDEN,   // 403 - permission denied
        NOT_FOUND,   // 404 - member left or role/guild not found
        RATE_LIMIT,  // 503 - rate limited after retry
        TIMEOUT,     // 503 - request timeout after retry
        UNKNOWN      // 503 - other failure
    }

    private final Kind kind;

    public LifecycleRoleOpException(Kind kind, String message) {
        super(message);
        this.kind = kind != null ? kind : Kind.UNKNOWN;
    }

    public LifecycleRoleOpException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind != null ? kind : Kind.UNKNOWN;
    }

    public Kind getKind() {
        return kind;
    }
}
