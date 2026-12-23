package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Webhook;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class GuildSyncUnfollowCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String otherGuildId = ctx.getOptions("guild_id").getAsString();
        String otherChannelId = ctx.getOptions("channel_id").getAsString();
        String gcString = otherGuildId + ":" + otherChannelId;
        GuildConfig guildConfig = ctx.getGuildConfig();

        ctx.respondE("Attempting to disable sync, does nothing if sync was never enabled!");
        guildConfig.syncConfig.channelsSyncFrom.remove(gcString);
        guildConfig.syncConfig.whereToSyncChannels.remove(otherChannelId);


        GuildsUtils.updateGuildByConfigObject(guildConfig);

        ctx.getChannel().asTextChannel().retrieveWebhooks().queue((e) -> {
            for (Webhook hook : e) {
                if (hook.getName().equals("GuildSync-" + gcString)) {
                    hook.delete().queue();
                }
            }
        });


    }

    @Override
    public String getName() {
        return "guild sync unfollow";
    }

    @Override
    public String getHelp() {
        return "Unfollows a channel in another guild to sync to this channel.\n Usage: /guild sync unfollow guild_id:id channel_id:id";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "guild_id", "The id of the guild to follow", true),
                new OptionData(OptionType.STRING, "channel_id", "The id of the channel in the guild to follow", true));
    }
}
