package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;

public class VCInfoCommand extends AbstractVCChannelCommand {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        VCCommandSupport.ManagedChannelContext context = requireManagedChannel(ctx);
        if (context == null) {
            return;
        }

        String ownerDisplay = context.owner() != null
            ? context.owner().getAsMention()
            : (context.managedChannel().getOwnerId() != null ? "<@" + context.managedChannel().getOwnerId() + ">" : "Unclaimed");
        String limitDisplay = context.channel().getUserLimit() > 0 ? String.valueOf(context.channel().getUserLimit()) : "Unlimited";
        String sourceDisplay = context.managedChannel().getSourceChannelId() != null
            ? "<#" + context.managedChannel().getSourceChannelId() + ">"
            : "Unknown";

        StringBuilder response = new StringBuilder();
        response.append("**Channel:** ").append(context.channel().getAsMention()).append("\n");
        response.append("**Owner:** ").append(ownerDisplay).append("\n");
        response.append("**Locked:** ").append(VCCommandSupport.isLocked(context) ? "Yes" : "No").append("\n");
        response.append("**User limit:** ").append(limitDisplay).append("\n");
        response.append("**Members:** ").append(context.channel().getMembers().size()).append("\n");
        response.append("**Custom name:** ").append(context.managedChannel().isCustomName() ? "Yes" : "No").append("\n");
        response.append("**Created from:** ").append(sourceDisplay);
        ctx.respondE(response.toString());
    }

    @Override
    public String getName() {
        return "vc info";
    }

    @Override
    public String getHelp() {
        return "Show info about your temporary voice channel.";
    }
}
