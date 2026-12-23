package dev.coolbot.bot.interactions.commands.audio;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.audio.AudioUtils;
import dev.coolbot.bot.utils.audio.PlayerManager;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;

public class JoinCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        VoiceChannel memberChannel = AudioUtils.getMemberVoiceChannel(ctx.getMember());
        if (memberChannel == null) {
            ctx.respond("You are not in a voice channel!");
            return;
        }

        PlayerManager playerManager = PlayerManager.getInstance();
        if (playerManager.findSessionForChannel(ctx.getGuild(), memberChannel.getId()) != null) {
            ctx.respond("A bot is already in your voice channel!");
            return;
        }

        PlayerManager.AudioSession session = playerManager.allocateSessionForChannel(ctx.getGuild(), memberChannel);
        if (session == null) {
            ctx.respond(playerManager.getNoAvailableWorkersMessage());
            return;
        }

        playerManager.scheduleIdleIfApplicable(session);
        ctx.respond("Joined " + memberChannel.getName() + "!");

    }

    @Override
    public String getName() {
        return "join";
    }

    @Override
    public String getHelp() {
        return "The bot joins the user's voice channel\nUsage: /join";
    }

    @Override
    public String category() {
        return "Audio";
    }
}
