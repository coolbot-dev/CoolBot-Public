package dev.coolbot.bot.interactions.commands.general.spotify;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import dev.coolbot.bot.db.objects.SpotifySong;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.*;

public class SpotifyImportCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (!ctx.getGuildConfig().isSpotify()) {
            ctx.respondE("Spotify is not enabled in this guild");
            return;
        }

        boolean append = ctx.getOptions("append").getAsBoolean();


        URL url = null;
        try {
            url = new URL(ctx.getOptions("file").getAsAttachment().getUrl());
        } catch (MalformedURLException e) {
            ctx.respond("There was an error!");
        }
        Reader in = null;
        try {
            in = new BufferedReader(new InputStreamReader(url.openStream()));
        } catch (IOException e) {
            ctx.respond("There was an error!");
        }


        Gson gson = GsonUtils.getGson();
        List<SpotifySong> songList = null;
        try {
            songList = Arrays.stream(gson.fromJson(in, SpotifySong[].class)).toList();
        } catch (JsonSyntaxException e) {
            ctx.respond("There was an error with the JSON syntax in your file!");
            return;
        }
        UserStorage storage = ctx.getUserStorage();
        Map<String, SpotifySong> songs = new HashMap<>();
        if (append) {
            songs = storage.getSongs();
        }

        for (SpotifySong song : songList) {
            if (append) {
                try {
                    int curVal = songs.get(song.toString()).getTimesPlayed();
                    int newVal = curVal + song.getTimesPlayed();
                    songs.put(song.toString(), song.setTimesPlayed(newVal));
                } catch (Exception e) {
                    songs.put(song.toString(), song);
                }
            } else {
                songs.put(song.toString(), song);
            }

        }
        storage.setSongs(songs).updateSelf();
        ctx.respond("Import complete!");
    }

    @Override
    public String getName() {
        return "spotify import";
    }

    @Override
    public String getHelp() {
        return "Allows import of previous spotify song download. Will clear current download without --append argument\nUsage: /spotify import (attach file) OR !spotify import --append (attach file)";
    }

    @Override
    public String category() {
        return "Spotify";
    }


    @Override
    public List<OptionData> getOptions() {
        List<OptionData> options = new ArrayList<>();
        options.add(new OptionData(OptionType.ATTACHMENT, "file", "The file exported with /spotify all", true));
        options.add(new OptionData(OptionType.BOOLEAN, "append", "Whether or not to append the file to your current spotify stats", true));
        return options;
    }
}
