package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.db.dbutils.FeatureAuthUtils;
import dev.coolbot.bot.db.objects.AuthToken;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class TokenEnabledCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String idString = ctx.getOptions("token").getAsString();
        AuthToken token = FeatureAuthUtils.findFeatureAuth(idString);
        if (!token.isValid()) {
            token = FeatureAuthUtils.findFeatureAuthCensored(idString);
            if (!token.isValid()) {
                ctx.respondE("That token is not valid!");
                return;
            }
        }
        boolean enabled = ctx.getOptions("enabled").getAsBoolean();
        token.setEnabled(enabled);
        String id = token.getId();
        ctx.respondE(String.format("Token `%s` state is now `%s`!", id, enabled ? "enabled" : "disabled"));
    }

    @Override
    public String getName() {
        return "owner token enabled";
    }

    @Override
    public String getHelp() {
        return "Set the state of a token";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "token", "The token to adjust the permissions for", true),
                new OptionData(OptionType.BOOLEAN, "enabled", "The state of the token", true));
    }
}
