package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;

public class GuildSyncCloseCommand extends CommandBase {


    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {

        GuildConfig guildConfig = ctx.getGuildConfig();

        if (guildConfig.syncConfig.enabledSyncChannels.containsKey(ctx.getChannel().getId())) {
            ctx.respond("Closed channel " + ctx.getChannel().getAsMention() + " for GuildSync");
            guildConfig.syncConfig.enabledSyncChannels.remove(ctx.getChannel().getId());
        } else {
            ctx.respondE("This channel was not being synced anywhere!");
            return;
        }

        guildConfig.syncConfig.enabledSyncChannels.remove(ctx.getChannel().getId());
        GuildsUtils.updateGuildByConfigObject(guildConfig);


    }

    @Override
    public String getName() {
        return "guild sync close";
    }

    @Override
    public String getHelp() {
        return "Closes a channel to be followed.\nUsage: /guild sync close";
    }

    @Override
    public String category() {
        return "Guild";
    }
}
