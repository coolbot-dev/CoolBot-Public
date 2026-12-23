package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;

import java.util.*;

public class RandomListStartButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        String authorId = ctx.getArg(2);
        String messageId = ctx.getMessageId();
        
        // Only the command author can start
        if (!ctx.getAuthorId().equals(authorId)) {
            ctx.respond("Only the person who created this list can start it!", true);
            return;
        }
        
        // Get participants list for this message
        List<String> participants = RandomListStorage.getParticipantsList(messageId);
        if (participants.isEmpty()) {
            ctx.respond("No participants to randomize! Please have at least one person join first.", true);
            return;
        }
        
        // Randomize the list
        Collections.shuffle(participants, new Random());
        
        // Build numbered list
        StringBuilder randomizedList = new StringBuilder("## Random List - Results\n\n**Randomized Order:**\n");
        for (int i = 0; i < participants.size(); i++) {
            randomizedList.append(i + 1).append(". <@").append(participants.get(i)).append(">\n");
        }
        
        // Rebuild container with randomized list
        List<ContainerChildComponent> newChildren = new ArrayList<>();
        newChildren.add(TextDisplay.of(randomizedList.toString()));
        newChildren.add(ActionRow.of(
            Button.success("randomlist:join:" + authorId, "Join").asDisabled(),
            Button.danger("randomlist:leave:" + authorId, "Leave").asDisabled(),
            Button.primary("randomlist:start:" + authorId, "Start").asDisabled()
        ));
        
        Container newContainer = Container.of(newChildren);
        
        // Edit message
        ctx.getMessage().editMessageComponents(newContainer).useComponentsV2().queue();
        ctx.respond("List randomized!", true);
    }

    @Override
    public String getName() {
        return "randomlist:start";
    }
}

