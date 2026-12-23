package dev.coolbot.bot.operator;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Guild;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Operator-only guild listing for the bot owner dashboard (not global request elevation).
 */
public class OwnerGuildController {
    private static final String BOT_GUILDS_PATH = "/api/v1/owner/bot-guilds";

    public OwnerGuildController() {
        Spark.get(BOT_GUILDS_PATH, this::handleBotGuilds);
    }

    private Object handleBotGuilds(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, BOT_GUILDS_PATH, req);
        }

        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) {
                return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", BOT_GUILDS_PATH, req);
            }

            List<Map<String, Object>> apiGuilds = new ArrayList<>();
            for (Guild guild : Bot.jda.getGuilds()) {
                apiGuilds.add(toGuildOverview(guild));
            }

            Map<String, Object> response = Map.of(
                    "guilds", apiGuilds,
                    "total", apiGuilds.size(),
                    "userId", uId
            );

            res.type("application/json");
            return ApiResponse.success(response, BOT_GUILDS_PATH, req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to list bot guilds: " + e.getMessage(), null, BOT_GUILDS_PATH, req);
        }
    }

    private Map<String, Object> toGuildOverview(Guild guild) {
        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("object_id", guild.getId());
        overview.put("object_name", guild.getName());
        overview.put("icon_url", guild.getIconUrl());
        overview.put("member_count", guild.getMemberCount());
        overview.put("channel_count", guild.getChannels().size());
        overview.put("role_count", guild.getRoles().size());
        overview.put("boost_count", guild.getBoostCount());
        overview.put("owner", toOwnerOverview(guild.getOwner()));
        return overview;
    }

    private Map<String, Object> toOwnerOverview(Member owner) {
        if (owner == null) {
            return null;
        }

        Map<String, Object> ownerOverview = new LinkedHashMap<>();
        ownerOverview.put("object_id", owner.getId());
        ownerOverview.put("object_name", owner.getEffectiveName());
        ownerOverview.put("user_name", owner.getUser().getName());
        ownerOverview.put("avatar_url", owner.getEffectiveAvatarUrl());
        return ownerOverview;
    }
}
