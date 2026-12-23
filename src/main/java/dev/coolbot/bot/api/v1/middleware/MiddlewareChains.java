package dev.coolbot.bot.api.v1.middleware;

/**
 * Factory for shared API middleware chain configuration.
 * v1, v2, and v3 use the same order: rate limit, logging, auth, JWT.
 */
public final class MiddlewareChains {

    private MiddlewareChains() {}

    /**
     * Returns a new MiddlewareChain configured for API routes (rate limiting, logging, auth, JWT).
     */
    public static MiddlewareChain forApi() {
        MiddlewareChain chain = new MiddlewareChain();
        chain.add(new RateLimitMiddleware());
        chain.add(new RequestLoggingMiddleware());
        chain.add(new AuthMiddleware());
        chain.add(new JwtAuthMiddleware());
        return chain;
    }
}
