package dev.coolbot.bot.utils.wf;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.MarketItem;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.Order;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.RichItem;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class WFMarket implements Runnable{
    private static final int TASK_TIMEOUT_SECONDS = 300; // 5 minute timeout for entire task
    
    @Override
    public void run() {
        // Use CompletableFuture with timeout protection via shared scheduler
        CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
            try {
                runInternal();
            } catch (Exception e) {
                dev.coolbot.bot.utils.Log.format(dev.coolbot.bot.utils.LogLevel.ERROR, "Unhandled exception in WFMarket.runInternal()");
                dev.coolbot.bot.utils.Log.logStackTrace(e);
                throw new RuntimeException(e);
            }
        }, Bot.scheduler)
        .orTimeout(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .exceptionally(throwable -> {
            if (throwable instanceof TimeoutException) {
                dev.coolbot.bot.utils.Log.format(dev.coolbot.bot.utils.LogLevel.ERROR, "WFMarket task timed out after %d seconds", TASK_TIMEOUT_SECONDS);
            } else {
                Throwable cause = throwable.getCause();
                if (cause != null) {
                    dev.coolbot.bot.utils.Log.format(dev.coolbot.bot.utils.LogLevel.ERROR, "WFMarket task execution failed");
                    dev.coolbot.bot.utils.Log.logStackTrace(cause);
                } else {
                    dev.coolbot.bot.utils.Log.format(dev.coolbot.bot.utils.LogLevel.ERROR, "WFMarket task failed: %s", throwable.getMessage());
                    dev.coolbot.bot.utils.Log.logStackTrace(throwable);
                }
            }
            return null;
        });
        
        // Wait for completion - CompletableFuture handles timeout internally
        future.join();
    }
    
    private void runInternal() {
        Bot.jda.getUserCache().forEach(user -> {
            UserConfig config = UsersUtils.findUserByID(user.getId());
            boolean isMarket = config.isSwitch("market");
            if (config.isSwitch("auto-market")) {
                if (!user.getMutualGuilds().isEmpty()) {
                    Member member = user.getMutualGuilds().getFirst().getMemberById(user.getId());
                    if (member != null) {
                        boolean playing = false;
                        for (Activity activity : member.getActivities()) {
                            if (activity.getName().toLowerCase().contains("warframe")) {
                                playing = true;
                            }
                        }
                        if (isMarket != playing) {
                            config.setSwitch("market", playing).updateSelf();
                            boolean finalPlaying = playing;
                            user.openPrivateChannel().queue(channel -> channel.sendMessage("WF Market alerts have been automatically " + (finalPlaying ? "enabled" : "disabled")).queue());
                            isMarket = playing;
                        }

                    }
                }
            }

            if (!isMarket) {
                return;
            }

            UserStorage storage = config.getStorage();
            storage.getAlerts().forEach((urlName, minPrice) -> {
                try {
                    MarketItem marketItem = WarframeAPI.getMarketItem(urlName);
                    MarketItem.OrderStat orderStats = marketItem.getOrderStats(true);
                    int lowestPlat = orderStats.getLowestPlat();
                    if (lowestPlat <= minPrice) {
                        user.openPrivateChannel().queue(channel -> {
                            EmbedBuilder eb = new EmbedBuilder();

                            RichItem.ItemFull itemFull = null;
                            try {
                                itemFull = WarframeAPI.getItem(urlName).getItem(urlName);
                            } catch (IOException e) {

                            }
                            String displayName = urlName;
                            if (itemFull != null) {
                                String itemName = itemFull.getItemName();
                                displayName = itemName;
                                eb.setTitle(itemName, "https://warframe.market/items/" + urlName);
                                eb.setThumbnail("https://warframe.market/static/assets/" + itemFull.getThumb());
                                Order order = orderStats.getOrder();
                                eb.setDescription("**Item:**\n" + order.getMessageString(itemName) +
                                        "\n\n**Mod:**\n `/w " + order.getIngameName() + " Hi! I want to buy: \"" + itemName + " (rank " + order.getModRank() + ")\" for " + order.getPrice() + " platinum.`");
                            } else {
                                eb.setTitle(urlName.replace("_", " "), "https://warframe.market/items/" + urlName);
                            }


                            channel.sendMessage(String.format("**%s** is available at or below **%s** platinum!", displayName, minPrice))
                                    .addEmbeds(eb.build())
                                    .setComponents(ActionRow.of(new ButtonImpl(String.format("btn_wf_unfollow_market_item:%s", urlName), "Stop Alerts", ButtonStyle.DANGER, false, null)))
                                    .queue();
                        });
                    }
                } catch (Exception e) {
                    Log.logStackTrace(e);
                }
            });
        });
    }
}