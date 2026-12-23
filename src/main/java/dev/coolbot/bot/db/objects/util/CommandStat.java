package dev.coolbot.bot.db.objects.util;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;

import java.util.Date;

public class CommandStat {
    String name;
    int uses;
    int successes;
    int failures;
    long lastUsed;

    public CommandStat(CommandBase command) {
        this.name = command.getName();
        this.successes = 0;
        this.failures = 0;
        this.uses = 0;
        this.lastUsed = 0L;
    }

    public String getName() {
        return name;
    }

    public void addUse(boolean success) {
        if (success) {
            successes++;
        } else {
            failures++;
        }
        uses++;
        lastUsed = new Date().getTime();
    }

}
