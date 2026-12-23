package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class VCPermitCommand extends AbstractVCChannelCommand {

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

        context.channel()
            .upsertPermissionOverride(target)
            .setAllowed(Permission.VOICE_CONNECT)
            .reason(VCCommandSupport.auditReason(ctx, "permit"))
            .queue();
        VCCommandSupport.logCommandEvent(ctx, context, "permit", "Target: " + target.getAsMention());
        ctx.respondE("Allowed " + target.getAsMention() + " to join this voice channel.");
    }

    @Override
    public String getName() {
        return "vc permit";
    }

    @Override
    public String getHelp() {
        return "Explicitly allow a member to join your temporary voice channel.";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.USER, "user", "The member to allow into the channel", true));
    }
}
