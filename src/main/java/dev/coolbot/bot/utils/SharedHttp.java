package dev.coolbot.bot.utils;

import okhttp3.OkHttpClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Process-wide HTTP clients. Each java.net.http.HttpClient owns a selector thread and connection pool,
 * so creating one per request/service leaks threads and sockets. Request-level timeouts are set on the requests.
 */
public final class SharedHttp {
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);

    private static final HttpClient DEFAULT = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .build();

    private static final HttpClient FOLLOW_REDIRECTS = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final OkHttpClient OKHTTP = new OkHttpClient();

    private SharedHttp() {
    }

    /** Shared client; does not follow redirects (JDK default). */
    public static HttpClient client() {
        return DEFAULT;
    }

    /** Shared client that follows redirects (Redirect.NORMAL). */
    public static HttpClient redirectingClient() {
        return FOLLOW_REDIRECTS;
    }

    public static OkHttpClient okHttp() {
        return OKHTTP;
    }
}
