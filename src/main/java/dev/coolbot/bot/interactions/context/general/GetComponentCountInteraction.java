package dev.coolbot.bot.interactions.context.general;

import dev.coolbot.bot.interactions.context.handler.IMessageInteraction;
import dev.coolbot.bot.interactions.context.handler.MessageInteractionContext;
import net.dv8tion.jda.api.components.MessageTopLevelComponentUnion;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageReaction;
import net.dv8tion.jda.api.entities.User;

import java.util.List;

public class GetComponentCountInteraction implements IMessageInteraction {

    @Override
    public void handle(MessageInteractionContext ctx) {
        Message m = ctx.getMessage();
        int count = 0;
        for (MessageTopLevelComponentUnion comp : m.getComponents()) {
            count += comp.asContainer().getComponents().size();
        }

        ctx.respond(String.valueOf(count));
    }

    @Override
    public String getName() {
        return "Get component count";
    }

}
