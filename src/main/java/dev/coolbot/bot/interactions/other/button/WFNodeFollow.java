package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;

public class WFNodeFollow implements IButtonInteraction {
    @Override
    public void handle(ButtonInteractionContext ctx) {
        String watchItem = ctx.getArg(1);
        ctx.getUserConfig().addWfWatchFissure(watchItem).updateSelf();
        ctx.respond(String.format("You will now receive alerts for void fissures that happen at %s", watchItem));
    }

    @Override
    public String getName() {
        return "wf_node_follow";
    }
}
