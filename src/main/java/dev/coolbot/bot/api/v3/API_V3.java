package dev.coolbot.bot.api.v3;

import dev.coolbot.bot.api.v1.middleware.MiddlewareChain;
import dev.coolbot.bot.api.v1.middleware.MiddlewareChains;
import dev.coolbot.bot.api.v1.middleware.RequestLoggingMiddleware;
import spark.Spark;

/**
 * API v3 for roster management with support for VC Groups.
 * This version introduces dashboard-only editing with full validation.
 */
public class API_V3 {
    private static final String URL_SLUG = "/api/v3";
    private final MiddlewareChain middlewareChain = MiddlewareChains.forApi();

    public API_V3() {
        Spark.before(URL_SLUG + "/*", (req, res) -> {
            Object result = middlewareChain.execute(req, res);
            if (result != null) {
                Spark.halt(res.status(), result.toString());
            }
        });
        RequestLoggingMiddleware.registerAfterAfter();
    }
}
