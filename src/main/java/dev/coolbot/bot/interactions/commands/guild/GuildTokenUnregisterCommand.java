package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.db.dbutils.FeatureAuthUtils;
import dev.coolbot.bot.db.objects.AuthToken;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class GuildTokenUnregisterCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        AuthToken token = FeatureAuthUtils.findFeatureAuthCensored(ctx.getOptions("token").getAsString());

        GuildConfig guildConfig = ctx.getGuildConfig();
        boolean success = guildConfig.removeAuthTokenByID(token.getId());

        if (success) {
            guildConfig.updateSelf(true);
            ctx.respondE(String.format("Token %s removed!", GeneralUtils.censorString(token.getId())));
        } else {
            ctx.respondE("There was a failure removing");
        }
    }

    @Override
    public String getName() {
        return "guild token unregister";
    }

    @Override
    public String getHelp() {
        return "Unregister an authorization token this guild has registered";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "token", "The token to register", true));
    }
}
