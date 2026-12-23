package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.gui.TextAreaOutputStream;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

import javax.swing.JTextArea;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.util.List;
import java.util.UUID;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.lang.management.ManagementFactory;

import dev.coolbot.bot.api.realtime.LogRingBuffer;
import dev.coolbot.bot.api.realtime.RealtimeSocketHub;

import static dev.coolbot.bot.listeners.GuildLogListener.logStackTraceGuild;
import static java.lang.Thread.currentThread;

public final class Log {

    private static PrintWriter write;
    private static PrintWriter writeAPI;
    private static PrintStream writeUI;
    private static final Object writerLock = new Object();
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static String currentLogDate;
    // Cache PID string for logging (extracted from RuntimeMXBean name like "12345@hostname")
    private static final String PROCESS_ID = getProcessId();
    
    /**
     * Gets the current process ID.
     * @return PID as a string
     */
    private static String getProcessId() {
        try {
            // Try ProcessHandle first
            return String.valueOf(ProcessHandle.current().pid());
        } catch (Exception e) {
            // Fallback to ManagementFactory for older Java versions
            // RuntimeMXBean.getName() returns something like "12345@hostname"
            String name = ManagementFactory.getRuntimeMXBean().getName();
            int atIndex = name.indexOf('@');
            return atIndex > 0 ? name.substring(0, atIndex) : name;
        }
    }

    private Log() {

    }

    /**
     * Initialize writers for logging.
     */
    public static void getWriters() {
        ensureWriters();
    }

    private static void ensureWriters() {
        synchronized (writerLock) {
            String dateString = LocalDate.now().format(DATE_FORMAT);
            if (isWriterRefreshNeeded(dateString)) {
                initializeWriters(dateString);
            }
        }
    }

    private static boolean isWriterRefreshNeeded(String dateString) {
        return write == null || writeAPI == null || !dateString.equals(currentLogDate);
    }

    private static void initializeWriters(String dateString) {
        closeWritersInternal();

        String directory = Bot.config.getDirectory() + Bot.fileSep + "Logs";
        File dir = new File(directory);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }

        File logFile = new File(directory + Bot.fileSep + "Bot-" + dateString + ".log");
        File logAPIFile = new File(directory + Bot.fileSep + "API-" + dateString + ".log");

