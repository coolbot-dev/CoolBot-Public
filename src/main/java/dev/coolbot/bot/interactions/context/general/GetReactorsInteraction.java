package dev.coolbot.bot.interactions.context.general;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.context.handler.IMessageInteraction;
import dev.coolbot.bot.interactions.context.handler.MessageInteractionContext;
import dev.coolbot.bot.utils.GeneralUtils;
import net.dv8tion.jda.api.entities.*;
import net.dv8tion.jda.api.entities.emoji.CustomEmoji;

import java.io.File;
import java.io.IOException;
import java.util.List;

import static dev.coolbot.bot.utils.Log.logStackTrace;

public class GetReactorsInteraction implements IMessageInteraction {
    @Override
    public void handle(MessageInteractionContext ctx) {
        Message m = ctx.getMessage();

        StringBuilder response = new StringBuilder();
        for (MessageReaction reaction : m.getReactions()) {
            response.append(reaction.getEmoji().getName()).append("\n");
            List<User> complete = reaction.retrieveUsers().complete();
            response.append("```\n");
            for(User user : complete){
                try {
                    response.append(ctx.getGuild().getMemberById(user.getId()).getEffectiveName())  ;
                } catch (Exception e){
                    response.append(user.getEffectiveName());
                }
                response.append("\n");

            }
            response.append("```\n");
        }
        if(response.isEmpty()){
            response.append("No reactions to this message!");
        }
        ctx.respond(response.toString());
    }

    @Override
    public String getName() {
        return "Get reactions";
    }
}
