package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;

import java.util.*;

public class RandomListLeaveButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        String authorId = ctx.getArg(2);
        String userId = ctx.getAuthorId();
        String messageId = ctx.getMessageId();
        
        // Remove current user from participants
        RandomListStorage.removeParticipant(messageId, userId);
        Set<String> participants = RandomListStorage.getParticipants(messageId);
        
        // Build updated participants text
        StringBuilder participantsBuilder = new StringBuilder("## Random List\n\nClick **Join** to add yourself to the list!\n\n**Participants:**\n");
        if (participants.isEmpty()) {
            participantsBuilder.append("(None yet)");
        } else {
            for (String participantId : participants) {
                participantsBuilder.append(" - <@").append(participantId).append(">\n");
            }
        }
        
        // Rebuild container with updated participants
        List<ContainerChildComponent> newChildren = new ArrayList<>();
        newChildren.add(TextDisplay.of(participantsBuilder.toString()));
        newChildren.add(ActionRow.of(
            Button.success("randomlist:join:" + authorId, "Join"),
            Button.danger("randomlist:leave:" + authorId, "Leave"),
            Button.primary("randomlist:start:" + authorId, "Start")
        ));
        
        Container newContainer = Container.of(newChildren);
        
        // Edit message
        ctx.getMessage().editMessageComponents(newContainer).useComponentsV2().queue();
        ctx.respond("You've left the list!", true);
    }

    @Override
    public String getName() {
        return "randomlist:leave";
    }
}

