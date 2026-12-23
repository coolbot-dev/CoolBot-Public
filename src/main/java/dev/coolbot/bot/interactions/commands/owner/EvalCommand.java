package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.textinput.TextInput;
import net.dv8tion.jda.api.components.textinput.TextInputStyle;
import net.dv8tion.jda.api.modals.Modal;

public class EvalCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Modal.Builder builder = Modal.create("javascript_eval:" + ctx.getChannel().getId(), "Evaluation");
        builder.addComponents(Label.of("Code", TextInput.create("code", TextInputStyle.PARAGRAPH)
                .setRequired(true)
                .build()));

        ctx.respondModal(builder.build());

    }

    @Override
    public String getName() {
        return "owner eval";
    }

    @Override
    public String getHelp() {
        return "Evaluates JavaScript\nUsage: /eval ```js let example = \"example\"```";
    }

    @Override
    public String category() {
        return "Owner";
    }
}
