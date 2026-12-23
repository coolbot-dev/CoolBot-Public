package dev.coolbot.bot.utils;

/**
 * {@link java.util.concurrent.ScheduledExecutorService} swallows exceptions from one-shot {@code schedule} runnables.
 * Wrap handoff/update steps so failures always show up (stderr + Log when Log works).
 */
public final class HandoffScheduledTasks {

    private HandoffScheduledTasks() {}

    public static Runnable guard(String step, Runnable r) {
        return () -> {
            try {
                r.run();
            } catch (Throwable t) {
                System.err.println("[CoolBot handoff schedule:" + step + "] " + t.getClass().getName() + ": " + t.getMessage());
                t.printStackTrace(System.err);
                try {
                    Log.error("Handoff scheduled step failed: " + step + " - " + t.getMessage());
                    Log.logStackTrace(t);
                } catch (Throwable ignored) {
                    // Log subsystems may be unavailable; stderr above is the backstop
                }
            }
        };
    }
}
