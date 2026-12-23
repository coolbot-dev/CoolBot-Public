package dev.coolbot.bot.utils;

public class CBUncaughtExceptionHandler implements Thread.UncaughtExceptionHandler {
    @Override
    public void uncaughtException(Thread t, Throwable e) {
        Log.error("Uncaught exception on thread: " + t.getName());
        if (e.getMessage() != null && !e.getMessage().isEmpty()) {
            Log.error("Message: " + e.getMessage());
        }
        Log.logStackTrace(e);
    }
}
