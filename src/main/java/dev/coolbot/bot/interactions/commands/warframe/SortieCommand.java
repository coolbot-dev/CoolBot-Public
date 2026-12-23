package dev.coolbot.bot.interactions.commands.warframe;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.wf.WarframeAPI;

public class SortieCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        ctx.respondEmbed(WarframeAPI.sortieCheck());
    }

    @Override
    public String getName() {
        return "wf sortie";
    }

    @Override
    public String getHelp() {
        return "Returns the current Sortie\nUsage: /sortie";
    }

    @Override
    public String category() {
        return "Warframe";
    }
}
