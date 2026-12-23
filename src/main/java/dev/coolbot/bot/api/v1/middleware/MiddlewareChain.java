package dev.coolbot.bot.api.v1.middleware;

import spark.Request;
import spark.Response;

import java.util.ArrayList;
import java.util.List;

public class MiddlewareChain {
    private final List<Middleware> middlewareList = new ArrayList<>();

    public MiddlewareChain add(Middleware middleware) {
        middlewareList.add(middleware);
        return this;
    }

    /**
     * Executes all middleware in order. If any returns a non-null result, stops and returns it.
     */
    public Object execute(Request req, Response res) {
        for (Middleware m : middlewareList) {
            Object result = m.handle(req, res);
            if (result != null) return result;
        }
        return null;
    }
} 