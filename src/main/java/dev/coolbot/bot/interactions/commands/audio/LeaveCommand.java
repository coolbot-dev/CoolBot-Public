package dev.coolbot.bot.interactions.commands.audio;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.audio.AudioUtils;
import dev.coolbot.bot.utils.audio.PlayerManager;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;

public class LeaveCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) {
        VoiceChannel memberChannel = AudioUtils.getMemberVoiceChannel(ctx.getMember());
        if (memberChannel == null) {
            ctx.respond("You are not in a voice channel!");
            return;
        }

        PlayerManager playerManager = PlayerManager.getInstance();
        PlayerManager.AudioSession session = playerManager.findSessionForContextChannel(ctx);
        if (session == null) {
            ctx.respond("There is no audio session in your voice channel!");
            return;
        }

        playerManager.leaveSession(session);
        ctx.respond("Left " + memberChannel.getName() + "!");
    }

    @Override
    public String getName() {
        return "leave";
    }

    @Override
    public String getHelp() {
        return "Makes the bot leave the channel\nUsage: /leave";
    }

    @Override
    public String category() {
        return "Audio";
    }
}
