package dev.coolbot.bot.interactions.commands.audio;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.audio.AudioUtils;
import dev.coolbot.bot.utils.audio.PlayerManager;

public class RepeatCommand extends CommandBase {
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

        boolean newRepeat = !session.getMusicManager().scheduler.repeat;
        session.getMusicManager().scheduler.repeat = newRepeat;
        ctx.getEvent().replyFormat("The player has been set to **%s**", newRepeat ? "repeat" : "not repeat").queue();
    }

    @Override
    public String getName() {
        return "repeat";
    }

    @Override
    public String getHelp() {
        return "Toggles the player to repeat the currently playing song indefinitely\nUsage: /repeat";
    }

    @Override
    public String category() {
        return "Audio";
    }
}
