package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.db.dbutils.VCManUserDefaultsUtils;
import dev.coolbot.bot.db.objects.VCManUserDefaults;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;

import java.util.Optional;

public class VCDefaultsCommand extends AbstractVCChannelCommand {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Optional<VCManUserDefaults> defaultsOptional = VCManUserDefaultsUtils.findDefaults(ctx.getGuild().getId(), ctx.getUser().getId());
        if (defaultsOptional.isEmpty()) {
            ctx.respondE("You do not have any VC defaults set.");
            return;
        }

        VCManUserDefaults defaults = defaultsOptional.get();
        String name = defaults.hasDefaultName() ? "`" + defaults.getDefaultName() + "`" : "Not set";
        String limit = defaults.hasDefaultLimit()
            ? (defaults.getDefaultLimit() == 0 ? "Unlimited" : "`" + defaults.getDefaultLimit() + "`")
            : "Not set";

        ctx.respondE("**Your VC defaults**\n**Name:** " + name + "\n**Limit:** " + limit);
    }

    @Override
    public String getName() {
        return "vc defaults";
    }

    @Override
    public String getHelp() {
        return "Show your temporary voice channel defaults.";
    }
}
