package dev.coolbot.bot.services;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.Log;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public final class ManagedSchedulerService {

    private static final Map<String, SchedulerRegistration> REGISTRATIONS = new ConcurrentHashMap<>();
    private static final Map<String, ScheduledFuture<?>> SCHEDULED_TASKS = new ConcurrentHashMap<>();
    private static final Map<String, RegisteredTask> TRIGGERABLE_TASKS = new LinkedHashMap<>();

    private ManagedSchedulerService() {}

    public static void registerTriggerableTask(String id, String name, String description, Runnable runnable) {
        TRIGGERABLE_TASKS.put(id, new RegisteredTask(id, name, description, runnable));
    }

    public static List<Map<String, String>> listTriggerableTasks() {
        List<Map<String, String>> out = new ArrayList<>(TRIGGERABLE_TASKS.size());
        for (RegisteredTask task : TRIGGERABLE_TASKS.values()) {
            Map<String, String> row = new LinkedHashMap<>();
            row.put("id", task.id());
            row.put("name", task.name());
            row.put("description", task.description());
            out.add(row);
        }
        return out;
    }

    public static boolean hasTriggerableTask(String id) {
        return TRIGGERABLE_TASKS.containsKey(id);
    }

    public static boolean runTriggerableTask(String id) {
        RegisteredTask task = TRIGGERABLE_TASKS.get(id);
        if (task == null) {
            return false;
        }
        Bot.scheduler.execute(() -> {
            try {
                Log.info("Owner-triggered task started: " + id);
                task.runnable().run();
                Log.info("Owner-triggered task completed: " + id);
            } catch (Exception e) {
                Log.error("Owner-triggered task failed: " + id + " - " + e.getMessage(), e);
            }
        });
        return true;
    }

    public static void runStartupTask(String id, String name, String description, Runnable runnable) {
        REGISTRATIONS.put(id, new SchedulerRegistration(id, name, description, SchedulerRegistration.Mode.STARTUP, 0, 0, TimeUnit.SECONDS));
        wrapScheduledRunnable(id, runnable).run();
    }

    public static ScheduledFuture<?> scheduleAtFixedRate(String id, String name, String description, Runnable runnable,
                                                         long initialDelay, long period, TimeUnit unit) {
        REGISTRATIONS.put(id, new SchedulerRegistration(id, name, description, SchedulerRegistration.Mode.FIXED_RATE, initialDelay, period, unit));
        ScheduledFuture<?> future = Bot.scheduler.scheduleAtFixedRate(wrapScheduledRunnable(id, runnable), initialDelay, period, unit);
        ScheduledFuture<?> previous = SCHEDULED_TASKS.put(id, future);
        if (previous != null) {
            previous.cancel(false);
        }
        return future;
    }

    private static Runnable wrapScheduledRunnable(String id, Runnable runnable) {
        return () -> {
            try {
                runnable.run();
            } catch (Exception e) {
                Log.error("Scheduled task failed: " + id + " - " + e.getMessage(), e);
            }
        };
    }
}

