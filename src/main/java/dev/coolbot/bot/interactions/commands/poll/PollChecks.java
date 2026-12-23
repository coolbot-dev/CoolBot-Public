package dev.coolbot.bot.interactions.commands.poll;

import dev.coolbot.bot.db.objects.Poll;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import net.dv8tion.jda.api.entities.Member;

public class PollChecks {

    public static boolean canManage(Poll poll, ButtonInteractionContext ctx) {
        return canManage(poll, ctx.getMember());
    }

    public static boolean canManage(SlashCommandContext ctx, Poll poll) {
        return canManage(poll, ctx != null ? ctx.getMember() : null);
    }

    public static boolean canManage(Poll poll, Member member) {
        return PollPermissionSupport.canManage(poll, member);
    }
}
