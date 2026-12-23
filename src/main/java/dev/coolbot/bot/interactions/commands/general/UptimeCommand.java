package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.GeneralUtils;

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;

public class UptimeCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        RuntimeMXBean bean = ManagementFactory.getRuntimeMXBean();
        ctx.respond("Bot uptime: " + GeneralUtils.getUptime(bean.getUptime()));
    }

    @Override
    public String getName() {
        return "bot uptime";
    }

    @Override
    public String category() {
        return "Misc";
    }

    @Override
    public String getHelp() {
        return "Returns the uptime of the bot\nUsage: /bot uptime";
    }
}
