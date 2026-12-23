package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.RosterVoteService;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

public class RosterVoteBoardCommand extends CommandBase {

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

        if (!RosterVoteService.canManage(ctx.getMember(), ctx.getGuild())) {
            ctx.respondE("You don't have permission to manage the roster vote board.");
            return;
        }

        TextChannel channel;
        try {
            channel = ctx.getChannel().asTextChannel();
        } catch (Exception e) {
            ctx.respondE("Run this command in a text channel.");
            return;
        }

        RosterVoteService.BoardStatus board = RosterVoteService.postOrRefreshBoard(ctx.getGuild(), channel);
        String target = board.messageUrl != null ? board.messageUrl : ("<#"+ channel.getId() +">");
        ctx.respondE("Roster vote board is ready: " + target);
    }

    @Override
    public String getName() {
        return "roster voteboard";
    }

    @Override
    public String getHelp() {
        return "Post or refresh the persistent roster vote board in this channel.";
    }

    @Override
    public String category() {
        return "Roster";
    }
}
