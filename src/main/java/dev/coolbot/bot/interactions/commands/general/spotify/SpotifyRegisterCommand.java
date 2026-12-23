package dev.coolbot.bot.interactions.commands.general.spotify;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import se.michaelthelin.spotify.enums.AuthorizationScope;
import se.michaelthelin.spotify.requests.authorization.authorization_code.AuthorizationCodeUriRequest;

public class SpotifyRegisterCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        AuthorizationCodeUriRequest codeRequest = Bot.spotifyApi.authorizationCodeUri()
                .scope(AuthorizationScope.USER_READ_CURRENTLY_PLAYING, AuthorizationScope.USER_READ_RECENTLY_PLAYED)
                .build();
        ctx.respondE("Visit this link: " + codeRequest.execute().toString());
    }

    @Override
    public String getName() {
        return "spotify register";
    }

    @Override
    public String getHelp() {
        return "Start registration process";
    }

    @Override
    public String category() {
        return "Spotify";
    }
}
