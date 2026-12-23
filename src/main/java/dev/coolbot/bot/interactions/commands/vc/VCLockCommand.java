package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;

public class VCLockCommand extends AbstractVCChannelCommand {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        VCCommandSupport.ManagedChannelContext context = requireManagedChannel(ctx);
        if (!requireManageAccess(ctx, context)) {
            return;
        }
        if (VCCommandSupport.isLocked(context)) {
            ctx.respondE("Your voice channel is already locked.");
            return;
        }

        int updated = VCCommandSupport.lockWithoutManagerRole(context, VCCommandSupport.auditReason(ctx, "lock"));
        if (updated == 0) {
            ctx.respondE(
                    "No role-specific channel permissions to update. Add role overrides on this channel (other than @everyone), then try again.");
            return;
        }
        VCCommandSupport.logCommandEvent(ctx, context, "lock", "Updated role overrides: `" + updated + "`");
        ctx.respondE("Locked your voice channel.");
    }

    @Override
    public String getName() {
        return "vc lock";
    }

    @Override
    public String getHelp() {
        return "Deny voice connect on each role override for this channel (not @everyone).";
    }
}
