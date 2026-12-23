package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;

public class GenericFeatureBaseCommand extends CommandBase {
    String name;

    public GenericFeatureBaseCommand(GuildFeatureType type) {
        this.name = type.toString().toLowerCase();
    }

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        ctx.respond("How did you get here?");
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public String getHelp() {
        return name + " base command, Usage: /" + name;
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public boolean isShowInHelp() {
        return false;
    }
}
