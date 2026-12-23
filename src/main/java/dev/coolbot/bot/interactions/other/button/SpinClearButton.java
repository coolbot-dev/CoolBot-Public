package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.emoji.Emoji;

public class SpinClearButton implements IButtonInteraction {

    private static final Emoji ENTRY_EMOJI = Emoji.fromUnicode("\uD83D\uDEDE");

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getMember().getId().equals(ctx.getArg(1)) && !ctx.getMember().hasPermission(Permission.MESSAGE_MANAGE)) {
            ctx.respond("You do not have permission to use this button!");
            return;
        }

        ctx.getEvent().deferReply(true).queue();

        Message message = ctx.getMessage();
        String[] args = ctx.getId().split(":");
        if (args.length > 2) {
            try {
                message = message.getChannel().retrieveMessageById(args[2]).complete();
            } catch (Exception ignored) {
                ctx.getEvent().getHook().sendMessage("Could not find the original spin message to clear reactions.").setEphemeral(true).queue();
                return;
            }
        }
        final Message targetMessage = message;
        Log.info("SpinClearButton: clearing reactions on messageId=" + targetMessage.getId()
                + " reactionCount=" + targetMessage.getReactions().size());

        targetMessage.clearReactions().queue(
                success -> targetMessage.addReaction(ENTRY_EMOJI).queue(
                        readded -> {
                            Log.info("SpinClearButton: clear+readd success messageId=" + targetMessage.getId());
                            ctx.getEvent().getHook().sendMessage("Cleared participant reactions. CoolBot reaction is ready again.").setEphemeral(true).queue();
                        },
                        addError -> {
                            Log.warn("SpinClearButton: clear succeeded but re-add failed messageId=" + targetMessage.getId()
                                    + " error=" + addError.getMessage());
                            ctx.getEvent().getHook().sendMessage("Cleared reactions, but I could not re-add the entry reaction.").setEphemeral(true).queue();
                        }
                ),
                clearError -> {
                    Log.warn("SpinClearButton: clear failed messageId=" + targetMessage.getId()
                            + " error=" + clearError.getMessage());
                    ctx.getEvent().getHook().sendMessage("I could not clear reactions on that message.").setEphemeral(true).queue();
                }
        );
    }

    @Override
    public String getName() {
        return "spin_clear";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}
