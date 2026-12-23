package dev.coolbot.bot.interactions.commands.comms;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.coordination.ManagedVoiceIntegration;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.channel.unions.AudioChannelUnion;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class CommsParticipateCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        if (ctx.getGuild() == null) {
            ctx.respondE("Use this command in a server.");
            return;
        }
        try {
            var voiceState = ctx.getMember().getVoiceState();
            if (voiceState == null || !voiceState.inAudioChannel()) {
                throw new IllegalArgumentException("Join your managed voice channel first.");
            }
            AudioChannelUnion channel = voiceState.getChannel();
            boolean enabled = ctx.getOptions("enabled").getAsBoolean();
            ManagedVoiceIntegration.participate(ctx.getGuild(), channel.getId(), enabled, ctx.getMember());
            ctx.replyE(CommsCommandSupport.participateView(channel.getId(), enabled));
        } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
            ctx.replyE(CommsCommandSupport.errorView(e.getMessage()));
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.replyE(CommsCommandSupport.errorView("Couldn't update Comms participation. Try again."));
        }
    }

    @Override
    public String getName() {
        return "comms participate";
    }

    @Override
    public String getHelp() {
        return "Opt your managed voice channel into or out of approved Comms relays.";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.BOOLEAN, "enabled", "Include your managed voice channel in approved relays", true));
    }
}
