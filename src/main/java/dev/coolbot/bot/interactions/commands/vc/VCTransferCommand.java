package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class VCTransferCommand extends AbstractVCChannelCommand {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        VCCommandSupport.ManagedChannelContext context = requireManagedChannel(ctx);
        if (!requireManageAccess(ctx, context)) {
            return;
        }

        Member target = ctx.getOptions("user").getAsMember();
        if (target == null) {
            ctx.respondE("That member could not be found in this server.");
            return;
        }
        if (target.getUser().isBot()) {
            ctx.respondE("You cannot transfer ownership to a bot.");
            return;
        }
        if (target.getVoiceState() == null || !target.getVoiceState().inAudioChannel()
            || !context.channel().getId().equals(target.getVoiceState().getChannel().getId())) {
            ctx.respondE("That member is not in your voice channel.");
            return;
        }
        if (target.getId().equals(context.managedChannel().getOwnerId())) {
            ctx.respondE(target.getAsMention() + " is already the owner of this voice channel.");
            return;
        }

        context.managedChannel().setOwnerId(target.getId()).updateSelf();
        VCCommandSupport.logCommandEvent(ctx, context, "transfer", "New owner: " + target.getAsMention());
        ctx.respondE("Transferred ownership of this voice channel to " + target.getAsMention() + ".");
    }

    @Override
    public String getName() {
        return "vc transfer";
    }

    @Override
    public String getHelp() {
        return "Transfer ownership of your temporary voice channel to another member in it.";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.USER, "user", "The member to make owner", true));
    }
}
