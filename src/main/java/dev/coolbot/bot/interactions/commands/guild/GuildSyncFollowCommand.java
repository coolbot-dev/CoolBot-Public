package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class GuildSyncFollowCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String pass = ctx.getOptions("password").getAsString();
        String otherGuildId = ctx.getOptions("guild_id").getAsString();
        String otherChannelId = ctx.getOptions("channel_id").getAsString();

        if (otherGuildId.equals(ctx.getGuild().getId())) {
            ctx.respondE("You can not follow a channel in the same guild!");
            return;
        }

        GuildConfig guildConfig = ctx.getGuildConfig();
        String gcString = otherGuildId + ":" + otherChannelId;


        String[] split = gcString.split(":");
        GuildConfig otherGuildConfig = GuildsUtils.findGuildByID(otherGuildId);


        if (otherGuildConfig != null) {
            Guild otherGuild = ctx.getJDA().getGuildById(otherGuildId);

            if (otherGuild == null) {
                ctx.respondE("That guild does not exist!");
                return;
            }

            TextChannel channel = otherGuild.getTextChannelById(otherChannelId);
            if (channel == null) {
                ctx.respondE("That channel does not exist in the other guild!");
                return;
            }

            if (guildConfig.syncConfig.whereToSyncChannels.get(otherChannelId) != null) {
                ctx.respondE("This channel is already being followed somewhere else in this guild (" + ctx.getGuild().getGuildChannelById(guildConfig.syncConfig.whereToSyncChannels.get(otherChannelId)).getAsMention() + "), unfollow there first!");
                return;
            }

            if (otherGuildConfig.syncConfig.enabledSyncChannels.get(otherChannelId) == null) {
                ctx.respondE("That channel does not have sync enabled or does not exist in the other guild!");
                return;
            }

            if (otherGuildConfig.syncConfig.enabledSyncChannels.get(otherChannelId).equals(pass)) {
                ctx.respondE("Enabling sync!");
                guildConfig.syncConfig.channelsSyncFrom.put(gcString, pass);
                guildConfig.syncConfig.whereToSyncChannels.put(otherChannelId, ctx.getChannel().getId());
                channel.sendMessage("This channel is now being followed in channel " + ctx.getChannel().getAsMention() + "(" + ctx.getChannel().getName() + ") in server " + ctx.getGuild().getName()).queue();
            } else {
                ctx.respondE("Incorrect password!");
                return;
            }
            ctx.getChannel().asTextChannel().createWebhook("GuildSync-" + gcString).queue();
            GuildsUtils.updateGuildByConfigObject(guildConfig);
        } else {
            ctx.respondE("Other guild does not exist, or something went wrong!");
        }


    }

    @Override
    public String getName() {
        return "guild sync follow";
    }

    @Override
    public String getHelp() {
        return "Follows a channel in another guild to sync to this channel.\n Usage: /guild sync follow guild_id:id channel_id:id password:password";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "guild_id", "The id of the guild to follow", true),
                new OptionData(OptionType.STRING, "channel_id", "The id of the channel in the guild to follow", true),
                new OptionData(OptionType.STRING, "password", "The password of the channel to follow", true));
    }
}
