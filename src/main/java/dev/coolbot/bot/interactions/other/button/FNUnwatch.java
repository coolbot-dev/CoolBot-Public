package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;

public class FNUnwatch implements IButtonInteraction {
    @Override
    public void handle(ButtonInteractionContext ctx) {
        String watchItem = ctx.getArg(1);
        ctx.getUserConfig().removeFnWatchItem(watchItem).updateSelf();
        ctx.respond(String.format("Removed `%s`, you can readd it by searching the item again!", watchItem));
    }

    @Override
    public String getName() {
        return "fn_unwatch";
    }
}
