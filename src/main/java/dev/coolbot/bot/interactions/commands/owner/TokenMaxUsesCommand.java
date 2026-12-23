package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.db.dbutils.FeatureAuthUtils;
import dev.coolbot.bot.db.objects.AuthToken;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class TokenMaxUsesCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        AuthToken token = FeatureAuthUtils.findFeatureAuth(ctx.getOptions("token").getAsString());
        if (!token.isValid()) {
            ctx.respondE("That token is not valid!");
            return;
        }
        String permName = ctx.getOptions("uses").getAsString();
        token = token.setMaxUses(ctx.getOptions("uses").getAsInt());
        String id = token.getId();
        ctx.respondE(String.format("Token `%s` max uses is now `%s`!", id, token.getMaxUses()));
    }

    @Override
    public String getName() {
        return "owner token max_uses";
    }

    @Override
    public String getHelp() {
        return "Set the max uses for an authorization token";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "token", "The token to adjust the permissions for", true),
                new OptionData(OptionType.INTEGER, "uses", "The maximum number of uses to grant the token", true)
                        .setMinValue(-1));
    }
}
