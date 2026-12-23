package dev.coolbot.bot.utils.spotify;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.Log;
import org.apache.hc.core5.http.ParseException;
import se.michaelthelin.spotify.SpotifyApi;
import se.michaelthelin.spotify.SpotifyHttpManager;
import se.michaelthelin.spotify.exceptions.SpotifyWebApiException;
import se.michaelthelin.spotify.model_objects.credentials.AuthorizationCodeCredentials;
import se.michaelthelin.spotify.model_objects.specification.Cursor;
import se.michaelthelin.spotify.model_objects.specification.PagingCursorbased;
import se.michaelthelin.spotify.model_objects.specification.PlayHistory;
import se.michaelthelin.spotify.requests.authorization.authorization_code.AuthorizationCodeRefreshRequest;
import se.michaelthelin.spotify.requests.data.player.GetCurrentUsersRecentlyPlayedTracksRequest;

import javax.swing.text.html.Option;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static dev.coolbot.bot.Bot.config;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class SpotifyUtils {
    public static Optional<SpotifyApi> buildApi(String access, String refresh){
        SpotifyApi spotifyApi;
        if (config.getSpotifyClientSecret() == null) {
            spotifyApi = null;
        } else {
            try {
                spotifyApi = new SpotifyApi.Builder()
                        .setClientId(config.getSpotifyClientId())
                        .setClientSecret(config.getSpotifyClientSecret())
                        .setAccessToken(access)
                        .setRefreshToken(refresh)
                        .setRedirectUri(SpotifyHttpManager.makeUri(Bot.config.apiURL + "/spotify_redirect"))
                        .build()
                ;
            } catch (Exception e) {
                spotifyApi = null;
                logStackTrace(e);
            }

        }
        return Optional.ofNullable(spotifyApi);
    }
    public static SpotifyApi buildApi(String refresh){
        SpotifyApi spotifyApi;
        if (config.getSpotifyClientSecret() == null) {
            spotifyApi = null;
        } else {
            try {
                spotifyApi = new SpotifyApi.Builder()
                        .setClientId(config.getSpotifyClientId())
                        .setClientSecret(config.getSpotifyClientSecret())
                        .setRefreshToken(refresh)
                        .setRedirectUri(SpotifyHttpManager.makeUri(Bot.config.apiURL + "/spotify_redirect"))
                        .build()
                ;
            } catch (Exception e) {
                spotifyApi = null;
                logStackTrace(e);
            }

        }
        return spotifyApi;
    }
    public static SpotifyApi buildApi(){
        SpotifyApi spotifyApi;
        if (config.getSpotifyClientSecret() == null) {
            spotifyApi = null;
        } else {
            try {
                spotifyApi = new SpotifyApi.Builder()
                        .setClientId(config.getSpotifyClientId())
                        .setClientSecret(config.getSpotifyClientSecret())
                        .setRedirectUri(SpotifyHttpManager.makeUri(Bot.config.apiURL + "/spotify_redirect"))
                        .build()
                ;
            } catch (Exception e) {
                spotifyApi = null;
                logStackTrace(e);
            }

        }
        return spotifyApi;
    }

    public static Optional<String> refreshAccessToken(String refresh){
        String access = null;
        if (config.getSpotifyClientSecret() == null) {
        } else {
            try {

                AuthorizationCodeCredentials credentials = null;
                try {
                    credentials = buildApi(refresh).authorizationCodeRefresh().build().execute();
                    access = credentials.getAccessToken();
                } catch (Exception e){
                    Log.logStackTrace(e);
                }
            } catch (Exception e) {
                access = null;
                logStackTrace(e);
            }

        }
        return Optional.ofNullable(access);
    }
    public static List<PlayHistory> getRecentSongs(String access) throws IOException, ParseException, SpotifyWebApiException {
        PagingCursorbased<PlayHistory> history = new GetCurrentUsersRecentlyPlayedTracksRequest.Builder(access).build().execute();
        List<PlayHistory> list = Arrays.stream(history.getItems()).toList();
        return list;
    }
}
