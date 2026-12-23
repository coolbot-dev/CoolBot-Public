package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.ResponseEngine;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;


import java.util.List;

public class SpinCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        ctx.respondE(ResponseEngine.getResponse("OK", 90));
        String authorId = ctx.getAuthorId();
        ctx.getChannel().sendMessage(ctx.getOptions("msg").getAsString())
                .addComponents(ActionRow.of(
                    new ButtonImpl("spin:" + authorId, "Spin", ButtonStyle.PRIMARY, false, null),
                    new ButtonImpl("spin_clear:" + authorId, "Clear Entries", ButtonStyle.SECONDARY, false, null),
                    new ButtonImpl("embed_del:" + authorId, "Delete", ButtonStyle.DANGER, false, null)
                ))
                .queue(msg -> msg.addReaction(Emoji.fromUnicode("\uD83D\uDEDE")).queue());
    }

    @Override
    public String getName() {
        return "spin";
    }

    @Override
    public String getHelp() {
        return "Send a message with a button that picks the winner from message reactions";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "msg", "The message", true).setMinLength(8));
    }
}
