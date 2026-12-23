package dev.coolbot.bot.api.v1;

import dev.coolbot.bot.api.v1.controllers.AICreditController;
import dev.coolbot.bot.api.v1.controllers.GuildAIController;
import dev.coolbot.bot.api.v1.controllers.GuildController;
import dev.coolbot.bot.api.v1.controllers.LogsController;
import dev.coolbot.bot.api.v1.controllers.MiscController;
import dev.coolbot.bot.api.v1.controllers.OwnerAiConfigController;
import dev.coolbot.bot.api.v1.controllers.OwnerAiPromptsController;
import dev.coolbot.bot.api.v1.controllers.OwnerBotConfigController;
import dev.coolbot.bot.api.v1.controllers.GuildExportDownloadController;
import dev.coolbot.bot.api.v1.controllers.OwnerGuildTransferController;
import dev.coolbot.bot.api.v1.controllers.OwnerTasksController;
import dev.coolbot.bot.api.v1.controllers.UserController;
import dev.coolbot.bot.api.v1.middleware.MiddlewareChain;
import dev.coolbot.bot.api.v1.middleware.MiddlewareChains;
import dev.coolbot.bot.api.v1.middleware.RequestLoggingMiddleware;
import spark.Spark;

public class API_V1 {
    private static final String URL_SLUG = "/api/v1";
    private final MiddlewareChain middlewareChain = MiddlewareChains.forApi();

    public API_V1() {
        Spark.before(URL_SLUG + "/*", (req, res) -> {
            Object result = middlewareChain.execute(req, res);
            if (result != null) {
                Spark.halt(res.status(), result.toString());
            }
        });
        RequestLoggingMiddleware.registerAfterAfter();
        new GuildController();
        new GuildAIController();
        new AICreditController();
        new UserController();
        new MiscController();
        new LogsController();
        new OwnerTasksController();
        new OwnerAiPromptsController();
        new OwnerAiConfigController();
        new OwnerBotConfigController();
        new OwnerGuildTransferController();
        new GuildExportDownloadController();
        new dev.coolbot.bot.operator.OwnerGuildController();
        new dev.coolbot.bot.api.v1.controllers.AnalyticsController();
        new dev.coolbot.bot.api.v1.controllers.RsiCompareController();
    }
}
