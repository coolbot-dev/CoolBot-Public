package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.guildsync.GuildSyncConfig;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;

public class GuildSyncInfoCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Guild guild = ctx.getGuild();
        GuildSyncConfig syncConfig = ctx.getGuildConfig().syncConfig;
        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.setTitle("GuildSync configuration");
        if (!syncConfig.isEnabled()) {
            eb.setDescription("GuildSync is not enabled in this guild!");
        } else {
            syncConfig.enabledSyncChannels.forEach((a, b) -> {
                eb.addField("Open to be followed `" + guild.getId() + ":" + a + "`", guild.getGuildChannelById(a).getAsMention(), true);
            });
            syncConfig.channelsSyncFrom.forEach((a, b) -> {
                Guild guildById = ctx.getJDA().getGuildById(a.split(":")[0]);
                String otherGuildName = guildById.getName();
                GuildChannel guildChannelById = guildById.getGuildChannelById(a.split(":")[1]);

                eb.addField("Following " + guildChannelById.getAsMention() + " in " + otherGuildName, "in " + ctx.getGuild().getGuildChannelById(syncConfig.whereToSyncChannels.get(a.split(":")[1])).getAsMention(), false);
            });
        }

        ctx.respondEmbed(eb.build());
    }

    @Override
    public String getName() {
        return "guild sync info";
    }

    @Override
    public String getHelp() {
        return "Returns info about GuildSync usage in this guild\nUsage: /guild sync info";
    }

    @Override
    public String category() {
        return "Guild";
    }
}
