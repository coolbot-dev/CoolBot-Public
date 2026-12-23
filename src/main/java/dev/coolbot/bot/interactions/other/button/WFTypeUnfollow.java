package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;

public class WFTypeUnfollow implements IButtonInteraction {
    @Override
    public void handle(ButtonInteractionContext ctx) {
        String type = ctx.getArg(1);
        ctx.getUserConfig().removeWfWatchFissure(type).updateSelf();
        ctx.respond(String.format("You will no longer receive alerts for %s void fissures", type));
    }

    @Override
    public String getName() {
        return "wf_type_unfollow";
    }
}
