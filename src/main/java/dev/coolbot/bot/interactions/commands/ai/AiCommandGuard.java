package dev.coolbot.bot.interactions.commands.ai;

import dev.coolbot.bot.db.dbutils.GlobalAiConfigUtils;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;

final class AiCommandGuard {
    private AiCommandGuard() {
    }

    static boolean respondIfAiDisabled(SlashCommandContext ctx) {
        if (!GlobalAiConfigUtils.isAiDisabled(ctx.getGuild() == null ? null : ctx.getGuild().getId())) {
            return false;
        }
        ctx.respondE(GlobalAiConfigUtils.AI_DISABLED_MESSAGE);
        return true;
    }
}
