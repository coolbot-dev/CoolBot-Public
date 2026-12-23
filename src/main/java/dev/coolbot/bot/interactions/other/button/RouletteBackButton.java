package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;

import java.util.ArrayList;
import java.util.List;

public class RouletteBackButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to use this button.");
            return;
        }
        
        String gameID = ctx.getArg(2);
        String userId = ctx.getAuthorId();
        
        // Rebuild the "Select Number Range" message
        List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
        children.add(TextDisplay.of("## Select Number Range\n\nChoose a number range to bet on:"));
        children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
        children.add(ActionRow.of(
            Button.secondary("roulette:numberrange:" + gameID + ":" + userId + ":0-18", "Numbers 0-18"),
            Button.secondary("roulette:numberrange:" + gameID + ":" + userId + ":19-36", "Numbers 19-36")
        ));
        
        Container container = Container.of(children);
        // Edit the message back to show the range selection
        ctx.getMessage().editMessageComponents(container).useComponentsV2().queue();
    }

    @Override
    public String getName() {
        return "roulette:back";
    }
}


