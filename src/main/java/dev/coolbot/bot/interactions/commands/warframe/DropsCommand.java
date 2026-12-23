package dev.coolbot.bot.interactions.commands.warframe;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.wf.WarframeAPI;

public class DropsCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        String itemName = ctx.getOptions("item_name").getAsString();

        WarframeAPI.getDrops(itemName, ctx);
    }

    @Override
    public String getName() {
        return "wf drops";
    }

    @Override
    public String getHelp() {
        return "Returns the relics that drop the item from the warframe.market API\nUsage: /drops <itemName>";
    }

    @Override
    public String category() {
        return "Warframe";
    }
}
