package dev.coolbot.bot.utils;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.rolling.RollingFileAppender;
import ch.qos.logback.core.rolling.TimeBasedRollingPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Persists SLF4J diagnostics alongside CoolBot's application and API logs. */
public final class LibraryLogging {
    private LibraryLogging() {}

    public static void start(String directory) {
        if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) {
            Log.warn("Logback is unavailable. Library diagnostics will not be written to disk.");
            return;
        }

        var root = context.getLogger(Logger.ROOT_LOGGER_NAME);
        root.setLevel(Level.INFO);
        if (root.getAppender("LIBRARY_FILE") != null) return;

        var encoder = new PatternLayoutEncoder();
        encoder.setContext(context);
        encoder.setCharset(StandardCharsets.UTF_8);
        encoder.setPattern("%d{yyyy-MM-dd HH:mm:ss.SSS} [PID:" + ProcessHandle.current().pid()
                + "] [%thread] %-5level %logger - %msg%n%ex");
        encoder.start();

        var appender = new RollingFileAppender<ILoggingEvent>();
        appender.setContext(context);
        appender.setName("LIBRARY_FILE");
        appender.setEncoder(encoder);
        appender.setPrudent(true); // The old and new JVM can log during an update handoff.

        var rolling = new TimeBasedRollingPolicy<ILoggingEvent>();
        rolling.setContext(context);
        rolling.setParent(appender);
        rolling.setFileNamePattern(Path.of(directory, "Logs", "JDA-%d{yyyy-MM-dd}.log").toAbsolutePath().toString());
        appender.setRollingPolicy(rolling);
        rolling.start();
        appender.start();
        if (appender.isStarted()) {
            root.addAppender(appender);
            LoggerFactory.getLogger(LibraryLogging.class).info("Library file logging initialized");
        } else {
            rolling.stop();
            encoder.stop();
            Log.warn("Could not open the JDA diagnostics log in " + Path.of(directory, "Logs"));
        }
    }
}
