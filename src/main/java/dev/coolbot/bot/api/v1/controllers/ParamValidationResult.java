package dev.coolbot.bot.api.v1.controllers;

/**
 * Result of parameter validation. Extracted to top-level class to avoid
 * NoClassDefFoundError for ParamValidator$ParamValidationResult at runtime
 * (e.g. in some deployment/class-loading environments).
 */
public class ParamValidationResult {
    private final boolean ok;
    private final String error;

    private ParamValidationResult(boolean ok, String error) {
        this.ok = ok;
        this.error = error;
    }

    public static ParamValidationResult ok() {
        return new ParamValidationResult(true, null);
    }

    public static ParamValidationResult error(String error) {
        return new ParamValidationResult(false, error);
    }

    public boolean isOk() {
        return ok;
    }

    public String getError() {
        return error;
    }
}
