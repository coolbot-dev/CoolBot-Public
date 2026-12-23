package dev.coolbot.bot.interactions.commands.warframe;


import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.wf.WarframeAPI;

public class ArbitrationCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        ctx.respondEmbed(WarframeAPI.arbitrationCheck());
    }

    @Override
    public String getName() {
        return "wf arbitration";
    }

    @Override
    public String getHelp() {
        return "Returns the current Arbitration\nUsage: /arbitration";
    }

    @Override
    public String category() {
        return "Warframe";
    }
}
