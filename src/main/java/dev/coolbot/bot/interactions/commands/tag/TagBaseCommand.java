package dev.coolbot.bot.interactions.commands.tag;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;

public class TagBaseCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        ctx.respond("How did you get here?");
    }

    @Override
    public String getName() {
        return "tag";
    }

    @Override
    public String getHelp() {
        return "Base for all tag commands\nUsage: /tag";
    }

    @Override
    public String category() {
        return "Tag";
    }
}
