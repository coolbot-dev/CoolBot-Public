package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.GeneralUtils;

public class ShutdownCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        ctx.respondE("Shutting down, goodbye!");
        GeneralUtils.stopBot();
    }

    @Override
    public String getName() {
        return "owner shutdown";
    }

    @Override
    public String getHelp() {
        return "Gracefully shuts down the bot\nUsage: /shutdown bot";
    }

    @Override
    public String category() {
        return "Owner";
    }
}
