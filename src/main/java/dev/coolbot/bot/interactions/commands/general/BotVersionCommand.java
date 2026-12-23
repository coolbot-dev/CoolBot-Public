package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;

public class BotVersionCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String implementationVersion = getClass().getPackage().getImplementationVersion();
        if (implementationVersion == null) {
            ctx.respond("Version: Development");
        } else {
            ctx.respond("Version: " + implementationVersion);
        }
    }

    @Override
    public String getName() {
        return "bot version";
    }

    @Override
    public String category() {
        return "Misc";
    }

    @Override
    public String getHelp() {
        return "Returns the current version this bot is running\nUsage: /bot version";
    }
}
