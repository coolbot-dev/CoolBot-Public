package dev.coolbot.bot.api.v1.middleware;

import spark.Request;
import java.util.Set;

/** Authentication exceptions are matched on full, method-specific paths. */
public final class EndpointPolicy {
    private EndpointPolicy() {}
    private static final Set<String> PUBLIC_GET = Set.of(
            "/api/v1/health", "/api/v1/feature_metadata", "/api/v1/commands",
            "/api/v2/status", "/api/v2/workflows/context/variables",
            "/api/v2/kb", "/api/v2/users/ccus/community", "/api/v2/users/ccus/ship-catalog");

    static boolean open(String method, String path) {
        if (path == null) return false;
        if ("POST".equals(method) || "OPTIONS".equals(method))
            return path.equals("/api/v1/guilds/rsi-compare/upload-html-from-extension");
        if (!"GET".equals(method)) return false;
        return PUBLIC_GET.contains(path)
                || path.matches("/api/v2/kb/[a-zA-Z0-9_-]+")
                || path.matches("/api/v1/guild-export/download/[a-zA-Z0-9_-]+")
                || path.matches("/api/v2/users/ccus/(?!listings$|uploads$|pricing$)[a-zA-Z0-9_-]+");
    }

    static boolean variables(String method, String path) {
        if (path == null) return false;
        return switch (method) {
            case "GET" -> path.matches("/api/v2/variables/(byguild/[0-9]+|[a-zA-Z0-9_-]+)");
            case "POST" -> path.matches("/api/v2/variables(/[a-zA-Z0-9_-]+)?");
            case "DELETE" -> path.matches("/api/v2/variables/[a-zA-Z0-9_-]+");
            default -> false;
        };
    }

    static boolean system(String method, String path) {
        return variables(method, path)
                || ("POST".equals(method) && "/api/v1/guilds/ai/credits/add".equals(path))
                || ("GET".equals(method) && path != null
                    && path.matches("/api/v2/public/guilds/[0-9]+(/rosters|/kb(/[a-zA-Z0-9_-]+)?)?"));
    }

    static boolean operator(Request req) {
        String path = req.pathInfo();
        return path != null && path.matches("/api/v[123]/(metrics|owner|system|bot-protection)(/.*)?");
    }
}
