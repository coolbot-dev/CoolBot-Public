package dev.coolbot.bot.utils;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A custom implementation of ThreadPoolExecutor that provides named threads for better identification and debugging.
 */
public class NamedThreadPoolExecutor extends ThreadPoolExecutor {

    private static final String THREAD_NAME_PATTERN = "%s-%d";

    /**
     * Creates a new NamedThreadPoolExecutor with the specified parameters.
     *
     * @param corePoolSize    the number of threads to keep in the pool, even if they are idle, unless {@code allowCoreThreadTimeOut} is set
     * @param maximumPoolSize the maximum number of threads to allow in the pool
     * @param keepAliveTime   when the number of threads is greater than the core, this is the maximum time that excess idle threads will wait for new tasks before terminating
     * @param unit            the time unit for the keepAliveTime argument
     * @param namePrefix      the prefix to use for naming the threads
     */
    public NamedThreadPoolExecutor(int corePoolSize, int maximumPoolSize, long keepAliveTime, final TimeUnit unit,
                                   final String namePrefix) {
        super(corePoolSize, maximumPoolSize, keepAliveTime, unit, new LinkedBlockingQueue<>(),
                new ThreadFactory() {

                    private final AtomicInteger counter = new AtomicInteger();

                    @Override
                    public Thread newThread(Runnable r) {
                        final String threadName = String.format(THREAD_NAME_PATTERN, namePrefix, counter.incrementAndGet());
                        return new Thread(r, threadName);
                    }
                });
    }

}
