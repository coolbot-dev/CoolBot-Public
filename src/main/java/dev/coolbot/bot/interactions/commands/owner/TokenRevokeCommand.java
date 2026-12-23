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

public class TokenRevokeCommand extends CommandBase {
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
        boolean removed = token.removeType(AuthTokenGrant.valueOf(permName));
        String id = token.getId();
        if (removed) {
            ctx.respondE(String.format("Token `%s` revoked permission `%s`!", id, permName));
        } else {
            ctx.respondE("The permission was not removed. The token likely did not have the permission.");
        }
    }

    @Override
    public String getName() {
        return "owner token revoke_perm";
    }

    @Override
    public String getHelp() {
        return "Revoke a permission from an authorization token";
    }

    @Override
    public List<OptionData> getOptions() {
        List<Command.Choice> choices = new ArrayList<>();
        for (AuthTokenGrant value : AuthTokenGrant.values()) {
            choices.add(new Command.Choice(value.toString(), value.toString()));
        }
        return List.of(new OptionData(OptionType.STRING, "token", "The token to adjust the permissions for", true),
                new OptionData(OptionType.STRING, "permission", "The permission to revoke for the token")
                        .addChoices(choices));
    }
}
