package dev.coolbot.bot.interactions.commands.warframe;

import com.google.gson.Gson;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.*;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.wf.WarframeAPI;
import me.xdrop.fuzzywuzzy.FuzzySearch;
import me.xdrop.fuzzywuzzy.model.ExtractedResult;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class MarketCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        ctx.getEvent().deferReply().queue();

        boolean onlineOnly = true;
        try {
            onlineOnly = ctx.getOptions("online_only").getAsBoolean();
        } catch (NullPointerException e) {

        }
        String itemName = ctx.getOptions("item_name").getAsString();


        EmbedBuilder eb = EmbedUtils.getBuilder();
        ItemList itemList = null;

        try {
            itemList = WarframeAPI.getItemList();
        } catch (Exception e) {
            ctx.respondEmbed(EmbedUtils.error(e), true);
            return;
        }

        Gson gson = GsonUtils.getGson();


        // Extract exact item from list
        Item closestItem = null;
        int closestScore = -1;
        for (Item item : itemList.getItems()) {
            ExtractedResult result = FuzzySearch.extractOne(item.getItemName().toLowerCase(Locale.ROOT),
                    Collections.singleton(itemName.toLowerCase(Locale.ROOT)));
            if (result.getScore() > closestScore) {
                closestItem = item;
                closestScore = result.getScore();
            }
        }


        if (closestItem == null) {
            eb.setTitle("Error!");
            eb.setDescription("No item with that name was found!");
            eb.setTimestamp(ZonedDateTime.now());
            ctx.respondEmbed(eb.build(), true);
            return;
        }

        String urlName = closestItem.getUrlName();
        String thumb = closestItem.getThumb();
        String item_name = closestItem.getItemName();
        MarketItem marketItem = null;
        try {
            marketItem = WarframeAPI.getMarketItem(urlName);
        } catch (IOException e) {
            Log.logStackTrace(e);
            ctx.respondEmbed(EmbedUtils.error(e));
            return;
        }

        MarketItem.OrderStat orderStats = marketItem.getOrderStats(true);
        Order[] orders = marketItem.getOrders();

        int totalOrders = orderStats.getTotalOrders();
        int lowestPlat = orderStats.getLowestPlat();
        double averagePlat = orderStats.getAveragePlat();

        String platEmote = "";
        if (ctx.getEmoji("platinum").isPresent()) {
            platEmote = ctx.getEmoji("platinum").get().getAsMention();
            platEmote += " ";
        }
        String ducatEmote = "";
        if (ctx.getEmoji("ducats").isPresent()) {
            ducatEmote = ctx.getEmoji("ducats").get().getAsMention();
            ducatEmote += " ";
        }
        eb.setTitle(item_name + (onlineOnly ? " (Online)" : " (All)"), "https://warframe.market/items/" + urlName);
        eb.setThumbnail("https://warframe.market/static/assets/" + thumb);

        StringBuilder description = new StringBuilder(
                String.format("> **Total orders: `%s`\n> Average %sprice: `%.2f`\n> Lowest %sprice: `%s`**",
                        totalOrders, platEmote, (double) averagePlat, platEmote, lowestPlat));

        RichItem item = null;
        try {
            item = WarframeAPI.getItem(closestItem.getUrlName());
        } catch (IOException e) {
            ctx.respondEmbed(EmbedUtils.error(e), true);
        }
        RichItem.ItemFull itemFull = item.getItem(closestItem.getUrlName());
        if (itemFull != null) {
            description.append("\n> Trading tax: `").append(itemFull.getTrading_tax()).append("`\n> Ducat ").append(ducatEmote)
                    .append("value: `").append(itemFull.getDucats()).append("`");
        }
        description.append("\n\nBest offer:\n> ").append(orderStats.getOrder().getMessageString(item_name));
        eb.setDescription(description);

        ctx.getHook().sendMessageEmbeds(eb.build())
                .setComponents(ActionRow.of(new ButtonImpl(String.format("btn_wf_follow_market_item:%s", urlName), "Watch", ButtonStyle.PRIMARY, false, null)))
                .queue();
    }

    @Override
    public String getName() {
        return "wf market";
    }

    @Override
    public String getHelp() {
        return "Returns the average and minimum platinum offers for the item from the warframe.market API, shows online users only by default\nUsage: /market item_name:string online:boolean";
    }

    @Override
    public String category() {
        return "Warframe";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "item_name", "The name of the item to search for", true),
                new OptionData(OptionType.BOOLEAN, "online_only", "Whether or not to only look at online users", false));
    }
}
