package dev.coolbot.bot.api.v1.controllers;

import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.operator.OwnerAuth;
import dev.coolbot.bot.services.ScheduledTaskRegistry;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.List;
import java.util.Map;

/**
 * Owner-only API to list and trigger scheduled runnables on demand.
 * Used by the owner dashboard to run any registered task outside its normal schedule.
 */
public class OwnerTasksController {

    private static final String URL_SLUG = "/api/v1";

    public OwnerTasksController() {
        Spark.get(path("/owner/tasks"), this::handleListTasks);
        Spark.post(path("/owner/tasks/:id/run"), this::handleRunTask);
    }

    private String path(String p) {
        return URL_SLUG + p;
    }

    private Object handleListTasks(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, path("/owner/tasks"), req);
        }
        List<Map<String, String>> tasks = ScheduledTaskRegistry.listTasks();
        return ApiResponse.success(tasks, path("/owner/tasks"), req);
    }

    private Object handleRunTask(Request req, Response res) {
        if (!OwnerAuth.isBotOwner(req)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, path("/owner/tasks/:id/run"), req);
        }
        String id = req.params(":id");
        if (id == null || id.isBlank()) {
            res.status(400);
            return ApiResponse.error("VALIDATION_ERROR", "Task id is required", "id", path("/owner/tasks/:id/run"), req);
        }
        if (!ScheduledTaskRegistry.hasTask(id)) {
            res.status(404);
            return ApiResponse.error("NOT_FOUND", "Unknown task id: " + id, "id", path("/owner/tasks/:id/run"), req);
        }
        ScheduledTaskRegistry.runTask(id);
        return ApiResponse.success(
            Map.of("id", id, "status", "scheduled", "message", "Task submitted to run asynchronously"),
            path("/owner/tasks/:id/run"),
            req
        );
    }
}
