package dev.coolbot.bot.interactions.commands.trollcommands;

import club.minnced.discord.webhook.WebhookClient;
import club.minnced.discord.webhook.WebhookCluster;
import club.minnced.discord.webhook.send.WebhookMessageBuilder;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Webhook;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import okhttp3.OkHttpClient;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static dev.coolbot.bot.utils.Log.logInfo;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class PingspamCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        GuildConfig gc = GuildsUtils.findGuildByID(ctx.getGuild().getId());


        String id = ctx.getOptions("mentionable").getAsMentionable().getId();

        if (TrollPolicy.allowed(gc != null && gc.isTrollCommands(), ctx.getMember(), ctx.getGuild().getMemberById(id), net.dv8tion.jda.api.Permission.MODERATE_MEMBERS)) {
            PingspamThread psThread = new PingspamThread(ctx, id);
            psThread.start();
            ctx.respondE("Starting pingspam!");
        } else {
            ctx.respond("Pingspam is disabled or this mentionable is protected!");
        }
    }


    @Override
    public String getName() {
        return "pingspam";
    }

    @Override
    public String getHelp() {
        return "Pings the mentionable specified x amount of times, max of 50\nUsage: /pingspam <discordID> <amountToPing>";
    }

    @Override
    public List<OptionData> getOptions() {
        ArrayList<OptionData> optionData = new ArrayList<>();
        optionData.add(new OptionData(OptionType.MENTIONABLE, "mentionable", "The mentionable to ping", true));
        optionData.add(new OptionData(OptionType.INTEGER, "amount", "The amount of times to ping the mentionable", true).setMaxValue(50).setMinValue(5));
        return optionData;
    }

    private static class PingspamThread extends Thread {
        SlashCommandContext ctx;
        String id;

        public PingspamThread(SlashCommandContext ctx, String id) {
            this.ctx = ctx;
            this.id = id;
        }

        @Override
        public void run() {
            Thread.currentThread().setName("Pingspam-" + Thread.currentThread().threadId());
            GuildConfig gc = GuildsUtils.findGuildByID(ctx.getGuild().getId());
            try {
                int count = ctx.getOptions("amount").getAsInt();

                int ones = count % 10;
                if (ones != 0) {
                    int add = 10 - ones;
                    count = count + add;
                }

                if (count > 50) {
                    count = 50;
                }

                String guid = UUID.randomUUID().toString();
                TextChannel channel = ctx.getChannel().asTextChannel();

                int webhookCount = count / 10;
                for (int i = 0; i < webhookCount; i++) {
                    channel.createWebhook("pingspam:" + guid).complete();
                }

                List<Webhook> webhooks = channel.retrieveWebhooks().complete();
                WebhookClient client = null;
                WebhookCluster cluster = new WebhookCluster(5)
                        .setDefaultHttpClient(dev.coolbot.bot.utils.SharedHttp.okHttp())
                        .setDefaultDaemon(true);
                for (Webhook webhook : webhooks) {
                    if (webhook.getName().contains("pingspam")) {
                        client = WebhookClient.withUrl(webhook.getUrl());
                        cluster.addWebhooks(client);
                    }
                }
                if (client == null) {
                    ctx.respond("There was an error!");
                    return;
                }

                List<String> messageIDs = new ArrayList<>();
                for (int i = 0; i < count / webhookCount; i++) {
                    WebhookMessageBuilder builder = new WebhookMessageBuilder()
                            .setUsername("Cool Bot")
                            .setAvatarUrl(ctx.getSelfUser().getAvatarUrl())
                            .setContent("<@" + id + ">");
                        cluster.broadcast(builder.build()).forEach((message) -> {

                        message.thenAccept((message1) -> messageIDs.add(String.valueOf(message1.getId())));

                    });
                }





                Thread.sleep(((count / webhookCount) + 15) * 1000L);

                logInfo(String.valueOf(messageIDs.size()));
                logInfo(messageIDs.toString());

                channel.deleteMessagesByIds(messageIDs).complete();

                for (Webhook webhook : webhooks) {
                    if (webhook.getName().contains(guid)) {
                        webhook.delete().queue();
                    }
                }

                cluster.removeWebhooks(cluster.getWebhooks());
                cluster.close();
            } catch (Exception e) {
                logStackTrace(e);
            }
        }
    }

}
