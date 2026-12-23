package dev.coolbot.bot.interactions.commands.fortnite;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.*;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import dev.coolbot.bot.utils.fortnite.FNItems;
import me.xdrop.fuzzywuzzy.FuzzySearch;
import me.xdrop.fuzzywuzzy.model.ExtractedResult;
import net.dv8tion.jda.api.components.actionrow.ActionRowChildComponent;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;
import org.apache.http.HttpEntity;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.jetbrains.annotations.NotNull;

import java.io.*;
import java.util.*;

public class FNSearchCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (!Bot.config.isFnCommands() || Bot.config.getFNAPIKey().isBlank()) {
            ctx.respondE("Fortnite commands are not enabled or the API key is missing");
            return;
        }
        ctx.getEvent().deferReply().queue();

        File fnItemsFile = FileUtils.getFile("fn_items.json");
        long expiryTime = new Date().getTime() - (60 * 60 * 4 * 1000); // keep file for 4 hours max

        if (!fnItemsFile.exists() || fnItemsFile.lastModified() < expiryTime) {
            Log.format(LogLevel.INFO, "Updating cached fn_items.json");


            CloseableHttpClient client = HttpClients.createDefault();
            HttpGet request = new HttpGet("https://fortniteapi.io/v2/items/list?lang=en");
            request.addHeader("Authorization", Bot.config.getFNAPIKey());
            try {
                CloseableHttpResponse response = client.execute(request);
                HttpEntity entity = response.getEntity();
                if (entity != null) {
                    // return it as a String
                    String result = EntityUtils.toString(entity);
                    fnItemsFile = FileUtils.writeToStr("fn_items.json", result);

                }
            } catch (IOException e) {
                Log.logStackTrace(e);
                ctx.respond("There was an error!");
                return;
            }
        }
        Reader read;
        try {
            read = new FileReader(fnItemsFile);
        } catch (FileNotFoundException e) {
            Log.logStackTrace(e);
            ctx.respond("There was an error reading fn_items.json!");
            return;
        }
        FNItems items = GsonUtils.getGson().fromJson(read, FNItems.class);

        List<MatchContainer> results = new ArrayList<>();
        for (FNItems.FNItemItem item : items.getItems()) {
            ExtractedResult result = FuzzySearch.extractOne(ctx.getOptions("search").getAsString().toLowerCase(Locale.ROOT),
                    Collections.singleton(item.getName().toLowerCase(Locale.ROOT)));
            if (result.getScore() > 50) {
                results.add(new MatchContainer(item.getName(), item.getId(), result.getScore()));
            }

        }
        Collections.sort(results);
        int count = 0;
        StringBuilder sb = new StringBuilder("### Search results\n");
        List<ActionRowChildComponent> buttons = new ArrayList<>();
        for (MatchContainer result : results) {
            if (count >= 5) {
                break;
            }
            FNItems.FNItemItem item = items.getItemByName(result.getName());
            sb.append("**#").append(count + 1).append(":** ").append(item.getName()).append(" (").append(item.getId()).append(") - ")
                    .append(item.getDescription().isEmpty() ? "No description" : item.getDescription()).append(" Rarity: `").append(item.getRarity()).append("` Upcoming: `")
                    .append(item.isUpcoming() ? "Yes" : "No").append("` Similarity: `").append(result.getScore()).append("%`\n");
            buttons.add(new ButtonImpl(String.format("fn_watch:%s:%s", item.getName(), HashingUtil.getNextSalt(6)), String.format("Watch #%s", count + 1), ButtonStyle.PRIMARY, false, null));
            count++;
        }

        ctx.respond(sb.toString(), false, null, buttons);


    }

    @Override
    public String getName() {
        return "fn search";
    }

    @Override
    public String getHelp() {
        return "Search for a Fortnite item";
    }

    @Override
    public String category() {
        return "Fortnite";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "search",

                "The item name to search for", true));
    }

    private static class MatchContainer implements Comparable<MatchContainer> {

        private final String name;
        private final String id;
        private final int score;
        public MatchContainer(String name, String id, int score) {
            this.name = name;
            this.id = id;
            this.score = score;
        }

        @Override
        public int compareTo(@NotNull MatchContainer c) {
            if (this.score < c.score) {
                return 1;
            } else if (this.score > c.score) {
                return -1;
            } else {
                return 0;
            }
        }

        public String getName() {
            return name;
        }

        public int getScore() {
            return score;
        }
    }
}
