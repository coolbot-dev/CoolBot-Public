package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.db.objects.Todo;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.stream.Collectors;

public class TodosRemoveCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        int index = (int) ctx.getOptions("index").getAsLong();

        UserConfig userConfig = ctx.getUserConfig();
        List<Todo> todos = userConfig.getTodos()
                .stream()
                .filter(t -> !t.isCompleted())
                .collect(Collectors.toList());
        
        if (todos.isEmpty()) {
            ctx.respondE("You have no active todos!");
            return;
        }
        
        if (index < 1 || index > todos.size()) {
            ctx.respondE("Invalid index! Use `/todo` to see your todos.");
            return;
        }
        
        Todo todoToRemove = todos.get(index - 1);
        boolean removed = userConfig.removeTodo(todoToRemove.getId());
        if (removed) {
            userConfig.updateSelf();
            ctx.respondE("Todo removed!");
        } else {
            ctx.respondE("Failed to remove todo.");
        }
    }

    @Override
    public String getName() {
        return "todos remove";
    }

    @Override
    public String getHelp() {
        return "Remove a todo by index";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.INTEGER, "index", "The index of the todo to remove (from /todo)", true)
                .setMinValue(1));
    }
}
