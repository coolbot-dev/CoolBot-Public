package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;

import java.util.ArrayList;
import java.util.List;

public class RandomListCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String authorId = ctx.getAuthorId();
        
        // Build initial Components v2 Container
        List<ContainerChildComponent> children = new ArrayList<>();
        children.add(TextDisplay.of("## Random List\n\nClick **Join** to add yourself to the list!\n\n**Participants:** (None yet)"));
        children.add(ActionRow.of(
            Button.success("randomlist:join:" + authorId, "Join"),
            Button.danger("randomlist:leave:" + authorId, "Leave"),
            Button.primary("randomlist:start:" + authorId, "Start")
        ));
        
        Container container = Container.of(children);
        
        // Reply directly with Components v2
        ctx.getEvent().replyComponents(container)
            .useComponentsV2()
            .queue();
    }

    @Override
    public String getName() {
        return "randomlist";
    }

    @Override
    public String getHelp() {
        return "Create a random list where users can join, leave, and randomize the order";
    }

    @Override
    public List<net.dv8tion.jda.api.interactions.commands.build.OptionData> getOptions() {
        return new ArrayList<>();
    }
}

