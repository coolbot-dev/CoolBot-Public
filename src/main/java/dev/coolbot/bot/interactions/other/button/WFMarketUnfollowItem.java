package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;

public class WFMarketUnfollowItem implements IButtonInteraction {


    @Override
    public void handle(ButtonInteractionContext ctx) {
        String urlName = ctx.getArg(1);
        ctx.getUserStorage().removeAlert(urlName).updateSelf();
        ctx.respond(String.format("You will no longer receive alerts for **%s**", urlName));

    }

    @Override
    public String getName() {
        return "btn_wf_unfollow_market_item";
    }

}
