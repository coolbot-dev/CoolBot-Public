package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import net.dv8tion.jda.api.Permission;

public class EmbedDelete implements IButtonInteraction {
    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (ctx.getMember().getId().equals(ctx.getArg(1)) || ctx.getMember().hasPermission(Permission.MESSAGE_MANAGE)) {
            ctx.getMessage().delete().queue();
            ctx.respond("Deleted!", true);
        } else {
            ctx.respond("You do not have permission to use this button!");
        }


    }

    @Override
    public String getName() {
        return "embed_del";
    }
}
