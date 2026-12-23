package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.db.dbutils.FeatureAuthUtils;
import dev.coolbot.bot.db.objects.AuthToken;
import dev.coolbot.bot.db.objects.AuthTokenGrant;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.Command;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.ArrayList;
import java.util.List;

public class TokenGrantCommand extends CommandBase {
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
        String permName = ctx.getOptions("permission").getAsString();
        token.addType(AuthTokenGrant.valueOf(permName));
        String id = token.getId();
        ctx.respondE(String.format("Token `%s` granted permission `%s`!", id, permName));
    }

    @Override
    public String getName() {
        return "owner token grant_perm";
    }

    @Override
    public String getHelp() {
        return "Grant a permission to a token";
    }

    @Override
    public List<OptionData> getOptions() {
        List<Command.Choice> choices = new ArrayList<>();
        for (AuthTokenGrant value : AuthTokenGrant.values()) {
            choices.add(new Command.Choice(value.toString(), value.toString()));
        }
        return List.of(new OptionData(OptionType.STRING, "token", "The token to adjust the permissions for", true),
                new OptionData(OptionType.STRING, "permission", "The permission to grant for the token")
                        .addChoices(choices));
    }
}
