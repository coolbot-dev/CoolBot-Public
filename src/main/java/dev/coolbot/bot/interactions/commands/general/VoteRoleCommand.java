package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.interactions.commands.shared.VoteRoleCommandSupport;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class VoteRoleCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        VoteRoleCommandSupport.handle(ctx);
    }

    @Override
    public String getName() {
        return "voterole";
    }

    @Override
    public String getHelp() {
        return "Vote for a user to assign them the configured role. The user with the most votes gets the role.";
    }

    @Override
    public String category() {
        return "General";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.USER, "user", "The user to vote for", true)
        );
    }
}
