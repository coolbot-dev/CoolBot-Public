package dev.coolbot.bot.interactions.commands.general.spotify;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.SpotifySong;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SpotifyCommonCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (!ctx.getGuildConfig().isSpotify()) {
            ctx.respondE("Spotify is not enabled in this guild");
            return;
        }
        String id1 = null;
        String id2 = null;
        Guild guild = ctx.getGuild();

        id1 = ctx.getOptions("user1").getAsUser().getId();

        OptionMapping user2Option = ctx.getOptions("user2");
        id2 = user2Option != null ? user2Option.getAsUser().getId() : ctx.getAuthorId();


        if (id1 == null || id2 == null) {
            ctx.respond("Failed to get ID for one or more users");
            return;
        }
        UserStorage user1 = DBUtils.findStorageById(id1);
        UserStorage user2 = DBUtils.findStorageById(id2);
        if (user1 == null || user1.getSongs().size() == 0) {
            ctx.respondE("There was an issue finding user 1 (" + id1 + ") in the database or that user has no songs!");
            return;
        }
        if (user2 == null || user2.getSongs().size() == 0) {
            ctx.respondE("There was an issue finding user 1 (" + id2 + ") in the database or that user has no songs!");
            return;
        }
        String u1Name;
        String u2Name;
        User discordUser1 = Bot.jda.getUserById(id1);
        User discordUser2 = Bot.jda.getUserById(id2);
        u1Name = discordUser1 != null ? discordUser1.getEffectiveName() : "U1";
        u2Name = discordUser2 != null ? discordUser2.getEffectiveName() : "U2";

        Map<String, SpotifySong> user1Songs = user1.getSongs();
        Map<String, SpotifySong> user2Songs = user2.getSongs();

        Map<String, String> commonSongs = new HashMap<>();
        for (Map.Entry<String, SpotifySong> pair : user1Songs.entrySet()) {
            if (user2Songs.containsKey(pair.getKey())) {
                commonSongs.put(pair.getKey(), u1Name + ": " + pair.getValue().getTimesPlayed() + " " + u2Name + ": " + user2Songs.get(pair.getKey()).getTimesPlayed());
            }
        }
        StringBuilder builder = new StringBuilder();

        for (Map.Entry<String, String> entry : commonSongs.entrySet()) {
            builder.append(entry.getKey());
            builder.append("\n  Times listened: ").append(entry.getValue());
            builder.append("\n");
        }
        if (builder.length() == 0) {
            ctx.respond("The two users have no common songs!");
            return;
        }

        ctx.respond(builder.toString());


    }

    @Override
    public String getName() {
        return "spotify common";
    }

    @Override
    public String getHelp() {
        return "Returns a list of common spotify songs between users\nUsage: /spotify common <user1ID> <user2ID> OR !spotify common <user2ID>";
    }

    @Override
    public String category() {
        return "Spotify";
    }


    @Override
    public List<OptionData> getOptions() {
        List<OptionData> options = new ArrayList<>();
        options.add(new OptionData(OptionType.USER, "user1", "The user to compare with", true));
        options.add(new OptionData(OptionType.USER, "user2", "You by default, or another user to compare with", false));
        return options;
    }
}
