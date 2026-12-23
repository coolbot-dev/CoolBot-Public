package dev.coolbot.bot.interactions.commands.warframe;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.wf.WarframeAPI;

public class UpgradesCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        ctx.respondEmbed(WarframeAPI.globalUpgradeCheck().build());
    }

    @Override
    public String getName() {
        return "wf upgrades";
    }

    @Override
    public String getHelp() {
        return "Returns the current state of the current Global Upgrades\nUsage: /upgrades";
    }

    @Override
    public String category() {
        return "Warframe";
    }
}
