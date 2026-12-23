package dev.coolbot.bot.interactions.commands.audio;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.audio.AudioUtils;
import dev.coolbot.bot.utils.audio.PlayerManager;

public class PauseCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        if (AudioUtils.getMemberVoiceChannel(ctx.getMember()) == null) {
            ctx.respond("You must be in a voice channel to use this command!");
            return;
        }

        PlayerManager.AudioSession session = PlayerManager.getInstance().findSessionForContextChannel(ctx);
        if (session == null) {
            ctx.respond("There is no audio session in your voice channel!");
            return;
        }

        session.getMusicManager().scheduler.player.setPaused(true);
        ctx.respond("The player has been paused!");
    }

    @Override
    public String getName() {
        return "pause";
    }

    @Override
    public String getHelp() {
        return "Stops the currently playing track, if there is one, but does not clear the queue\nUsage: /stop";
    }

    @Override
    public String category() {
        return "Audio";
    }
}
