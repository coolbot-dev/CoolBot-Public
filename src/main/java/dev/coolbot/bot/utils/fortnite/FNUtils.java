package dev.coolbot.bot.utils.fortnite;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.HashingUtil;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.*;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.exceptions.RateLimitedException;
import net.dv8tion.jda.api.requests.restaction.pagination.MessagePaginationAction;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;
import org.apache.http.HttpEntity;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static dev.coolbot.bot.utils.LogLevel.FATAL;

public final class FNUtils {


    /**
     * Returns the Fortnite shop data.
     *
     * @return the FNShop object containing the shop data
     */
    public static FNShop getShop() {
        HttpGet request = new HttpGet("https://fortniteapi.io/v2/shop?lang=en&includeRenderData=true");
        request.addHeader("Authorization", Bot.config.getFNAPIKey());

        try (CloseableHttpClient client = HttpClients.createDefault();
             CloseableHttpResponse response = client.execute(request)) {
            int status = response.getStatusLine().getStatusCode();
            HttpEntity entity = response.getEntity();
            if (status != 200 || entity == null) {
                Log.warn("Fortnite shop API returned status " + status);
                return null;
            }
            return GsonUtils.getGson().fromJson(EntityUtils.toString(entity), FNShop.class);
        } catch (Exception e) {
            // Includes UnknownHostException when the API host no longer resolves
            Log.warn("Fortnite shop API unavailable: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Returns a Runnable that executes a Fortnite shop search.
     *
     * @return a Runnable that executes a Fortnite shop search
     */
    public static Runnable getFnShopRunnable() {
        return () -> {
            Log.info("Executing Fortnite shop search");
            FNShop shop = FNUtils.getShop();
            if (shop == null) {
                Log.warn("Skipping Fortnite shop update: no shop data available");
                return;
            }
            // Servers
            for (Guild guild : Bot.jda.getGuilds()) {
                String name = guild.getName();
                String id = guild.getId();
                try {
                    GuildConfig gc = GuildsUtils.findGuildByID(id);
                    GuildFeature fortnite = gc.getFeature(GuildFeatureType.FORTNITE);
                    if (fortnite.isEnabled()) {
                        Log.format(LogLevel.DEBUG, "Doing shop update for %s (%s)", name, id);
                        TextChannel channel = guild.getTextChannelById(fortnite.getOption("channel").getValue());
                        if (channel == null) {
                            Log.format(LogLevel.DEBUG, "Unable to find channel, continuing to next guild");
                            continue;
                        }
                        MessagePaginationAction history = channel.getIterableHistory();
                        List<Message> messages = history.stream().filter(message -> message.getAuthor().getId().equals(Bot.jda.getSelfUser().getId())).toList();
                        if (!messages.isEmpty()) {
                            if(messages.size() == 1){
                                channel.deleteMessageById(messages.getFirst().getId()).queue();
                            } else {
                                channel.deleteMessages(messages).queue();
                            }

                        }
                        Log.format(LogLevel.DEBUG, "Message deletion completed");

                        List<MessageEmbed> embeds = new ArrayList<>();
                        for (FNShop.FNShopItem item : shop.getRoyaleItems("ALL")) {
                            embeds.add(item.toEmbed());
                            if (embeds.size() == 10) {
                                channel.sendMessageEmbeds(embeds).queue();
                                Log.format(LogLevel.DEBUG, "Sending batch of 10 embeds");
                                embeds = new ArrayList<>();
                            }
                        }
                        if (!embeds.isEmpty()) {
                            channel.sendMessageEmbeds(embeds).queue();
                            Log.format(LogLevel.DEBUG, "Sending last %s embeds", embeds.size());
                        }

                        Role role = guild.getRoleById(fortnite.getOption("role").getValue());
                        if (role != null) {
                            Log.format(LogLevel.DEBUG, "Pinging assigned role");
                            channel.sendMessage(role.getAsMention() + " the shop has updated").queue();
                        } else {
                            Log.format(LogLevel.DEBUG, "Role is not present");
                        }

                    } else {
                        Log.format(LogLevel.DEBUG, "Fortnite is not enabled in %s (%s), skipping", name, id);
                    }
                } catch (Exception e) {
                    Log.format(FATAL, "Exception while handling shop update in %s (%s)", name, id);
                    Log.logStackTrace(e);
                }

            }
            // Users
            List<String> shopItems = shop.getRoyaleItemsNames("ALL");
            for (User user : Bot.jda.getUsers()) {
                UserConfig userConfig = UsersUtils.findUserByID(user.getId());
                if (userConfig.getFnWatchItems().isEmpty()) {
                    continue;
                }

                for (String wantedItem : userConfig.getFnWatchItems()) {
                    if (shopItems.contains(wantedItem)) {
                        Button btn = new ButtonImpl(String.format("fn_unwatch:%s:%s", wantedItem, HashingUtil.getNextSalt(8)), "Unwatch item", ButtonStyle.DANGER, false, null);
                        user.openPrivateChannel().queue(channel -> {
                            FNShop.FNShopItem item = shop.getItemByName(wantedItem);
                            channel.sendMessage(String.format("An item you are watching (%s) is now available in the Fortnite store\n%s",
                                    wantedItem, item.getDisplayAsset().getFull_background())).addComponents(ActionRow.of(btn)).queue();
                        });
                    }
                }
            }
            Log.info("Shop search complete");
        };
    }

}
