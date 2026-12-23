package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.HashingUtil;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import dev.coolbot.bot.utils.fortnite.FNShop;
import dev.coolbot.bot.utils.fortnite.FNUtils;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.*;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.requests.restaction.pagination.MessagePaginationAction;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;

import java.util.ArrayList;
import java.util.List;

public class FNUpdateForceCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Log.info("Executing Fortnite shop search (FORCED BY COMMAND)");
        FNShop shop = FNUtils.getShop();
        // Servers
        for (Guild guild : Bot.jda.getGuilds()) {
            GuildConfig gc = GuildsUtils.findGuildByID(guild.getId());
            GuildFeature fortnite = gc.getFeature(GuildFeatureType.FORTNITE);
            if (fortnite.isEnabled()) {
                Log.format(LogLevel.DEBUG, "Doing shop update for %s (%s)", guild.getName(), guild.getId());
                TextChannel channel = guild.getTextChannelById(fortnite.getOption("channel").getValue());
                if (channel == null) {
                    Log.format(LogLevel.DEBUG, "Unable to find channel, continuing to next guild");
                    continue;
                }
                MessagePaginationAction history = channel.getIterableHistory();
                List<Message> messages = history.stream().filter(message -> message.getAuthor().getId().equals(Bot.jda.getSelfUser().getId())).toList();
                if (!messages.isEmpty()) {
                    channel.deleteMessages(messages).queue();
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
                channel.sendMessageEmbeds(embeds).queue();
                Log.format(LogLevel.DEBUG, "Sending last %s embeds", embeds.size());
                Role role = guild.getRoleById(fortnite.getOption("role").getValue());
                if (role != null) {
                    Log.format(LogLevel.DEBUG, "Pinging assigned role");
                    channel.sendMessage(role.getAsMention() + " the shop has updated").queue();
                } else {
                    Log.format(LogLevel.DEBUG, "Role is not present");
                }

            } else {
                Log.format(LogLevel.DEBUG, "Fortnite is not enabled in %s (%s), skipping", guild.getName(), guild.getId());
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
                                wantedItem, item.getDisplayAsset().getFull_background())).setComponents(ActionRow.of(btn)).queue();
                    });
                }
            }
        }
        Log.info("Shop search complete");
        ctx.respond("Complete!");
    }


    @Override
    public String getName() {
        return "owner fn-force-update";
    }

    @Override
    public String category() {
        return "Owner";
    }

    @Override
    public String getHelp() {
        return "Call the runnable that runs every day at UTC Midnight +10 minutes to update and alert users of fortnite shop changes";
    }
}
