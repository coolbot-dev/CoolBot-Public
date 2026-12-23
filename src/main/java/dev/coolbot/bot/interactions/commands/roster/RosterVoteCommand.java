package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.RosterVoteService;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;

public class RosterVoteCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (ctx.getGuild() == null || ctx.getMember() == null) {
            ctx.respondE("This command only works in a guild.");
            return;
        }

        if (!RosterVoteService.isRosterVotingEnabled(ctx.getGuild())) {
            ctx.respondE("Roster voting is not enabled in this server.");
            return;
        }

        if (!RosterVoteService.canView(ctx.getMember(), ctx.getGuild())) {
            ctx.respondE("You don't have permission to vote on rosters here.");
            return;
        }

        ctx.getEvent()
            .reply("")
            .useComponentsV2()
            .setComponents(RosterVoteService.buildVoteHubContainer(ctx.getGuild(), ctx.getAuthorId(), null, null))
            .setEphemeral(true)
            .queue();
    }

    @Override
    public String getName() {
        return "rstr vote";
    }

    @Override
    public String getHelp() {
        return "Vote on upcoming roster slots from Discord.";
    }

    @Override
    public String category() {
        return "Roster";
    }
}
