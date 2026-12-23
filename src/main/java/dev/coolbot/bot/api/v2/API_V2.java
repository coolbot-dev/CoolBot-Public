package dev.coolbot.bot.api.v2;

import dev.coolbot.bot.api.v2.controllers.*;
import dev.coolbot.bot.api.v1.middleware.MiddlewareChain;
import dev.coolbot.bot.api.v1.middleware.MiddlewareChains;
import dev.coolbot.bot.api.v1.middleware.RequestLoggingMiddleware;
import spark.Spark;

public class API_V2 {
    private static final String URL_SLUG = "/api/v2";
    private final MiddlewareChain middlewareChain = MiddlewareChains.forApi();

    public API_V2() {
        Spark.before(URL_SLUG + "/*", (req, res) -> {
            Object result = middlewareChain.execute(req, res);
            if (result != null) {
                Spark.halt(res.status(), result.toString());
            }
        });
        RequestLoggingMiddleware.registerAfterAfter();
        // Register controllers
        new ObjectController();
        new RosterControllerV2();
        new EmbedControllerV2();
        new ComponentsV2ControllerV2();
        new TrackrControllerV2();
        new AnalyticsControllerV2();
        new dev.coolbot.bot.api.v2.controllers.MetricsController();
        new dev.coolbot.bot.api.v2.controllers.EconomyController();
        new dev.coolbot.bot.api.v2.controllers.TodosController();
        new dev.coolbot.bot.api.v2.controllers.FeedbackController();
        new dev.coolbot.bot.api.v2.controllers.KbController();
        new dev.coolbot.bot.api.v2.controllers.GuildKbController();
        new dev.coolbot.bot.api.v2.controllers.PublicGuildKbController();
        new dev.coolbot.bot.api.v2.controllers.PublicRostersController();
        new WorkflowController();
        new VoiceCoordinationController();
        // Register before TicketController so /tickets/categories is not captured by /tickets/:ticketid
        new TicketCategoryController();
        new TicketController();
        new LifecycleController();
        new GuildContextControllerV2();
        new GuildAdminController();
        new GuildBotNotificationsControllerV2();
        new OpsControllerV2();
        new FederationControllerV2();
        new RosterTimelineControllerV2();
        new VoiceTimelineTagControllerV2();
        new GuildBrandingControllerV2();
        new PollControllerV2();
        new GlobalVariableController();
        new ApiKeyController();
        new TemplateController();
        new AuditController();
        new dev.coolbot.bot.api.v2.controllers.CcuController();
    }
}
