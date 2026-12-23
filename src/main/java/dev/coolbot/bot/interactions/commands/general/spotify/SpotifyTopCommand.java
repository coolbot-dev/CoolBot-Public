package dev.coolbot.bot.interactions.commands.general.spotify;

import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.SpotifySong;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class SpotifyTopCommand extends CommandBase {
    private static Map<String, SpotifySong> sortByValue(Map<String, SpotifySong> map) {

        return map.entrySet().stream()
                .sorted(Map.Entry.comparingByValue(Comparator.reverseOrder()))
                .limit(5)
                .collect(Collectors.toMap(
                        Map.Entry::getKey, Map.Entry::getValue, (e1, e2) -> e1, LinkedHashMap::new));
    }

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
            ctx.respond("This user has no songs");
            return;
        }
        Map<String, SpotifySong> sortedSongs = sortByValue(unsortedSongs);


        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.setTitle(ctx.getJDA().getUserById(id).getName() + "'s top songs on Spotify");
        for (Map.Entry<String, SpotifySong> entry : sortedSongs.entrySet()) {
            eb.addField(entry.getKey(), "Times played: " + entry.getValue().getTimesPlayed(), false);
        }

        ctx.respondEmbed(eb.build());

    }

    @Override
    public String getName() {
        return "spotify top";
    }

    @Override
    public String getHelp() {
        return "Returns the top 5 songs for the user on spotify\nUsage: /spotify top <discordID> OR !spotify top";
    }

    @Override
    public String category() {
        return "Spotify";
    }


    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.USER, "user", "The user to search for", false));
    }
}
