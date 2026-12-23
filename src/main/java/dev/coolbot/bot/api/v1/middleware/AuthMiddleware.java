package dev.coolbot.bot.api.v1.middleware;

import spark.Request;
import spark.Response;

public class AuthMiddleware implements Middleware {
    @Override
    public Object handle(Request request, Response response) {
        if (EndpointPolicy.open(request.requestMethod(), request.pathInfo())) return null;
        String auth = request.headers("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) return null;
        response.status(401);
        response.type("application/json");
        return "{\"error\":\"Unauthorized\"}";
    }
}
