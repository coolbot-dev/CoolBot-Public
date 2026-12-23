package dev.coolbot.bot.interactions.context.general;

import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.interactions.context.handler.IMessageInteraction;
import dev.coolbot.bot.interactions.context.handler.MessageInteractionContext;
import net.dv8tion.jda.api.entities.Message;

public class AddAsTodoInteraction implements IMessageInteraction {
    @Override
    public void handle(MessageInteractionContext ctx) {
        Message message = ctx.getMessage();
        String content = message.getContentRaw();
        
        // Truncate content if too long (Discord message limit is 2000, but we'll limit to 500 for todos)
        if (content.length() > 500) {
            content = content.substring(0, 497) + "...";
        }
        
        // If message is empty (e.g., only embeds), use a default message
        if (content.isEmpty() || content.isBlank()) {
            content = "Message from " + message.getAuthor().getEffectiveName();
        }
        
        String messageLink = null;
        if (message.getGuild() != null) {
            messageLink = "https://discord.com/channels/" + message.getGuild().getId() + "/" + message.getChannel().getId() + "/" + message.getId();
        }
        
        // Add todo to user config (use message author ID to work in both guilds and DMs)
        UsersUtils.findUserByID(message.getAuthor().getId())
                .addTodo(content, messageLink)
                .updateSelf();
        
        ctx.respond("Todo added! You can view it with `/todo`", true);
    }

    @Override
    public String getName() {
        return "Add as Todo";
    }

    @Override
    public boolean isGuildInteraction() {
        return false; // Works in DMs too
    }
}
