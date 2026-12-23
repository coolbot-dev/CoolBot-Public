package dev.coolbot.bot.operator;

import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import spark.Request;

/**
 * Bot-instance owner checks for operator-only API routes (not global request elevation).
 */
public final class OwnerAuth {
    private OwnerAuth() {}

    public static String discordUserId(Request req) {
        String raw = JwtUtils.extractDiscordUserId(req);
        if (raw == null) {
            raw = JwtUtils.extractUserId(req);
        }
        return ParamValidator.convertUserID(raw);
    }

    public static boolean isBotOwner(Request req) {
        return Authz.isOwnerUser(discordUserId(req));
    }
}
