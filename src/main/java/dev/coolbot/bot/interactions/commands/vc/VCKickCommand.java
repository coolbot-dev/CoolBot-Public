package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class VCKickCommand extends AbstractVCChannelCommand {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        VCCommandSupport.ManagedChannelContext context = requireManagedChannel(ctx);
        if (!requireManageAccess(ctx, context)) {
            return;
        }

        Member target = ctx.getOptions("user").getAsMember();
        if (target == null || target.getVoiceState() == null || !target.getVoiceState().inAudioChannel()
            || !context.channel().getId().equals(target.getVoiceState().getChannel().getId())) {
            ctx.respondE("That member is not in your voice channel.");
            return;
        }
        if (target.getId().equals(context.managedChannel().getOwnerId())) {
            ctx.respondE("You cannot kick the current channel owner.");
            return;
        }

        ctx.getGuild().kickVoiceMember(target).queue();
        VCCommandSupport.logCommandEvent(ctx, context, "kick", "Target: " + target.getAsMention());
        ctx.respondE("Kicked " + target.getAsMention() + " from the voice channel.");
    }

    @Override
    public String getName() {
        return "vc kick";
    }

    @Override
    public String getHelp() {
        return "Disconnect a member from your temporary voice channel.";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.USER, "user", "The member to disconnect", true));
    }
}
