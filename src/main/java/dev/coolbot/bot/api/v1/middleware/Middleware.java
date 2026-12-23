package dev.coolbot.bot.api.v1.middleware;

import spark.Request;
import spark.Response;

@FunctionalInterface
public interface Middleware {
    /**
     * Process the request and response. Return a non-null object to halt the chain (e.g., error response), or null to continue.
     */
    Object handle(Request request, Response response);
} 