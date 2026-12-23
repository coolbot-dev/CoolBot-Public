package dev.coolbot.bot.managers.guild.guildsync;

import club.minnced.discord.webhook.WebhookClient;
import club.minnced.discord.webhook.send.WebhookMessage;
import club.minnced.discord.webhook.send.WebhookMessageBuilder;
import com.google.gson.Gson;
import com.mongodb.client.FindIterable;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Webhook;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion;
import org.bson.Document;
import org.w3c.dom.Text;

import java.util.ArrayList;
import java.util.List;

public class GuildSyncManager {

    public void handle(GuildSyncMessage message) {
        GuildConfig thisConfig = GuildsUtils.findGuildByID(message.guildID);

        List<GuildSyncChannel> channelToSyncList = new ArrayList<>();
        FindIterable<Document> documents = DBUtils.getAllObjectByColl("guilds");

        String syncString = message.guildID + ":" + message.channelID;

        for (Document doc : documents) {
            Gson gson = GsonUtils.getGson();
            GuildConfig guildConfig = gson.fromJson(doc.toJson(), GuildConfig.class);
            if (guildConfig.getGuildID() != message.guildID) {
                // If message is not from this guild, we continue
                try {
                    if (guildConfig.syncConfig.channelsSyncFrom.get(syncString).equals(thisConfig.syncConfig.enabledSyncChannels.get(message.channelID))) {
                        String syncToChannel = guildConfig.syncConfig.whereToSyncChannels.get(message.channelID);
                        channelToSyncList.add(new GuildSyncChannel(syncToChannel, guildConfig.getGuildID()));
                    }
                } catch (NullPointerException e) {
                }
            }
        }

        if (!channelToSyncList.isEmpty()) {
            for (GuildSyncChannel channel : channelToSyncList) {
                Guild guildById = Bot.jda.getGuildById(channel.guildID);
                TextChannel textChannel = guildById.getTextChannelById(channel.snowflakeID);
                Member member = Bot.jda.getGuildById(channel.guildID).getMemberById(message.authorID);
                String name;
                if (member != null) {
                    name = member.getEffectiveName();
                } else {
                    name = message.authorName;
                }

                List<Webhook> webhooks = textChannel.retrieveWebhooks().complete();
                Webhook webhook = null;
                for (Webhook wh : webhooks) {
                    if (wh.getName().contains("GuildSync")) {
                        webhook = wh;
                    }
                }

                String content = message.contentRaw;
                for (String url : message.attachmentURLs) {
                    content += "\n" + url;
                }

                WebhookMessage webhookMessage = new WebhookMessageBuilder()
                        .setUsername(name + " from " + message.guildName)
                        .setAvatarUrl(message.authorAvatarURL)
                        .setContent(content).build();

                WebhookClient.withUrl(webhook.getUrl()).send(webhookMessage);
            }

        }
    }
}
