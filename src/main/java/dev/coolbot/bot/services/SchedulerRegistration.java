package dev.coolbot.bot.services;

import java.util.concurrent.TimeUnit;

public record SchedulerRegistration(
    String id,
    String name,
    String description,
    Mode mode,
    long initialDelay,
    long period,
    TimeUnit unit
) {
    public enum Mode {
        STARTUP,
        FIXED_RATE
    }
}
