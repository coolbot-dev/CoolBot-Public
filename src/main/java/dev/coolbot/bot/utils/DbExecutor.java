package dev.coolbot.bot.utils;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bounded executor for database work triggered from Discord event handlers, so a slow or unavailable
 * MongoDB never stalls the JDA gateway read thread.
 */
public final class DbExecutor {
    private static final AtomicInteger THREAD_ID = new AtomicInteger();
    private static final ThreadPoolExecutor EXECUTOR = new ThreadPoolExecutor(
            2, 4, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2000),
            r -> {
                Thread t = new Thread(r, "CB-DB-Event-" + THREAD_ID.incrementAndGet());
                t.setDaemon(true);
                return t;
            },
            (r, ex) -> {
                if (LogThrottle.shouldLog("dbexecutor-rejected", 60_000)) {
                    Log.warn("DbExecutor queue full; dropping database task (is MongoDB unavailable?)");
                }
            });

    static {
        EXECUTOR.allowCoreThreadTimeOut(true);
    }

    private DbExecutor() {
    }

    public static void execute(Runnable task) {
        EXECUTOR.execute(() -> {
            try {
                task.run();
            } catch (Exception e) {
                Log.warn("DbExecutor task failed: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        });
    }
}
