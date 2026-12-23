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

public class RouletteNumberRangeButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to use this button.");
            return;
        }
        
        String gameID = ctx.getArg(2);
        String userId = ctx.getAuthorId();
        String range = ctx.getArg(4); // "0-18" or "19-36"
        
        int start, end;
        if (range.equals("0-18")) {
            start = 0;
            end = 18;
        } else {
            start = 19;
            end = 36;
        }
        
        List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
        children.add(TextDisplay.of("## Select Number (" + range + ")\n\nChoose a number to bet on:"));
        children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
        
        // Create buttons for the selected range
        List<Button> numberButtons = new ArrayList<>();
        for (int i = start; i <= end; i++) {
            numberButtons.add(Button.secondary(
                "roulette:number:" + gameID + ":" + userId + ":" + i, String.valueOf(i)
            ));
        }
        
        // Add buttons in rows of 5
        for (int i = 0; i < numberButtons.size(); i += 5) {
            int rowEnd = Math.min(i + 5, numberButtons.size());
            children.add(ActionRow.of(numberButtons.subList(i, rowEnd)));
        }
        
        // Add a back button in the last row
        children.add(ActionRow.of(
            Button.secondary("roulette:back:" + gameID + ":" + userId, "← Back")
        ));
        
        // Count components: 1 TextDisplay + 1 Separator + rows of buttons + 1 back button row
        // 0-18: 19 buttons = 4 rows (5+5+5+4) + 1 back = 1 + 1 + 5 = 7 components total
        // 19-36: 18 buttons = 4 rows (5+5+5+3) + 1 back = 1 + 1 + 5 = 7 components total
        // Both are well under the 40 component limit
        
        Container container = Container.of(children);
        // Edit the ephemeral message that contains this button
        // This transforms the "Select Number Range" message into the "Select Number" message
        ctx.getMessage().editMessageComponents(container).useComponentsV2().queue();
    }

    @Override
    public String getName() {
        return "roulette:numberrange";
    }
}

