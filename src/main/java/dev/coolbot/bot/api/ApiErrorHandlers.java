package dev.coolbot.bot.api;

import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.utils.Log;
import spark.Request;
import spark.Response;
import spark.Spark;

public final class ApiErrorHandlers {
    private ApiErrorHandlers() {}

    public static void registerGlobal() {
        Spark.notFound((req, res) -> {
            if (!isApiRequest(req)) {
                return "Not Found";
            }
            res.status(404);
            res.type("application/json");
            return "{\"success\": false, \"error\": \"NOT_FOUND\", \"message\": \"Endpoint not found\"}";
        });

        Spark.exception(Exception.class, (exception, req, res) -> {
            logUnhandledException(req, exception);
            if (res.status() < 400) {
                res.status(500);
            }
            res.type("application/json");
            res.body(ApiResponse.error(
                    "INTERNAL_ERROR",
                    "Internal server error",
                    null,
                    safePath(req),
                    req
            ));
        });
    }

    private static boolean isApiRequest(Request req) {
        String path = safePath(req);
        return path.startsWith("/api/");
    }

    private static String safePath(Request req) {
        return req != null && req.pathInfo() != null ? req.pathInfo() : "(unknown)";
    }

    private static void logUnhandledException(Request req, Exception exception) {
        String method = req != null && req.requestMethod() != null ? req.requestMethod() : "(unknown)";
        String path = safePath(req);
        String query = req != null ? req.queryString() : null;
        String requestId = req != null ? req.attribute("_requestId") : null;

        StringBuilder message = new StringBuilder("Unhandled Spark exception");
        message.append(" [").append(method).append(" ").append(path).append("]");
        if (query != null && !query.isBlank()) {
            message.append(" ?").append(query);
        }
        if (requestId != null && !requestId.isBlank()) {
            message.append(" requestId=").append(requestId);
        }

        Log.error(message.toString(), exception);
    }
}
