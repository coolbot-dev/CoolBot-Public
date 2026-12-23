package dev.coolbot.bot.utils;

import org.jetbrains.annotations.NotNull;

import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;

public class NamedScheduledThreadPoolExecutor extends ScheduledThreadPoolExecutor {
    public NamedScheduledThreadPoolExecutor(int corePoolSize) {
        super(corePoolSize);
    }

    public NamedScheduledThreadPoolExecutor(int corePoolSize, @NotNull ThreadFactory threadFactory) {
        super(corePoolSize, threadFactory);
    }

    public NamedScheduledThreadPoolExecutor(int corePoolSize, @NotNull RejectedExecutionHandler handler) {
        super(corePoolSize, handler);
    }

    public NamedScheduledThreadPoolExecutor(int corePoolSize, @NotNull ThreadFactory threadFactory, @NotNull RejectedExecutionHandler handler) {
        super(corePoolSize, threadFactory, handler);
    }
}
