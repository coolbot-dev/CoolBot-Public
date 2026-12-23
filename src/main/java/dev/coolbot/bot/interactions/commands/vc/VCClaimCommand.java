package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;

public class VCClaimCommand extends AbstractVCChannelCommand {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        VCCommandSupport.ManagedChannelContext context = requireManagedChannel(ctx);
        if (context == null) {
            return;
        }
        if (!VCCommandSupport.canClaim(ctx.getMember(), context)) {
            ctx.respondE("The current channel owner is still in this voice channel.");
            return;
        }

        context.managedChannel().setOwnerId(ctx.getMember().getId()).updateSelf();
        VCCommandSupport.logCommandEvent(ctx, context, "claim", "New owner: " + ctx.getMember().getAsMention());
        ctx.respondE("You are now the owner of this voice channel.");
    }

    @Override
    public String getName() {
        return "vc claim";
    }

    @Override
    public String getHelp() {
        return "Claim ownership of a temporary voice channel when its owner has left.";
    }
}
