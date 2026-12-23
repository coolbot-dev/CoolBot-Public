package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.db.dbutils.FeatureAuthUtils;
import dev.coolbot.bot.db.objects.AuthToken;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.HashingUtil;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;

public class TokenCreateCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        AuthToken token = new AuthToken(HashingUtil.getNextSalt(16));
        FeatureAuthUtils.updateFeatureAuth(token);
        String id = token.getId();
        ctx.respondE(String.format("Token `%s` created with -1 uses! Use `/owner token grant_perm token:%s permission:` to grant permissions", id, id));
    }

    @Override
    public String getName() {
        return "owner token create";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public String getHelp() {
        return "Create a new authorization token";
    }
}
