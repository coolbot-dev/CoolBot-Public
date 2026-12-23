package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;

abstract class AbstractVCChannelCommand extends CommandBase {

    protected VCCommandSupport.ManagedChannelContext requireManagedChannel(SlashCommandContext ctx) {
        return VCCommandSupport.resolveManagedChannel(ctx).orElseGet(() -> {
            ctx.respondE("Join one of the bot-managed temporary voice channels first.");
            return null;
        });
    }

    protected boolean requireManageAccess(SlashCommandContext ctx, VCCommandSupport.ManagedChannelContext context) {
        if (context == null) {
            return false;
        }
        if (!VCCommandSupport.canManage(ctx.getMember(), context)) {
            ctx.respondE("Only the current voice channel owner or server staff can do that.");
            return false;
        }
        return true;
    }
}
