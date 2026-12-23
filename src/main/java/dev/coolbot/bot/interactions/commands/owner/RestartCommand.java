package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;

import static dev.coolbot.bot.utils.GeneralUtils.restartBot;

public class RestartCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        ctx.respondE("Restarting, this should take less than 5 seconds!");
        restartBot();
    }

    @Override
    public String getName() {
        return "owner restart";
    }

    @Override
    public String getHelp() {
        return "Gracefully restarts the bot\nUsage: /owner restart";
    }

    @Override
    public String category() {
        return "Owner";
    }
}
