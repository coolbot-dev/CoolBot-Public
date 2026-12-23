package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;

public class VCUnlockCommand extends AbstractVCChannelCommand {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        VCCommandSupport.ManagedChannelContext context = requireManagedChannel(ctx);
        if (!requireManageAccess(ctx, context)) {
            return;
        }
        if (!VCCommandSupport.isLocked(context)) {
            ctx.respondE("Your voice channel is already unlocked.");
            return;
        }

        int updated = VCCommandSupport.unlockWithoutManagerRole(context, VCCommandSupport.auditReason(ctx, "unlock"));
        if (updated == 0) {
            ctx.respondE("No role-specific channel permissions to update.");
            return;
        }
        VCCommandSupport.logCommandEvent(ctx, context, "unlock", "Updated role overrides: `" + updated + "`");
        ctx.respondE("Unlocked your voice channel.");
    }

    @Override
    public String getName() {
        return "vc unlock";
    }

    @Override
    public String getHelp() {
        return "Allow voice connect on each role override for this channel (not @everyone).";
    }
}
