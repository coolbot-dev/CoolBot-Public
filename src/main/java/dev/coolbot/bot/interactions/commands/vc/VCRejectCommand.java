package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class VCRejectCommand extends AbstractVCChannelCommand {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        VCCommandSupport.ManagedChannelContext context = requireManagedChannel(ctx);
        if (context == null) {
            return;
        }
        if (!VCCommandSupport.allowUserTargetedActions(context.guildConfig())) {
            ctx.respondE("User-targeted VC actions are disabled for this server.");
            return;
        }
        if (!requireManageAccess(ctx, context)) {
            return;
        }

        Member target = ctx.getOptions("user").getAsMember();
        if (target == null) {
            ctx.respondE("That member could not be found in this server.");
            return;
        }
        if (target.getId().equals(context.managedChannel().getOwnerId())) {
            ctx.respondE("You cannot reject the current channel owner.");
            return;
        }
        if (VCCommandSupport.hasManagerRole(target, context.guildConfig())) {
            ctx.respondE("You cannot reject the VC manager role.");
            return;
        }

        context.channel()
            .upsertPermissionOverride(target)
            .setDenied(Permission.VOICE_CONNECT)
            .reason(VCCommandSupport.auditReason(ctx, "reject"))
            .queue();
        VCCommandSupport.logCommandEvent(ctx, context, "reject", "Target: " + target.getAsMention());
        ctx.respondE("Blocked " + target.getAsMention() + " from joining this voice channel.");
    }

    @Override
    public String getName() {
        return "vc reject";
    }

    @Override
    public String getHelp() {
        return "Block a member from joining your temporary voice channel.";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.USER, "user", "The member to block from the channel", true));
    }
}
