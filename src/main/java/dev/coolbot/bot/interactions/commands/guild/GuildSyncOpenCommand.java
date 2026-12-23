package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class GuildSyncOpenCommand extends CommandBase {


    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String pass = ctx.getOptions("password").getAsString();
        ctx.respondE("Opening channel " + ctx.getChannel().getAsMention() + " for GuildSync." +
                "\nShare the password out-of-band, then use `/guild sync follow guild_id:" + ctx.getGuild().getId() + " channel_id:" + ctx.getChannel().getId() + " password:[shared password]` in another guild to follow this channel.");
        GuildConfig guildConfig = ctx.getGuildConfig();
        guildConfig.syncConfig.enabledSyncChannels.put(ctx.getChannel().getId(), pass);
        GuildsUtils.updateGuildByConfigObject(guildConfig);


    }

    @Override
    public String getName() {
        return "guild sync open";
    }

    @Override
    public String getHelp() {
        return "Opens a channel to be followed.\n Usage: /guild sync open <password>";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "password", "The password to use for this channel", true));
    }
}
