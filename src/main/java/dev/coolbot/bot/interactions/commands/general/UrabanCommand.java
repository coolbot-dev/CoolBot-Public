package dev.coolbot.bot.interactions.commands.general;

import com.jagrosh.jdautilities.menu.ButtonEmbedPaginator;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.UrbanAPIResponse;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class UrabanCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        ctx.getEvent().deferReply().queue();
        String term = ctx.getOptions("word").getAsString();
        OkHttpClient client = dev.coolbot.bot.utils.SharedHttp.okHttp();

        Request request = new Request.Builder()
                .url("https://mashape-community-urban-dictionary.p.rapidapi.com/define?term=" + term)
                .get()
                .addHeader("X-RapidAPI-Key", Bot.config.getUrbanAPIKey())
                .addHeader("X-RapidAPI-Host", "mashape-community-urban-dictionary.p.rapidapi.com")
                .build();

        try {
            String responseBody;
            try (Response response = client.newCall(request).execute()) {
                if(response.code() != 200){
                    throw new IOException("Bad resposne: " + response.code());
                }
                if(response.body() == null){
                    throw new IOException("Null response body!");
                }
                responseBody = response.body().string();
            }
            UrbanAPIResponse apiRepsonse = GsonUtils.fromJson(responseBody, UrbanAPIResponse.class);

            List<UrbanAPIResponse.UrbanDefinition> list = apiRepsonse.getList();

            if(list.isEmpty()){
                ctx.respond("There were no results");
                return;
            }

            List<MessageEmbed> embeds = new ArrayList<>();

            list.forEach(item -> embeds.add(item.asEmbed()));

            ButtonEmbedPaginator.Builder pBuilder = EmbedUtils.getBPbuilder();

            pBuilder.addItems(embeds).setTimeout(5, TimeUnit.DAYS).build().paginate(ctx.getHook(), 1);

        } catch (IOException e) {
            ctx.respond("Error:" + e.getMessage());
        }
    }

    @Override
    public String getName() {
        return "urban";
    }

    @Override
    public String getHelp() {
        return "Search Urban Dictionary";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "word", "The word to search for", true));
    }
}
