package dev.coolbot.bot.interactions.commands.general.spotify;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.SpotifySong;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.FileUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.utils.FileUpload;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintStream;
import java.util.*;
import java.util.stream.Collectors;

import static dev.coolbot.bot.utils.Log.logStackTrace;

public class SpotifyExportOldCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (!ctx.getGuildConfig().isSpotify()) {
            ctx.respondE("Spotify is not enabled in this guild");
            return;
        }
        ctx.respondE("This command has been deprecated");
    }

    @Override
    public String getName() {
        return "spotify export_old";
    }

    @Override
    public String getHelp() {
        return "Uploads a JSON file of all songs the user has listened to that are in the CoolBot database\nUsage: /spotify all OR !spotify all <userID>";
    }

    @Override
    public String category() {
        return "Spotify";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.USER, "user", "The user to search for", false));
    }


    private List<SpotifySong> sortByValue(Map<String, Integer> map) {
        Map<String, Integer> all =
                map.entrySet().stream()
                        .sorted(Map.Entry.comparingByValue(Comparator.reverseOrder()))
                        .collect(Collectors.toMap(
                                Map.Entry::getKey, Map.Entry::getValue, (e1, e2) -> e1, LinkedHashMap::new));


        List<SpotifySong> spotifySongs = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : all.entrySet()) {
            spotifySongs.add(SpotifySong.fromOld(entry.getKey(), entry.getValue()));
        }
        return spotifySongs;
    }
}
