package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class VCLimitCommand extends AbstractVCChannelCommand {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        VCCommandSupport.ManagedChannelContext context = requireManagedChannel(ctx);
        if (!requireManageAccess(ctx, context)) {
            return;
        }

        int limit = ctx.getOptions("limit").getAsInt();
        context.channel().getManager()
            .setUserLimit(limit)
            .reason(VCCommandSupport.auditReason(ctx, "limit"))
            .queue();
        VCCommandSupport.logCommandEvent(
            ctx,
            context,
            "limit",
            limit == 0 ? "Removed user limit" : "Set user limit to `" + limit + "`"
        );
        ctx.respondE(limit == 0
            ? "Removed the user limit from your voice channel."
            : "Set the user limit to `" + limit + "`.");
    }

    @Override
    public String getName() {
        return "vc limit";
    }

    @Override
    public String getHelp() {
        return "Set the user limit for your temporary voice channel.";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.INTEGER, "limit", "0 for unlimited, otherwise 1-99", true)
            .setMinValue(0)
            .setMaxValue(99));
    }
}
