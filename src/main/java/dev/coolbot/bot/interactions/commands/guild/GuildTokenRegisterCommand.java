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

public class GuildTokenRegisterCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        AuthToken token = FeatureAuthUtils.findFeatureAuth(ctx.getOptions("token").getAsString());
        if (!token.isValid()) {
            ctx.respondE("That token is not valid!");
            return;
        }

        GuildConfig guildConfig = ctx.getGuildConfig();
        boolean success = guildConfig.addAuthToken(token);

        if (success) {
            ctx.respondE(String.format("Token %s registered! %s uses remaining", GeneralUtils.censorString(token.getId()), token.getUsesLeft()));
        } else {
            ctx.respondE("There was a failure adding the token!");
        }
    }

    @Override
    public String getName() {
        return "guild token register";
    }

    @Override
    public String getHelp() {
        return "Register a new authorization token for this guild";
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
