package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.ExhangEmbedRunnable;

public class ExhangRefreshButton implements IButtonInteraction {


    @Override
    public void handle(ButtonInteractionContext ctx) {
        String description = ctx.getMessage().getEmbeds().getFirst().getDescription();
        int events = description.split("\n").length - 2;


        ctx.getMessage().editMessageEmbeds(ExhangEmbedRunnable.createExhangEmbed(Math.max(events, 5)).build()).queue();
    }

    @Override
    public String getName() {
        return "exhang_refresh";
    }


}
