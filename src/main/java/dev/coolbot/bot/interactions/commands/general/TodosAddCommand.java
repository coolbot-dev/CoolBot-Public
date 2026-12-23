package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class TodosAddCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String content = ctx.getOptions("content").getAsString();
        
        if (content == null || content.trim().isEmpty()) {
            ctx.respondE("Todo content cannot be empty!");
            return;
        }
        
        ctx.getUserConfig().addTodo(content.trim()).updateSelf();
        ctx.respondE("Todo added!");
    }

    @Override
    public String getName() {
        return "todos add";
    }

    @Override
    public String getHelp() {
        return "Add a new todo";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "content", "The content of the todo", true));
    }
}
