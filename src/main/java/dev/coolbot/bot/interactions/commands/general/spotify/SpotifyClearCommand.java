package dev.coolbot.bot.interactions.commands.general.spotify;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;

import java.util.HashMap;

public class SpotifyClearCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (!ctx.getGuildConfig().isSpotify()) {
            ctx.respondE("Spotify is not enabled in this guild");
            return;
        }
        ctx.getUserStorage().setSongs(new HashMap<>()).updateSelf();
        ctx.respondE("Cleared!");
    }

    @Override
    public String getName() {
        return "spotify clear";
    }

    @Override
    public String getHelp() {
        return "Clears listening history from CoolBot DB, you may want to download your history with `!spotify all` before using this command!\nUsage: /spotify clear";
    }

    @Override
    public String category() {
        return "Spotify";
    }

}
