package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.BotVar;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.Command;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.ArrayList;
import java.util.List;

public class BotVarSetCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        BotVar var = Bot.config.getVar(BotVar.VarType.valueOf(ctx.getOptions("var").getAsString()));
        Object oldVal = var.getValue();
        try{
            String value = ctx.getOptions("value").getAsString();
            var.setValue(value);
            Bot.config.setVar(var);
            ctx.respond(String.format("Updated %s, %s->%s", var.getType(), oldVal.toString(), value));
        } catch (Exception e){
            ctx.respond(String.format("%s=%s", var.getType(), var.getValue().toString()));
        }

    }

    @Override
    public String getName() {
        return "botvar";
    }

    @Override
    public String getHelp() {
        return "Set or view a bot variable";
    }

    @Override
    public String category() {
        return "Owner";
    }

    @Override
    public List<OptionData> getOptions() {
        List<Command.Choice> choices = new ArrayList<>();
        for (BotVar.VarType value : BotVar.VarType.values()) {
            choices.add(new Command.Choice(value.toString(), value.toString()));
        }
        return List.of(new OptionData(OptionType.STRING, "var", "The variable", true)
                .addChoices(choices), new OptionData(OptionType.STRING, "value", "The value"));
    }
}
