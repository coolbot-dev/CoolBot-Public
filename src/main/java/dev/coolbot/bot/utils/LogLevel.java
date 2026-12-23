package dev.coolbot.bot.utils;

public enum LogLevel {
    FATAL(5),
    ERROR(4),
    WARN(3),
    INFO(2),
    DEBUG(1),
    API(1),
    TRACE(0);

    final int level;

    LogLevel(int level) {
        this.level = level;
    }

    public int asInt() {
        return level;
    }


}
