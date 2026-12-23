package dev.coolbot.bot.listeners;

import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import net.dv8tion.jda.api.hooks.ListenerAdapter;

public class CBGenericListener extends ListenerAdapter {
    public CBGenericListener() {
        Log.log(LogLevel.DEBUG, getClass().getSimpleName() + " init");
    }
}
