package dev.coolbot.bot.interactions.commands.general.spotify;

import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.spotify.SpotifyUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import se.michaelthelin.spotify.model_objects.specification.PlayHistory;

import java.util.List;
import java.util.Optional;

public class SpotifyLinkCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String refresh = ctx.getOptions("refresh").getAsString();

        Optional<String> code = SpotifyUtils.refreshAccessToken(refresh);
        if(code.isPresent()) {
            String access = code.get();
            UserConfig userConfig = ctx.getUserConfig();
            userConfig.setSpotifyAccessCode(access).setSpotifyRefreshCode(refresh).updateSelf();
            List<PlayHistory> recentSongs = null;
            try {
                recentSongs = SpotifyUtils.getRecentSongs(userConfig.getSpotifyAccessCode().get());
            } catch (Exception e) {
                ctx.respondE("There was an error: " + e.getMessage());
            }
            PlayHistory mostRecent = recentSongs.get(0);
            StringBuilder response = new StringBuilder("## Success! Most Recent Track: \n");
            response.append(mostRecent.getTrack().getName()).append(" by ").append(mostRecent.getTrack()
                    .getArtists()[0].getName()).append(" on ").append(mostRecent.getTrack().getAlbum().getName())
                    .append(" at ").append(mostRecent.getPlayedAt().toString());
            ctx.respondE(response.toString());

        } else {
            ctx.respondE("There was an error refreshing the access token!");
        }

    }

    @Override
    public String getName() {
        return "spotify link";
    }

    @Override
    public String getHelp() {
        return "Link your spotify account to your CoolBot user for more accurate song tracking";
    }

    @Override
    public String category() {
        return "Spotify";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "access", "Access code", true),
                new OptionData(OptionType.STRING, "refresh", "Refresh code", true));
    }
}
