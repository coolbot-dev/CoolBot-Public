package dev.coolbot.bot.interactions.commands.general.spotify;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.SpotifySong;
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

public class SpotifyAllCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (!ctx.getGuildConfig().isSpotify()) {
            ctx.respondE("Spotify is not enabled in this guild");
            return;
        }
        String id = null;
        try {
            id = ctx.getOptions("user").getAsUser().getId();
        } catch (NullPointerException e) {
            id = ctx.getAuthorId();
        }


        Map<String, SpotifySong> unsortedSongs = UsersUtils.getSongsFromUserByID(id);
        if (unsortedSongs == null) {
            ctx.respondE("This user has no songs");
            return;
        }
        List<SpotifySong> spotifySongs = sortByValue(unsortedSongs);

        String directory = Bot.config.getDirectory() + Bot.fileSep + "Spotify";


        String songsPath = directory + Bot.fileSep + id + "-spoall" + ".json";
        File songsFile = new File(songsPath);
        try {
            songsFile.createNewFile();
        } catch (IOException e) {
            logStackTrace(e);
            ctx.respondE("There was an error!");
            return;
        }
        PrintStream write = null;
        try {
            write = new PrintStream(songsFile);
        } catch (FileNotFoundException e) {
            logStackTrace(e);
        }
        Gson gson = new GsonBuilder().setPrettyPrinting().serializeNulls().create();
        write.print(gson.toJson(spotifySongs));
        write.close();

        File json = FileUtils.getLastModified(directory, ".json");
        ctx.getEvent().replyFiles(FileUpload.fromData(json)).queue();
    }

    @Override
    public String getName() {
        return "spotify all";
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


    private List<SpotifySong> sortByValue(Map<String, SpotifySong> map) {
        Map<String, SpotifySong> topTen =
                map.entrySet().stream()
                        .sorted(Map.Entry.comparingByValue(Comparator.reverseOrder()))
                        .collect(Collectors.toMap(
                                Map.Entry::getKey, Map.Entry::getValue, (e1, e2) -> e1, LinkedHashMap::new));


        List<SpotifySong> spotifySongs = new ArrayList<>();
        for (Map.Entry<String, SpotifySong> entry : topTen.entrySet()) {
            spotifySongs.add(entry.getValue());
        }
        return spotifySongs;
    }
}