        try {
            write = new PrintWriter(new BufferedWriter(new FileWriter(logFile, true)), true);
            writeAPI = new PrintWriter(new BufferedWriter(new FileWriter(logAPIFile, true)), true);
            initializeUiWriter();
            currentLogDate = dateString;
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static JTextArea fallbackUiArea;
    private static int fallbackUiMaxLines = 1000;

    private static void initializeUiWriter() {
        try {
            // Use getter method to safely access logTextArea, handles initialization order issues
            if (Bot.ui != null) {
                JTextArea logArea = Bot.ui.getLogTextArea();
                if (logArea != null) {
                    TextAreaOutputStream taos = new TextAreaOutputStream(logArea, 1000);
                    writeUI = new PrintStream(taos, true);
                } else {
                    writeUI = null;
                }
            } else if (fallbackUiArea != null) {
                writeUI = new PrintStream(new TextAreaOutputStream(fallbackUiArea, fallbackUiMaxLines), true);
            } else {
                writeUI = null;
            }
        } catch (Exception ignored) {
            writeUI = null;
        }
    }

    /**
     * Routes UI log output to the given text area (used by the fallback window when the form-based UI is unavailable).
     */
    public static void attachUiLogArea(JTextArea logArea, int maxLines) {
        synchronized (writerLock) {
            fallbackUiArea = logArea;
            fallbackUiMaxLines = maxLines;
            writeUI = new PrintStream(new TextAreaOutputStream(logArea, maxLines), true);
        }
    }

    public static void closeWriters() {
        synchronized (writerLock) {
            closeWritersInternal();
        }
    }

    private static void closeWritersInternal() {
        if (write != null) {
            write.close();
            write = null;
        }
        if (writeAPI != null) {
            writeAPI.close();
            writeAPI = null;
        }
        if (writeUI != null) {
            try {
                writeUI.close();
            } catch (Exception ignored) {
                // ignore exceptions from UI writer
            } finally {
                writeUI = null;
            }
        }
        currentLogDate = null;
    }

    /**
     * Formats and logs a message with the specified log level.
     *
     * @param level the log level for the message
     * @param o     the object to be logged
     * @param os    optional additional objects for formatting the message
     */
    public static void format(LogLevel level, Object o, Object... os) {
        if (Bot.config.getLogLevel().asInt() > level.asInt()) {
            return;
        }


        ensureWriters();
        String content = (os != null && os.length > 0) ? String.format(String.valueOf(o), os) : String.valueOf(o);
        String logMessage = String.format(getDateString() + " [PID:%s] [%s-" + currentThread().getName() + "]: %s", PROCESS_ID, level, content);

        long ts = System.currentTimeMillis();
        String threadName = currentThread().getName();
        LogRingBuffer.getInstance().append(level.name(), content, ts, threadName);
        // Always broadcast; publishLogEntry no-ops when there are no log-stream subscribers.
        RealtimeSocketHub.publishLogEntry(level.name(), content, ts, threadName);

        boolean noWriters;
        synchronized (writerLock) {
            noWriters = write == null && writeAPI == null && writeUI == null;
            if (!noWriters) {
                if (Bot.config.isAnsiLogFile()) {
                    switch (level) {
                        case DEBUG -> {
                            if (write != null) {
                                write.println(ConsoleColors.YELLOW + logMessage + ConsoleColors.RESET);
                            }
                        }
                        case API -> {
                            if (writeAPI != null) {
                                writeAPI.println(ConsoleColors.PURPLE + logMessage + ConsoleColors.RESET);
                            }
                        }
                        case ERROR, FATAL -> {
                            if (write != null) {
                                write.println(ConsoleColors.RED + logMessage + ConsoleColors.RESET);
                            }
                        }
                        default -> {
                            if (write != null) {
                                write.println(logMessage);
                            }
                        }
                    }
                } else {
                    if (write != null && level != LogLevel.API) {
                        write.println(logMessage);
                    }
                    if (level == LogLevel.API && writeAPI != null) {
                        writeAPI.println(logMessage);
                    }
                }
                if (writeUI != null) {
                    writeUI.println(logMessage);
                }
            }
        }

        // Previously we returned early when writers were null, which dropped console output too - silent failures on jav aw/headless.
        if (noWriters) {
            System.err.println("[CoolBot Log: no file/UI writers] " + logMessage);
        }

        switch (level) {
            case DEBUG -> System.out.println(ConsoleColors.YELLOW + logMessage + ConsoleColors.RESET);
            case API -> System.out.println(ConsoleColors.PURPLE + logMessage + ConsoleColors.RESET);
            case ERROR, FATAL -> {
                System.out.println(ConsoleColors.RED + logMessage + ConsoleColors.RESET);
                System.err.println(logMessage);
            }
            default -> System.out.println(logMessage);
        }
    }

    public static void log(LogLevel level, Object o) {
        format(level, o, List.of());
    }

    public static String guildContext(Guild guild) {
        if (guild == null) {
            return "guildId=dm guildName=DM";
        }

        return String.format("guildId=%s guildName=\"%s\"", guild.getId(), guild.getName());
    }

    public static String memberContext(Member member) {
        if (member == null) {
            return "userId=unknown";
        }

        return String.format("%s userId=%s userName=\"%s\"", guildContext(member.getGuild()), member.getId(), member.getEffectiveName());
    }

    public static String context(Guild guild, String userId) {
        return String.format("%s userId=%s", guildContext(guild), userId != null ? userId : "unknown");
    }

    /**
     * Logs an informational message.
     *
     * @param s the message to be logged
     */
    public static void logInfo(String s) {
        log(LogLevel.INFO, s);
    }

    /**
     * Logs an error message.
     *
     * @param s the error message to be logged
     */
    public static void error(String s) {
        log(LogLevel.ERROR, s);
    }

    /**
     * Prints a debug message to the log with the given object.
     *
     * @param s the object to be logged as a debug message
     */
    public static void debug(Object s) {
        log(LogLevel.DEBUG, s);
    }

    /**
     * Logs a debug message with context (class, method, params, etc).
     * @param message The message to log
     * @param context Context string (e.g., method name, class, params)
     */
    public static void debugWithContext(String message, String context) {
        debug("[CTX] " + context + " | " + message);
    }

    /**
     * Logs entry into a method with optional parameters.
     * @param className The class name
     * @param methodName The method name
     * @param params Optional parameters (as key=value)
     */
    public static void logEntry(String className, String methodName, String... params) {
        StringBuilder sb = new StringBuilder();
        sb.append("ENTRY: ").append(className).append(".").append(methodName);
        if (params != null && params.length > 0) {
            sb.append(" | Params: ");
            for (String param : params) {
                sb.append(param).append(", ");
            }
        }
        debug(sb.toString());
    }

    /**
     * Logs exit from a method with optional result/return value.
     * @param className The class name
     * @param methodName The method name
     * @param result Optional result/return value
     */
    public static void logExit(String className, String methodName, String result) {
        debug("EXIT: " + className + "." + methodName + (result != null ? (" | Result: " + result) : ""));
    }

    /**
     * Logs a variable value in a structured way.
     * @param varName The variable name
     * @param value The value
     * @param context Context string (e.g., method or class)
     */
    public static void logVar(String varName, Object value, String context) {
        debug("[VAR] " + context + " | " + varName + " = " + value);
    }

    /**
     * Logs a formatted message with the specified log level.
     *
     * @param s    the format string
     * @param data the arguments referenced by the format string
     */

    public static void logFormat(String s, Object... data) {
        format(LogLevel.INFO, s, data);
    }

    public static void db(String s) {
        log(LogLevel.DEBUG, s);
    }

    public static void info(Object o) {
        log(LogLevel.INFO, o);
    }

    /**
     * TRACE level logging for very detailed debug output.
     * @param s The message
     */
    public static void trace(Object s) {
        log(LogLevel.TRACE, s);
    }

    /**
     * Returns current date and time as a formatted string.
     *
     * @return the formatted date and time string
     */
    public static String getDateString() {
        return LocalDateTime.now().format(TIME_FORMAT);
    }

    /**
     * Logs the stack trace of an exception.
     *
     * @param e the exception to log the stack trace for
     */
    public static String logStackTrace(Exception e) {

        String traceID = UUID.randomUUID().toString().replace("-", "").substring(18);
        if (Bot.config.getLogLevel().asInt() > LogLevel.ERROR.asInt()) {
            return "";
        }
        ensureWriters();
        synchronized (writerLock) {
            String errorMsg = getDateString() + " [PID:" + PROCESS_ID + "] [ERROR-" + currentThread().getName() + "]: " + e.getClass() + " " + e.getMessage() + " Trace: " + traceID;
            if (writeUI != null) {
                writeUI.println(errorMsg);
            }
            if (write != null) {
                write.println(errorMsg);
            }
        }

        if (Bot.config.getLogLevel().asInt() == LogLevel.TRACE.asInt()) {
            for (StackTraceElement traceElement : e.getStackTrace()) {
                if (write != null) {
                    write.println("\tat " + traceElement);
                }
            }
            System.err.println(getDateString() + " [PID:" + PROCESS_ID + "] [ERROR-" + currentThread().getName() + "]: " + e.getClass() + " " + e.getMessage() + " Trace: " + traceID);
            for (StackTraceElement traceElement : e.getStackTrace()) {
                System.err.println("\tat " + traceElement);
            }
        }

        return traceID;
    }
    public static String logStackTrace(Throwable e) {
        String traceID = UUID.randomUUID().toString().replace("-", "").substring(18);
        if (Bot.config.getLogLevel().asInt() > LogLevel.ERROR.asInt()) {
            return "";
        }
        ensureWriters();
        synchronized (writerLock) {
            String errorMsg = getDateString() + " [PID:" + PROCESS_ID + "] [ERROR-" + currentThread().getName() + "]: " + e.getClass() + " " + e.getMessage() + " Trace: " + traceID;
            if (writeUI != null) {
                writeUI.println(errorMsg);
            }
            if (write != null) {
                write.println(errorMsg);
            }
        }

        if (Bot.config.getLogLevel().asInt() == LogLevel.TRACE.asInt()) {
            for (StackTraceElement traceElement : e.getStackTrace()) {
                if (write != null) {
                    write.println("\tat " + traceElement);
                }
            }
            System.err.println(getDateString() + " [PID:" + PROCESS_ID + "] [ERROR-" + currentThread().getName() + "]: " + e.getClass() + " " + e.getMessage() + " Trace: " + traceID);
            for (StackTraceElement traceElement : e.getStackTrace()) {
                System.err.println("\tat " + traceElement);
            }
        }

        return traceID;
    }

    /**
     * Logs the stack trace of an exception.
     *
     * @param e     the exception to log the stack trace for
     * @param guild the guild object associated with the exception (optional)
     */
    public static String logStackTrace(Exception e, Guild guild) {
        return logStackTrace(e, guild, e.getClass().getSimpleName());
    }

    /**
     * Logs the stack trace of an exception.
     *
     * @param e     the exception to log the stack trace for
     * @param guild the guild object associated with the exception (optional)
     * @param cause the cause of the exception (optional)
     */
    public static String logStackTrace(Exception e, Guild guild, String cause) {
        String traceID = logStackTrace(e);
        logStackTraceGuild(e, guild, e.getClass().getSimpleName() + " " + cause, traceID);
        return traceID;
    }

    public static void test(){

    }

    public static void warn(String format) {
        Log.format(LogLevel.WARN, format);
    }

    /** Log at FATAL level (red, high visibility). Use for critical failures e.g. WebSocket auth. */
    public static void fatal(String format, Object... args) {
        if (args == null || args.length == 0) {
            Log.format(LogLevel.FATAL, format);
        } else {
            Log.format(LogLevel.FATAL, String.format(format, args));
        }
    }

    public static void error(String s, Throwable error) {
        Log.format(LogLevel.ERROR, s);
        Log.logStackTrace(error);
    }
}

