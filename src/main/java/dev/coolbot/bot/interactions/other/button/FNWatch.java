package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;

public class FNWatch implements IButtonInteraction {
    @Override
    public void handle(ButtonInteractionContext ctx) {
        String watchItem = ctx.getArg(1);
        ctx.getUserConfig().addFnWatchItem(watchItem).updateSelf();
        ctx.respond(String.format("Now watching `%s`, make sure you allow DMs from the bot to be alerted when it is in the store!", watchItem));
    }

    @Override
    public String getName() {
        return "fn_watch";
    }
}
