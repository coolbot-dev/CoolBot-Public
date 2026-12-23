package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.services.RosterVoteService;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

public class RosterVoteBoardRefreshButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        Guild guild = ctx.getGuild();
        Member member = ctx.getMember();
        if (guild == null || member == null) {
            ctx.respond("This button only works in a server.", true);
            return;
        }

        String[] parts = ctx.getId().split(":", 3);
        if (parts.length < 2 || !guild.getId().equals(parts[1])) {
            ctx.respond("This vote board belongs to a different server.", true);
            return;
        }

        if (!RosterVoteService.isRosterVotingEnabled(guild)) {
            ctx.respond("Roster voting is not enabled in this server.", true);
            return;
        }

        if (!RosterVoteService.canManage(member, guild)) {
            ctx.respond("You don't have permission to refresh the roster vote board.", true);
            return;
        }

        RosterVoteService.BoardStatus status = RosterVoteService.refreshLinkedBoard(guild);
        if (!status.linked) {
            ctx.respond("No linked roster vote board was found. Run `/roster voteboard` to post one.", true);
            return;
        }

        ctx.respond("Roster vote board refreshed.", true);
    }

    @Override
    public String getName() {
        return "roster_vote_board_refresh";
    }
}
