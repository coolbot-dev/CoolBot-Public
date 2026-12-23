package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.db.objects.Todo;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.stream.Collectors;

public class TodoCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        UserConfig userConfig = ctx.getUserConfig();
        List<Todo> todos = userConfig.getTodos();
        
        // Filter out completed todos for the list view
        List<Todo> activeTodos = todos.stream()
                .filter(t -> !t.isCompleted())
                .collect(Collectors.toList());
        
        if (activeTodos.isEmpty() && todos.isEmpty()) {
            ctx.respondE("You have no todos! Use `/todos add` to add one.");
            return;
        }
        
        StringBuilder sb = new StringBuilder();
        sb.append("# Your Todos\n\n");
        
        if (activeTodos.isEmpty()) {
            sb.append("*All todos completed!*\n\n");
        } else {
            for (int i = 0; i < activeTodos.size() && i < 20; i++) {
                Todo todo = activeTodos.get(i);
                sb.append("**").append(i + 1).append(".** ").append(todo.getContent());
                if (todo.getMessageLink() != null) {
                    sb.append("\n   → [Jump to message](").append(todo.getMessageLink()).append(")");
                }
                sb.append("\n");
                
                // Add separation between todos
                if (i < activeTodos.size() - 1 && i < 19) {
                    sb.append("\n");
                }
            }
            if (activeTodos.size() > 20) {
                sb.append("\n*...and ").append(activeTodos.size() - 20).append(" more*");
            }
        }
        
        // Show completed count if any
        long completedCount = todos.stream().filter(Todo::isCompleted).count();
        if (completedCount > 0) {
            sb.append("\n\n*").append(completedCount).append(" completed*");
        }
        
        ctx.respond(sb.toString(), true);
    }

    @Override
    public String getName() {
        return "todo";
    }

    @Override
    public String getHelp() {
        return "List your todos";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of();
    }
}
